/*
 * Written in 2026 by Nikomaru <nikomaru@nikomaru.dev>
 *
 * To the extent possible under law, the author(s) have dedicated all copyright and related and neighboring rights to this software to the public domain worldwide.This software is distributed without any warranty.
 *
 * You should have received a copy of the CC0 Public Domain Dedication along with this software.
 * If not, see <http://creativecommons.org/publicdomain/zero/1.0/>.
 */

package party.morino.moristagram.client;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import party.morino.moristagram.capture.Reason;

class LanguageTest {
    private static JsonObject read(String language) throws IOException {
        try (var in = LanguageTest.class.getResourceAsStream("/assets/moristagram/lang/" + language + ".json")) {
            return JsonParser.parseReader(new InputStreamReader(in, StandardCharsets.UTF_8)).getAsJsonObject();
        }
    }

    @Test
    @DisplayName("Both languages have the same keys, including every reason")
    void keys() throws IOException {
        JsonObject japanese = read("ja_jp");
        assertEquals(japanese.keySet(), read("en_us").keySet());
        for (Reason reason : Reason.values()) {
            assertTrue(japanese.has(reason.translationKey()), reason.translationKey());
        }
    }
}
