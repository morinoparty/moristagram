/*
 * Written in 2026 by Nikomaru <nikomaru@nikomaru.dev>
 *
 * To the extent possible under law, the author(s) have dedicated all copyright and related and neighboring rights to this software to the public domain worldwide.This software is distributed without any warranty.
 *
 * You should have received a copy of the CC0 Public Domain Dedication along with this software.
 * If not, see <http://creativecommons.org/publicdomain/zero/1.0/>.
 */

package party.morino.moristagram.capture;

import java.net.URI;
import java.nio.file.Path;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import party.morino.moristagram.image.EncodedImage;
import party.morino.moristagram.shader.ShaderInfo;
import party.morino.moristagram.upload.Origin;

/**
 * 撮影 1 回の記録。描画スレッドだけが書き換える。
 * png から deadline までは READY になった後は変わらないので、変換のスレッドからも読める。
 */
final class Capture {
    final UUID id;
    final ShaderInfo shader;
    final long startedAt;

    @Nullable Path png;
    @Nullable Origin origin;
    @Nullable String token;
    /** トークンの期限。System.nanoTime() の値。 */
    long deadline;

    CaptureState state = CaptureState.WAITING;
    /** 最後に送信を始めたボタン。送信が終わったときに、何を出すかを決める。 */
    Destination destination = Destination.BROWSER;
    @Nullable EncodedImage image;
    @Nullable URI url;
    /** UPLOADED になった時刻。System.nanoTime() の値。 */
    long uploadedAt;
    @Nullable Reason reason;
    /** 処理中にサーバーから切断したか。 */
    boolean detached;

    Capture(UUID id, ShaderInfo shader, long startedAt) {
        this.id = id;
        this.shader = shader;
        this.startedAt = startedAt;
    }
}
