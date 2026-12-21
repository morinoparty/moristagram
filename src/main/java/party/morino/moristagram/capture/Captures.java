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
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Executor;
import java.util.function.BooleanSupplier;
import java.util.function.LongSupplier;
import java.util.function.Predicate;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import party.morino.moristagram.image.EncodedImage;
import party.morino.moristagram.shader.ShaderInfo;
import party.morino.moristagram.upload.Origin;

/**
 * 撮影の記録と、その状態の変化 (設計の 4.2)。
 *
 * <p>公開しているメソッドは、すべて描画スレッドから呼ぶ。
 * 変換と送信だけを worker で行い、結果は mainThread に渡して描画スレッドで反映する。
 */
public final class Captures {
    /** PNG を送信できる形に変換する。各回の変換の前に expired を確かめる。 */
    @FunctionalInterface
    public interface Converter {
        EncodedImage convert(Path png, BooleanSupplier expired) throws Exception;
    }

    /** 画像を送り、投稿画面の URL を返す。 */
    @FunctionalInterface
    public interface Uploader {
        URI upload(Origin origin, String token, EncodedImage image, ShaderInfo shader) throws Exception;
    }

    static final int MAX_CAPTURES = 20;
    static final Duration RESPONSE_TIMEOUT = Duration.ofSeconds(10);
    /** 変換が必要なときに、ボタンを押した時点で残っていなければならない時間。 */
    static final Duration MIN_TIME_TO_ENCODE = Duration.ofSeconds(180);
    /** 送信の後に、リンクや QR コードを出し直せる時間。moripath が下書きを消すまでの時間 (設計の 7.4) に合わせる。 */
    static final Duration DRAFT_LIFETIME = Duration.ofHours(24);

    private static final Logger LOG = LoggerFactory.getLogger(Captures.class);

    private final LongSupplier nanoTime;
    private final Executor worker;
    private final Executor mainThread;
    private final Converter converter;
    private final Uploader uploader;
    private final Predicate<Origin> allowedOrigin;
    private final CaptureView view;

    /** 古い順に並ぶ。 */
    private final Map<UUID, Capture> captures = new LinkedHashMap<>();
    /** 変換中か送信中の記録。全体で 1 件だけ。 */
    private @Nullable Capture processing;

    public Captures(
        LongSupplier nanoTime, Executor worker, Executor mainThread,
        Converter converter, Uploader uploader, Predicate<Origin> allowedOrigin, CaptureView view
    ) {
        this.nanoTime = nanoTime;
        this.worker = worker;
        this.mainThread = mainThread;
        this.converter = converter;
        this.uploader = uploader;
        this.allowedOrigin = allowedOrigin;
        this.view = view;
    }

    /** F2 が押された。 */
    public UUID begin(ShaderInfo shader) {
        Capture capture = new Capture(UUID.randomUUID(), shader, nanoTime.getAsLong());
        captures.put(capture.id, capture);
        Iterator<Capture> oldest = captures.values().iterator();
        while (captures.size() > MAX_CAPTURES) {
            if (oldest.next() != processing) {
                oldest.remove();
            }
        }
        return capture.id;
    }

    /**
     * PNG の保存が終わった。
     *
     * @param png 保存に失敗していれば null
     */
    public void saved(UUID captureId, @Nullable Path png) {
        Capture capture = waiting(captureId);
        if (capture == null) {
            return;
        }
        if (png == null) {
            fail(capture, Reason.SAVE_FAILED);
            return;
        }
        capture.png = png;
        becomeReady(capture);
    }

    /** 撮影トークンの応答が届いた。 */
    public void respond(TokenResponse response) {
        Capture capture = waiting(response.captureId());
        if (capture == null || capture.token != null) {
            return;
        }
        if (response.failure() != null) {
            fail(capture, response.failure());
            return;
        }
        Origin origin = Origin.parse(response.origin());
        if (origin == null || !allowedOrigin.test(origin)) {
            LOG.warn("The server sent a moripath origin that is not allowed: {}", response.origin());
            fail(capture, Reason.ORIGIN_NOT_ALLOWED);
            return;
        }
        capture.origin = origin;
        capture.token = response.token();
        capture.deadline = nanoTime.getAsLong() + Duration.ofSeconds(response.ttlSeconds()).toNanos();
        becomeReady(capture);
    }

    /** 毎 tick 呼ぶ。 */
    public void tick() {
        long now = nanoTime.getAsLong();
        for (Capture capture : captures.values()) {
            if (capture.state == CaptureState.WAITING && now - capture.startedAt >= RESPONSE_TIMEOUT.toNanos()) {
                fail(capture, capture.token == null ? Reason.NO_RESPONSE : Reason.SAVE_FAILED);
            }
        }
    }

    /**
     * チャットのボタンが押された。
     *
     * @param destination 押されたボタン。送信の後に、確認画面と QR コードのどちらを出すかが決まる
     */
    public void press(UUID captureId, Destination destination) {
        Capture capture = captures.get(captureId);
        if (capture == null) {
            view.showReason(Reason.UNKNOWN_CAPTURE);
            return;
        }
        switch (capture.state) {
            case WAITING, ENCODING, UPLOADING -> view.showBusy();
            case UPLOADED -> present(capture, destination);
            case EXPIRED, FAILED -> view.showReason(capture.reason);
            case READY -> start(capture, destination);
        }
    }

    /** サーバーから切断した。処理中の記録だけを残す。 */
    public void disconnect() {
        captures.values().removeIf(capture -> capture != processing);
        if (processing != null) {
            processing.detached = true;
        }
    }

    public boolean isEncoding() {
        return processing != null && processing.state == CaptureState.ENCODING;
    }

    private @Nullable Capture waiting(UUID captureId) {
        Capture capture = captures.get(captureId);
        return capture != null && capture.state == CaptureState.WAITING ? capture : null;
    }

    private void becomeReady(Capture capture) {
        if (capture.png != null && capture.token != null) {
            capture.state = CaptureState.READY;
            view.showPostButtons(capture.id);
        }
    }

    private void start(Capture capture, Destination destination) {
        if (processing != null) {
            view.showBusy();
            return;
        }
        EncodedImage image = capture.image;
        long remaining = remainingNanos(capture);
        if (image == null ? remaining < MIN_TIME_TO_ENCODE.toNanos() : remaining <= 0) {
            fail(capture, Reason.EXPIRED);
            return;
        }
        if (!Files.exists(capture.png)) {
            fail(capture, Reason.PNG_MISSING);
            return;
        }
        capture.state = image == null ? CaptureState.ENCODING : CaptureState.UPLOADING;
        capture.destination = destination;
        processing = capture;
        worker.execute(() -> process(capture, image));
    }

    /** worker で、変換 (済んでいなければ) と送信を続けて行う。 */
    private void process(Capture capture, @Nullable EncodedImage ready) {
        EncodedImage image = ready;
        try {
            if (image == null) {
                image = converter.convert(capture.png, () -> remainingNanos(capture) <= 0);
                EncodedImage encoded = image;
                mainThread.execute(() -> {
                    capture.image = encoded;
                    capture.state = CaptureState.UPLOADING;
                });
            }
            URI url = uploader.upload(capture.origin, capture.token, image, capture.shader);
            mainThread.execute(() -> finish(capture, url));
        } catch (CaptureException e) {
            mainThread.execute(() -> abort(capture, e.reason()));
        } catch (Throwable e) {
            // OutOfMemoryError なども含めて必ず終わらせる。処理中のまま残ると、次の投稿ができなくなる
            Reason reason = image == null ? Reason.CONVERSION_FAILED : Reason.UPLOAD_REJECTED;
            LOG.error("Failed to post a screenshot", e);
            mainThread.execute(() -> abort(capture, reason));
        }
    }

    private void finish(Capture capture, URI url) {
        processing = null;
        capture.state = CaptureState.UPLOADED;
        capture.url = url;
        capture.uploadedAt = nanoTime.getAsLong();
        capture.image = null;
        view.showLink(url);
        // 切断した後はワールドの外にいて HUD が描かれないので、スマホのボタンで始めた場合も確認画面を出す
        if (capture.destination == Destination.PHONE && !capture.detached) {
            view.showQrButtons(capture.id);
            view.showQr(url, capture.png);
        } else {
            view.confirmLink(url);
        }
    }

    /** 送信済みの記録のボタンが押された。送り直さずに、押されたボタンに合わせてリンクの確認画面か QR コードを出し直す。 */
    private void present(Capture capture, Destination destination) {
        if (nanoTime.getAsLong() - capture.uploadedAt >= DRAFT_LIFETIME.toNanos()) {
            fail(capture, Reason.DRAFT_EXPIRED);
            return;
        }
        switch (destination) {
            case BROWSER -> view.confirmLink(capture.url);
            case PHONE -> view.showQr(capture.url, capture.png);
        }
    }

    private void abort(Capture capture, Reason reason) {
        processing = null;
        fail(capture, reason);
    }

    private void fail(Capture capture, Reason reason) {
        capture.state = reason.nextState();
        capture.reason = reason;
        if (capture.state != CaptureState.READY) {
            capture.image = null;
        }
        if (capture.detached) {
            captures.remove(capture.id);
            view.showReasonAsToast(reason);
        } else if (!reason.isSilent()) {
            view.showReason(reason);
        }
    }

    private long remainingNanos(Capture capture) {
        return capture.deadline - nanoTime.getAsLong();
    }
}
