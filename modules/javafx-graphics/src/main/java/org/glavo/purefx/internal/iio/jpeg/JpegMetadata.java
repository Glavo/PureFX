/*
 * Copyright (c) 2026 Glavo
 *
 * This code is free software; you can redistribute it and/or modify it
 * under the terms of the GNU General Public License version 2 only, as
 * published by the Free Software Foundation. Glavo designates this
 * particular file as subject to the "Classpath" exception as provided
 * in the LICENSE file that accompanied this code.
 *
 * This code is distributed in the hope that it will be useful, but WITHOUT
 * ANY WARRANTY; without even the implied warranty of MERCHANTABILITY or
 * FITNESS FOR A PARTICULAR PURPOSE. See the GNU General Public License
 * version 2 for more details (a copy is included in the LICENSE file that
 * accompanied this code).
 *
 * You should have received a copy of the GNU General Public License version
 * 2 along with this work; if not, write to the Free Software Foundation,
 * Inc., 51 Franklin St, Fifth Floor, Boston, MA 02110-1301 USA.
 */

package org.glavo.purefx.internal.iio.jpeg;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;

/** Optional application segments never override frame dimensions or JavaFX's @Nx scale. */
final class JpegMetadata {
    boolean jfif;
    int adobeTransform = -1;
    private JpegDecoder.Density jfifDensity;
    private JpegDecoder.Density exifDensity;

    JpegDecoder.Density density() {
        return exifDensity != null ? exifDensity : jfifDensity;
    }

    void read(int marker, byte[] segment) throws IOException {
        ByteBuffer data = ByteBuffer.wrap(segment);
        if (marker == 0xe0 && startsWith(segment, "JFIF\0")) {
            if (segment.length < 14) {
                throw new IOException("Truncated JFIF header");
            }
            jfif = true;
            int units = segment[7] & 255;
            jfifDensity = density(data.getChar(8), data.getChar(10), units);
        } else if (marker == 0xee && startsWith(segment, "Adobe")) {
            if (segment.length < 12 || (segment[11] & 255) > 2) {
                throw new IOException("Invalid Adobe JPEG header");
            }
            adobeTransform = segment[11];
        } else if (marker == 0xe1 && startsWith(segment, "Exif\0\0")) {
            readExif(data.slice(6, segment.length - 6));
        }
    }

    private static boolean startsWith(byte[] bytes, String prefix) {
        if (bytes.length < prefix.length()) {
            return false;
        }
        for (int i = 0; i < prefix.length(); i++) {
            if (bytes[i] != prefix.charAt(i)) {
                return false;
            }
        }
        return true;
    }

    private static JpegDecoder.Density density(double x, double y, int units) {
        if (x <= 0 || y <= 0) {
            return null;
        }
        return switch (units) {
            case 0 -> new JpegDecoder.Density(x, y, false);
            case 1 -> new JpegDecoder.Density(x, y, true);
            case 2 -> new JpegDecoder.Density(x * 2.54, y * 2.54, true);
            default -> null;
        };
    }

    // Only IFD0 describes the displayed image. Do not follow thumbnail or private IFD pointers.
    private void readExif(ByteBuffer tiff) {
        if (tiff.limit() < 8) {
            return;
        }
        if (tiff.getShort(0) == 0x4949) {
            tiff.order(ByteOrder.LITTLE_ENDIAN);
        } else if (tiff.getShort(0) != 0x4d4d) {
            return;
        }
        int offset = tiff.getInt(4);
        if (tiff.getShort(2) != 42 || offset < 8 || offset > tiff.limit() - 2) {
            return;
        }
        int count = tiff.getChar(offset);
        if (offset + 2 + count * 12 > tiff.limit()) {
            return;
        }
        double x = 0;
        double y = 0;
        int unit = 2;
        for (int i = 0; i < count; i++) {
            int entry = offset + 2 + i * 12;
            int tag = tiff.getChar(entry);
            int type = tiff.getChar(entry + 2);
            if (tiff.getInt(entry + 4) != 1) {
                continue;
            }
            if (type == 3 && tag == 0x128) {
                unit = tiff.getChar(entry + 8);
            } else if (type == 5 && (tag == 0x11a || tag == 0x11b)) {
                int value = tiff.getInt(entry + 8);
                if (value < 0 || value > tiff.limit() - 8) {
                    continue;
                }
                long denominator = Integer.toUnsignedLong(tiff.getInt(value + 4));
                if (denominator != 0) {
                    double resolution = (double) Integer.toUnsignedLong(tiff.getInt(value)) / denominator;
                    if (tag == 0x11a) {
                        x = resolution;
                    } else {
                        y = resolution;
                    }
                }
            }
        }
        exifDensity = density(x, y, unit - 1);
    }
}
