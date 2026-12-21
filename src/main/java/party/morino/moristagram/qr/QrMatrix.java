/*
 * Written in 2026 by Nikomaru <nikomaru@nikomaru.dev>
 *
 * To the extent possible under law, the author(s) have dedicated all copyright and related and neighboring rights to this software to the public domain worldwide.This software is distributed without any warranty.
 *
 * You should have received a copy of the CC0 Public Domain Dedication along with this software.
 * If not, see <http://creativecommons.org/publicdomain/zero/1.0/>.
 */

package party.morino.moristagram.qr;

import io.nayuki.qrcodegen.DataTooLongException;
import io.nayuki.qrcodegen.QrCode;
import java.nio.charset.StandardCharsets;

/** QR コードのモジュール (白黒のマス) の並び。 */
public final class QrMatrix {
    /** 読み取りに必要な、周りの白い余白 (クワイエットゾーン) のモジュール数。 */
    public static final int QUIET_ZONE = 4;

    /** 黒いモジュールが横につながった部分を受け取る。 */
    @FunctionalInterface
    public interface RunConsumer {
        /**
         * @param x 左端の列。クワイエットゾーンを含めて数える
         * @param y 行。クワイエットゾーンを含めて数える
         * @param length つながったモジュールの数
         */
        void accept(int x, int y, int length);
    }

    private final int size;
    /** 行優先で並べた、各モジュールが黒いかどうか。クワイエットゾーンは含まない。 */
    private final boolean[] dark;

    private QrMatrix(int size, boolean[] dark) {
        this.size = size;
        this.dark = dark;
    }

    /**
     * 文字列を QR コードにする。
     *
     * @throws IllegalArgumentException 最も大きい QR コードにも入らない
     */
    public static QrMatrix encode(String text) {
        QrCode code;
        try {
            // URL は byte モードで入れる。誤り訂正は M (約 15%) で、同じ大きさのまま上げられるときは qrcodegen が Q や H に上げる
            code = QrCode.encodeBinary(text.getBytes(StandardCharsets.UTF_8), QrCode.Ecc.MEDIUM);
        } catch (DataTooLongException e) {
            throw new IllegalArgumentException("Too long for a QR code: " + text.length() + " characters", e);
        }
        boolean[] dark = new boolean[code.size * code.size];
        for (int y = 0; y < code.size; y++) {
            for (int x = 0; x < code.size; x++) {
                dark[y * code.size + x] = code.getModule(x, y);
            }
        }
        return new QrMatrix(code.size, dark);
    }

    /** クワイエットゾーンを除いた、1 辺のモジュール数。 */
    public int size() {
        return size;
    }

    /** クワイエットゾーンを含めた、1 辺のモジュール数。 */
    public int sizeWithQuietZone() {
        return size + QUIET_ZONE * 2;
    }

    /** クワイエットゾーンを除いて数えた位置のモジュールが、黒いかどうか。 */
    public boolean isDark(int x, int y) {
        return dark[y * size + x];
    }

    /** 描く四角形の数を減らすため、黒いモジュールを行ごとに横につなげて渡す。 */
    public void forEachDarkRun(RunConsumer consumer) {
        for (int y = 0; y < size; y++) {
            int x = 0;
            while (x < size) {
                if (!isDark(x, y)) {
                    x++;
                    continue;
                }
                int start = x;
                while (x < size && isDark(x, y)) {
                    x++;
                }
                consumer.accept(QUIET_ZONE + start, QUIET_ZONE + y, x - start);
            }
        }
    }
}
