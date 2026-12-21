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

    /** 画像と品質から、変換の結果の大きさを決める。 */
    @FunctionalInterface
    private interface SizeModel {
        int bytes(PixelImage image, int quality);
    }

    /** 大きさの対数が品質に比例するモデル。品質 85 で bytesAt85 になる。 */
    private static SizeModel exponential(int bytesAt85, double slope) {
        return (image, quality) -> (int) (bytesAt85 * Math.exp(slope * (quality - 85)));
    }

    private EncodedImage convert(int width, int height, SizeModel model) throws Exception {
        Path png = png(width, height);
        return new ImageConverter((image, quality) -> {
            encodes.add(image.width() + "x" + image.height() + "@" + quality);
            return new byte[model.bytes(image, quality)];
        }).convert(png, () -> false);
    }

    private Path png(int width, int height) throws IOException {
        Path png = directory.resolve("screenshot.png");
        ImageIO.write(new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB), "png", png.toFile());
        return png;
    }

    @Test
    @DisplayName("An image that fits at the highest quality is encoded once, even when it is small")
    void fitsAtFirstTry() throws Exception {
        EncodedImage image = convert(1920, 1080, (pixels, quality) -> 160_000);
        assertEquals(List.of("1920x1080@85"), encodes);
        assertEquals(160_000, image.avif().length);
    }

    @Test
    @DisplayName("When the highest quality is too large, the quality predicted from its size is tried next")
    void predictedSecondTryFits() throws Exception {
        // 計測した 1080p の風景の画像に近い。品質 85 で 612,645 byte、品質 76 で 449,655 byte だった
        EncodedImage image = convert(1920, 1080, exponential(612_645, 0.036));
        assertEquals(List.of("1920x1080@85", "1920x1080@76"), encodes);
        assertEquals(443_095, image.avif().length);
    }

    @Test
    @DisplayName("After a wrong prediction the search bisects the qualities left")
    void bisectsAfterPrediction() throws Exception {
        // 予想より大きさが落ちにくい画像。76 は超え、53 は収まるが小さいので、その間の 65 を試す
        EncodedImage image = convert(1920, 1080, exponential(612_645, 0.02));
        assertEquals(List.of("1920x1080@85", "1920x1080@76", "1920x1080@53", "1920x1080@65"), encodes);
        assertEquals(410_668, image.avif().length);
    }

    @Test
    @DisplayName("The prediction aims at the log midpoint of 400,000 and 490,000 bytes and stays within 30 to 85")
    void predictsQuality() {
        assertEquals(76, ImageConverter.predictQuality(85, 612_645));
        assertEquals(82, ImageConverter.predictQuality(85, 495_000));
        assertEquals(30, ImageConverter.predictQuality(85, 10_000_000));
        assertEquals(85, ImageConverter.predictQuality(85, 100_000));
    }

    @Test
    @DisplayName("At most four encodes are made for one size and the best fitting result is kept")
    void capKeepsBest() throws Exception {
        // 品質 60 を超えると急に上限を超える。収まった 56 の後に試した 69 は超える
        EncodedImage image = convert(1920, 1080, (pixels, quality) -> quality > 60 ? 490_001 : 100_000 + quality);
        assertEquals(List.of("1920x1080@85", "1920x1080@82", "1920x1080@56", "1920x1080@69"), encodes);
        assertEquals(100_056, image.avif().length);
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
    @DisplayName("Search starts over at 1600 px when nothing fits, and stops as soon as quality 30 is too large")
    void fallsBackToSmallerImage() throws Exception {
        EncodedImage image = convert(3840, 2160, (pixels, quality) -> pixels.width() > 1600 ? 5_000_000 : 300_000);
        assertEquals(List.of("1920x1080@85", "1920x1080@30", "1600x900@85"), encodes);
        assertEquals(1600, image.width());
        assertEquals(900, image.height());
    }

    @Test
    @DisplayName("At most eight encodes are made before giving up")
    void givesUp() {
        CaptureException e = assertThrows(CaptureException.class, () -> convert(1920, 1080, (pixels, quality) -> 490_001));
        assertEquals(Reason.IMAGE_TOO_LARGE, e.reason());
        assertEquals(List.of(
            "1920x1080@85", "1920x1080@82", "1920x1080@56", "1920x1080@43",
            "1600x900@85", "1600x900@82", "1600x900@56", "1600x900@43"), encodes);
    }

    @Test
    @DisplayName("An image of 1600 px or less is not encoded again")
    void doesNotFallBackWhenAlreadySmall() {
        assertThrows(CaptureException.class, () -> convert(1600, 900, (pixels, quality) -> 5_000_000));
        assertEquals(List.of("1600x900@85", "1600x900@30"), encodes);
    }

    @Test
    @DisplayName("Remaining time is checked before every encode")
    void stopsWhenExpired() throws Exception {
        Path png = png(64, 64);
        CaptureException e = assertThrows(CaptureException.class, () -> new ImageConverter((image, quality) -> {
            encodes.add("" + quality);
            return new byte[490_001];
        }).convert(png, () -> encodes.size() == 2));
        assertEquals(Reason.EXPIRED, e.reason());
        assertEquals(List.of("85", "82"), encodes);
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
