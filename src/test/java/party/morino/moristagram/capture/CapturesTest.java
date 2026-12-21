/*
 * Written in 2026 by Nikomaru <nikomaru@nikomaru.dev>
 *
 * To the extent possible under law, the author(s) have dedicated all copyright and related and neighboring rights to this software to the public domain worldwide.This software is distributed without any warranty.
 *
 * You should have received a copy of the CC0 Public Domain Dedication along with this software.
 * If not, see <http://creativecommons.org/publicdomain/zero/1.0/>.
 */

package party.morino.moristagram.capture;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import party.morino.moristagram.image.EncodedImage;
import party.morino.moristagram.shader.ShaderInfo;

class CapturesTest {
    private static final String ORIGIN = "https://moripath.morinoparty.workers.dev";
    private static final URI LINK = URI.create(ORIGIN + "/moristagram/post?id=1");
    private static final EncodedImage IMAGE = new EncodedImage(new byte[1], 1920, 1080, "hash");

    @TempDir
    Path directory;

    private long now = Long.MAX_VALUE - 1_000; // nanoTime は途中で桁あふれしてもよい
    private final Deque<Runnable> work = new ArrayDeque<>();
    private final List<String> shown = new ArrayList<>();
    private Path png;
    private int conversions;
    private int uploads;
    private Captures.Converter converter = (file, expired) -> IMAGE;
    private Captures.Uploader uploader = (origin, token, image, shader) -> LINK;

    // 描画スレッドへの受け渡しはすぐに行う。変換と送信は runWork を呼ぶまで始まらない
    private final Captures captures = new Captures(
        () -> now, work::add, Runnable::run,
        (file, expired) -> {
            conversions++;
            return converter.convert(file, expired);
        },
        (origin, token, image, shader) -> {
            uploads++;
            return uploader.upload(origin, token, image, shader);
        },
        origin -> origin.isAllowed(null),
        new CaptureView() {
            @Override
            public void showPostButtons(UUID captureId) {
                shown.add("button");
            }

            @Override
            public void showReason(Reason reason) {
                shown.add("chat " + reason);
            }

            @Override
            public void showReasonAsToast(Reason reason) {
                shown.add("toast " + reason);
            }

            @Override
            public void showBusy() {
                shown.add("busy");
            }

            @Override
            public void showLink(URI url) {
                shown.add("link");
            }

            @Override
            public void confirmLink(URI url) {
                shown.add("confirm");
            }

            @Override
            public void showQrButtons(UUID captureId) {
                shown.add("qr buttons");
            }

            @Override
            public void showQr(URI url, Path file) {
                assertEquals(LINK, url);
                assertEquals(png, file);
                shown.add("qr");
            }
        });

    @BeforeEach
    void createPng() throws IOException {
        png = Files.createFile(directory.resolve("screenshot.png"));
    }

    private void pass(Duration duration) {
        now += duration.toNanos();
    }

    private void runWork() {
        while (!work.isEmpty()) {
            work.remove().run();
        }
    }

    /** 前回から後に表示されたもの。 */
    private List<String> takeShown() {
        List<String> result = List.copyOf(shown);
        shown.clear();
        return result;
    }

    private static TokenResponse success(UUID id, int ttlSeconds) {
        return new TokenResponse(id, null, ttlSeconds, ORIGIN, "aa.bb.cc");
    }

    private UUID ready(int ttlSeconds) {
        UUID id = captures.begin(ShaderInfo.OFF);
        captures.saved(id, png);
        captures.respond(success(id, ttlSeconds));
        assertEquals(List.of("button"), takeShown());
        return id;
    }

    private List<String> press(UUID id) {
        return press(id, Destination.BROWSER);
    }

    private List<String> press(UUID id, Destination destination) {
        captures.press(id, destination);
        return takeShown();
    }

    @Test
    @DisplayName("The button appears once both the PNG and the token are there")
    void becomesReady() {
        UUID id = captures.begin(ShaderInfo.OFF);
        captures.respond(success(id, 900));
        assertEquals(List.of(), takeShown());
        captures.saved(id, png);
        assertEquals(List.of("button"), takeShown());
        // 2 回目の応答と、知らない captureId の応答は無視する
        captures.respond(success(id, 900));
        captures.respond(success(UUID.randomUUID(), 900));
        pass(Duration.ofMinutes(1));
        captures.tick();
        assertEquals(List.of(), takeShown());
    }

    @Test
    @DisplayName("No response within 10 seconds fails silently")
    void responseTimeout() {
        UUID id = captures.begin(ShaderInfo.OFF);
        captures.saved(id, png);
        pass(Duration.ofSeconds(10).minusNanos(1));
        captures.tick();
        assertEquals(List.of("busy"), press(id));
        pass(Duration.ofNanos(1));
        captures.tick();
        assertEquals(List.of(), takeShown());
        captures.respond(success(id, 900));
        assertEquals(List.of("chat NO_RESPONSE"), press(id));
    }

    @Test
    @DisplayName("A PNG that is not saved fails with a reason")
    void saveFails() {
        captures.saved(captures.begin(ShaderInfo.OFF), null);
        assertEquals(List.of("chat SAVE_FAILED"), takeShown());

        captures.respond(success(captures.begin(ShaderInfo.OFF), 900));
        pass(Duration.ofSeconds(10));
        captures.tick();
        assertEquals(List.of("chat SAVE_FAILED"), takeShown());
    }

    @ParameterizedTest
    @DisplayName("Failed responses show the reason, except for the missing permission")
    @EnumSource(names = {"TOO_MANY_REQUESTS", "NO_PERMISSION", "VERSION_MISMATCH", "SERVER_ERROR"})
    void failedResponse(Reason reason) {
        captures.respond(TokenResponse.failure(captures.begin(ShaderInfo.OFF), reason));
        assertEquals(reason == Reason.NO_PERMISSION ? List.of() : List.of("chat " + reason), takeShown());
    }

    @Test
    @DisplayName("An origin that is not allowed fails before anything is sent")
    void originNotAllowed() {
        UUID id = captures.begin(ShaderInfo.OFF);
        captures.saved(id, png);
        captures.respond(new TokenResponse(id, null, 900, "https://evil.example", "aa.bb.cc"));
        assertEquals(List.of("chat ORIGIN_NOT_ALLOWED"), takeShown());
        assertEquals(List.of("chat ORIGIN_NOT_ALLOWED"), press(id));
        assertTrue(work.isEmpty());
    }

    @Test
    @DisplayName("A successful post shows the link, and again when pressed later")
    void posts() {
        UUID id = ready(900);
        assertEquals(List.of(), press(id));
        assertTrue(captures.isEncoding());
        runWork();
        assertFalse(captures.isEncoding());
        assertEquals(List.of("link", "confirm"), takeShown());
        assertEquals(List.of("confirm"), press(id));
        assertEquals(1, uploads);
    }

    @Test
    @DisplayName("180 seconds must remain when the image is not converted yet")
    void expiresBeforeEncoding() {
        UUID enough = ready(900);
        pass(Duration.ofSeconds(720));
        assertEquals(List.of(), press(enough));
        runWork();
        assertEquals(List.of("link", "confirm"), takeShown());

        UUID late = ready(900);
        pass(Duration.ofSeconds(720).plusNanos(1));
        assertEquals(List.of("chat EXPIRED"), press(late));
        assertEquals(List.of("chat EXPIRED"), press(late));
        assertEquals(1, conversions);
    }

    @Test
    @DisplayName("The converter is told when the token has expired")
    void expiresWhileEncoding() {
        converter = (file, expired) -> {
            assertFalse(expired.getAsBoolean());
            pass(Duration.ofSeconds(900));
            assertTrue(expired.getAsBoolean());
            throw new CaptureException(Reason.EXPIRED);
        };
        UUID id = ready(900);
        press(id);
        runWork();
        assertEquals(List.of("chat EXPIRED"), takeShown());
        assertEquals(0, uploads);
    }

    @Test
    @DisplayName("The image is sent even when the token expired during the last encode")
    void sendsAfterLastEncode() {
        converter = (file, expired) -> {
            pass(Duration.ofSeconds(901));
            return IMAGE;
        };
        press(ready(900));
        runWork();
        assertEquals(List.of("link", "confirm"), takeShown());
    }

    @ParameterizedTest
    @DisplayName("Network errors and 429 allow another press without converting again")
    @EnumSource(names = {"NETWORK_ERROR", "RATE_LIMITED"})
    void retriesByHand(Reason reason) {
        uploader = (origin, token, image, shader) -> {
            throw new CaptureException(reason);
        };
        UUID id = ready(900);
        press(id);
        runWork();
        assertEquals(List.of("chat " + reason), takeShown());

        // 変換済みなら、残り時間が 0 になるまで押せる
        pass(Duration.ofSeconds(900).minusNanos(1));
        press(id);
        assertFalse(captures.isEncoding());
        runWork();
        assertEquals(List.of("chat " + reason), takeShown());
        assertEquals(1, conversions);
        assertEquals(2, uploads);

        pass(Duration.ofNanos(1));
        assertEquals(List.of("chat EXPIRED"), press(id));
    }

    @ParameterizedTest
    @DisplayName("Other upload errors are final")
    @EnumSource(names = {"EXPIRED", "UPLOAD_REJECTED", "BAD_RESPONSE"})
    void finalErrors(Reason reason) {
        uploader = (origin, token, image, shader) -> {
            throw new CaptureException(reason);
        };
        UUID id = ready(900);
        press(id);
        runWork();
        assertEquals(List.of("chat " + reason), takeShown());
        assertEquals(List.of("chat " + reason), press(id));
        assertTrue(work.isEmpty());
    }

    @Test
    @DisplayName("Unexpected errors do not block later posts")
    void unexpectedErrors() {
        converter = (file, expired) -> {
            throw new OutOfMemoryError("test");
        };
        press(ready(900));
        runWork();
        assertEquals(List.of("chat CONVERSION_FAILED"), takeShown());

        converter = (file, expired) -> IMAGE;
        press(ready(900));
        runWork();
        assertEquals(List.of("link", "confirm"), takeShown());
    }

    @Test
    @DisplayName("A deleted PNG fails when the button is pressed")
    void missingPng() throws IOException {
        UUID id = ready(900);
        Files.delete(png);
        assertEquals(List.of("chat PNG_MISSING"), press(id));
        assertTrue(work.isEmpty());
    }

    @Test
    @DisplayName("Only one capture is processed at a time")
    void oneAtATime() {
        UUID first = ready(900);
        UUID second = ready(900);
        press(first);
        assertEquals(List.of("busy"), press(second));
        assertEquals(List.of("busy"), press(first));
        runWork();
        takeShown();
        assertEquals(List.of(), press(second));
        runWork();
        assertEquals(List.of("link", "confirm"), takeShown());
    }

    @Test
    @DisplayName("The oldest captures are dropped, but not the one being processed")
    void dropsOldest() {
        UUID processing = ready(900);
        UUID oldest = ready(900);
        UUID next = ready(900);
        press(processing);
        for (int i = 3; i < Captures.MAX_CAPTURES; i++) {
            ready(900);
        }
        assertEquals(List.of("busy"), press(oldest));
        ready(900);
        assertEquals(List.of("chat UNKNOWN_CAPTURE"), press(oldest));
        assertEquals(List.of("busy"), press(next));
        runWork();
        assertEquals(List.of("link", "confirm"), takeShown());
    }

    @Test
    @DisplayName("Disconnecting drops everything but the capture being processed")
    void disconnects() {
        UUID processing = ready(900);
        UUID idle = ready(900);
        press(processing);
        captures.disconnect();
        assertEquals(List.of("chat UNKNOWN_CAPTURE"), press(idle));
        runWork();
        assertEquals(List.of("link", "confirm"), takeShown());
    }

    @Test
    @DisplayName("The phone button posts the same way and then shows the QR code instead of the confirm screen")
    void postsForPhone() {
        UUID id = ready(900);
        assertEquals(List.of(), press(id, Destination.PHONE));
        assertTrue(captures.isEncoding());
        runWork();
        assertEquals(List.of("link", "qr buttons", "qr"), takeShown());
        // 2 回目からは送り直さず、押したボタンに合わせて出し直す
        assertEquals(List.of("qr"), press(id, Destination.PHONE));
        assertEquals(List.of("confirm"), press(id, Destination.BROWSER));
        assertEquals(List.of("qr"), press(id, Destination.PHONE));
        assertEquals(1, conversions);
        assertEquals(1, uploads);
    }

    @Test
    @DisplayName("After a post from the PC button, the phone button shows the QR code without sending again")
    void phoneAfterBrowser() {
        UUID id = ready(900);
        press(id);
        runWork();
        assertEquals(List.of("link", "confirm"), takeShown());
        assertEquals(List.of("qr"), press(id, Destination.PHONE));
        assertEquals(1, uploads);
    }

    @ParameterizedTest
    @DisplayName("The link and the QR code can be shown again for 24 hours after the upload")
    @EnumSource(Destination.class)
    void draftLifetime(Destination destination) {
        UUID id = ready(900);
        press(id, destination);
        runWork();
        takeShown();
        // 撮影トークンの期限は関係なく、送信した時刻から数える
        pass(Captures.DRAFT_LIFETIME.minusNanos(1));
        assertEquals(List.of(destination == Destination.PHONE ? "qr" : "confirm"), press(id, destination));
        pass(Duration.ofNanos(1));
        assertEquals(List.of("chat DRAFT_EXPIRED"), press(id, Destination.PHONE));
        assertEquals(List.of("chat DRAFT_EXPIRED"), press(id, Destination.BROWSER));
        assertEquals(1, uploads);
    }

    @Test
    @DisplayName("After a retryable failure, the button pressed next decides what is shown")
    void retryWithOtherButton() {
        uploader = (origin, token, image, shader) -> {
            throw new CaptureException(Reason.NETWORK_ERROR);
        };
        UUID id = ready(900);
        press(id, Destination.PHONE);
        runWork();
        assertEquals(List.of("chat NETWORK_ERROR"), takeShown());

        uploader = (origin, token, image, shader) -> LINK;
        press(id, Destination.BROWSER);
        runWork();
        assertEquals(List.of("link", "confirm"), takeShown());
        assertEquals(1, conversions);
    }

    @Test
    @DisplayName("The phone button also waits for the capture being processed")
    void phoneOneAtATime() {
        UUID first = ready(900);
        UUID second = ready(900);
        press(first, Destination.PHONE);
        assertEquals(List.of("busy"), press(second, Destination.PHONE));
        assertEquals(List.of("busy"), press(first, Destination.BROWSER));
        runWork();
        assertEquals(List.of("link", "qr buttons", "qr"), takeShown());
    }

    @Test
    @DisplayName("A phone upload that finishes after disconnecting shows the confirm screen, because the HUD is not drawn")
    void phoneAfterDisconnect() {
        UUID id = ready(900);
        press(id, Destination.PHONE);
        captures.disconnect();
        runWork();
        assertEquals(List.of("link", "confirm"), takeShown());
    }

    @ParameterizedTest
    @DisplayName("A failure after disconnecting is a toast, and the capture is dropped")
    @EnumSource(names = {"NETWORK_ERROR", "UPLOAD_REJECTED"})
    void failsAfterDisconnect(Reason reason) {
        uploader = (origin, token, image, shader) -> {
            throw new CaptureException(reason);
        };
        UUID id = ready(900);
        press(id);
        captures.disconnect();
        runWork();
        assertEquals(List.of("toast " + reason), takeShown());
        assertEquals(List.of("chat UNKNOWN_CAPTURE"), press(id));
    }
}
