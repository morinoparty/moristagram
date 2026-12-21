/*
 * Written in 2026 by Nikomaru <nikomaru@nikomaru.dev>
 *
 * To the extent possible under law, the author(s) have dedicated all copyright and related and neighboring rights to this software to the public domain worldwide.This software is distributed without any warranty.
 *
 * You should have received a copy of the CC0 Public Domain Dedication along with this software.
 * If not, see <http://creativecommons.org/publicdomain/zero/1.0/>.
 */

package party.morino.moristagram.qr;

import java.util.function.IntUnaryOperator;

/**
 * HUD の QR コードの配置 (設計の 4.8)。画面の右端の、上下の中央に置く。
 *
 * <p>位置と大きさは GUI の座標で持つ。QR コードだけは画面のピクセルでも持ち、1 モジュールを整数ピクセルにする。
 * GUI の座標のままだと 1 モジュールが GUI の倍率の倍数になり、大きさを細かく選べないため。
 *
 * @param x 枠の左端
 * @param y 枠の上端
 * @param width 枠の幅
 * @param height 枠の高さ
 * @param contentX 中身の左端
 * @param contentWidth 中身の幅。見本、文章、時間の棒はこの幅で描く
 * @param thumbnailY 見本の上端
 * @param thumbnailHeight 見本の高さ。見本を出さないなら 0
 * @param textY 文章の上端
 * @param textLines 文章の行数
 * @param qrX QR コードを置く場所の左端
 * @param qrY QR コードを置く場所の上端
 * @param qrSize QR コードを置く場所の 1 辺
 * @param qrPixelX QR コードの左端。クワイエットゾーンを含む。画面のピクセル
 * @param qrPixelY QR コードの上端。クワイエットゾーンを含む。画面のピクセル
 * @param modulePixels 1 モジュールの 1 辺。画面のピクセル
 * @param barY 残り時間を表す棒の上端
 */
public record QrPanelLayout(
    int x, int y, int width, int height,
    int contentX, int contentWidth,
    int thumbnailY, int thumbnailHeight,
    int textY, int textLines,
    int qrX, int qrY, int qrSize,
    int qrPixelX, int qrPixelY, int modulePixels,
    int barY
) {
    static final int MARGIN = 8;
    static final int PADDING = 6;
    static final int GAP = 4;
    /** 文章を読みやすい幅で折り返すための、中身の最小の幅。 */
    static final int MIN_CONTENT_WIDTH = 112;
    public static final int BAR_HEIGHT = 2;
    /** QR コードの 1 辺を、画面の高さのこの割合にする。MineAuth (約 4 割) より小さくし、遊びながら読み取れるようにする。 */
    static final double QR_HEIGHT_RATIO = 0.28;
    /** これより小さいと、スマホのカメラで読み取りにくい。 */
    static final int MIN_MODULE_PIXELS = 2;

    /**
     * 画面に収まる配置を選ぶ。収まらなければ、まず見本を外し、次に QR コードを小さくする。
     *
     * @param guiWidth 画面の幅。GUI の座標
     * @param guiHeight 画面の高さ。GUI の座標
     * @param guiScale GUI の倍率。GUI の座標の 1 が、画面の何ピクセルか
     * @param modules クワイエットゾーンを含めた、QR コードの 1 辺のモジュール数
     * @param thumbnailRatio 見本の高さを幅で割った値。見本が無ければ 0
     * @param linesAt 文章を、渡した幅で折り返したときの行数
     * @param lineHeight 文章の 1 行の高さ
     */
    public static QrPanelLayout compute(
        int guiWidth, int guiHeight, int guiScale, int modules, double thumbnailRatio, IntUnaryOperator linesAt, int lineHeight
    ) {
        int preferred = Math.max(MIN_MODULE_PIXELS, (int) (guiHeight * guiScale * QR_HEIGHT_RATIO) / modules);
        QrPanelLayout layout = null;
        for (int modulePixels = preferred; modulePixels >= MIN_MODULE_PIXELS; modulePixels--) {
            if (thumbnailRatio > 0) {
                layout = place(guiWidth, guiHeight, guiScale, modules, modulePixels, thumbnailRatio, linesAt, lineHeight);
                if (layout.fits(guiWidth, guiHeight)) {
                    return layout;
                }
            }
            layout = place(guiWidth, guiHeight, guiScale, modules, modulePixels, 0, linesAt, lineHeight);
            if (layout.fits(guiWidth, guiHeight)) {
                return layout;
            }
        }
        // とても小さい画面でも、最小の大きさで出す
        return layout;
    }

    private static QrPanelLayout place(
        int guiWidth, int guiHeight, int guiScale, int modules, int modulePixels,
        double thumbnailRatio, IntUnaryOperator linesAt, int lineHeight
    ) {
        int qrPixels = modules * modulePixels;
        int qrSize = Math.ceilDiv(qrPixels, guiScale);
        int contentWidth = Math.max(qrSize, MIN_CONTENT_WIDTH);
        int thumbnailHeight = (int) Math.round(contentWidth * thumbnailRatio);
        int textLines = linesAt.applyAsInt(contentWidth);
        int height = PADDING
            + (thumbnailHeight > 0 ? thumbnailHeight + GAP : 0)
            + textLines * lineHeight + GAP
            + qrSize + GAP
            + BAR_HEIGHT + PADDING;
        int width = contentWidth + PADDING * 2;
        int x = guiWidth - MARGIN - width;
        int y = Math.max(MARGIN, (guiHeight - height) / 2);

        int contentX = x + PADDING;
        int thumbnailY = y + PADDING;
        int textY = thumbnailY + (thumbnailHeight > 0 ? thumbnailHeight + GAP : 0);
        int qrX = contentX + (contentWidth - qrSize) / 2;
        int qrY = textY + textLines * lineHeight + GAP;
        // GUI の座標の端数を、QR コードの周りに半分ずつ割り振る。GUI の座標の整数は、画面のピクセルの整数になる
        int slack = qrSize * guiScale - qrPixels;
        return new QrPanelLayout(
            x, y, width, height,
            contentX, contentWidth,
            thumbnailY, thumbnailHeight,
            textY, textLines,
            qrX, qrY, qrSize,
            qrX * guiScale + slack / 2, qrY * guiScale + slack / 2, modulePixels,
            qrY + qrSize + GAP);
    }

    /** 画面の右半分に、上下の余白を残して収まるか。左半分はチャットのために空けておく。 */
    boolean fits(int guiWidth, int guiHeight) {
        return height <= guiHeight - MARGIN * 2 && width <= guiWidth / 2;
    }
}
