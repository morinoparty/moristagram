/*
 * Written in 2026 by Nikomaru <nikomaru@nikomaru.dev>
 *
 * To the extent possible under law, the author(s) have dedicated all copyright and related and neighboring rights to this software to the public domain worldwide.This software is distributed without any warranty.
 *
 * You should have received a copy of the CC0 Public Domain Dedication along with this software.
 * If not, see <http://creativecommons.org/publicdomain/zero/1.0/>.
 */

package party.morino.moristagram.client;

import org.jspecify.annotations.Nullable;

/** 接続先のホスト名の判定 (設計の 4.1)。 */
final class ServerHost {
    private static final String MORINOPARTY = "visit.morino.party";

    private ServerHost() {
    }

    /**
     * @param devHost 開発用に追加で許すホスト名。無ければ null
     */
    static boolean matches(String host, @Nullable String devHost) {
        String normalized = withoutTrailingDot(host);
        return normalized.equalsIgnoreCase(MORINOPARTY)
            || devHost != null && normalized.equalsIgnoreCase(withoutTrailingDot(devHost));
    }

    private static String withoutTrailingDot(String host) {
        return host.endsWith(".") ? host.substring(0, host.length() - 1) : host;
    }
}
