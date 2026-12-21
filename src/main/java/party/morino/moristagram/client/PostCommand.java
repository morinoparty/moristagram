/*
 * Written in 2026 by Nikomaru <nikomaru@nikomaru.dev>
 *
 * To the extent possible under law, the author(s) have dedicated all copyright and related and neighboring rights to this software to the public domain worldwide.This software is distributed without any warranty.
 *
 * You should have received a copy of the CC0 Public Domain Dedication along with this software.
 * If not, see <http://creativecommons.org/publicdomain/zero/1.0/>.
 */

package party.morino.moristagram.client;

import static net.fabricmc.fabric.api.client.command.v2.ClientCommands.argument;
import static net.fabricmc.fabric.api.client.command.v2.ClientCommands.literal;

import com.mojang.brigadier.Command;
import java.util.UUID;
import java.util.function.BiConsumer;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandRegistrationCallback;
import net.minecraft.commands.arguments.UuidArgument;
import party.morino.moristagram.capture.Destination;

/** チャットのボタンが実行する、クライアント側のコマンド。ゲームサーバーには送られない。 */
final class PostCommand {
    private static final String CAPTURE_ID = "captureId";
    static final String HIDE_QR = "/moristagram qr hide";

    private PostCommand() {
    }

    /** PC のブラウザで投稿画面を開く。 */
    static String post(UUID captureId) {
        return "/moristagram post " + captureId;
    }

    /** スマホで投稿画面を開けるように、QR コードを出す。送信済みなら出し直すだけ。 */
    static String phone(UUID captureId) {
        return "/moristagram phone " + captureId;
    }

    static void register(BiConsumer<UUID, Destination> press, Runnable hideQr) {
        // requires を付けると、クリックしたときに Fabric API の確認画面が出る
        ClientCommandRegistrationCallback.EVENT.register((dispatcher, context) -> dispatcher.register(literal("moristagram")
            .then(literal("post").then(argument(CAPTURE_ID, UuidArgument.uuid()).executes(command -> {
                press.accept(command.getArgument(CAPTURE_ID, UUID.class), Destination.BROWSER);
                return Command.SINGLE_SUCCESS;
            })))
            .then(literal("phone").then(argument(CAPTURE_ID, UuidArgument.uuid()).executes(command -> {
                press.accept(command.getArgument(CAPTURE_ID, UUID.class), Destination.PHONE);
                return Command.SINGLE_SUCCESS;
            })))
            .then(literal("qr").then(literal("hide").executes(command -> {
                hideQr.run();
                return Command.SINGLE_SUCCESS;
            })))));
    }
}
