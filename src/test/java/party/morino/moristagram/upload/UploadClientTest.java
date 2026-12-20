/*
 * Written in 2026 by Nikomaru <nikomaru@nikomaru.dev>
 *
 * To the extent possible under law, the author(s) have dedicated all copyright and related and neighboring rights to this software to the public domain worldwide.This software is distributed without any warranty.
 *
 * You should have received a copy of the CC0 Public Domain Dedication along with this software.
 * If not, see <http://creativecommons.org/publicdomain/zero/1.0/>.
 */

package party.morino.moristagram.upload;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.JsonParser;
import com.sun.net.httpserver.Headers;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Deque;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import party.morino.moristagram.capture.CaptureException;
import party.morino.moristagram.capture.Reason;
import party.morino.moristagram.image.EncodedImage;
import party.morino.moristagram.shader.ShaderInfo;

class UploadClientTest {
    private static final String TOKEN = "aa.bb.cc";
    private static final EncodedImage IMAGE = new EncodedImage(new byte[] {0, 13, 10, -1, 13, 10, 45, 45}, 1920, 1080, "hash");

    private record Request(String method, String path, Headers headers, byte[] body, long nanoTime) {
    }

    /** 1 回の要求への応答。 */
    @FunctionalInterface
    private interface Reply {
        void send(HttpExchange exchange) throws Exception;
    }

    private final List<Request> requests = Collections.synchronizedList(new ArrayList<>());
    private final Deque<Reply> replies = new ArrayDeque<>();
    private final ExecutorService executor = Executors.newCachedThreadPool();
    private HttpServer server;
    private Origin origin;

    @BeforeEach
    void start() throws IOException {
        server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        server.setExecutor(executor);
        server.createContext("/", exchange -> {
            try (exchange) {
                requests.add(new Request(exchange.getRequestMethod(), exchange.getRequestURI().toString(),
                    exchange.getRequestHeaders(), exchange.getRequestBody().readAllBytes(), System.nanoTime()));
                replies.remove().send(exchange);
            } catch (Exception e) {
                throw new IOException(e);
            }
        });
        server.start();
        origin = Origin.parse("http://127.0.0.1:" + server.getAddress().getPort());
    }

    @AfterEach
    void stop() {
        server.stop(0);
        executor.shutdownNow();
    }

    private static Reply json(int status, String body) {
        return exchange -> {
            byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(status, bytes.length);
            exchange.getResponseBody().write(bytes);
        };
    }

    private Reply success(int status) {
        return json(status, "{\"id\":\"1\",\"url\":\"" + origin.resolve("/moristagram/post?id=1") + "\"}");
    }

    private URI upload(ShaderInfo shader) throws Exception {
        List<Duration> delays = List.of(Duration.ofMillis(50), Duration.ofMillis(150));
        return new UploadClient("0.1.0", "26.3", Duration.ofMillis(500), delays).upload(origin, TOKEN, IMAGE, shader);
    }

    private Reason uploadFails() {
        return assertThrows(CaptureException.class, () -> upload(ShaderInfo.OFF)).reason();
    }

    @Test
    @DisplayName("The request follows the contract")
    void request() throws Exception {
        replies.add(success(201));
        URI url = upload(new ShaderInfo("on", "パック", null));
        assertEquals(origin.resolve("/moristagram/post?id=1"), url);

        Request request = requests.getFirst();
        assertEquals("POST", request.method());
        assertEquals("/api/moristagram/drafts", request.path());
        assertEquals("Bearer " + TOKEN, request.headers().getFirst("Authorization"));
        assertEquals(request.body().length, Integer.parseInt(request.headers().getFirst("Content-Length")));

        String contentType = request.headers().getFirst("Content-Type");
        assertTrue(contentType.startsWith("multipart/form-data; boundary="));
        String delimiter = "--" + contentType.substring(contentType.indexOf('=') + 1);
        // byte 列を 1 対 1 で文字にして、区切りごとに分ける
        String[] parts = new String(request.body(), StandardCharsets.ISO_8859_1).split(delimiter, -1);
        assertEquals(4, parts.length);
        assertEquals("", parts[0]);
        assertEquals("--\r\n", parts[3]);

        assertEquals("\r\nContent-Disposition: form-data; name=\"image\"; filename=\"image.avif\"\r\nContent-Type: image/avif",
            parts[1].substring(0, parts[1].indexOf("\r\n\r\n")));
        assertArrayEquals(IMAGE.avif(), content(parts[1]));

        assertEquals("\r\nContent-Disposition: form-data; name=\"meta\"", parts[2].substring(0, parts[2].indexOf("\r\n\r\n")));
        assertEquals(
            JsonParser.parseString("""
                {"version": 1, "width": 1920, "height": 1080, "blurhash": "hash",
                 "shader": {"state": "on", "pack": "パック", "profile": null},
                 "client": {"mod": "0.1.0", "minecraft": "26.3"}}
                """),
            JsonParser.parseString(new String(content(parts[2]), StandardCharsets.UTF_8)));
    }

    private static byte[] content(String part) {
        return part.substring(part.indexOf("\r\n\r\n") + 4, part.length() - 2).getBytes(StandardCharsets.ISO_8859_1);
    }

    @Test
    @DisplayName("200 is a success too")
    void alreadyCreated() throws Exception {
        replies.add(success(200));
        assertEquals(origin.resolve("/moristagram/post?id=1"), upload(ShaderInfo.OFF));
    }

    @Test
    @DisplayName("5xx is retried with the same token and body after each delay")
    void retriesServerErrors() throws Exception {
        replies.addAll(List.of(json(500, "{\"error\":\"internal_error\"}"), json(503, "<html>"), success(201)));
        upload(ShaderInfo.OFF);

        assertEquals(3, requests.size());
        for (Request request : requests) {
            assertEquals("Bearer " + TOKEN, request.headers().getFirst("Authorization"));
            assertArrayEquals(requests.getFirst().body(), request.body());
        }
        assertTrue(requests.get(1).nanoTime() - requests.get(0).nanoTime() >= Duration.ofMillis(50).toNanos());
        assertTrue(requests.get(2).nanoTime() - requests.get(1).nanoTime() >= Duration.ofMillis(150).toNanos());
    }

    @Test
    @DisplayName("A dropped connection and a response that never ends are retried")
    void retriesNetworkErrors() throws Exception {
        replies.add(HttpExchange::close);
        // ヘッダーと本文の一部だけを送って止まる
        replies.add(exchange -> {
            exchange.sendResponseHeaders(201, 100);
            exchange.getResponseBody().write('{');
            exchange.getResponseBody().flush();
            Thread.sleep(5_000);
        });
        replies.add(success(201));
        upload(ShaderInfo.OFF);
        assertEquals(3, requests.size());
    }

    @Test
    @DisplayName("The upload is given up after three failures")
    void givesUp() {
        Reply error = json(500, "");
        replies.addAll(List.of(error, error, error, success(201)));
        assertEquals(Reason.NETWORK_ERROR, uploadFails());
        assertEquals(3, requests.size());
    }

    @Test
    @DisplayName("A refused connection is a network error")
    void refusedConnection() {
        server.stop(0);
        assertEquals(Reason.NETWORK_ERROR, uploadFails());
    }

    @ParameterizedTest
    @DisplayName("4xx is not retried")
    @CsvSource({
        "401, token_expired, EXPIRED",
        "401, invalid_token, UPLOAD_REJECTED",
        "400, invalid_request, UPLOAD_REJECTED",
        "400, token_expired, UPLOAD_REJECTED",
        "409, draft_discarded, UPLOAD_REJECTED",
        "413, payload_too_large, UPLOAD_REJECTED",
        "429, rate_limited, RATE_LIMITED",
    })
    void clientErrors(int status, String error, Reason reason) {
        replies.add(json(status, "{\"error\":\"" + error + "\"}"));
        assertEquals(reason, uploadFails());
        assertEquals(1, requests.size());
    }

    @Test
    @DisplayName("Redirects are not followed")
    void redirect() {
        replies.add(exchange -> {
            exchange.getResponseHeaders().set("Location", "/elsewhere");
            exchange.sendResponseHeaders(307, -1);
        });
        assertEquals(Reason.UPLOAD_REJECTED, uploadFails());
        assertEquals(1, requests.size());
    }

    @ParameterizedTest
    @DisplayName("A success without a usable link is rejected")
    @CsvSource(delimiter = '|', value = {
        "{\"id\":\"1\",\"url\":\"https://evil.example/moristagram/post?id=1\"}",
        "{\"id\":\"1\",\"url\":\"http://127.0.0.1:1/moristagram/post?id=1\"}",
        "{\"id\":\"1\",\"url\":\"/moristagram/post?id=1\"}",
        "{\"id\":\"1\",\"url\":\"not a url\"}",
        "{\"id\":\"1\",\"url\":null}",
        "{\"id\":\"1\"}",
        "[]",
        "<html>",
    })
    void badLinks(String body) {
        replies.add(json(201, body));
        assertEquals(Reason.BAD_RESPONSE, uploadFails());
    }
}
