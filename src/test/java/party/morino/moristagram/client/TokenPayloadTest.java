/*
 * Written in 2026 by Nikomaru <nikomaru@nikomaru.dev>
 *
 * To the extent possible under law, the author(s) have dedicated all copyright and related and neighboring rights to this software to the public domain worldwide.This software is distributed without any warranty.
 *
 * You should have received a copy of the CC0 Public Domain Dedication along with this software.
 * If not, see <http://creativecommons.org/publicdomain/zero/1.0/>.
 */

package party.morino.moristagram.client;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;

import io.netty.buffer.Unpooled;
import java.util.HexFormat;
import java.util.UUID;
import net.minecraft.network.FriendlyByteBuf;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import party.morino.moristagram.capture.TokenProtocol;

class TokenPayloadTest {
    @Test
    @DisplayName("Channels are the ones in the contract")
    void channels() {
        assertEquals("moristagram:token_request", TokenPayload.REQUEST.id().toString());
        assertEquals("moristagram:token_response", TokenPayload.RESPONSE.id().toString());
    }

    @Test
    @DisplayName("The request is sent as the 17 bytes without a length prefix")
    void writesRawBytes() {
        byte[] request = TokenProtocol.encodeRequest(UUID.fromString("00112233-4455-6677-8899-aabbccddeeff"));
        FriendlyByteBuf buffer = new FriendlyByteBuf(Unpooled.buffer());
        TokenPayload.codec(TokenPayload.REQUEST).encode(buffer, new TokenPayload(TokenPayload.REQUEST, request));
        byte[] written = new byte[buffer.readableBytes()];
        buffer.readBytes(written);
        assertArrayEquals(HexFormat.of().parseHex("0100112233445566778899aabbccddeeff"), written);
    }

    @Test
    @DisplayName("The whole response is read, so nothing is left over")
    void readsEverything() {
        byte[] response = HexFormat.of().parseHex("0100112233445566778899aabbccddeeff01");
        FriendlyByteBuf buffer = new FriendlyByteBuf(Unpooled.wrappedBuffer(response));
        TokenPayload payload = TokenPayload.codec(TokenPayload.RESPONSE).decode(buffer);
        assertEquals(0, buffer.readableBytes());
        assertArrayEquals(response, payload.bytes());
        assertEquals(TokenPayload.RESPONSE, payload.type());
    }
}
