/*
 * Written in 2026 by Nikomaru <nikomaru@nikomaru.dev>
 *
 * To the extent possible under law, the author(s) have dedicated all copyright and related and neighboring rights to this software to the public domain worldwide.This software is distributed without any warranty.
 *
 * You should have received a copy of the CC0 Public Domain Dedication along with this software.
 * If not, see <http://creativecommons.org/publicdomain/zero/1.0/>.
 */

package party.morino.moristagram.client;

import java.nio.file.Path;
import java.util.Queue;
import java.util.UUID;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.Executor;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientLevelEvents;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientConfigurationConnectionEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.fabricmc.fabric.api.client.screen.v1.ScreenEvents;
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.ChatScreen;
import net.minecraft.client.gui.screens.ConnectScreen;
import net.minecraft.client.gui.screens.LevelLoadingScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.multiplayer.ServerReconfigScreen;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.client.multiplayer.resolver.ServerAddress;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import party.morino.moristagram.capture.Captures;
import party.morino.moristagram.capture.TokenProtocol;
import party.morino.moristagram.capture.TokenResponse;
import party.morino.moristagram.image.ImageConverter;
import party.morino.moristagram.image.WasmAvifEncoder;
import party.morino.moristagram.qr.QrPanel;
import party.morino.moristagram.shader.IrisShaders;
import party.morino.moristagram.shader.ShaderInfo;
import party.morino.moristagram.upload.UploadClient;

/** mod の入り口。Minecraft と Fabric の出来事を Captures に伝える。 */
public final class Moristagram implements ClientModInitializer {
    private static final String MOD_ID = "moristagram";
    private static final String DEV_SERVER_HOST = "moristagram.dev.serverHost";
    private static final String DEV_MORIPATH_ORIGIN = "moristagram.dev.moripathOrigin";
    private static final Logger LOG = LoggerFactory.getLogger(Moristagram.class);

    private static @Nullable Moristagram instance;

    // Minecraft.execute に渡した処理は、切断するときに捨てられることがある (Minecraft.dropAllTasks)。
    // 変換や送信の結果を失うと処理中のまま残るので、自前のキューに入れて tick ごとに実行する
    private final Queue<Runnable> results = new ConcurrentLinkedQueue<>();
    // F2 の結果は、バニラの「保存しました」のメッセージと同じキューを通し、その後に results に入れる。
    // 直接 results に入れると、tick の途中で保存が終わったとき、ボタンがメッセージより先に出る
    private final TaskQueueHop afterVanilla = new TaskQueueHop(Minecraft.getInstance(), results::add);
    private final AtomicBoolean disconnected = new AtomicBoolean();
    private final QrPanel<Thumbnail> qrPanel = new QrPanel<>(System::nanoTime, Thumbnail::load, Thumbnail::upload);
    private final MinecraftCaptureView view = new MinecraftCaptureView(Minecraft.getInstance(), qrPanel);
    private final Captures captures = new Captures(
        System::nanoTime,
        createWorker(),
        results::add,
        new ImageConverter(new WasmAvifEncoder())::convert,
        new UploadClient(modVersion(), FabricLoader.getInstance().getRawGameVersion())::upload,
        origin -> origin.isAllowed(System.getProperty(DEV_MORIPATH_ORIGIN)),
        view);

    @Override
    public void onInitializeClient() {
        instance = this;
        PayloadTypeRegistry.serverboundPlay().register(TokenPayload.REQUEST, TokenPayload.codec(TokenPayload.REQUEST));
        PayloadTypeRegistry.clientboundPlay().register(TokenPayload.RESPONSE, TokenPayload.codec(TokenPayload.RESPONSE));
        // 受け取れるチャンネルは minecraft:register でサーバーに知らされる。ほかのサーバーにこの mod を入れていることを
        // 知らせないように、接続ごとに、4.1 の条件 1 を満たすときだけ登録する (設計の 5.2)。ここで登録したものも、最初の
        // minecraft:register に入る。ゲームサーバー間の移動 (再設定) では新しい listener が作られ、この処理がもう一度呼ばれる。
        // この時点ではまだ player が無く Minecraft.getCurrentServer() は null を返すので、listener から読む
        ClientPlayConnectionEvents.INIT.register((listener, client) -> {
            if (isMorinoParty(listener.getServerData())) {
                ClientPlayNetworking.registerReceiver(TokenPayload.RESPONSE, (payload, context) -> onResponse(payload));
            }
        });
        PostCommand.register(captures::press, qrPanel::hide);
        QrHud qrHud = new QrHud(Minecraft.getInstance(), qrPanel);
        HudElementRegistry.addLast(QrHud.ID, qrHud);
        // 画面ごとのイベントは init のたびに作り直されるので、大きさが変わっても二重には描かない
        ScreenEvents.AFTER_INIT.register((client, screen, width, height) -> {
            if (screen instanceof ChatScreen) {
                ScreenEvents.afterForeground(screen).register(qrHud::afterChat);
            }
        });
        // ディメンションやゲームサーバーを移ると、QR コードを隠す。撮った場所を離れたら、もう要らないことが多い
        ClientLevelEvents.AFTER_CLIENT_LEVEL_CHANGE.register((client, level) -> qrPanel.hide());

        // ゲームサーバー間の移動では、どちらの出来事も起きない。移動の途中で切断されたときは後者だけが起きる
        ClientPlayConnectionEvents.DISCONNECT.register((listener, client) -> disconnected.set(true));
        ClientConfigurationConnectionEvents.DISCONNECT.register((listener, client) -> disconnected.set(true));
        ClientTickEvents.END_CLIENT_TICK.register(this::onTick);
    }

    /**
     * 通常の F2 で呼ばれる。
     *
     * @param vanilla 保存の結果のメッセージを受け取る、バニラの処理
     * @return vanilla の代わりに渡す処理。この撮影が対象外なら vanilla のまま
     */
    public static Consumer<Component> onScreenshot(Consumer<Component> vanilla) {
        return instance == null || !isAvailable() ? vanilla : instance.begin(vanilla);
    }

    private Consumer<Component> begin(Consumer<Component> vanilla) {
        UUID captureId = captures.begin(currentShader());
        ClientPlayNetworking.send(new TokenPayload(TokenPayload.REQUEST, TokenProtocol.encodeRequest(captureId)));
        // この処理は、PNG を保存したスレッドで呼ばれる
        return message -> {
            vanilla.accept(message);
            Path png = savedFile(message);
            afterVanilla.send(() -> captures.saved(captureId, png));
        };
    }

    /** 設計の 4.1 の条件。ゲームサーバーを移動すると変わるので、結果を保存しない。 */
    private static boolean isAvailable() {
        return isMorinoParty(Minecraft.getInstance().getCurrentServer()) && ClientPlayNetworking.canSend(TokenPayload.REQUEST);
    }

    /**
     * 設計の 4.1 の条件 1。
     *
     * @param server シングルプレイなら null
     */
    private static boolean isMorinoParty(@Nullable ServerData server) {
        return server != null && ServerHost.matches(ServerAddress.parseString(server.ip).getHost(), System.getProperty(DEV_SERVER_HOST));
    }

    private static ShaderInfo currentShader() {
        if (!FabricLoader.getInstance().isModLoaded("iris")) {
            return ShaderInfo.OFF;
        }
        try {
            return IrisShaders.read();
        } catch (LinkageError e) {
            LOG.warn("This version of Iris is not supported", e);
            return ShaderInfo.UNKNOWN;
        }
    }

    /** 保存に成功したときのメッセージには、ファイルを開くリンクが付いている。失敗のメッセージなら null を返す。 */
    private static @Nullable Path savedFile(Component message) {
        return message.getContents() instanceof TranslatableContents contents
            && contents.getKey().equals("screenshot.success")
            && contents.getArgs()[0] instanceof Component link
            && link.getStyle().getClickEvent() instanceof ClickEvent.OpenFile open
            ? open.file().toPath()
            : null;
    }

    private void onResponse(TokenPayload payload) {
        TokenResponse response = TokenProtocol.decodeResponse(payload.bytes());
        if (response == null) {
            LOG.warn("Ignored a malformed token response ({} bytes)", payload.bytes().length);
            return;
        }
        captures.respond(response);
    }

    private void onTick(Minecraft client) {
        if (disconnected.getAndSet(false)) {
            // 切断でキューの処理が捨てられていたら、F2 の結果はキューを通さずに渡す
            afterVanilla.flush();
            captures.disconnect();
            qrPanel.hide();
        }
        qrPanel.tick();
        if (isLoading(client.gui.screen())) {
            return;
        }
        for (Runnable result = results.poll(); result != null; result = results.poll()) {
            result.run();
        }
        captures.tick();
        view.tick();
        if (captures.isEncoding()) {
            client.gui.hud.setOverlayMessage(Component.translatable("moristagram.encoding"), false);
        }
    }

    /**
     * 接続や移動の途中の画面か。これらの画面は通信を進める役目があり、確認画面に替えると接続が止まる。
     * また、移動の途中に出したチャットは消える。そのため、終わるまで結果の反映を待つ。
     */
    private static boolean isLoading(@Nullable Screen screen) {
        return screen instanceof ConnectScreen || screen instanceof ServerReconfigScreen || screen instanceof LevelLoadingScreen;
    }

    private static Executor createWorker() {
        return Executors.newSingleThreadExecutor(task -> {
            Thread thread = new Thread(task, "moristagram-worker");
            thread.setDaemon(true);
            thread.setPriority(Thread.MIN_PRIORITY);
            return thread;
        });
    }

    private static String modVersion() {
        return FabricLoader.getInstance().getModContainer(MOD_ID).orElseThrow().getMetadata().getVersion().getFriendlyString();
    }
}
