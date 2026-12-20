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
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.net.URI;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.gui.screens.ChatScreen;
import net.minecraft.client.gui.screens.ConfirmLinkScreen;
import net.minecraft.client.gui.screens.ConnectScreen;
import net.minecraft.client.gui.screens.DisconnectedScreen;
import net.minecraft.client.gui.screens.GenericMessageScreen;
import net.minecraft.client.gui.screens.InBedChatScreen;
import net.minecraft.client.gui.screens.LevelLoadingScreen;
import net.minecraft.client.gui.screens.PauseScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.client.gui.screens.inventory.BookEditScreen;
import net.minecraft.client.gui.screens.inventory.CreativeModeInventoryScreen;
import net.minecraft.client.gui.screens.inventory.InventoryScreen;
import net.minecraft.client.gui.screens.inventory.SignEditScreen;
import net.minecraft.client.gui.screens.multiplayer.JoinMultiplayerScreen;
import net.minecraft.client.gui.screens.multiplayer.ServerReconfigScreen;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

// 画面は作らずにクラスだけを使う。作るには Minecraft の起動が要る
class LinkConfirmationTest {
    private static final URI LINK = URI.create("https://moripath.morinoparty.workers.dev/moristagram/post?id=1");

    private @Nullable Class<? extends Screen> screen;
    private final List<URI> opened = new ArrayList<>();
    private final LinkConfirmation confirmation = new LinkConfirmation(() -> screen, opened::add);

    @ParameterizedTest
    @ValueSource(classes = {
        ChatScreen.class, InBedChatScreen.class, PauseScreen.class,
        DisconnectedScreen.class, TitleScreen.class, JoinMultiplayerScreen.class,
    })
    @DisplayName("The confirm screen may replace chat, the pause menu and the screens after a disconnection")
    void interruptible(Class<? extends Screen> type) {
        assertTrue(LinkConfirmation.canOpenOver(type));
    }

    @ParameterizedTest
    @ValueSource(classes = {
        // 替えると、書きかけの看板が送られる、コンテナが閉じる、書きかけの本が失われるなど、作業が終わってしまう
        SignEditScreen.class, InventoryScreen.class, CreativeModeInventoryScreen.class, BookEditScreen.class,
        // 接続や移動の途中。替えると止まる
        ConnectScreen.class, ServerReconfigScreen.class, LevelLoadingScreen.class, GenericMessageScreen.class,
        // 確認画面を重ねない
        ConfirmLinkScreen.class,
    })
    @DisplayName("The confirm screen does not replace screens that are in the middle of something")
    void notInterruptible(Class<? extends Screen> type) {
        assertFalse(LinkConfirmation.canOpenOver(type));
    }

    @Test
    @DisplayName("With no screen open, it opens at once")
    void noScreen() {
        assertTrue(LinkConfirmation.canOpenOver(null));
        confirmation.request(LINK);
        assertEquals(List.of(LINK), opened);
    }

    @Test
    @DisplayName("Finishing while a busy screen is open waits until the screen is closed")
    void waitsForBusyScreen() {
        screen = SignEditScreen.class;
        confirmation.request(LINK);
        confirmation.tick();
        assertEquals(List.of(), opened);
        screen = InventoryScreen.class;
        confirmation.tick();
        assertEquals(List.of(), opened);

        screen = null;
        confirmation.tick();
        assertEquals(List.of(LINK), opened);
        // 1 度だけ出す
        confirmation.tick();
        assertEquals(List.of(LINK), opened);
    }

    @Test
    @DisplayName("Only the newest waiting link is opened")
    void newestWins() {
        URI older = URI.create("https://moripath.morinoparty.workers.dev/moristagram/post?id=0");
        screen = ConnectScreen.class;
        confirmation.request(older);
        confirmation.request(LINK);
        screen = TitleScreen.class;
        confirmation.tick();
        assertEquals(List.of(LINK), opened);
    }
}
