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
import java.util.function.Consumer;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandRegistrationCallback;
import net.minecraft.commands.arguments.UuidArgument;

/** チャットのボタンが実行する、クライアント側のコマンド。ゲームサーバーには送られない。 */
final class PostCommand {
    private static final String CAPTURE_ID = "captureId";

    private PostCommand() {
    }

    static String forCapture(UUID captureId) {
        return "/moristagram post " + captureId;
    }

    static void register(Consumer<UUID> press) {
        // requires を付けると、クリックしたときに Fabric API の確認画面が出る
        ClientCommandRegistrationCallback.EVENT.register((dispatcher, context) -> dispatcher.register(
            literal("moristagram").then(literal("post").then(argument(CAPTURE_ID, UuidArgument.uuid()).executes(command -> {
                press.accept(command.getArgument(CAPTURE_ID, UUID.class));
                return Command.SINGLE_SUCCESS;
            })))));
    }
}
