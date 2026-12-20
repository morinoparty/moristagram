/*
 * Written in 2026 by Nikomaru <nikomaru@nikomaru.dev>
 *
 * To the extent possible under law, the author(s) have dedicated all copyright and related and neighboring rights to this software to the public domain worldwide.This software is distributed without any warranty.
 *
 * You should have received a copy of the CC0 Public Domain Dedication along with this software.
 * If not, see <http://creativecommons.org/publicdomain/zero/1.0/>.
 */

package party.morino.moristagram.capture;

import java.nio.BufferUnderflowException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.UUID;
import java.util.regex.Pattern;
import org.jspecify.annotations.Nullable;

/** moripa-utils とのプラグインメッセージの中身 (設計の 5 章)。数値はビッグエンディアン。 */
public final class TokenProtocol {
    private static final byte VERSION = 1;
    /** 署名付きの JWT。ヘッダーに入れられない文字が混ざったものは、ここで弾く。 */
    private static final Pattern JWT = Pattern.compile("[\\w-]+\\.[\\w-]+\\.[\\w-]+");

    private TokenProtocol() {
    }

    public static byte[] encodeRequest(UUID captureId) {
        return ByteBuffer.allocate(1 + 16)
            .put(VERSION)
            .putLong(captureId.getMostSignificantBits())
            .putLong(captureId.getLeastSignificantBits())
            .array();
    }

    /** 形式が壊れていれば null を返す。 */
    public static @Nullable TokenResponse decodeResponse(byte[] payload) {
        ByteBuffer buffer = ByteBuffer.wrap(payload);
        try {
            byte version = buffer.get();
            UUID captureId = new UUID(buffer.getLong(), buffer.getLong());
            byte result = buffer.get();
            if (version != VERSION) {
                return TokenResponse.failure(captureId, Reason.VERSION_MISMATCH);
            }
            TokenResponse response = switch (result) {
                case 0 -> new TokenResponse(captureId, null, buffer.getInt(), readString(buffer), readString(buffer));
                case 1 -> TokenResponse.failure(captureId, Reason.TOO_MANY_REQUESTS);
                case 2 -> TokenResponse.failure(captureId, Reason.NO_PERMISSION);
                case 3 -> TokenResponse.failure(captureId, Reason.VERSION_MISMATCH);
                default -> TokenResponse.failure(captureId, Reason.SERVER_ERROR);
            };
            boolean valid = !buffer.hasRemaining() && (result != 0 || JWT.matcher(response.token()).matches());
            return valid ? response : null;
        } catch (BufferUnderflowException e) {
            return null;
        }
    }

    /** UTF-8 の byte 数を表す符号なし 16 bit 整数と、その byte 列。 */
    private static String readString(ByteBuffer buffer) {
        byte[] bytes = new byte[Short.toUnsignedInt(buffer.getShort())];
        buffer.get(bytes);
        return new String(bytes, StandardCharsets.UTF_8);
    }
}
