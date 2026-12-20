/*
 * Written in 2026 by Nikomaru <nikomaru@nikomaru.dev>
 *
 * To the extent possible under law, the author(s) have dedicated all copyright and related and neighboring rights to this software to the public domain worldwide.This software is distributed without any warranty.
 *
 * You should have received a copy of the CC0 Public Domain Dedication along with this software.
 * If not, see <http://creativecommons.org/publicdomain/zero/1.0/>.
 */

package party.morino.moristagram.upload;

import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import com.google.gson.JsonParser;
import com.google.gson.JsonPrimitive;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import party.morino.moristagram.capture.CaptureException;
import party.morino.moristagram.capture.Reason;
import party.morino.moristagram.image.EncodedImage;
import party.morino.moristagram.shader.ShaderInfo;

/** moripath に下書きを作る (設計の 4.6 と 6 章)。 */
public final class UploadClient {
    private static final String DRAFTS_PATH = "/api/moristagram/drafts";
    private static final int META_VERSION = 1;
    private static final Logger LOG = LoggerFactory.getLogger(UploadClient.class);

    private final String modVersion;
    private final String minecraftVersion;
    private final Duration timeout;
    /** n 回目の失敗から次の送信までの間隔。この数だけ再送する。 */
    private final List<Duration> retryDelays;
    // 平文の HTTP で送る HTTP/2 への切り替えの要求は、開発用のサーバー (Vite) が応答しない原因になるので、1.1 に固定する。
    // リダイレクトは既定で追わない。トークンを別の相手に送らないため、変えてはいけない
    private final HttpClient http = HttpClient.newBuilder().version(HttpClient.Version.HTTP_1_1).build();

    public UploadClient(String modVersion, String minecraftVersion) {
        this(modVersion, minecraftVersion, Duration.ofSeconds(30), List.of(Duration.ofSeconds(2), Duration.ofSeconds(5)));
    }

    UploadClient(String modVersion, String minecraftVersion, Duration timeout, List<Duration> retryDelays) {
        this.modVersion = modVersion;
        this.minecraftVersion = minecraftVersion;
        this.timeout = timeout;
        this.retryDelays = retryDelays;
    }

    /**
     * 送信が終わるまで待つ。
     *
     * @return 投稿画面の URL
     */
    public URI upload(Origin origin, String token, EncodedImage image, ShaderInfo shader)
        throws CaptureException, InterruptedException {
        String boundary = "moristagram-" + UUID.randomUUID();
        HttpRequest request = HttpRequest.newBuilder(origin.resolve(DRAFTS_PATH))
            .header("Authorization", "Bearer " + token)
            .header("Content-Type", "multipart/form-data; boundary=" + boundary)
            .POST(HttpRequest.BodyPublishers.ofByteArray(multipart(boundary, image.avif(), meta(image, shader))))
            .build();

        for (int attempt = 0; ; attempt++) {
            try {
                HttpResponse<String> response = send(request);
                if (response.statusCode() < 500) {
                    return readUrl(origin, response);
                }
                LOG.warn("moripath returned {}", describe(response));
            } catch (IOException e) {
                LOG.warn("Failed to connect to moripath", e);
            }
            if (attempt == retryDelays.size()) {
                throw new CaptureException(Reason.NETWORK_ERROR);
            }
            Thread.sleep(retryDelays.get(attempt));
        }
    }

    /** HttpRequest.timeout は応答の本文を待つ時間を含まないので、全体の時間をここで区切る。 */
    private HttpResponse<String> send(HttpRequest request) throws IOException, InterruptedException {
        CompletableFuture<HttpResponse<String>> response = http.sendAsync(request, HttpResponse.BodyHandlers.ofString());
        try {
            return response.get(timeout.toMillis(), TimeUnit.MILLISECONDS);
        } catch (TimeoutException e) {
            response.cancel(true);
            throw new IOException("No complete response within " + timeout, e);
        } catch (ExecutionException e) {
            throw new IOException(e.getCause());
        }
    }

    private static URI readUrl(Origin origin, HttpResponse<String> response) throws CaptureException {
        int status = response.statusCode();
        if (status == 200 || status == 201) {
            URI url = parseUrl(response.body());
            if (url == null || !origin.equals(Origin.of(url))) {
                LOG.warn("moripath returned a link that cannot be used: {}", url);
                throw new CaptureException(Reason.BAD_RESPONSE);
            }
            return url;
        }
        LOG.warn("moripath rejected the upload: {}", describe(response));
        if (status == 429) {
            throw new CaptureException(Reason.RATE_LIMITED);
        }
        boolean expired = status == 401 && "token_expired".equals(stringField(response.body(), "error"));
        throw new CaptureException(expired ? Reason.EXPIRED : Reason.UPLOAD_REJECTED);
    }

    private static @Nullable URI parseUrl(String body) {
        String url = stringField(body, "url");
        try {
            return url == null ? null : URI.create(url);
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    /** JSON でない、または文字列の項目が無ければ null を返す。 */
    private static @Nullable String stringField(String body, String name) {
        try {
            return JsonParser.parseString(body) instanceof JsonObject object && object.get(name) instanceof JsonPrimitive value
                ? value.getAsString()
                : null;
        } catch (JsonParseException e) {
            return null;
        }
    }

    private static String describe(HttpResponse<String> response) {
        return response.statusCode() + " " + stringField(response.body(), "error");
    }

    private String meta(EncodedImage image, ShaderInfo shader) {
        JsonObject shaderJson = new JsonObject();
        shaderJson.addProperty("state", shader.state());
        shaderJson.addProperty("pack", shader.pack());
        shaderJson.addProperty("profile", shader.profile());
        JsonObject client = new JsonObject();
        client.addProperty("mod", modVersion);
        client.addProperty("minecraft", minecraftVersion);
        JsonObject meta = new JsonObject();
        meta.addProperty("version", META_VERSION);
        meta.addProperty("width", image.width());
        meta.addProperty("height", image.height());
        meta.addProperty("blurhash", image.blurhash());
        meta.add("shader", shaderJson);
        meta.add("client", client);
        return meta.toString();
    }

    private static byte[] multipart(String boundary, byte[] avif, String meta) {
        ByteArrayOutputStream body = new ByteArrayOutputStream(avif.length + 1024);
        body.writeBytes(utf8("--" + boundary + "\r\n"
            + "Content-Disposition: form-data; name=\"image\"; filename=\"image.avif\"\r\n"
            + "Content-Type: image/avif\r\n\r\n"));
        body.writeBytes(avif);
        body.writeBytes(utf8("\r\n--" + boundary + "\r\n"
            + "Content-Disposition: form-data; name=\"meta\"\r\n\r\n"
            + meta
            + "\r\n--" + boundary + "--\r\n"));
        return body.toByteArray();
    }

    private static byte[] utf8(String text) {
        return text.getBytes(StandardCharsets.UTF_8);
    }
}
