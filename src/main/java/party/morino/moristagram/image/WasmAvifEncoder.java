/*
 * Written in 2026 by Nikomaru <nikomaru@nikomaru.dev>
 *
 * To the extent possible under law, the author(s) have dedicated all copyright and related and neighboring rights to this software to the public domain worldwide.This software is distributed without any warranty.
 *
 * You should have received a copy of the CC0 Public Domain Dedication along with this software.
 * If not, see <http://creativecommons.org/publicdomain/zero/1.0/>.
 */

package party.morino.moristagram.image;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.atomic.AtomicBoolean;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * jSquash の avif_enc.wasm (libavif 1.0.1、libaom 3.7.0) を、ビルド時に JVM のクラスへ変換したもので変換する。
 * 呼び出しごとに新しいインスタンスを使うので、失敗の影響が次に残らず、増えたメモリーも捨てられる。
 */
public final class WasmAvifEncoder implements AvifEncoder {
    /** colr ボックスの種類と、色情報の形式。この後に primaries、transfer、matrix が 16 bit ずつ続く。 */
    private static final String NCLX = "colrnclx";
    private static final int OBU_SEQUENCE_HEADER = 1;
    private static final int CP_BT709 = 1;
    private static final int CP_UNSPECIFIED = 2;
    private static final int TC_SRGB = 13;
    private static final int TC_UNSPECIFIED = 2;
    private static final int MC_BT601 = 6;

    private static final Logger LOG = LoggerFactory.getLogger(WasmAvifEncoder.class);
    /** 系列ヘッダーを直せなかったことは、毎回ではなく 1 度だけ記録する。 */
    private static final AtomicBoolean warnedSequenceHeader = new AtomicBoolean();

    @Override
    public byte[] encode(PixelImage image, int quality) throws IOException {
        byte[] avif = new AvifEncModule().encode(toRgba(image), image.width(), image.height(), quality);
        if (avif == null) {
            throw new IOException("libavif failed to encode a " + image.width() + "x" + image.height() + " image");
        }
        markAsSrgb(avif);
        return avif;
    }

    private static byte[] toRgba(PixelImage image) {
        int[] pixels = image.pixels();
        byte[] rgba = new byte[pixels.length * 4];
        for (int i = 0; i < pixels.length; i++) {
            rgba[i * 4] = (byte) (pixels[i] >> 16);
            rgba[i * 4 + 1] = (byte) (pixels[i] >> 8);
            rgba[i * 4 + 2] = (byte) pixels[i];
            // 不透明にすると、libavif はアルファを書き込まない
            rgba[i * 4 + 3] = (byte) 0xFF;
        }
        return rgba;
    }

    /**
     * この wasm は primaries と transfer を 2 (未指定) と書き込むので、sRGB を表す 1/13/6 に直す。
     * 色情報は colr ボックスと、mdat の中の AV1 の系列ヘッダーの 2 か所にある (av1C には OBU を入れていない)。
     * 系列ヘッダーが想定と違う形なら、そちらは変えずに残す。
     */
    static void markAsSrgb(byte[] avif) throws IOException {
        int index = new String(avif, StandardCharsets.ISO_8859_1).indexOf(NCLX);
        if (index < 0) {
            throw new IOException("The encoded AVIF has no nclx colour information");
        }
        byte[] srgb = {0, CP_BT709, 0, TC_SRGB, 0, MC_BT601};
        System.arraycopy(srgb, 0, avif, index + NCLX.length(), srgb.length);

        long primaries = colourPrimariesBit(avif);
        if (primaries < 0) {
            if (warnedSequenceHeader.compareAndSet(false, true)) {
                LOG.warn("The AV1 sequence header is not in the expected form, so only the colr box is marked as sRGB");
            }
            return;
        }
        writeBits(avif, primaries, 8, CP_BT709);
        writeBits(avif, primaries + 8, 8, TC_SRGB);
    }

    /** 系列ヘッダーの color_primaries の位置を、ファイルの先頭からの bit 数で返す。見つからないか、想定と違う形なら -1。 */
    private static long colourPrimariesBit(byte[] avif) {
        try {
            ByteBuffer buffer = ByteBuffer.wrap(avif);
            // 最上位のボックスをたどって mdat を探す
            int offset = 0;
            while (offset + 8 <= avif.length) {
                long size = Integer.toUnsignedLong(buffer.getInt(offset));
                int header = 8;
                if (size == 1) {
                    size = buffer.getLong(offset + 8);
                    header = 16;
                } else if (size == 0) {
                    size = avif.length - offset;
                }
                if (size < header || size > avif.length - offset) {
                    return -1;
                }
                if (new String(avif, offset + 4, 4, StandardCharsets.ISO_8859_1).equals("mdat")) {
                    return colourPrimariesBitInObus(avif, offset + header, offset + (int) size);
                }
                offset += (int) size;
            }
            return -1;
        } catch (IndexOutOfBoundsException e) {
            return -1;
        }
    }

    /** mdat の中身を OBU ごとにたどり、最初の系列ヘッダーを読む。 */
    private static long colourPrimariesBitInObus(byte[] data, int start, int end) {
        int offset = start;
        while (offset < end) {
            int header = data[offset] & 0xFF;
            boolean forbidden = (header & 0x80) != 0;
            int type = header >> 3 & 0xF;
            boolean extension = (header & 0x04) != 0;
            boolean hasSize = (header & 0x02) != 0;
            // AVIF の OBU は、どれも大きさを持つ (Low Overhead Bitstream Format)
            if (forbidden || !hasSize) {
                return -1;
            }
            offset += extension ? 2 : 1;
            long size = 0;
            for (int i = 0; ; i++) {
                if (i == 8 || offset >= end) {
                    return -1;
                }
                int value = data[offset++] & 0xFF;
                size |= (long) (value & 0x7F) << (7 * i);
                if ((value & 0x80) == 0) {
                    break;
                }
            }
            if (size > end - offset) {
                return -1;
            }
            if (type == OBU_SEQUENCE_HEADER) {
                return colourPrimariesBitInSequenceHeader(new Bits(data, offset, offset + (int) size));
            }
            offset += (int) size;
        }
        return -1;
    }

    /**
     * sequence_header_obu() を、AV1 の仕様 5.5 のとおりに読む。
     * libavif は静止画を reduced_still_picture_header で書くので、その形だけを受け付ける。
     */
    private static long colourPrimariesBitInSequenceHeader(Bits bits) {
        // seq_profile が 0 (4:2:0)、still_picture と reduced_still_picture_header が 1
        if (bits.read(3) != 0 || bits.read(1) != 1 || bits.read(1) != 1) {
            return -1;
        }
        bits.skip(5); // seq_level_idx[0]
        int widthBits = bits.read(4) + 1;
        int heightBits = bits.read(4) + 1;
        bits.skip(widthBits + heightBits); // max_frame_width_minus_1、max_frame_height_minus_1
        // use_128x128_superblock、enable_filter_intra、enable_intra_edge_filter、enable_superres、enable_cdef、enable_restoration
        bits.skip(6);
        // color_config()。high_bitdepth の次の mono_chrome が 0 で、color_description_present_flag が 1
        bits.skip(1);
        if (bits.read(1) != 0 || bits.read(1) != 1) {
            return -1;
        }
        long primariesBit = bits.position();
        int primaries = bits.read(8);
        int transfer = bits.read(8);
        int matrix = bits.read(8);
        // 1/13 に書き換えても、後ろの構文は変わらない。matrix が 0 (identity) だと color_range が省かれるので、6 に限る
        boolean expected = primaries == CP_UNSPECIFIED && transfer == TC_UNSPECIFIED || primaries == CP_BT709 && transfer == TC_SRGB;
        if (!expected || matrix != MC_BT601) {
            return -1;
        }
        // color_range、chroma_sample_position (2 bit)、separate_uv_delta_q、film_grain_params_present
        bits.skip(5);
        // trailing_bits()。ここまでの読み方が正しければ、1 の後は OBU の終わりまで 0 が続く
        if (bits.read(1) != 1) {
            return -1;
        }
        while (bits.remaining() > 0) {
            if (bits.read(1) != 0) {
                return -1;
            }
        }
        return primariesBit;
    }

    private static void writeBits(byte[] data, long position, int count, int value) {
        for (int i = 0; i < count; i++) {
            long bit = position + i;
            int mask = 0x80 >> (int) (bit & 7);
            if ((value >> (count - 1 - i) & 1) != 0) {
                data[(int) (bit >> 3)] |= (byte) mask;
            } else {
                data[(int) (bit >> 3)] &= (byte) ~mask;
            }
        }
    }

    /** AV1 の f(n)。上位の bit から読む。 */
    private static final class Bits {
        private final byte[] data;
        private final long end;
        private long position;

        Bits(byte[] data, int start, int end) {
            this.data = data;
            this.position = start * 8L;
            this.end = end * 8L;
        }

        int read(int count) {
            int value = 0;
            for (int i = 0; i < count; i++) {
                checkRemaining(1);
                value = value << 1 | (data[(int) (position >> 3)] >> (7 - (int) (position & 7))) & 1;
                position++;
            }
            return value;
        }

        void skip(int count) {
            checkRemaining(count);
            position += count;
        }

        long position() {
            return position;
        }

        long remaining() {
            return end - position;
        }

        private void checkRemaining(int count) {
            if (count > remaining()) {
                throw new IndexOutOfBoundsException("The sequence header ends early");
            }
        }
    }
}
