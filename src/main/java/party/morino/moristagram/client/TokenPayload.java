/*
 * Written in 2026 by Nikomaru <nikomaru@nikomaru.dev>
 *
 * To the extent possible under law, the author(s) have dedicated all copyright and related and neighboring rights to this software to the public domain worldwide.This software is distributed without any warranty.
 *
 * You should have received a copy of the CC0 Public Domain Dedication along with this software.
 * If not, see <http://creativecommons.org/publicdomain/zero/1.0/>.
 */

package party.morino.moristagram.client;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

/**
 * moripa-utils とやり取りするプラグインメッセージ。
 * 中身の読み取りに失敗すると切断されるので、ここでは byte 列のまま受け渡し、TokenProtocol で読む。
 */
public record TokenPayload(Type<TokenPayload> type, byte[] bytes) implements CustomPacketPayload {
    public static final Type<TokenPayload> REQUEST = type("token_request");
    public static final Type<TokenPayload> RESPONSE = type("token_response");

    private static Type<TokenPayload> type(String path) {
        return new Type<>(Identifier.fromNamespaceAndPath("moristagram", path));
    }

    static StreamCodec<FriendlyByteBuf, TokenPayload> codec(Type<TokenPayload> type) {
        return CustomPacketPayload.codec(
            (payload, buffer) -> buffer.writeBytes(payload.bytes),
            buffer -> {
                byte[] bytes = new byte[buffer.readableBytes()];
                buffer.readBytes(bytes);
                return new TokenPayload(type, bytes);
            });
    }
}
