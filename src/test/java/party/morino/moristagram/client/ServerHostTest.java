/*
 * Written in 2026 by Nikomaru <nikomaru@nikomaru.dev>
 *
 * To the extent possible under law, the author(s) have dedicated all copyright and related and neighboring rights to this software to the public domain worldwide.This software is distributed without any warranty.
 *
 * You should have received a copy of the CC0 Public Domain Dedication along with this software.
 * If not, see <http://creativecommons.org/publicdomain/zero/1.0/>.
 */

package party.morino.moristagram.client;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class ServerHostTest {
    @Test
    @DisplayName("Case and the trailing dot are ignored")
    void matches() {
        assertTrue(ServerHost.matches("visit.morino.party", null));
        assertTrue(ServerHost.matches("Visit.Morino.PARTY.", null));
    }

    @Test
    @DisplayName("Other hosts do not match")
    void doesNotMatch() {
        assertFalse(ServerHost.matches("morino.party", null));
        assertFalse(ServerHost.matches("evilvisit.morino.party", null));
        assertFalse(ServerHost.matches("visit.morino.party.evil.example", null));
        assertFalse(ServerHost.matches("172.104.94.241", null));
        assertFalse(ServerHost.matches("", null));
    }

    @Test
    @DisplayName("The development host is an addition")
    void devHost() {
        assertTrue(ServerHost.matches("localhost", "localhost"));
        assertTrue(ServerHost.matches("visit.morino.party", "localhost"));
        assertFalse(ServerHost.matches("127.0.0.1", "localhost"));
    }
}
