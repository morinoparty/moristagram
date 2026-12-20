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
import java.util.UUID;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.toasts.SystemToast;
import net.minecraft.client.gui.screens.ConfirmLinkScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import party.morino.moristagram.capture.CaptureView;
import party.morino.moristagram.capture.Reason;

/** チャット、トースト通知、バニラの確認画面で表示する。 */
final class MinecraftCaptureView implements CaptureView {
    private static final SystemToast.SystemToastId TOAST_ID = new SystemToast.SystemToastId();

    private final Minecraft client;
    private final LinkConfirmation confirmation;

    MinecraftCaptureView(Minecraft client) {
        this.client = client;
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
    public void showPostButton(UUID captureId) {
        // クリックは ClientPacketListener.sendUnattendedCommand に渡り、Fabric API がクライアント側のコマンドとして実行する
        chat(Component.translatable("moristagram.post_button").withStyle(style -> style
            .withColor(ChatFormatting.GREEN)
            .withClickEvent(new ClickEvent.RunCommand(PostCommand.forCapture(captureId)))));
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

    private void chat(Component message) {
        // ワールドの外ではチャットを見られない。次に入ったサーバーのチャットに紛れ込まないように、出さない
        if (client.player != null) {
            client.gui.hud.getChat().addClientSystemMessage(message);
        }
    }
}
