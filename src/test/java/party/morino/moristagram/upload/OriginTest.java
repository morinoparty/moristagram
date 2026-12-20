/*
 * Written in 2026 by Nikomaru <nikomaru@nikomaru.dev>
 *
 * To the extent possible under law, the author(s) have dedicated all copyright and related and neighboring rights to this software to the public domain worldwide.This software is distributed without any warranty.
 *
 * You should have received a copy of the CC0 Public Domain Dedication along with this software.
 * If not, see <http://creativecommons.org/publicdomain/zero/1.0/>.
 */

package party.morino.moristagram.upload;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.net.URI;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class OriginTest {
    private static boolean isAllowed(String text, String devOrigin) {
        Origin origin = Origin.parse(text);
        return origin != null && origin.isAllowed(devOrigin);
    }

    @ParameterizedTest
    @DisplayName("Moripath and morino.party hosts are allowed")
    @ValueSource(strings = {
        "https://moripath.morinoparty.workers.dev",
        "https://moripath.morinoparty.workers.dev/",
        "HTTPS://MoriPath.MorinoParty.Workers.Dev",
        "https://morino.party",
        "https://path.morino.party",
        "https://a.b.morino.party:8443",
    })
    void allowed(String origin) {
        assertTrue(isAllowed(origin, null));
    }

    @ParameterizedTest
    @DisplayName("Other hosts and forms are rejected")
    @ValueSource(strings = {
        "http://moripath.morinoparty.workers.dev",
        "https://evilmorino.party",
        "https://morino.party.evil.example",
        "https://moripath.morinoparty.workers.dev.evil.example",
        "https://evil.moripath.morinoparty.workers.dev",
        "https://evil-moripath.morinoparty.workers.dev",
        "https://morinoparty.workers.dev",
        "https://moripath.morinoparty.workers.dev@evil.example",
        "https://user@morino.party",
        "https://evil.example/.morino.party",
        "https://evil.example?.morino.party",
        "https://evil.example#.morino.party",
        "https://evil.example\\.morino.party",
        "https://evil.example%2f.morino.party",
        "https://evil.example\n.morino.party",
        "https://morino.party.",
        "https://morino.party/path",
        "https://morino.party?query",
        "//morino.party",
        "morino.party",
        "https://",
        "javascript:alert(1)",
        "",
    })
    void rejected(String origin) {
        assertFalse(isAllowed(origin, null));
    }

    @Test
    @DisplayName("The development origin is allowed only when it matches exactly")
    void devOrigin() {
        assertTrue(isAllowed("http://localhost:3000", "http://localhost:3000"));
        assertFalse(isAllowed("http://localhost:3001", "http://localhost:3000"));
        assertFalse(isAllowed("https://localhost:3000", "http://localhost:3000"));
        assertFalse(isAllowed("http://localhost:3000", "not an origin"));
    }

    @Test
    @DisplayName("Default ports are the same origin")
    void defaultPort() {
        assertEquals(Origin.parse("https://morino.party"), Origin.of(URI.create("https://morino.party:443/moristagram/post?id=1")));
    }
}
