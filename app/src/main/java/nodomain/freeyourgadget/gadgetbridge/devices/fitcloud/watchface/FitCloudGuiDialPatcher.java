/*  Copyright (C) 2026 Alan Bimbati

    This file is part of Gadgetbridge.

    Gadgetbridge is free software: you can redistribute it and/or modify
    it under the terms of the GNU Affero General Public License as published
    by the Free Software Foundation, either version 3 of the License, or
    (at your option) any later version.

    Gadgetbridge is distributed in the hope that it will be useful,
    but WITHOUT ANY WARRANTY; without even the implied warranty of
    MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
    GNU Affero General Public License for more details.

    You should have received a copy of the GNU Affero General Public License
    along with this program.  If not, see <https://www.gnu.org/licenses/>. */
package nodomain.freeyourgadget.gadgetbridge.devices.fitcloud.watchface;

import android.graphics.Bitmap;

import java.io.IOException;
import java.nio.charset.StandardCharsets;

/**
 * Writes a background and a preview into a FitCloud "GUI" custom-dial template: TOPSTEP containers
 * (568x) and plain Realtek 8762 ones (e.g. EF14). Compressed (PAR/RLE) images are not handled.
 */
public final class FitCloudGuiDialPatcher {
    private static final int CONTAINER_BASE = 1024;
    private static final int REALTEK_BASE = 1536;
    private static final int BPP_RGB565_ROWS = 1;
    private static final int BPP_PALETTE_ROWS = 8;
    private static final int PALETTE_CAPACITY = 256;
    private static final int CONTROL_BACKGROUND = 0;
    private static final int CONTROL_PREVIEW = 6;
    private static final int CONTROL_STYLE_GROUP = 9;
    private static final int BPP_BMP = 14;
    private static final int FORMAT_BMP = 5;
    private static final int BMP_HEADER = 70;

    private FitCloudGuiDialPatcher() {
    }

    static boolean isContainer(final byte[] b) {
        return b.length > CONTAINER_BASE + 64 && "TOPSTEP".equals(new String(b, 0, 7, StandardCharsets.US_ASCII))
                && u32(b, 12) == b.length;
    }

    private static int base(final byte[] b) {
        return isContainer(b) ? CONTAINER_BASE : REALTEK_BASE;
    }

    public static FitCloudDialPatcher.Size backgroundSize(final byte[] b) throws IOException {
        final Image image = find(b, CONTROL_BACKGROUND);
        return new FitCloudDialPatcher.Size(image.width, image.height);
    }

    public static FitCloudDialPatcher.Size previewSize(final byte[] b) throws IOException {
        final Image image = find(b, CONTROL_PREVIEW);
        return new FitCloudDialPatcher.Size(image.width, image.height);
    }

    public static byte[] patch(final byte[] template, final Bitmap background, final Bitmap preview) throws IOException {
        final byte[] b = template.clone();
        write(b, find(b, CONTROL_BACKGROUND), background);
        write(b, find(b, CONTROL_PREVIEW), preview);
        hideTimeAndDate(b);
        if (isContainer(b)) {
            final int crc = crc16(b, CONTAINER_BASE, b.length);
            b[16] = (byte) crc;
            b[17] = (byte) (crc >> 8);
        } else {
            FitCloudDialPatcher.writeCrc(b);
        }
        return b;
    }

    private static final class Image {
        final int bpp;
        final int width;
        final int height;
        final int address;

        Image(final int bpp, final int width, final int height, final int address) {
            this.bpp = bpp;
            this.width = width;
            this.height = height;
            this.address = address;
        }
    }

    private static Image find(final byte[] b, final int controlType) throws IOException {
        final int base = base(b);
        final int header = base + (int) u32(b, base + 16);
        final int controls = (int) u32(b, header);
        final int count = u16(b, header + 4);
        final int recordSize = u16(b, header + 6);
        final int bitmapTable = (int) u32(b, header + 8);
        for (int i = 0; i < count; i++) {
            final int c = base + controls + i * recordSize;
            final int type = b[c + 1] & 0xFF;
            final boolean match = controlType == CONTROL_BACKGROUND
                    ? type == CONTROL_BACKGROUND && b[c + 17] == 0
                    : type == CONTROL_PREVIEW && b[c + 3] == 1;
            if (!match) {
                continue;
            }
            final int entry = base + bitmapTable + u16(b, c + 12) * 12 + 2;
            final int bpp = b[entry] & 0xFF;
            final int format = b[entry + 1] & 0xFF;
            if (bpp != BPP_RGB565_ROWS && bpp != BPP_PALETTE_ROWS && !(bpp == BPP_BMP && format == FORMAT_BMP)) {
                throw new IOException("unsupported GUI image format bpp=" + bpp + " cf=" + format);
            }
            return new Image(bpp, u16(b, entry + 2), u16(b, entry + 4), base + (int) u32(b, entry + 6));
        }
        throw new IOException("GUI template has no " + (controlType == CONTROL_BACKGROUND ? "background" : "preview"));
    }

    /**
     * The digital time and date live in one group control that FitCloudPro can only move between four
     * slots; the firmware has no "hidden" flag, so the group goes past the bottom-right edge instead.
     */
    static void hideTimeAndDate(final byte[] b) {
        final int base = base(b);
        final int header = base + (int) u32(b, base + 16);
        final int width = u16(b, base + 32);
        final int height = u16(b, base + 34);
        final int controls = (int) u32(b, header);
        final int count = u16(b, header + 4);
        final int recordSize = u16(b, header + 6);
        for (int i = 0; i < count; i++) {
            final int c = base + controls + i * recordSize;
            if ((b[c + 1] & 0xFF) != CONTROL_STYLE_GROUP) {
                continue;
            }
            put16(b, c + 4, width);
            put16(b, c + 6, height);
            // Module 0 mirrors the group's position, as FitCloudPro's own writer keeps them in step.
            put16(b, header + 38, width);
            put16(b, header + 40, height);
        }
    }

    private static void put16(final byte[] b, final int o, final int v) {
        b[o] = (byte) v;
        b[o + 1] = (byte) (v >> 8);
    }

    private static void write(final byte[] b, final Image image, final Bitmap source) {
        final Bitmap scaled = FitCloudDialPatcher.cover(source, image.width, image.height);
        if (image.bpp == BPP_RGB565_ROWS) {
            writeRgb565Rows(b, image, scaled);
        } else if (image.bpp == BPP_PALETTE_ROWS) {
            writePaletteRows(b, image, scaled);
        } else {
            writeBmp(b, image, scaled);
        }
    }

    // Row table of u32 offsets (relative to the base) in front of the pixels; RGB565 high byte first.
    private static void writeRgb565Rows(final byte[] b, final Image image, final Bitmap scaled) {
        final int base = base(b);
        final int[] pixels = new int[image.width];
        for (int y = 0; y < image.height; y++) {
            scaled.getPixels(pixels, 0, image.width, 0, y, image.width, 1);
            final int row = base + (int) u32(b, image.address + y * 4);
            for (int x = 0; x < image.width; x++) {
                final int p = (pixels[x] >>> 24) <= 90 ? 0 : pixels[x];
                b[row + x * 2] = (byte) (((p >> 16) & 0xF8) | ((p >> 13) & 0x07));
                b[row + x * 2 + 1] = (byte) (((p >> 5) & 0xE0) | ((p & 0xFF) >> 3));
            }
        }
    }

    // Same row table, then [count u16][0 0][count RGB565 colours] before the rows; one index per pixel.
    private static void writePaletteRows(final byte[] b, final Image image, final Bitmap scaled) {
        final int base = base(b);
        final int[] all = new int[image.width * image.height];
        scaled.getPixels(all, 0, image.width, 0, 0, image.width, image.height);
        final int[] palette = Palette.of(all, PALETTE_CAPACITY);
        final int at = image.address + (image.height + 1) * 4;
        b[at] = (byte) palette.length;
        b[at + 1] = (byte) (palette.length >> 8);
        b[at + 2] = 0;
        b[at + 3] = 0;
        for (int i = 0; i < palette.length; i++) {
            final int p = palette[i];
            b[at + 4 + i * 2] = (byte) (((p >> 16) & 0xF8) | ((p >> 13) & 0x07));
            b[at + 5 + i * 2] = (byte) (((p >> 5) & 0xE0) | ((p & 0xFF) >> 3));
        }
        for (int y = 0; y < image.height; y++) {
            final int row = base + (int) u32(b, image.address + y * 4);
            for (int x = 0; x < image.width; x++) {
                b[row + x] = (byte) Palette.nearest(palette, all[y * image.width + x]);
            }
        }
    }

    // Bottom-up 16-bit BMP with RGB565 bit fields, alpha premultiplied, rows padded to 4 bytes.
    private static void writeBmp(final byte[] b, final Image image, final Bitmap scaled) {
        final int rowBytes = ((image.width + 1) / 2) * 4;
        writeBmpHeader(b, image.address, image.width, image.height, rowBytes * image.height);
        final int[] pixels = new int[image.width];
        int o = image.address + BMP_HEADER;
        for (int y = image.height - 1; y >= 0; y--) {
            scaled.getPixels(pixels, 0, image.width, 0, y, image.width, 1);
            for (int x = 0; x < image.width; x++) {
                final int p = pixels[x];
                final int a = p >>> 24;
                final int r = ((p >> 16) & 0xFF) * a / 255;
                final int g = ((p >> 8) & 0xFF) * a / 255;
                final int bl = (p & 0xFF) * a / 255;
                b[o + x * 2] = (byte) ((bl >> 3) | ((g << 3) & 0xE0));
                b[o + x * 2 + 1] = (byte) ((r & 0xF8) | (g >> 5));
            }
            for (int x = image.width * 2; x < rowBytes; x++) {
                b[o + x] = 0;
            }
            o += rowBytes;
        }
    }

    private static void writeBmpHeader(final byte[] b, final int at, final int width, final int height, final int dataSize) {
        int fileSize = dataSize + BMP_HEADER;
        if (fileSize % 4 != 0) {
            fileSize += 4 - fileSize % 4;
        }
        final byte[] h = new byte[BMP_HEADER];
        h[0] = 'B';
        h[1] = 'M';
        put32(h, 2, fileSize);
        put32(h, 10, BMP_HEADER);
        put32(h, 14, 56);
        put32(h, 18, width);
        put32(h, 22, height);
        h[26] = 1;
        h[28] = 16;
        h[30] = 3;
        put32(h, 34, dataSize);
        put32(h, 54, 0xF800);
        put32(h, 58, 0x07E0);
        put32(h, 62, 0x001F);
        System.arraycopy(h, 0, b, at, BMP_HEADER);
    }

    /** CRC-16 poly 0x8005, init 0, not reflected, over the container body after the 1024-byte header. */
    static int crc16(final byte[] b, final int from, final int to) {
        int crc = 0;
        for (int i = from; i < to; i++) {
            crc ^= (b[i] & 0xFF) << 8;
            for (int k = 0; k < 8; k++) {
                crc = (crc & 0x8000) != 0 ? (crc << 1) ^ 0x8005 : crc << 1;
            }
            crc &= 0xFFFF;
        }
        return crc;
    }

    private static void put32(final byte[] b, final int o, final int v) {
        b[o] = (byte) v;
        b[o + 1] = (byte) (v >> 8);
        b[o + 2] = (byte) (v >> 16);
        b[o + 3] = (byte) (v >> 24);
    }

    private static int u16(final byte[] b, final int o) {
        return (b[o] & 0xFF) | (b[o + 1] & 0xFF) << 8;
    }

    private static long u32(final byte[] b, final int o) {
        return (u16(b, o) | (long) u16(b, o + 2) << 16) & 0xFFFFFFFFL;
    }
}
