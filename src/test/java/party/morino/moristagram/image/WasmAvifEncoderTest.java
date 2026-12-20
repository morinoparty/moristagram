/*
 * Written in 2026 by Nikomaru <nikomaru@nikomaru.dev>
 *
 * To the extent possible under law, the author(s) have dedicated all copyright and related and neighboring rights to this software to the public domain worldwide.This software is distributed without any warranty.
 *
 * You should have received a copy of the CC0 Public Domain Dedication along with this software.
 * If not, see <http://creativecommons.org/publicdomain/zero/1.0/>.
 */

package party.morino.moristagram.image;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Random;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class WasmAvifEncoderTest {
    private static final int WIDTH = 322;
    private static final int HEIGHT = 182;
    private static byte[] avif;

    @BeforeAll
    static void encode() throws IOException {
        avif = new WasmAvifEncoder().encode(testImage(), 65);
        // avifdec で確かめられるように残す (build/tmp/test)
        Files.write(Path.of("encoder-test.avif"), avif);
    }

    /** 左右で色が違い、ノイズの乗った画像。 */
    private static PixelImage testImage() {
        Random random = new Random(1);
        int[] pixels = new int[WIDTH * HEIGHT];
        for (int i = 0; i < pixels.length; i++) {
            int noise = random.nextInt(64);
            // アルファは 0 にして、無視されることも確かめる
            pixels[i] = i % WIDTH < WIDTH / 2 ? 0xD02000 + noise : 0x0020D0 + (noise << 8);
        }
        return new PixelImage(WIDTH, HEIGHT, pixels);
    }

    /** 最初に現れるボックスの中身。 */
    private static ByteBuffer box(String type) {
        int index = latin1().indexOf(type);
        assertTrue(index > 0, type + " box is missing");
        return ByteBuffer.wrap(avif, index + 4, avif.length - index - 4).slice();
    }

    private static String latin1() {
        return new String(avif, StandardCharsets.ISO_8859_1);
    }

    /** mdat の中の OBU 1 つ。start と end は中身の範囲。 */
    private record Obu(int type, int start, int end) {
    }

    /** 最上位の mdat ボックスを探し、その中の OBU を順に読む。 */
    private static List<Obu> obus(byte[] file) {
        ByteBuffer buffer = ByteBuffer.wrap(file);
        int offset = 0;
        while (!new String(file, offset + 4, 4, StandardCharsets.ISO_8859_1).equals("mdat")) {
            offset += buffer.getInt(offset);
        }
        int end = offset + buffer.getInt(offset);
        List<Obu> obus = new ArrayList<>();
        for (int position = offset + 8; position < end; ) {
            int header = file[position++] & 0xFF;
            assertEquals(0b10, header & 0b111, "an OBU without a size or with an extension");
            int size = 0;
            for (int shift = 0; ; shift += 7) {
                int value = file[position++] & 0xFF;
                size |= (value & 0x7F) << shift;
                if (value < 0x80) {
                    break;
                }
            }
            obus.add(new Obu(header >> 3, position, position + size));
            position += size;
        }
        assertEquals(end, obus.getLast().end());
        return obus;
    }

    /** 系列ヘッダーから読んだ値。primariesBit はファイルの先頭からの bit 数。 */
    private record SequenceHeader(int start, long primariesBit, int width, int height, int primaries, int transfer, int matrix, int colorRange) {
    }

    /** AV1 の仕様 5.5 の sequence_header_obu() を、reduced_still_picture_header の形として読む。 */
    private static SequenceHeader sequenceHeader(byte[] file) {
        Obu obu = obus(file).stream().filter(it -> it.type() == 1).findFirst().orElseThrow();
        BitReader bits = new BitReader(file, obu.start());
        assertEquals(0, bits.read(3), "seq_profile");
        assertEquals(1, bits.read(1), "still_picture");
        assertEquals(1, bits.read(1), "reduced_still_picture_header");
        bits.read(5); // seq_level_idx[0]
        int widthBits = bits.read(4) + 1;
        int heightBits = bits.read(4) + 1;
        int width = bits.read(widthBits) + 1;
        int height = bits.read(heightBits) + 1;
        bits.read(6); // superblock、filter intra、intra edge、superres、cdef、restoration
        assertEquals(0, bits.read(1), "high_bitdepth");
        assertEquals(0, bits.read(1), "mono_chrome");
        assertEquals(1, bits.read(1), "color_description_present_flag");
        long primariesBit = bits.position;
        int primaries = bits.read(8);
        int transfer = bits.read(8);
        int matrix = bits.read(8);
        int colorRange = bits.read(1);
        bits.read(2 + 1 + 1); // chroma_sample_position、separate_uv_delta_q、film_grain_params_present
        // trailing_bits()
        assertEquals(1, bits.read(1));
        while (bits.position < obu.end() * 8L) {
            assertEquals(0, bits.read(1));
        }
        return new SequenceHeader(obu.start(), primariesBit, width, height, primaries, transfer, matrix, colorRange);
    }

    private static void setBit(byte[] data, long bit, boolean value) {
        int mask = 0x80 >> (int) (bit % 8);
        int index = (int) (bit / 8);
        data[index] = (byte) (value ? data[index] | mask : data[index] & ~mask);
    }

    private static final class BitReader {
        private final byte[] data;
        private long position;

        BitReader(byte[] data, int start) {
            this.data = data;
            this.position = start * 8L;
        }

        int read(int count) {
            int value = 0;
            for (int i = 0; i < count; i++, position++) {
                value = value << 1 | (data[(int) (position / 8)] >> (7 - (int) (position % 8))) & 1;
            }
            return value;
        }
    }

    @Test
    @DisplayName("Output is an AVIF file of a plausible size")
    void isAvif() {
        assertEquals("ftypavif", latin1().substring(4, 12));
        assertTrue(avif.length > 1_000 && avif.length < WIDTH * HEIGHT * 3, "size: " + avif.length);
    }

    @Test
    @DisplayName("Dimensions are kept")
    void dimensions() {
        ByteBuffer ispe = box("ispe");
        assertEquals(WIDTH, ispe.getInt(4));
        assertEquals(HEIGHT, ispe.getInt(8));
    }

    @Test
    @DisplayName("Colour is marked as sRGB (1/13/6, full range)")
    void colour() {
        byte[] nclx = new byte[11];
        box("colr").get(nclx);
        assertArrayEquals(new byte[] {'n', 'c', 'l', 'x', 0, 1, 0, 13, 0, 6, (byte) 0x80}, nclx);
    }

    @Test
    @DisplayName("The AV1 sequence header is marked as sRGB too (1/13/6, full range)")
    void sequenceHeaderColour() {
        SequenceHeader header = sequenceHeader(avif);
        // 大きさが合えば、その後ろも正しい位置で読めている
        assertEquals(WIDTH, header.width());
        assertEquals(HEIGHT, header.height());
        assertEquals(1, header.primaries());
        assertEquals(13, header.transfer());
        assertEquals(6, header.matrix());
        assertEquals(1, header.colorRange());
    }

    @Test
    @DisplayName("Colour is described only in colr and one sequence header")
    void colourIsDescribedTwice() {
        // av1C が configOBUs を持つと、そこにも系列ヘッダーが入る。持たなければ 12 byte
        assertEquals(12, ByteBuffer.wrap(avif).getInt(latin1().indexOf("av1C") - 4));
        assertEquals(1, obus(avif).stream().filter(obu -> obu.type() == 1).count());
    }

    @Test
    @DisplayName("A sequence header in an unexpected form is left as it is")
    void unexpectedSequenceHeader() throws IOException {
        byte[] file = avif.clone();
        // primaries と transfer を、変換した直後の 2/2 に戻す
        long primariesBit = sequenceHeader(file).primariesBit();
        for (int i = 0; i < 16; i++) {
            setBit(file, primariesBit + i, (0x0202 >> (15 - i) & 1) != 0);
        }
        assertEquals(2, sequenceHeader(file).primaries());
        assertEquals(2, sequenceHeader(file).transfer());
        // reduced_still_picture_header を 0 にする
        setBit(file, sequenceHeader(file).start() * 8L + 4, false);
        byte[] before = file.clone();
        WasmAvifEncoder.markAsSrgb(file);
        assertArrayEquals(before, file);
    }

    @Test
    @DisplayName("Pixels are 8-bit 4:2:0 without alpha")
    void pixelFormat() {
        // av1C の 3 byte 目: tier、high_bitdepth、twelve_bit、monochrome、subsampling x と y、sample position (2 bit)
        assertEquals(0b0000_1100, box("av1C").get(2) & 0b0111_1100);
        byte[] channels = Arrays.copyOfRange(box("pixi").array(), latin1().indexOf("pixi") + 8, latin1().indexOf("pixi") + 12);
        assertArrayEquals(new byte[] {3, 8, 8, 8}, channels);
        assertFalse(latin1().contains("auxC"), "has an alpha item");
    }

    @Test
    @DisplayName("Higher quality makes a larger file")
    void quality() throws IOException {
        assertTrue(new WasmAvifEncoder().encode(testImage(), 85).length > avif.length);
    }
}
