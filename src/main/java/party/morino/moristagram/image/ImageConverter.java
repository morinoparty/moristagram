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
    /** 1 つの大きさで変換する回数の上限。 */
    private static final int MAX_ENCODES = 4;
    /**
     * 品質を 1 上げたときの、大きさの対数の増え方。1080p のスクリーンショットの計測では、品質 75〜85 で 0.036〜0.065 だった。
     * 小さめに見積もると、予測は収まる側に外れやすい。
     */
    private static final double SIZE_SLOPE = 0.035;
    /** 予測で狙う大きさ。ENOUGH_BYTES と MAX_BYTES の対数の中点。 */
    private static final double TARGET_BYTES = Math.sqrt((double) ENOUGH_BYTES * MAX_BYTES);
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

    /**
     * 上限に収まる最も高い品質の結果を返す。1 つも収まらなければ null。
     *
     * <p>1080p のスクリーンショットは、ほとんどが最高の品質で収まるので、まず最高の品質で変換する。
     * 収まらなければ、その大きさから収まる品質を予測して 1 回変換し、その後は二分探索にする。
     */
    private byte @Nullable [] findBestQuality(PixelImage image, BooleanSupplier expired) throws IOException, CaptureException {
        // 収まった最も高い品質と、収まらなかった最も低い品質。次はこの間だけを試す
        int fits = MIN_QUALITY - 1;
        int overflows = MAX_QUALITY + 1;
        int quality = MAX_QUALITY;
        byte[] best = null;
        for (int i = 0; i < MAX_ENCODES; i++) {
            if (expired.getAsBoolean()) {
                throw new CaptureException(Reason.EXPIRED);
            }
            byte[] avif = encoder.encode(image, quality);
            LOG.debug("Encoded {}x{} at quality {}: {} bytes", image.width(), image.height(), quality, avif.length);
            if (avif.length > MAX_BYTES) {
                overflows = quality;
            } else {
                // 次に試す品質は、いつも収まったものより高いので、後から収まったものほど品質が高い
                best = avif;
                fits = quality;
                if (avif.length >= ENOUGH_BYTES) {
                    break;
                }
            }
            int lowest = Math.max(fits + 1, MIN_QUALITY);
            int highest = Math.min(overflows - 1, MAX_QUALITY);
            if (lowest > highest) {
                break;
            }
            int next = i == 0 ? predictQuality(quality, avif.length) : (lowest + highest + 1) / 2;
            quality = Math.clamp(next, lowest, highest);
        }
        return best;
    }

    /** 大きさの対数が品質に比例するとして、TARGET_BYTES になる品質を予測する。 */
    static int predictQuality(int quality, int bytes) {
        long predicted = Math.round(quality + (Math.log(TARGET_BYTES) - Math.log(bytes)) / SIZE_SLOPE);
        return (int) Math.clamp(predicted, MIN_QUALITY, MAX_QUALITY);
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
