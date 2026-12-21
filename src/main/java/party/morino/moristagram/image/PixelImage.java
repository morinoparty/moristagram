/*
 * Written in 2026 by Nikomaru <nikomaru@nikomaru.dev>
 *
 * To the extent possible under law, the author(s) have dedicated all copyright and related and neighboring rights to this software to the public domain worldwide.This software is distributed without any warranty.
 *
 * You should have received a copy of the CC0 Public Domain Dedication along with this software.
 * If not, see <http://creativecommons.org/publicdomain/zero/1.0/>.
 */

package party.morino.moristagram.image;

import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.file.Path;
import java.util.Arrays;
import javax.imageio.ImageIO;

/** 1 ピクセルを 0xAARRGGBB で持つ画像。アルファは使わない。 */
public record PixelImage(int width, int height, int[] pixels) {
    public static PixelImage read(Path file) throws IOException {
        BufferedImage image = ImageIO.read(file.toFile());
        if (image == null) {
            throw new IOException("Unsupported image: " + file);
        }
        int width = image.getWidth();
        int height = image.getHeight();
        return new PixelImage(width, height, image.getRGB(0, 0, width, height, null, 0, width));
    }

    public int longEdge() {
        return Math.max(width, height);
    }

    /** 縦横比を保って、長辺が longEdge 以下になるように縮小する。拡大はしない。 */
    public PixelImage shrinkToFit(int longEdge) {
        if (longEdge() <= longEdge) {
            return this;
        }
        double scale = (double) longEdge / longEdge();
        return shrink(Math.max(1, (int) Math.round(width * scale)), Math.max(1, (int) Math.round(height * scale)));
    }

    /** 左上から指定した大きさを切り出す。 */
    PixelImage crop(int newWidth, int newHeight) {
        if (newWidth == width && newHeight == height) {
            return this;
        }
        int[] result = new int[newWidth * newHeight];
        for (int y = 0; y < newHeight; y++) {
            System.arraycopy(pixels, y * width, result, y * newWidth, newWidth);
        }
        return new PixelImage(newWidth, newHeight, result);
    }

    /** 面積平均で縮小する。縮小後の 1 ピクセルが覆う元のピクセルを、重なる面積で重み付けして平均する。 */
    PixelImage shrink(int newWidth, int newHeight) {
        double scaleX = (double) width / newWidth;
        double scaleY = (double) height / newHeight;
        int[] result = new int[newWidth * newHeight];
        double[] sum = new double[3];
        for (int y = 0; y < newHeight; y++) {
            double top = y * scaleY;
            double bottom = Math.min(height, top + scaleY);
            for (int x = 0; x < newWidth; x++) {
                double left = x * scaleX;
                double right = Math.min(width, left + scaleX);
                Arrays.fill(sum, 0);
                for (int sourceY = (int) top; sourceY < bottom; sourceY++) {
                    double weightY = Math.min(sourceY + 1, bottom) - Math.max(sourceY, top);
                    for (int sourceX = (int) left; sourceX < right; sourceX++) {
                        double weight = weightY * (Math.min(sourceX + 1, right) - Math.max(sourceX, left));
                        int pixel = pixels[sourceY * width + sourceX];
                        sum[0] += weight * (pixel >> 16 & 0xFF);
                        sum[1] += weight * (pixel >> 8 & 0xFF);
                        sum[2] += weight * (pixel & 0xFF);
                    }
                }
                double area = (bottom - top) * (right - left);
                result[y * newWidth + x] = 0xFF000000
                    | (int) Math.round(sum[0] / area) << 16
                    | (int) Math.round(sum[1] / area) << 8
                    | (int) Math.round(sum[2] / area);
            }
        }
        return new PixelImage(newWidth, newHeight, result);
    }
}
