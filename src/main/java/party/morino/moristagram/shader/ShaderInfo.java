/*
 * Written in 2026 by Nikomaru <nikomaru@nikomaru.dev>
 *
 * To the extent possible under law, the author(s) have dedicated all copyright and related and neighboring rights to this software to the public domain worldwide.This software is distributed without any warranty.
 *
 * You should have received a copy of the CC0 Public Domain Dedication along with this software.
 * If not, see <http://creativecommons.org/publicdomain/zero/1.0/>.
 */

package party.morino.moristagram.shader;

import org.jspecify.annotations.Nullable;

/**
 * 撮影時のシェーダー (設計の 4.4)。
 *
 * @param state "off"、"on"、"unknown" のどれか
 */
public record ShaderInfo(String state, @Nullable String pack, @Nullable String profile) {
    public static final ShaderInfo OFF = new ShaderInfo("off", null, null);
    public static final ShaderInfo UNKNOWN = new ShaderInfo("unknown", null, null);

    private static final int MAX_PACK_LENGTH = 100;
    private static final int MAX_PROFILE_LENGTH = 200;
    /** シェーダーを使っていないときに、Iris がパック名の代わりに返す値。 */
    private static final String IRIS_NO_PACK = "(off)";

    /**
     * @param pack shaderpacks/ の中のファイル名。取れなければ null
     */
    public static ShaderInfo on(@Nullable String pack, @Nullable String profile) {
        String name = pack == null || pack.equals(IRIS_NO_PACK) ? null : pack.replaceFirst("\\.zip$", "");
        return new ShaderInfo("on", truncate(name, MAX_PACK_LENGTH), truncate(profile, MAX_PROFILE_LENGTH));
    }

    private static @Nullable String truncate(@Nullable String text, int maxLength) {
        return text == null || text.length() <= maxLength ? text : text.substring(0, maxLength);
    }
}
