/*
 * Written in 2026 by Nikomaru <nikomaru@nikomaru.dev>
 *
 * To the extent possible under law, the author(s) have dedicated all copyright and related and neighboring rights to this software to the public domain worldwide.This software is distributed without any warranty.
 *
 * You should have received a copy of the CC0 Public Domain Dedication along with this software.
 * If not, see <http://creativecommons.org/publicdomain/zero/1.0/>.
 */

package party.morino.moristagram.client;

import com.mojang.blaze3d.platform.NativeImage;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Path;
import java.util.concurrent.CompletableFuture;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.util.Util;
import party.morino.moristagram.image.PixelImage;

/** HUD の QR コードの上に出す、スクリーンショットの見本。 */
record Thumbnail(DynamicTexture texture, int width, int height) implements AutoCloseable {
    /** 見本の長辺。HUD に出す大きさより少し大きくし、縮めて描く。 */
    private static final int LONG_EDGE = 384;

    /** PNG を読んで縮小する。1080p の PNG の読み込みには数十ミリ秒かかるので、描画スレッドでは行わない。 */
    static CompletableFuture<PixelImage> load(Path png) {
        return CompletableFuture.supplyAsync(() -> {
            try {
                return PixelImage.read(png).shrinkToFit(LONG_EDGE);
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
        }, Util.backgroundExecutor());
    }

    /** GPU に送る。描画スレッドで呼ぶ。 */
    static Thumbnail upload(PixelImage image) {
        NativeImage pixels = new NativeImage(image.width(), image.height(), false);
        for (int y = 0; y < image.height(); y++) {
            for (int x = 0; x < image.width(); x++) {
                pixels.setPixel(x, y, 0xFF000000 | image.pixels()[y * image.width() + x]);
            }
        }
        return new Thumbnail(new DynamicTexture(() -> "moristagram:qr_thumbnail", pixels), image.width(), image.height());
    }

    @Override
    public void close() {
        texture.close();
    }
}
