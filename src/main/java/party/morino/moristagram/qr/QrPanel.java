/*
 * Written in 2026 by Nikomaru <nikomaru@nikomaru.dev>
 *
 * To the extent possible under law, the author(s) have dedicated all copyright and related and neighboring rights to this software to the public domain worldwide.This software is distributed without any warranty.
 *
 * You should have received a copy of the CC0 Public Domain Dedication along with this software.
 * If not, see <http://creativecommons.org/publicdomain/zero/1.0/>.
 */

package party.morino.moristagram.qr;

import java.net.URI;
import java.nio.file.Path;
import java.time.Duration;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.function.Function;
import java.util.function.LongSupplier;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import party.morino.moristagram.image.PixelImage;

/**
 * HUD に出す QR コードの状態 (設計の 4.8)。いつ出し、いつ隠すかを決め、描くのは client の QrHud に任せる。
 *
 * <p>描画スレッドからだけ使う。見本の画像は別のスレッドで読み、テクスチャは tick で作る。
 * 描画の途中で閉じたテクスチャを使わないように、隠すのは tick、コマンド、接続の出来事からだけにする。
 *
 * @param <T> 見本の画像を GPU に送ったもの。隠すときに閉じる
 */
public final class QrPanel<T extends AutoCloseable> {
    /** 出してから、自動で隠すまでの時間。 */
    public static final Duration DURATION = Duration.ofSeconds(60);

    private static final Logger LOG = LoggerFactory.getLogger(QrPanel.class);

    private final LongSupplier nanoTime;
    private final Function<Path, CompletableFuture<PixelImage>> load;
    private final Function<PixelImage, T> upload;
    private @Nullable Shown<T> shown;

    /**
     * @param nanoTime 今の時刻。System.nanoTime() の値
     * @param load PNG を読んで縮小する。描画スレッドを止めないように、別のスレッドで行う
     * @param upload 読んだ画像をテクスチャにする。描画スレッドで呼ぶ
     */
    public QrPanel(LongSupplier nanoTime, Function<Path, CompletableFuture<PixelImage>> load, Function<PixelImage, T> upload) {
        this.nanoTime = nanoTime;
        this.load = load;
        this.upload = upload;
    }

    /**
     * QR コードを出す。出ていれば新しいものに替え、時間も初めから数え直す。
     *
     * @param png 見本として小さく出す画像
     * @throws IllegalArgumentException URL が長すぎて QR コードにできない。今の表示は変えない
     */
    public void show(URI url, Path png) {
        QrMatrix matrix = QrMatrix.encode(url.toString());
        hide();
        shown = new Shown<>(url, matrix, nanoTime.getAsLong(), load.apply(png));
    }

    /** 隠して、見本のテクスチャを閉じる。出ていなければ何もしない。 */
    public void hide() {
        Shown<T> old = shown;
        shown = null;
        if (old != null) {
            old.close();
        }
    }

    /** 毎 tick 呼ぶ。時間が過ぎていれば隠し、読み終えた見本をテクスチャにする。 */
    public void tick() {
        Shown<T> current = shown;
        if (current == null) {
            return;
        }
        if (nanoTime.getAsLong() - current.shownAt >= DURATION.toNanos()) {
            hide();
            return;
        }
        CompletableFuture<PixelImage> loading = current.loading;
        if (loading != null && loading.isDone()) {
            current.loading = null;
            try {
                current.thumbnail = upload.apply(loading.join());
            } catch (CompletionException e) {
                // PNG が消されていても、見本なしで QR コードは出し続ける
                LOG.warn("Could not read the screenshot for the QR code panel: {}", e.getCause().toString());
            } catch (RuntimeException e) {
                LOG.warn("Could not show the screenshot in the QR code panel", e);
            }
        }
    }

    /** 表示中の QR コード。出ていなければ null。 */
    public @Nullable Shown<T> shown() {
        return shown;
    }

    /** 自動で隠すまでの残り時間の割合。1 から 0 に減る。出ていなければ 0。 */
    public float remaining() {
        Shown<T> current = shown;
        if (current == null) {
            return 0;
        }
        double elapsed = (double) (nanoTime.getAsLong() - current.shownAt) / DURATION.toNanos();
        return (float) Math.clamp(1 - elapsed, 0, 1);
    }

    /** 表示中の QR コード。 */
    public static final class Shown<T extends AutoCloseable> {
        private final URI url;
        private final QrMatrix matrix;
        private final long shownAt;
        private @Nullable CompletableFuture<PixelImage> loading;
        private @Nullable T thumbnail;

        private Shown(URI url, QrMatrix matrix, long shownAt, CompletableFuture<PixelImage> loading) {
            this.url = url;
            this.matrix = matrix;
            this.shownAt = shownAt;
            this.loading = loading;
        }

        public URI url() {
            return url;
        }

        public QrMatrix matrix() {
            return matrix;
        }

        /** 見本の画像。読み終えるまでと、読めなかったときは null。 */
        public @Nullable T thumbnail() {
            return thumbnail;
        }

        private void close() {
            if (loading != null) {
                // 読み終えた後に隠したものは、テクスチャにしない
                loading.cancel(false);
                loading = null;
            }
            if (thumbnail != null) {
                try {
                    thumbnail.close();
                } catch (Exception e) {
                    LOG.warn("Could not release the screenshot of the QR code panel", e);
                }
                thumbnail = null;
            }
        }
    }
}
