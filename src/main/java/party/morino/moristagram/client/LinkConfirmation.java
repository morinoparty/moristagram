/*
 * Written in 2026 by Nikomaru <nikomaru@nikomaru.dev>
 *
 * To the extent possible under law, the author(s) have dedicated all copyright and related and neighboring rights to this software to the public domain worldwide.This software is distributed without any warranty.
 *
 * You should have received a copy of the CC0 Public Domain Dedication along with this software.
 * If not, see <http://creativecommons.org/publicdomain/zero/1.0/>.
 */

package party.morino.moristagram.client;

import java.net.URI;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.Supplier;
import net.minecraft.client.gui.screens.ChatScreen;
import net.minecraft.client.gui.screens.DisconnectedScreen;
import net.minecraft.client.gui.screens.PauseScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.client.gui.screens.multiplayer.JoinMultiplayerScreen;
import org.jspecify.annotations.Nullable;

/**
 * リンクの確認画面を出す時機を決める。
 *
 * <p>画面を替えると、元の画面の removed() が呼ばれる。看板の編集画面なら書きかけの文字が送られ、
 * コンテナの画面なら中身の操作が終わる。そのため、替えても作業を損なわない画面の上にだけ出し、
 * それ以外の画面が開いている間は、閉じるまで待つ。
 */
final class LinkConfirmation {
    /** 上に確認画面を出してよい画面。何も開いていないときも出してよい。 */
    private static final List<Class<? extends Screen>> INTERRUPTIBLE = List.of(
        ChatScreen.class,
        PauseScreen.class,
        // 切断した後に出る画面
        DisconnectedScreen.class,
        TitleScreen.class,
        JoinMultiplayerScreen.class);

    private final Supplier<@Nullable Class<? extends Screen>> currentScreen;
    private final Consumer<URI> open;
    private @Nullable URI pending;

    /**
     * @param currentScreen 今開いている画面の種類。開いていなければ null
     * @param open 今の画面の上に確認画面を出す
     */
    LinkConfirmation(Supplier<@Nullable Class<? extends Screen>> currentScreen, Consumer<URI> open) {
        this.currentScreen = currentScreen;
        this.open = open;
    }

    /** 出せるならすぐに出す。出せなければ覚えておき、tick で出す。新しいものがあれば、古いものは出さない。 */
    void request(URI url) {
        pending = url;
        tick();
    }

    /** 毎 tick 呼ぶ。 */
    void tick() {
        URI url = pending;
        if (url != null && canOpenOver(currentScreen.get())) {
            pending = null;
            open.accept(url);
        }
    }

    /** 接続や移動の途中の画面 (ConnectScreen など) も含め、一覧に無い画面の上には出さない。 */
    static boolean canOpenOver(@Nullable Class<? extends Screen> screen) {
        return screen == null || INTERRUPTIBLE.stream().anyMatch(type -> type.isAssignableFrom(screen));
    }
}
