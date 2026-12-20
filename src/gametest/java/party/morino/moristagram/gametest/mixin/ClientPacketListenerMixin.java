/*
 * Written in 2026 by Nikomaru <nikomaru@nikomaru.dev>
 *
 * To the extent possible under law, the author(s) have dedicated all copyright and related and neighboring rights to this software to the public domain worldwide.This software is distributed without any warranty.
 *
 * You should have received a copy of the CC0 Public Domain Dedication along with this software.
 * If not, see <http://creativecommons.org/publicdomain/zero/1.0/>.
 */

package party.morino.moristagram.gametest.mixin;

import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.client.multiplayer.ServerData;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import party.morino.moristagram.gametest.PostScreenshotTest;

/**
 * シングルプレイのワールドを、visit.morino.party に接続しているように見せる。
 * 専用サーバーを起動すると Minecraft EULA への同意が必要になるので、代わりに使う。
 *
 * <p>Minecraft.getCurrentServer() もこのメソッドを呼ぶので、接続した時点の判定と F2 の時点の判定の両方に効く。
 */
@Mixin(ClientPacketListener.class)
abstract class ClientPacketListenerMixin {
    @Inject(method = "getServerData", at = @At("HEAD"), cancellable = true)
    private void moristagram$fakeServer(CallbackInfoReturnable<ServerData> info) {
        if (PostScreenshotTest.fakeServer != null) {
            info.setReturnValue(PostScreenshotTest.fakeServer);
        }
    }
}
