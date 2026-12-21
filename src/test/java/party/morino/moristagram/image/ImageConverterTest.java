/*
 * Written in 2026 by Nikomaru <nikomaru@nikomaru.dev>
 *
 * To the extent possible under law, the author(s) have dedicated all copyright and related and neighboring rights to this software to the public domain worldwide.This software is distributed without any warranty.
 *
 * You should have received a copy of the CC0 Public Domain Dedication along with this software.
 * If not, see <http://creativecommons.org/publicdomain/zero/1.0/>.
 */

package party.morino.moristagram.image;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.function.ToIntFunction;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import party.morino.moristagram.capture.CaptureException;
import party.morino.moristagram.capture.Reason;

class ImageConverterTest {
    @TempDir
    Path directory;

    /** 変換の記録。"幅x高さ@品質" の形。 */
    private final List<String> encodes = new ArrayList<>();

    /** 品質だけで大きさが決まるエンコーダーで変換する。 */
    private EncodedImage convert(int width, int height, ToIntFunction<PixelImage> sizePerQuality) throws Exception {
        Path png = png(width, height);
        return new ImageConverter((image, quality) -> {
            encodes.add(image.width() + "x" + image.height() + "@" + quality);
            return new byte[sizePerQuality.applyAsInt(image) * quality];
        }).convert(png, () -> false);
    }

    private Path png(int width, int height) throws IOException {
        Path png = directory.resolve("screenshot.png");
        ImageIO.write(new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB), "png", png.toFile());
        return png;
    }

    @Test
    @DisplayName("Search stops at the first result of 400,000 bytes or more")
    void stopsWhenLargeEnough() throws Exception {
        EncodedImage image = convert(1920, 1080, ignored -> 7_000);
        assertEquals(List.of("1920x1080@65"), encodes);
        assertEquals(455_000, image.avif().length);
    }

    @Test
    @DisplayName("Small images are encoded four times with rising quality")
    void raisesQuality() throws Exception {
        EncodedImage image = convert(1920, 1080, ignored -> 100);
        assertEquals(List.of("1920x1080@65", "1920x1080@75", "1920x1080@80", "1920x1080@82"), encodes);
        assertEquals(8_200, image.avif().length);
    }

    @Test
    @DisplayName("The best fitting result is kept when a later one is too large")
    void keepsBestCandidate() throws Exception {
        // 上限は品質 49 まで、400,000 byte 以上は品質 41 から
        EncodedImage image = convert(1920, 1080, ignored -> 10_000);
        assertEquals(List.of("1920x1080@65", "1920x1080@47"), encodes);
        assertEquals(470_000, image.avif().length);

        encodes.clear();
        // 品質 75 で急に大きくなり、その後も上限を超え続ける
        byte[] best = new ImageConverter((pixels, quality) -> {
            encodes.add("" + quality);
            return new byte[quality > 65 ? 490_001 : 399_999];
        }).convert(png(64, 64), () -> false).avif();
        assertEquals(List.of("65", "75", "70", "67"), encodes);
        assertEquals(399_999, best.length);
    }

    @Test
    @DisplayName("490,000 bytes fits and 490,001 bytes does not")
    void limit() throws Exception {
        assertEquals(490_000, new ImageConverter((image, quality) -> new byte[490_000]).convert(png(64, 64), () -> false).avif().length);
        CaptureException e = assertThrows(CaptureException.class,
            () -> new ImageConverter((image, quality) -> new byte[490_001]).convert(png(64, 64), () -> false));
        assertEquals(Reason.IMAGE_TOO_LARGE, e.reason());
    }

    @Test
    @DisplayName("Search starts over at 1600 px when nothing fits")
    void fallsBackToSmallerImage() throws Exception {
        EncodedImage image = convert(3840, 2160, pixels -> pixels.width() > 1600 ? 100_000 : 7_000);
        assertEquals(
            List.of("1920x1080@65", "1920x1080@47", "1920x1080@38", "1920x1080@34", "1600x900@65"), encodes);
        assertEquals(1600, image.width());
        assertEquals(900, image.height());
    }

    @Test
    @DisplayName("At most eight encodes are made before giving up")
    void givesUp() {
        CaptureException e = assertThrows(CaptureException.class, () -> convert(1920, 1080, ignored -> 100_000));
        assertEquals(Reason.IMAGE_TOO_LARGE, e.reason());
        assertEquals(8, encodes.size());
    }

    @Test
    @DisplayName("An image of 1600 px or less is not encoded again")
    void doesNotFallBackWhenAlreadySmall() {
        assertThrows(CaptureException.class, () -> convert(1600, 900, ignored -> 100_000));
        assertEquals(4, encodes.size());
    }

    @Test
    @DisplayName("Remaining time is checked before every encode")
    void stopsWhenExpired() throws Exception {
        Path png = png(64, 64);
        CaptureException e = assertThrows(CaptureException.class, () -> new ImageConverter((image, quality) -> {
            encodes.add("" + quality);
            return new byte[0];
        }).convert(png, () -> encodes.size() == 2));
        assertEquals(Reason.EXPIRED, e.reason());
        assertEquals(List.of("65", "75"), encodes);
    }

    @ParameterizedTest
    @DisplayName("Long edge is limited, the edges are even and nothing is enlarged")
    @CsvSource({
        "1920, 1080, 1920, 1080",
        "3840, 2160, 1920, 1080",
        "2560, 1440, 1920, 1080",
        "3440, 1440, 1920, 804",
        "1080, 2400, 864, 1920",
        "1707, 1019, 1706, 1018",
        "1921, 1081, 1920, 1080",
        "854, 480, 854, 480",
    })
    void fits(int width, int height, int expectedWidth, int expectedHeight) throws Exception {
        PixelImage image = ImageConverter.fit(new PixelImage(width, height, new int[width * height]), 1920);
        assertEquals(expectedWidth, image.width());
        assertEquals(expectedHeight, image.height());
    }

    @Test
    @DisplayName("Shrinking averages the covered area")
    void shrinks() {
        PixelImage image = new PixelImage(4, 2, new int[] {
            0xFF000000, 0xFFFFFFFF, 0xFFFF0000, 0xFFFF0000,
            0xFFFFFFFF, 0xFF000000, 0xFFFF0000, 0xFFFF0000,
        });
        assertArrayEquals(new int[] {0xFF808080, 0xFFFF0000}, image.shrink(2, 1).pixels());
        // 3 px を 2 px にすると、中央の 1 px は半分ずつ入る
        PixelImage row = new PixelImage(3, 1, new int[] {0xFF000000, 0xFF0000FF, 0xFF000000});
        assertArrayEquals(new int[] {0xFF000055, 0xFF000055}, row.shrink(2, 1).pixels());
        assertSame(image, image.crop(4, 2));
    }

    @Test
    @DisplayName("Shrinking to fit keeps the aspect ratio and never enlarges")
    void shrinksToFit() {
        PixelImage wide = new PixelImage(1920, 1080, new int[1920 * 1080]).shrinkToFit(384);
        assertEquals(384, wide.width());
        assertEquals(216, wide.height());
        PixelImage tall = new PixelImage(1080, 1920, new int[1080 * 1920]).shrinkToFit(384);
        assertEquals(216, tall.width());
        assertEquals(384, tall.height());
        PixelImage small = new PixelImage(300, 200, new int[300 * 200]);
        assertSame(small, small.shrinkToFit(384));
    }

    @Test
    @DisplayName("Blurhash has 4x3 components, or 3x4 for portrait images")
    void blurhash() {
        // 期待値は、woltapp/blurhash の Algorithm.md のとおりに Python で書いた別の実装で計算した
        assertEquals("LGHLYY2?|cKNuvR,jtaghCfjfQfj", ImageConverter.blurhash(gradient(64, 36, 4, 7)));
        assertEquals("TGG+gW3A]9qRV^jthVfjfQrKWWjt", ImageConverter.blurhash(gradient(36, 64, 7, 4)));
        // 先頭の文字は成分数を表す。L は 4x3、T は 3x4
        assertEquals('L', ImageConverter.blurhash(gradient(256, 256, 1, 1)).charAt(0));
        assertEquals(28, ImageConverter.blurhash(gradient(255, 130, 1, 1)).length());
    }

    private static PixelImage gradient(int width, int height, int redStep, int greenStep) {
        int[] pixels = new int[width * height];
        for (int i = 0; i < pixels.length; i++) {
            pixels[i] = 0xFF000080 | (i % width * redStep) << 16 | (i / width * greenStep & 0xFF) << 8;
        }
        return new PixelImage(width, height, pixels);
    }
}
