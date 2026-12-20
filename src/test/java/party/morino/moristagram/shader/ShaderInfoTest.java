/*
 * Written in 2026 by Nikomaru <nikomaru@nikomaru.dev>
 *
 * To the extent possible under law, the author(s) have dedicated all copyright and related and neighboring rights to this software to the public domain worldwide.This software is distributed without any warranty.
 *
 * You should have received a copy of the CC0 Public Domain Dedication along with this software.
 * If not, see <http://creativecommons.org/publicdomain/zero/1.0/>.
 */

package party.morino.moristagram.shader;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class ShaderInfoTest {
    @Test
    @DisplayName("Only the last .zip is removed from the pack name")
    void packName() {
        assertEquals("ComplementaryReimagined_r5.6", ShaderInfo.on("ComplementaryReimagined_r5.6.zip", null).pack());
        assertEquals("folder", ShaderInfo.on("folder", null).pack());
        assertEquals("a.zip.b", ShaderInfo.on("a.zip.b", null).pack());
    }

    @Test
    @DisplayName("Missing values stay null while the state is on")
    void missing() {
        assertEquals(new ShaderInfo("on", null, null), ShaderInfo.on(null, null));
        assertEquals(new ShaderInfo("on", null, "HIGH"), ShaderInfo.on("(off)", "HIGH"));
    }

    @Test
    @DisplayName("Long values are cut")
    void truncates() {
        ShaderInfo info = ShaderInfo.on("a".repeat(101), "b".repeat(201));
        assertEquals(100, info.pack().length());
        assertEquals(200, info.profile().length());
    }
}
