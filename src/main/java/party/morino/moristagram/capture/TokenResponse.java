/*
 * Written in 2026 by Nikomaru <nikomaru@nikomaru.dev>
 *
 * To the extent possible under law, the author(s) have dedicated all copyright and related and neighboring rights to this software to the public domain worldwide.This software is distributed without any warranty.
 *
 * You should have received a copy of the CC0 Public Domain Dedication along with this software.
 * If not, see <http://creativecommons.org/publicdomain/zero/1.0/>.
 */

package party.morino.moristagram.capture;

import java.util.UUID;
import org.jspecify.annotations.Nullable;

/**
 * 撮影トークンの要求に対する応答 (設計の 5.2)。
 *
 * @param failure 失敗の理由。成功なら null で、そのときだけ残りの 3 つに意味がある
 */
public record TokenResponse(UUID captureId, @Nullable Reason failure, int ttlSeconds, String origin, String token) {
    static TokenResponse failure(UUID captureId, Reason reason) {
        return new TokenResponse(captureId, reason, 0, "", "");
    }
}
