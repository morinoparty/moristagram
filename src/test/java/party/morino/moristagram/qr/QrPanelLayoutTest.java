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
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class QrPanelLayoutTest {
    private static final int LINE_HEIGHT = 9;
    /** 本番の URL の QR コード (version 6) に、クワイエットゾーンを足したモジュール数。 */
    private static final int MODULES = QrMatrix.encode(QrMatrixTest.POST_URL).sizeWithQuietZone();
    private static final double SCREENSHOT_RATIO = 9.0 / 16;

    /** 1 行に 18 文字の全角文字 (幅 9) が入るとして、折り返した行数を返す。 */
    private static int lines(int width) {
        return Math.ceilDiv(18 * 9, width);
    }

    private static QrPanelLayout layout(int framebufferWidth, int framebufferHeight, int guiScale, double thumbnailRatio) {
        return QrPanelLayout.compute(
            Math.ceilDiv(framebufferWidth, guiScale), Math.ceilDiv(framebufferHeight, guiScale), guiScale,
            MODULES, thumbnailRatio, QrPanelLayoutTest::lines, LINE_HEIGHT);
    }

    @ParameterizedTest(name = "{0}x{1} at GUI scale {2}")
    @DisplayName("The QR code has whole pixels per module, sits inside its box and the panel stays on the right half")
    @CsvSource({
        "854, 480, 1", "854, 480, 2", "1280, 720, 2", "1280, 720, 3", "1920, 1080, 2", "1920, 1080, 3", "1920, 1080, 4",
        "2560, 1440, 3", "2560, 1440, 5", "3840, 2160, 4", "3840, 2160, 6", "1366, 768, 3", "1000, 1000, 3",
    })
    void fits(int width, int height, int guiScale) {
        int guiWidth = Math.ceilDiv(width, guiScale);
        int guiHeight = Math.ceilDiv(height, guiScale);
        QrPanelLayout layout = layout(width, height, guiScale, SCREENSHOT_RATIO);
        int qrPixels = MODULES * layout.modulePixels();

        assertTrue(layout.modulePixels() >= QrPanelLayout.MIN_MODULE_PIXELS);
        // 画面の高さの 2 割から 3 割
        assertTrue(qrPixels >= height * 0.2 && qrPixels <= height * 0.28 + MODULES, qrPixels + " px of " + height);
        // QR コードは、GUI の座標の箱の中に、画面のピクセルで収まる
        assertTrue(layout.qrPixelX() >= layout.qrX() * guiScale);
        assertTrue(layout.qrPixelY() >= layout.qrY() * guiScale);
        assertTrue(layout.qrPixelX() + qrPixels <= (layout.qrX() + layout.qrSize()) * guiScale);
        assertTrue(layout.qrPixelY() + qrPixels <= (layout.qrY() + layout.qrSize()) * guiScale);
        // 箱は中身の幅に収まり、中身は枠に収まる
        assertTrue(layout.qrX() >= layout.contentX());
        assertTrue(layout.qrX() + layout.qrSize() <= layout.contentX() + layout.contentWidth());
        assertTrue(layout.barY() + QrPanelLayout.BAR_HEIGHT <= layout.y() + layout.height());
        assertEquals(layout.x() + QrPanelLayout.PADDING, layout.contentX());
        // 枠は画面の右半分にあり、上下にはみ出さない
        assertEquals(guiWidth - QrPanelLayout.MARGIN, layout.x() + layout.width());
        assertTrue(layout.x() >= guiWidth / 2, "overlaps the left half");
        assertTrue(layout.y() >= QrPanelLayout.MARGIN);
        assertTrue(layout.y() + layout.height() <= guiHeight - QrPanelLayout.MARGIN);
        assertTrue(layout.thumbnailHeight() > 0, "the thumbnail was dropped");
    }

    @Test
    @DisplayName("Without a thumbnail, the text comes right below the top padding")
    void withoutThumbnail() {
        QrPanelLayout layout = layout(1920, 1080, 2, 0);
        assertEquals(0, layout.thumbnailHeight());
        assertEquals(layout.y() + QrPanelLayout.PADDING, layout.textY());
        assertEquals(layout.textY() + layout.textLines() * LINE_HEIGHT + QrPanelLayout.GAP, layout.qrY());
    }

    @Test
    @DisplayName("On a short window, the thumbnail is dropped before the QR code gets smaller")
    void dropsThumbnailFirst() {
        // GUI の倍率が大きいと、GUI の座標では画面が低くなる
        QrPanelLayout layout = layout(1920, 600, 4, SCREENSHOT_RATIO);
        assertEquals(0, layout.thumbnailHeight());
        assertEquals((int) (600 * QrPanelLayout.QR_HEIGHT_RATIO) / MODULES, layout.modulePixels());
        assertTrue(layout.fits(480, 150));
    }

    @Test
    @DisplayName("On a tiny window, the QR code shrinks to the minimum and still has whole pixels per module")
    void tinyWindow() {
        QrPanelLayout layout = layout(400, 120, 2, SCREENSHOT_RATIO);
        assertEquals(QrPanelLayout.MIN_MODULE_PIXELS, layout.modulePixels());
        assertEquals(0, layout.thumbnailHeight());
        assertFalse(layout.fits(200, 60));
    }
}
