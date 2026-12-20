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

/** 画像 1 枚を AVIF にする。ネイティブ実装などに替えられるように、wasm の事情はここに出さない。 */
@FunctionalInterface
public interface AvifEncoder {
    /**
     * 8 bit、YUV 4:2:0、アルファなし、sRGB の AVIF を返す。
     *
     * @param quality 0 (最低) から 100 (最高)
     */
    byte[] encode(PixelImage image, int quality) throws IOException;
}
