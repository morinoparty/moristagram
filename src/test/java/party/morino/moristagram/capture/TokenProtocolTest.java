/*
 * Written in 2026 by Nikomaru <nikomaru@nikomaru.dev>
 *
 * To the extent possible under law, the author(s) have dedicated all copyright and related and neighboring rights to this software to the public domain worldwide.This software is distributed without any warranty.
 *
 * You should have received a copy of the CC0 Public Domain Dedication along with this software.
 * If not, see <http://creativecommons.org/publicdomain/zero/1.0/>.
 */

package party.morino.moristagram.capture;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import java.util.HexFormat;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

class TokenProtocolTest {
    private static final UUID CAPTURE_ID = UUID.fromString("00112233-4455-6677-8899-aabbccddeeff");
    private static final String HEADER = "01" + "00112233445566778899aabbccddeeff";
    /** 結果 0、残り 900 秒、オリジン https://moripath.morinoparty.workers.dev (40 byte)、トークン aa-_.bb.cc (10 byte)。 */
    private static final String SUCCESS = HEADER + "00" + "00000384"
        + "0028" + "68747470733a2f2f6d6f7269706174682e6d6f72696e6f70617274792e776f726b6572732e646576"
        + "000a" + "61612d5f2e62622e6363";

    private static TokenResponse decode(String hex) {
        return TokenProtocol.decodeResponse(HexFormat.of().parseHex(hex));
    }

    @Test
    @DisplayName("Request is the version byte and the capture ID")
    void encodesRequest() {
        assertEquals(HEADER, HexFormat.of().formatHex(TokenProtocol.encodeRequest(CAPTURE_ID)));
    }

    @Test
    @DisplayName("Successful response has the TTL, the origin and the token")
    void decodesSuccess() {
        assertEquals(
            new TokenResponse(CAPTURE_ID, null, 900, "https://moripath.morinoparty.workers.dev", "aa-_.bb.cc"),
            decode(SUCCESS));
    }

    @ParameterizedTest
    @DisplayName("Failed response ends after the result")
    @CsvSource({"01, TOO_MANY_REQUESTS", "02, NO_PERMISSION", "03, VERSION_MISMATCH", "04, SERVER_ERROR", "ff, SERVER_ERROR"})
    void decodesFailure(String result, Reason reason) {
        assertEquals(TokenResponse.failure(CAPTURE_ID, reason), decode(HEADER + result));
    }

    @Test
    @DisplayName("Response of another protocol version asks for an update")
    void decodesOtherVersion() {
        assertEquals(
            TokenResponse.failure(CAPTURE_ID, Reason.VERSION_MISMATCH),
            decode("02" + HEADER.substring(2) + "00" + "abcdef"));
    }

    @ParameterizedTest
    @DisplayName("Malformed response is rejected")
    @ValueSource(strings = {
        "",
        HEADER,
        HEADER + "00",
        HEADER + "0100",
        HEADER + "00" + "00000384" + "ffff" + "6874",
        SUCCESS + "00",
        // トークンに改行が入っている
        HEADER + "00" + "00000384" + "0000" + "0007" + "61612e620a2e63",
    })
    void rejectsMalformed(String hex) {
        assertNull(decode(hex));
    }
}
