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
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.zxing.BinaryBitmap;
import com.google.zxing.DecodeHintType;
import com.google.zxing.RGBLuminanceSource;
import com.google.zxing.common.HybridBinarizer;
import com.google.zxing.common.DecoderResult;
import com.google.zxing.qrcode.QRCodeReader;
import com.google.zxing.qrcode.decoder.Decoder;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class QrMatrixTest {
    /** 本番と同じ長さの URL。id は UUID。 */
    static final String POST_URL = "https://moripath.morinoparty.workers.dev/moristagram/post?id=0f1e2d3c-4b5a-4987-8695-a4b3c2d1e0f9";

    private static boolean[][] modules(QrMatrix matrix) {
        boolean[][] result = new boolean[matrix.size()][matrix.size()];
        for (int y = 0; y < matrix.size(); y++) {
            for (int x = 0; x < matrix.size(); x++) {
                // zxing の BitMatrix と同じく [行][列]
                result[y][x] = matrix.isDark(x, y);
            }
        }
        return result;
    }

    /** HUD と同じく、クワイエットゾーンを白で塗り、黒いモジュールをつなげた長方形で塗る。 */
    static int[] rasterize(QrMatrix matrix, int modulePixels) {
        int side = matrix.sizeWithQuietZone() * modulePixels;
        int[] pixels = new int[side * side];
        Arrays.fill(pixels, 0xFFFFFFFF);
        matrix.forEachDarkRun((x, y, length) -> {
            for (int py = y * modulePixels; py < (y + 1) * modulePixels; py++) {
                Arrays.fill(pixels, py * side + x * modulePixels, py * side + (x + length) * modulePixels, 0xFF000000);
            }
        });
        return pixels;
    }

    @Test
    @DisplayName("A post URL becomes a version 6 code in byte mode with error correction M or higher")
    void encodesPostUrl() throws Exception {
        QrMatrix matrix = QrMatrix.encode(POST_URL);
        // 97 byte は、M の version 5 (84 byte) に入らず、version 6 (106 byte) に入る
        assertEquals(41, matrix.size());
        assertEquals(49, matrix.sizeWithQuietZone());

        DecoderResult result = new Decoder().decode(modules(matrix));
        assertEquals(POST_URL, result.getText());
        assertTrue(List.of("M", "Q", "H").contains(result.getECLevel()), result.getECLevel());
        // データの最初の 4 bit がモードを表す。0100 が byte モード
        assertEquals(0b0100, (result.getRawBytes()[0] & 0xF0) >> 4);
    }

    @ParameterizedTest
    @DisplayName("The drawn image, with the quiet zone and integer module sizes, can be scanned")
    @ValueSource(ints = {2, 3, 7})
    void scansDrawnImage(int modulePixels) throws Exception {
        QrMatrix matrix = QrMatrix.encode(POST_URL);
        int side = matrix.sizeWithQuietZone() * modulePixels;
        int[] pixels = rasterize(matrix, modulePixels);
        // 周りの 4 モジュールは白
        for (int i = 0; i < QrMatrix.QUIET_ZONE * modulePixels; i++) {
            assertEquals(0xFFFFFFFF, pixels[i * side + side / 2]);
            assertEquals(0xFFFFFFFF, pixels[(side / 2) * side + i]);
        }
        BinaryBitmap bitmap = new BinaryBitmap(new HybridBinarizer(new RGBLuminanceSource(side, side, pixels)));
        assertEquals(POST_URL, new QRCodeReader().decode(bitmap, Map.of(DecodeHintType.TRY_HARDER, true)).getText());
    }

    @Test
    @DisplayName("Runs cover exactly the dark modules")
    void runsCoverDarkModules() {
        QrMatrix matrix = QrMatrix.encode(POST_URL);
        boolean[] covered = new boolean[matrix.size() * matrix.size()];
        matrix.forEachDarkRun((x, y, length) -> {
            for (int i = 0; i < length; i++) {
                int index = (y - QrMatrix.QUIET_ZONE) * matrix.size() + x - QrMatrix.QUIET_ZONE + i;
                assertTrue(!covered[index], "overlapping runs");
                covered[index] = true;
            }
        });
        for (int y = 0; y < matrix.size(); y++) {
            for (int x = 0; x < matrix.size(); x++) {
                assertEquals(matrix.isDark(x, y), covered[y * matrix.size() + x]);
            }
        }
    }

    @Test
    @DisplayName("Text that does not fit in any QR code is rejected")
    void tooLong() {
        assertThrows(IllegalArgumentException.class, () -> QrMatrix.encode("a".repeat(3000)));
    }
}
