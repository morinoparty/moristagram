/*
 * Written in 2026 by Nikomaru <nikomaru@nikomaru.dev>
 *
 * To the extent possible under law, the author(s) have dedicated all copyright and related and neighboring rights to this software to the public domain worldwide.This software is distributed without any warranty.
 *
 * You should have received a copy of the CC0 Public Domain Dedication along with this software.
 * If not, see <http://creativecommons.org/publicdomain/zero/1.0/>.
 */

package party.morino.moristagram.gametest;

import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;

/** 下書きの作成だけに応答する、ローカルの moripath。 */
final class FakeMoripath implements AutoCloseable {
    /** 本番と同じく UUID にし、QR コードを本番に近い大きさにする。 */
    static final String ID = "0f1e2d3c-4b5a-4987-8695-a4b3c2d1e0f9";

    /** 受け取った本文。1 byte を 1 文字にしたもの。 */
    final List<String> bodies = new CopyOnWriteArrayList<>();
    final List<String> authorizations = new CopyOnWriteArrayList<>();
    /** 0 になるまで応答を返さない。 */
    volatile CountDownLatch gate = new CountDownLatch(0);

    private final HttpServer server;

    FakeMoripath() throws IOException {
        server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        server.createContext("/api/moristagram/drafts", exchange -> {
            try (exchange) {
                authorizations.add(exchange.getRequestHeaders().getFirst("Authorization"));
                bodies.add(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.ISO_8859_1));
                gate.await();
                byte[] response = ("{\"id\":\"" + ID + "\",\"url\":\"" + link() + "\"}").getBytes(StandardCharsets.UTF_8);
                exchange.sendResponseHeaders(201, response.length);
                exchange.getResponseBody().write(response);
            } catch (InterruptedException e) {
                throw new IOException(e);
            }
        });
        server.start();
    }

    String origin() {
        return "http://127.0.0.1:" + server.getAddress().getPort();
    }

    /** 下書きの作成に返す、投稿画面の URL。 */
    String link() {
        return origin() + "/moristagram/post?id=" + ID;
    }

    @Override
    public void close() {
        server.stop(0);
    }
}
