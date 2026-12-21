/*
 * Written in 2026 by Nikomaru <nikomaru@nikomaru.dev>
 *
 * To the extent possible under law, the author(s) have dedicated all copyright and related and neighboring rights to this software to the public domain worldwide.This software is distributed without any warranty.
 *
 * You should have received a copy of the CC0 Public Domain Dedication along with this software.
 * If not, see <http://creativecommons.org/publicdomain/zero/1.0/>.
 */

package party.morino.moristagram.capture;

import java.util.Locale;

/** 投稿できない理由。 */
public enum Reason {
    /** 応答が 10 秒来なかった。 */
    NO_RESPONSE,
    TOO_MANY_REQUESTS,
    NO_PERMISSION,
    VERSION_MISMATCH,
    SERVER_ERROR,
    ORIGIN_NOT_ALLOWED,
    SAVE_FAILED,
    PNG_MISSING,
    EXPIRED,
    CONVERSION_FAILED,
    IMAGE_TOO_LARGE,
    /** 通信エラーか 5xx が 3 回続いた。 */
    NETWORK_ERROR,
    /** 429。 */
    RATE_LIMITED,
    /** 401 token_expired と 429 以外の 4xx。 */
    UPLOAD_REJECTED,
    /** 成功の応答だが、リンクを使えない。 */
    BAD_RESPONSE,
    /** 記録がもう無い。 */
    UNKNOWN_CAPTURE,
    /** 送信から 24 時間が経ち、moripath の下書きが消えている。 */
    DRAFT_EXPIRED;

    /** この理由で処理が終わった記録の、次の状態 (設計の 4.2 と 4.6)。 */
    CaptureState nextState() {
        return switch (this) {
            case EXPIRED, DRAFT_EXPIRED -> CaptureState.EXPIRED;
            case NETWORK_ERROR, RATE_LIMITED -> CaptureState.READY;
            default -> CaptureState.FAILED;
        };
    }

    /** 失敗したときに、チャットに何も出さない理由か。 */
    boolean isSilent() {
        return this == NO_RESPONSE || this == NO_PERMISSION;
    }

    public String translationKey() {
        return "moristagram.reason." + name().toLowerCase(Locale.ROOT);
    }
}
