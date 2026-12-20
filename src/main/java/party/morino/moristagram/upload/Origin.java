/*
 * Written in 2026 by Nikomaru <nikomaru@nikomaru.dev>
 *
 * To the extent possible under law, the author(s) have dedicated all copyright and related and neighboring rights to this software to the public domain worldwide.This software is distributed without any warranty.
 *
 * You should have received a copy of the CC0 Public Domain Dedication along with this software.
 * If not, see <http://creativecommons.org/publicdomain/zero/1.0/>.
 */

package party.morino.moristagram.upload;

import java.net.URI;
import java.net.URISyntaxException;
import java.util.Locale;
import org.jspecify.annotations.Nullable;

/** スキーム、ホスト名、ポートの組。 */
public record Origin(String scheme, String host, int port) {
    private static final String MORIPATH_HOST = "moripath.morinoparty.workers.dev";
    private static final String MORINOPARTY_DOMAIN = "morino.party";

    /** オリジンだけを表す文字列を読む。パスやクエリーなどが付いていれば null を返す。 */
    public static @Nullable Origin parse(String text) {
        try {
            URI uri = new URI(text);
            boolean originOnly = (uri.getRawPath() == null || uri.getRawPath().isEmpty() || uri.getRawPath().equals("/"))
                && uri.getRawQuery() == null && uri.getRawFragment() == null;
            return originOnly ? of(uri) : null;
        } catch (URISyntaxException e) {
            return null;
        }
    }

    /** URL のオリジン。http か https でない、ホスト名が無い、ユーザー名が付いている場合は null を返す。 */
    public static @Nullable Origin of(URI uri) {
        if (uri.getScheme() == null || uri.getHost() == null || uri.getRawUserInfo() != null) {
            return null;
        }
        String scheme = uri.getScheme().toLowerCase(Locale.ROOT);
        if (!scheme.equals("https") && !scheme.equals("http")) {
            return null;
        }
        int defaultPort = scheme.equals("https") ? 443 : 80;
        return new Origin(scheme, uri.getHost().toLowerCase(Locale.ROOT), uri.getPort() == -1 ? defaultPort : uri.getPort());
    }

    /**
     * 撮影トークンと画像を送ってよい相手か (設計の 4.7)。
     *
     * @param devOrigin 開発用に追加で許すオリジン。無ければ null
     */
    public boolean isAllowed(@Nullable String devOrigin) {
        if (devOrigin != null && equals(parse(devOrigin))) {
            return true;
        }
        return scheme.equals("https")
            && (host.equals(MORIPATH_HOST) || host.equals(MORINOPARTY_DOMAIN) || host.endsWith("." + MORINOPARTY_DOMAIN));
    }

    URI resolve(String path) {
        return URI.create(scheme + "://" + host + ":" + port + path);
    }
}
