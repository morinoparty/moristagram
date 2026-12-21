/*
 * Written in 2026 by Nikomaru <nikomaru@nikomaru.dev>
 *
 * To the extent possible under law, the author(s) have dedicated all copyright and related and neighboring rights to this software to the public domain worldwide.This software is distributed without any warranty.
 *
 * You should have received a copy of the CC0 Public Domain Dedication along with this software.
 * If not, see <http://creativecommons.org/publicdomain/zero/1.0/>.
 */

package party.morino.moristagram.gametest;

import com.google.zxing.BinaryBitmap;
import com.google.zxing.ChecksumException;
import com.google.zxing.DecodeHintType;
import com.google.zxing.FormatException;
import com.google.zxing.NotFoundException;
import com.google.zxing.RGBLuminanceSource;
import com.google.zxing.common.HybridBinarizer;
import com.google.zxing.qrcode.QRCodeReader;
import com.mojang.blaze3d.platform.InputConstants;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Stream;
import javax.imageio.ImageIO;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.gui.components.ChatComponent;
import net.minecraft.client.gui.screens.ChatScreen;
import net.minecraft.client.gui.screens.ConfirmLinkScreen;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.client.multiplayer.chat.GuiMessage;
import net.minecraft.network.chat.Component;
import org.jspecify.annotations.Nullable;
import org.spongepowered.asm.mixin.MixinEnvironment;
import party.morino.moristagram.client.TokenPayload;
import party.morino.moristagram.gametest.mixin.ChatComponentAccessor;

/** 本物のクライアントで、F2 から確認画面や QR コードまでを通して動かす。 */
public final class PostScreenshotTest implements FabricClientGameTest {
    private static final String TOKEN = "aa.bb.cc";
    /** 変換は遅いので、長めに待つ。 */
    private static final int POST_TIMEOUT_TICKS = 20 * 120;

    /** 接続先として見せるサーバー。null なら本来の値を使う。 */
    public static volatile @Nullable ServerData fakeServer;

    private final AtomicInteger tokenRequests = new AtomicInteger();

    @Override
    public void runTest(ClientGameTestContext context) {
        try (FakeMoripath moripath = new FakeMoripath()) {
            System.setProperty("moristagram.dev.moripathOrigin", moripath.origin());
            registerTokenIssuer(moripath.origin());

            context.waitForScreen(TitleScreen.class);
            pressScreenshotKey(context);
            MixinEnvironment.getCurrentEnvironment().audit();

            // ほかのサーバーやシングルプレイでは、チャンネルを登録せず、要求を送らず、何も表示しない
            TestSingleplayerContext world = context.worldBuilder().create();
            world.getConnection().waitForChunksRender();
            check(!canReceiveTokens(world), "the token channel was registered outside visit.morino.party");
            int messagesBefore = messages(context).size();
            pressScreenshotKey(context);
            context.waitTicks(20);
            check(tokenRequests.get() == 0, "a token was requested outside visit.morino.party");
            check(messages(context).size() == messagesBefore + 1, "unexpected messages: " + messages(context));
            world.close();
            context.waitForScreen(TitleScreen.class);

            // visit.morino.party につないだ時点で、チャンネルを登録する
            fakeServer = new ServerData("test", "Visit.Morino.Party.:25565", ServerData.Type.OTHER);
            world = context.worldBuilder().create();
            world.getConnection().waitForChunksRender();
            check(canReceiveTokens(world), "the token channel was not registered on visit.morino.party");
            String link = moripath.link();
            pressPostButton(context, "chat_button", "moristagram.post_button");
            context.waitFor(client -> client.gui.screen() instanceof ConfirmLinkScreen, POST_TIMEOUT_TICKS);
            context.takeScreenshot("confirm_link");
            checkUpload(moripath);
            check(messages(context).getFirst().contains(link), "the link is not in the chat");
            context.clickScreenButton("gui.cancel");

            // 送信中にインベントリを開いていたら、チャットのリンクはすぐに出し、確認画面はインベントリを閉じるまで待つ
            moripath.gate = new CountDownLatch(1);
            pressPostButton(context, "chat_button_2", "moristagram.post_button");
            context.waitFor(client -> moripath.bodies.size() == 2, POST_TIMEOUT_TICKS);
            context.setScreen(() -> null);
            context.getInput().pressKey(options -> options.keyInventory);
            context.waitFor(client -> client.gui.screen() instanceof AbstractContainerScreen<?>);
            moripath.gate.countDown();
            context.waitFor(client -> messagesOnClient(client.gui.hud.getChat()).getFirst().contains(link), POST_TIMEOUT_TICKS);
            context.waitTicks(20);
            check(context.computeOnClient(client -> client.gui.screen() instanceof AbstractContainerScreen<?>), "the inventory was replaced");
            context.takeScreenshot("link_while_inventory_open");
            context.setScreen(() -> null);
            context.waitForScreen(ConfirmLinkScreen.class);
            context.clickScreenButton("gui.cancel");
            context.waitForScreen(null);

            checkPhone(context, moripath);

            // 送信中に切断しても、成功したらタイトル画面の上に確認画面を出す
            moripath.gate = new CountDownLatch(1);
            pressPostButton(context, "chat_button_3", "moristagram.post_button");
            context.waitFor(client -> moripath.bodies.size() == 4, POST_TIMEOUT_TICKS);
            world.close();
            fakeServer = null;
            context.waitForScreen(TitleScreen.class);
            moripath.gate.countDown();
            context.waitForScreen(ConfirmLinkScreen.class);
            context.takeScreenshot("confirm_link_after_disconnect");
            context.clickScreenButton("gui.cancel");
            context.waitForScreen(TitleScreen.class);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /**
     * スマホのボタンでは、同じように送り、確認画面の代わりに HUD の右に QR コードを出す。
     * 2 回目からは送り直さない。F1 とチャット以外の画面では描かず、[QR を隠す] で消える。
     */
    private static void checkPhone(ClientGameTestContext context, FakeMoripath moripath) {
        String link = moripath.link();
        // 確認画面を閉じた直後の F2 は、閉じる前の描画を撮る。見本に確認画面が写らないよう、描き直してから撮る
        context.waitTicks(2);
        pressPostButton(context, "phone_button", "moristagram.phone_button");
        context.waitFor(client -> moripath.bodies.size() == 3, POST_TIMEOUT_TICKS);
        String buttons = context.computeOnClient(client -> Component.translatable("moristagram.qr.buttons",
            Component.translatable("moristagram.qr.show_button"), Component.translatable("moristagram.qr.hide_button")).getString());
        context.waitFor(client -> messagesOnClient(client.gui.hud.getChat()).getFirst().equals(buttons), POST_TIMEOUT_TICKS);
        check(messages(context).get(1).contains(link), "the link is not in the chat");
        // 見本の画像は別のスレッドで読み、次の tick でテクスチャにする
        context.waitTicks(20);
        check(context.computeOnClient(client -> client.gui.screen() instanceof ChatScreen), "the chat was replaced");
        check(link.equals(readQr(context.takeScreenshot("qr_panel_with_chat"))), "the QR code is not drawn over the chat");
        context.setScreen(() -> null);
        check(link.equals(readQr(context.takeScreenshot("qr_panel"))), "the QR code is not drawn");

        context.getInput().pressKey(options -> options.keyToggleGui);
        context.waitTicks(2);
        check(context.computeOnClient(client -> client.gui.hud.isHidden()), "F1 did not hide the HUD");
        check(readQr(context.takeScreenshot("qr_panel_f1")) == null, "the QR code is drawn while the HUD is hidden");
        context.getInput().pressKey(options -> options.keyToggleGui);

        context.getInput().pressKey(options -> options.keyInventory);
        context.waitFor(client -> client.gui.screen() instanceof AbstractContainerScreen<?>);
        check(readQr(context.takeScreenshot("qr_panel_inventory")) == null, "the QR code is drawn over the inventory");
        context.setScreen(() -> null);

        clickInChat(context, "moristagram.qr.hide_button", "qr_hide_button");
        context.setScreen(() -> null);
        check(readQr(context.takeScreenshot("qr_panel_hidden")) == null, "the QR code was not hidden");

        clickInChat(context, "moristagram.qr.show_button", "qr_show_button");
        context.setScreen(() -> null);
        context.waitTicks(20);
        check(link.equals(readQr(context.takeScreenshot("qr_panel_again"))), "the QR code was not shown again");
        check(moripath.bodies.size() == 3, "the screenshot was sent again");

        // 本番に近い大きさの画面でも、読み取れる
        int width = context.computeOnClient(client -> client.getWindow().getWidth());
        int height = context.computeOnClient(client -> client.getWindow().getHeight());
        context.getInput().resizeWindow(1920, 1080);
        context.waitTicks(2);
        check(link.equals(readQr(context.takeScreenshot("qr_panel_1080p"))), "the QR code cannot be read at 1080p");
        context.getInput().resizeWindow(width, height);
        context.waitTicks(2);

        clickInChat(context, "moristagram.qr.hide_button", "qr_hide_button_2");
        context.setScreen(() -> null);
    }

    /** スクリーンショットの中の QR コードを読む。見つからなければ null。 */
    private static @Nullable String readQr(Path screenshot) {
        try {
            BufferedImage image = ImageIO.read(screenshot.toFile());
            int[] pixels = image.getRGB(0, 0, image.getWidth(), image.getHeight(), null, 0, image.getWidth());
            BinaryBitmap bitmap = new BinaryBitmap(new HybridBinarizer(new RGBLuminanceSource(image.getWidth(), image.getHeight(), pixels)));
            return new QRCodeReader().decode(bitmap, Map.of(DecodeHintType.TRY_HARDER, true)).getText();
        } catch (NotFoundException | ChecksumException | FormatException e) {
            return null;
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /** moripa-utils の代わりに、撮影トークンを返す。 */
    private void registerTokenIssuer(String origin) {
        ServerPlayNetworking.registerGlobalReceiver(TokenPayload.REQUEST, (request, sender) -> {
            tokenRequests.incrementAndGet();
            check(request.bytes().length == 17 && request.bytes()[0] == 1, "malformed token request");
            byte[] originBytes = origin.getBytes(StandardCharsets.UTF_8);
            byte[] tokenBytes = TOKEN.getBytes(StandardCharsets.UTF_8);
            ByteBuffer response = ByteBuffer.allocate(17 + 1 + 4 + 2 + originBytes.length + 2 + tokenBytes.length)
                .put(request.bytes())
                .put((byte) 0)
                .putInt(900)
                .putShort((short) originBytes.length).put(originBytes)
                .putShort((short) tokenBytes.length).put(tokenBytes);
            ServerPlayNetworking.send(sender.player(), new TokenPayload(TokenPayload.RESPONSE, response.array()));
        });
    }

    /** サーバーから見て、クライアントが応答のチャンネルを登録しているか。 */
    private static boolean canReceiveTokens(TestSingleplayerContext world) {
        world.getConnection().waitForServerboundPackets();
        return world.getServer().computeOnServer(server -> ServerPlayNetworking.canSend(server.getPlayerList().getPlayers().getFirst(), TokenPayload.RESPONSE));
    }

    /** F2 を押し、バニラと同じ場所に PNG が 1 つ増えるまで待つ。 */
    private static void pressScreenshotKey(ClientGameTestContext context) {
        long before = countScreenshots();
        context.getInput().pressKey(options -> options.keyScreenshot);
        context.waitFor(client -> countScreenshots() == before + 1);
    }

    private static long countScreenshots() {
        Path directory = FabricLoader.getInstance().getGameDir().resolve("screenshots");
        if (!Files.isDirectory(directory)) {
            return 0;
        }
        // takeScreenshot のファイル名は 0000_ から始まる。F2 のものは日付から始まる
        try (Stream<Path> files = Files.list(directory)) {
            return files.filter(file -> file.getFileName().toString().matches("\\d{4}-.*\\.png")).count();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /** 撮影し、チャットに出た 2 つのボタンのうち、buttonKey のボタンをマウスで押す。 */
    private static void pressPostButton(ClientGameTestContext context, String screenshotName, String buttonKey) {
        pressScreenshotKey(context);
        String buttons = context.computeOnClient(client ->
            Component.translatable("moristagram.post_button").getString() + " " + Component.translatable("moristagram.phone_button").getString());
        // ワールドに入り直すとチャットは空になるので、まだ何も無いこともある
        context.waitFor(client -> messagesOnClient(client.gui.hud.getChat()).stream().findFirst().filter(buttons::equals).isPresent());
        check(messages(context).get(1).contains(".png"), "the vanilla message is missing: " + messages(context));
        clickInChat(context, buttonKey, screenshotName);
    }

    /** チャットを開き、新しい行から順に探して、buttonKey の文字の中央をマウスで押す。 */
    private static void clickInChat(ClientGameTestContext context, String buttonKey, String screenshotName) {
        context.getInput().pressKey(options -> options.keyChat);
        context.waitForScreen(ChatScreen.class);
        double[] position = context.computeOnClient(client -> {
            String button = Component.translatable(buttonKey).getString();
            List<GuiMessage.Line> lines = ((ChatComponentAccessor) client.gui.hud.getChat()).moristagram$trimmedMessages();
            for (int i = 0; i < lines.size(); i++) {
                String line = text(lines.get(i));
                int start = line.indexOf(button);
                if (start >= 0) {
                    // 文字は左から 4 の位置から始まる。最も新しい行の高さの中央は、画面の下から 45 で、1 行は 9
                    int x = 4 + client.font.width(line.substring(0, start)) + client.font.width(button) / 2;
                    int y = client.getWindow().getGuiScaledHeight() - 45 - i * client.font.lineHeight;
                    return new double[] {x, y};
                }
            }
            throw new AssertionError(button + " is not in the chat: " + messagesOnClient(client.gui.hud.getChat()));
        });
        double scale = context.computeOnClient(client -> (double) client.getWindow().getGuiScale());
        context.getInput().setCursorPos(position[0] * scale, position[1] * scale);
        context.takeScreenshot(screenshotName);
        context.getInput().pressMouse(InputConstants.MOUSE_BUTTON_LEFT);
        context.waitTicks(5);
        context.takeScreenshot(screenshotName + "_pressed");
    }

    private static String text(GuiMessage.Line line) {
        StringBuilder text = new StringBuilder();
        line.content().accept((index, style, codePoint) -> {
            text.appendCodePoint(codePoint);
            return true;
        });
        return text.toString();
    }

    private static List<String> messages(ClientGameTestContext context) {
        return context.computeOnClient(client -> messagesOnClient(client.gui.hud.getChat()));
    }

    private static List<String> messagesOnClient(ChatComponent chat) {
        return ((ChatComponentAccessor) chat).moristagram$allMessages().stream().map(message -> message.content().getString()).toList();
    }

    private static void checkUpload(FakeMoripath moripath) {
        check(moripath.authorizations.equals(List.of("Bearer " + TOKEN)), "wrong token: " + moripath.authorizations);
        String body = moripath.bodies.getFirst();
        check(body.contains("ftypavif"), "the image is not an AVIF file");
        String meta = body.substring(body.indexOf("{\"version\""), body.lastIndexOf('}') + 1);
        check(meta.contains("\"shader\":{\"state\":\"off\",\"pack\":null,\"profile\":null}"), "wrong shader: " + meta);
        check(meta.contains("\"minecraft\":\"" + FabricLoader.getInstance().getRawGameVersion() + "\""), "wrong version: " + meta);
    }

    private static void check(boolean condition, String message) {
        if (!condition) {
            throw new AssertionError(message);
        }
    }
}
