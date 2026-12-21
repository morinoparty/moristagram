/*
 * Written in 2026 by Nikomaru <nikomaru@nikomaru.dev>
 *
 * To the extent possible under law, the author(s) have dedicated all copyright and related and neighboring rights to this software to the public domain worldwide.This software is distributed without any warranty.
 *
 * You should have received a copy of the CC0 Public Domain Dedication along with this software.
 * If not, see <http://creativecommons.org/publicdomain/zero/1.0/>.
 */

package party.morino.moristagram.qr;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.zxing.qrcode.decoder.Decoder;
import java.io.IOException;
import java.net.URI;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import party.morino.moristagram.image.PixelImage;

class QrPanelTest {
    private static final URI LINK = URI.create(QrMatrixTest.POST_URL);
    private static final URI OTHER = URI.create("https://moripath.morinoparty.workers.dev/moristagram/post?id=2");
    private static final Path PNG = Path.of("screenshot.png");
    private static final PixelImage IMAGE = new PixelImage(16, 9, new int[16 * 9]);

    /** 閉じられたかを覚える、テクスチャの代わり。 */
    private static final class Texture implements AutoCloseable {
        int closed;

        @Override
        public void close() {
            closed++;
        }
    }

    private long now = Long.MAX_VALUE - 1_000; // nanoTime は途中で桁あふれしてもよい
    private final List<CompletableFuture<PixelImage>> loads = new ArrayList<>();
    private final List<Texture> textures = new ArrayList<>();
    private final QrPanel<Texture> panel = new QrPanel<>(
        () -> now,
        png -> {
            CompletableFuture<PixelImage> load = new CompletableFuture<>();
            loads.add(load);
            return load;
        },
        image -> {
            Texture texture = new Texture();
            textures.add(texture);
            return texture;
        });

    private void pass(Duration duration) {
        now += duration.toNanos();
    }

    private static boolean[][] modules(QrMatrix matrix) {
        boolean[][] result = new boolean[matrix.size()][matrix.size()];
        for (int y = 0; y < matrix.size(); y++) {
            for (int x = 0; x < matrix.size(); x++) {
                result[y][x] = matrix.isDark(x, y);
            }
        }
        return result;
    }

    @Test
    @DisplayName("The QR code of the post URL is shown for 60 seconds")
    void hidesAfterDuration() throws Exception {
        panel.show(LINK, PNG);
        QrPanel.Shown<Texture> shown = panel.shown();
        assertNotNull(shown);
        assertEquals(LINK.toString(), new Decoder().decode(modules(shown.matrix())).getText());
        assertEquals(1, panel.remaining());

        pass(Duration.ofSeconds(30));
        panel.tick();
        assertEquals(0.5f, panel.remaining(), 1e-6);
        pass(Duration.ofSeconds(30).minusNanos(1));
        panel.tick();
        assertNotNull(panel.shown());
        pass(Duration.ofNanos(1));
        panel.tick();
        assertNull(panel.shown());
        assertEquals(0, panel.remaining());
    }

    @Test
    @DisplayName("The thumbnail becomes a texture on tick and is released when hidden")
    void releasesThumbnail() {
        panel.show(LINK, PNG);
        panel.tick();
        assertNull(panel.shown().thumbnail());
        loads.getFirst().complete(IMAGE);
        assertTrue(textures.isEmpty(), "the texture must be made on tick, on the render thread");
        panel.tick();
        Texture texture = panel.shown().thumbnail();
        assertSame(textures.getFirst(), texture);

        panel.hide();
        assertNull(panel.shown());
        assertEquals(1, texture.closed);
        panel.hide();
        assertEquals(1, texture.closed);
    }

    @Test
    @DisplayName("The thumbnail is released when the panel times out")
    void releasesOnTimeout() {
        panel.show(LINK, PNG);
        loads.getFirst().complete(IMAGE);
        panel.tick();
        pass(QrPanel.DURATION);
        panel.tick();
        assertEquals(1, textures.getFirst().closed);
    }

    @Test
    @DisplayName("A thumbnail that arrives after hiding is not uploaded")
    void ignoresLateThumbnail() {
        panel.show(LINK, PNG);
        panel.hide();
        assertTrue(loads.getFirst().isCancelled());
        loads.getFirst().complete(IMAGE);
        panel.tick();
        assertTrue(textures.isEmpty());
    }

    @Test
    @DisplayName("Showing again replaces the panel and restarts the 60 seconds")
    void replaces() {
        panel.show(LINK, PNG);
        loads.getFirst().complete(IMAGE);
        panel.tick();
        pass(Duration.ofSeconds(50));

        panel.show(OTHER, PNG);
        assertEquals(1, textures.getFirst().closed);
        assertEquals(OTHER, panel.shown().url());
        assertNull(panel.shown().thumbnail());
        pass(Duration.ofSeconds(50));
        panel.tick();
        assertNotNull(panel.shown());
        pass(Duration.ofSeconds(10));
        panel.tick();
        assertNull(panel.shown());
    }

    @Test
    @DisplayName("A screenshot that cannot be read leaves the QR code without a thumbnail")
    void missingScreenshot() {
        panel.show(LINK, PNG);
        loads.getFirst().completeExceptionally(new IOException("deleted"));
        panel.tick();
        assertNotNull(panel.shown());
        assertNull(panel.shown().thumbnail());
        assertTrue(textures.isEmpty());
    }

    @Test
    @DisplayName("A URL that does not fit in a QR code keeps the current panel")
    void tooLong() {
        panel.show(LINK, PNG);
        assertThrows(IllegalArgumentException.class, () -> panel.show(URI.create("https://example.com/" + "a".repeat(3000)), PNG));
        assertEquals(LINK, panel.shown().url());
    }
}
