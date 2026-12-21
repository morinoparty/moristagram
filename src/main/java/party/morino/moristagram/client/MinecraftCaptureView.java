/*
 * Written in 2026 by Nikomaru <nikomaru@nikomaru.dev>
 *
 * To the extent possible under law, the author(s) have dedicated all copyright and related and neighboring rights to this software to the public domain worldwide.This software is distributed without any warranty.
 *
 * You should have received a copy of the CC0 Public Domain Dedication along with this software.
 * If not, see <http://creativecommons.org/publicdomain/zero/1.0/>.
 */

package party.morino.moristagram.client;

import java.net.URI;
import java.nio.file.Path;
import java.util.UUID;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.toasts.SystemToast;
import net.minecraft.client.gui.screens.ConfirmLinkScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.HoverEvent;
import net.minecraft.network.chat.MutableComponent;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import party.morino.moristagram.capture.CaptureView;
import party.morino.moristagram.capture.Reason;
import party.morino.moristagram.qr.QrPanel;

/** チャット、トースト通知、バニラの確認画面、HUD の QR コードで表示する。 */
final class MinecraftCaptureView implements CaptureView {
    private static final SystemToast.SystemToastId TOAST_ID = new SystemToast.SystemToastId();
    private static final Logger LOG = LoggerFactory.getLogger(MinecraftCaptureView.class);

    private final Minecraft client;
    private final LinkConfirmation confirmation;
    private final QrPanel<?> qrPanel;

    MinecraftCaptureView(Minecraft client, QrPanel<?> qrPanel) {
        this.client = client;
        this.qrPanel = qrPanel;
        this.confirmation = new LinkConfirmation(
            () -> {
                Screen screen = client.gui.screen();
                return screen == null ? null : screen.getClass();
            },
            url -> ConfirmLinkScreen.confirmLinkNow(client.gui.screen(), url));
    }

    /** 毎 tick 呼ぶ。待たせている確認画面を、出せるようになったら出す。 */
    void tick() {
        confirmation.tick();
    }

    @Override
    public void showPostButtons(UUID captureId) {
        // クリックは ClientPacketListener.sendUnattendedCommand に渡り、Fabric API がクライアント側のコマンドとして実行する
        chat(Component.empty()
            .append(button("moristagram.post_button", ChatFormatting.GREEN, PostCommand.post(captureId)))
            .append(" ")
            .append(button("moristagram.phone_button", ChatFormatting.AQUA, PostCommand.phone(captureId))));
    }

    @Override
    public void showReason(Reason reason) {
        chat(Component.translatable(reason.translationKey()).withStyle(ChatFormatting.RED));
    }

    @Override
    public void showReasonAsToast(Reason reason) {
        SystemToast.add(client.gui.toastManager(), TOAST_ID, Component.translatable(reason.translationKey()), null);
    }

    @Override
    public void showBusy() {
        chat(Component.translatable("moristagram.busy"));
    }

    @Override
    public void showLink(URI url) {
        Component link = Component.literal(url.toString()).withStyle(style -> style
            .withUnderlined(true)
            .withClickEvent(new ClickEvent.OpenUrl(url)));
        chat(Component.translatable("moristagram.link", link));
    }

    @Override
    public void confirmLink(URI url) {
        confirmation.request(url);
    }

    @Override
    public void showQrButtons(UUID captureId) {
        chat(Component.translatable("moristagram.qr.buttons",
            button("moristagram.qr.show_button", ChatFormatting.AQUA, PostCommand.phone(captureId)),
            button("moristagram.qr.hide_button", ChatFormatting.GRAY, PostCommand.HIDE_QR)));
    }

    @Override
    public void showQr(URI url, Path png) {
        try {
            qrPanel.show(url, png);
        } catch (IllegalArgumentException e) {
            // moripath の URL は短いので起きないはずだが、起きても PC で開けるようにする
            LOG.warn("Could not make a QR code of {}", url, e);
            confirmation.request(url);
        }
    }

    /** 押すとクライアント側のコマンドを実行するボタン。マウスを重ねると説明を出す。 */
    private static MutableComponent button(String key, ChatFormatting color, String command) {
        return Component.translatable(key).withStyle(style -> style
            .withColor(color)
            .withClickEvent(new ClickEvent.RunCommand(command))
            .withHoverEvent(new HoverEvent.ShowText(Component.translatable(key + ".hover"))));
    }

    private void chat(Component message) {
        // ワールドの外ではチャットを見られない。次に入ったサーバーのチャットに紛れ込まないように、出さない
        if (client.player != null) {
            client.gui.hud.getChat().addClientSystemMessage(message);
        }
    }
}
