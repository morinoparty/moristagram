/*
 * Written in 2026 by Nikomaru <nikomaru@nikomaru.dev>
 *
 * To the extent possible under law, the author(s) have dedicated all copyright and related and neighboring rights to this software to the public domain worldwide.This software is distributed without any warranty.
 *
 * You should have received a copy of the CC0 Public Domain Dedication along with this software.
 * If not, see <http://creativecommons.org/publicdomain/zero/1.0/>.
 */

package party.morino.moristagram.mixin;

import java.util.function.Consumer;
import net.minecraft.client.Screenshot;
import net.minecraft.network.chat.Component;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArg;
import party.morino.moristagram.client.Moristagram;

/**
 * F2 だけが通る grab(Minecraft, boolean) で、保存の結果を受け取る処理を差し替える。
 * パノラマ撮影は、この呼び出しを通らない。
 */
@Mixin(Screenshot.class)
abstract class ScreenshotMixin {
    @ModifyArg(
        method = "grab(Lnet/minecraft/client/Minecraft;Z)V",
        at = @At(
            value = "INVOKE",
            target = "Lnet/minecraft/client/Screenshot;grab(Ljava/io/File;Lcom/mojang/blaze3d/pipeline/RenderTarget;Ljava/util/function/Consumer;)V"
        )
    )
    private static Consumer<Component> moristagram$onScreenshot(Consumer<Component> callback) {
        return Moristagram.onScreenshot(callback);
    }
}
