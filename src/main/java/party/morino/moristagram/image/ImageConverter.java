/*
 * Written in 2026 by Nikomaru <nikomaru@nikomaru.dev>
 *
 * To the extent possible under law, the author(s) have dedicated all copyright and related and neighboring rights to this software to the public domain worldwide.This software is distributed without any warranty.
 *
 * You should have received a copy of the CC0 Public Domain Dedication along with this software.
 * If not, see <http://creativecommons.org/publicdomain/zero/1.0/>.
 */

package party.morino.moristagram.image;

import io.trbl.blurhash.BlurHash;
import java.io.IOException;
import java.nio.file.Path;
import java.util.function.BooleanSupplier;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import party.morino.moristagram.capture.CaptureException;
import party.morino.moristagram.capture.Reason;

/** スクリーンショットの PNG を、大きさの上限に収まる AVIF と blurhash にする (設計の 4.5)。 */
public final class ImageConverter {
    static final int MAX_BYTES = 490_000;
    /** これ以上の大きさで収まったら、より高い品質は探さない。 */
    static final int ENOUGH_BYTES = 400_000;
    static final int LONG_EDGE = 1920;
    static final int FALLBACK_LONG_EDGE = 1600;

    private static final int MIN_QUALITY = 30;
    private static final int MAX_QUALITY = 85;
    private static final int FIRST_QUALITY = 65;
    private static final int MAX_ENCODES = 4;
    /** moripath が受け付ける最小の辺の長さ。 */
    private static final int MIN_EDGE = 16;
    private static final int BLURHASH_LONG_EDGE = 64;
    private static final Logger LOG = LoggerFactory.getLogger(ImageConverter.class);

    private final AvifEncoder encoder;

    public ImageConverter(AvifEncoder encoder) {
        this.encoder = encoder;
    }

    /**
     * @param expired 各回の変換の前に確かめる。true なら変換をやめる
     */
    public EncodedImage convert(Path png, BooleanSupplier expired) throws IOException, CaptureException {
        PixelImage source = PixelImage.read(png);
        PixelImage image = fit(source, LONG_EDGE);
        byte[] avif = findBestQuality(image, expired);
        if (avif == null && image.longEdge() > FALLBACK_LONG_EDGE) {
            image = fit(source, FALLBACK_LONG_EDGE);
            avif = findBestQuality(image, expired);
        }
        if (avif == null) {
            throw new CaptureException(Reason.IMAGE_TOO_LARGE);
        }
        return new EncodedImage(avif, image.width(), image.height(), blurhash(image));
    }

    /** 上限に収まる最も高い品質の結果を返す。1 つも収まらなければ null。 */
    private byte @Nullable [] findBestQuality(PixelImage image, BooleanSupplier expired) throws IOException, CaptureException {
        int low = MIN_QUALITY;
        int high = MAX_QUALITY;
        int quality = FIRST_QUALITY;
        byte[] best = null;
        for (int i = 0; i < MAX_ENCODES; i++) {
            if (expired.getAsBoolean()) {
                throw new CaptureException(Reason.EXPIRED);
            }
            byte[] avif = encoder.encode(image, quality);
            LOG.debug("Encoded {}x{} at quality {}: {} bytes", image.width(), image.height(), quality, avif.length);
            if (avif.length > MAX_BYTES) {
                high = quality;
            } else {
                // 収まるたびに下限を上げるので、後から収まったものほど品質が高い
                best = avif;
                low = quality;
                if (avif.length >= ENOUGH_BYTES) {
                    break;
                }
            }
            quality = (low + high) / 2;
        }
        return best;
    }

    /** 長辺を longEdge 以下にし、幅と高さを偶数にする。拡大はしない。 */
    static PixelImage fit(PixelImage source, int longEdge) throws IOException {
        if (Math.min(source.width(), source.height()) < MIN_EDGE) {
            throw new IOException("Image is too small: " + source.width() + "x" + source.height());
        }
        if (source.longEdge() <= longEdge) {
            // 1 px だけの縮小は全体がぼけるので、端の 1 列か 1 行を落とす
            return source.crop(source.width() & ~1, source.height() & ~1);
        }
        double scale = (double) longEdge / source.longEdge();
        return source.shrink(roundToEven(source.width() * scale), roundToEven(source.height() * scale));
    }

    private static int roundToEven(double length) {
        return Math.max(1, (int) Math.round(length / 2)) * 2;
    }

    static String blurhash(PixelImage image) {
        PixelImage small = image;
        if (image.longEdge() > BLURHASH_LONG_EDGE) {
            double scale = (double) BLURHASH_LONG_EDGE / image.longEdge();
            small = image.shrink(
                Math.max(1, (int) Math.round(image.width() * scale)),
                Math.max(1, (int) Math.round(image.height() * scale)));
        }
        boolean portrait = image.height() > image.width();
        return BlurHash.encode(small.pixels(), small.width(), small.height(), portrait ? 3 : 4, portrait ? 4 : 3);
    }
}
