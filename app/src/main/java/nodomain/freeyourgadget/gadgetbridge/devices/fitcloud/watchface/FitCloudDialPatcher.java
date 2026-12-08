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
import android.graphics.Canvas;
import android.graphics.Matrix;
import android.graphics.Paint;

/**
 * Writes a background and a preview image into a FitCloud "custom dial" template (the classic,
 * non-GUI layout): uncompressed big-endian RGB565 rows addressed through a per-row table.
 */
public final class FitCloudDialPatcher {
    private static final int BASE = 1536;
    private static final int BITMAP_TABLE_OFFSET = 1912;
    private static final int BACKGROUND_INDEX = 1830;
    private static final int PREVIEW_INDEX = 1880;
    private static final int BITMAP_DESCRIPTORS = 1920;
    private static final int STYLE_RESET = 1572;
    private static final int CRC_OFFSET = 518;

    private FitCloudDialPatcher() {
    }

    public static final class Size {
        public final int width;
        public final int height;

        Size(final int width, final int height) {
            this.width = width;
            this.height = height;
        }
    }

    public static Size backgroundSize(final byte[] template) {
        return imageSize(template, BACKGROUND_INDEX);
    }

    public static Size previewSize(final byte[] template) {
        return imageSize(template, PREVIEW_INDEX);
    }

    /** Returns a patched copy; the template itself is left untouched. */
    public static byte[] patch(final byte[] template, final Bitmap background, final Bitmap preview) {
        final byte[] out = template.clone();
        // Clearing these bytes keeps the template's own time position (BOTTOM in the app).
        out[STYLE_RESET] = out[STYLE_RESET + 1] = out[STYLE_RESET + 2] = out[STYLE_RESET + 3] = 0;
        writeImage(out, BACKGROUND_INDEX, background);
        writeImage(out, PREVIEW_INDEX, preview);
        writeCrc(out);
        return out;
    }

    private static Size imageSize(final byte[] b, final int indexOffset) {
        final int descriptor = BITMAP_DESCRIPTORS + u16(b, indexOffset) * 8;
        return new Size(u16(b, descriptor), u16(b, descriptor + 2));
    }

    private static void writeImage(final byte[] b, final int indexOffset, final Bitmap source) {
        final long bitmapBase = u32(b, BITMAP_TABLE_OFFSET) + BASE;
        final int descriptor = BITMAP_DESCRIPTORS + u16(b, indexOffset) * 8;
        final int width = u16(b, descriptor);
        final int height = u16(b, descriptor + 2);
        final Bitmap scaled = cover(source, width, height);
        final long rowTable = u32(b, descriptor + 4) + bitmapBase;

        final int[] pixels = new int[width];
        for (int y = 0; y < height; y++) {
            scaled.getPixels(pixels, 0, width, 0, y, width, 1);
            final int row = (int) (u32(b, (int) (rowTable + y * 4L)) + bitmapBase + 4);
            for (int x = 0; x < width; x++) {
                final int p = pixels[x];
                b[row + x * 2] = (byte) ((((p >> 19) & 0x1F) << 3) | ((p >> 13) & 0x07));
                b[row + x * 2 + 1] = (byte) (((p >> 3) & 0x1F) | (((p >> 10) & 0x07) << 5));
            }
        }
    }

    private static Bitmap cover(final Bitmap source, final int width, final int height) {
        if (source.getWidth() == width && source.getHeight() == height) {
            return source;
        }
        final Bitmap out = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888);
        final Canvas canvas = new Canvas(out);
        final float scale = Math.max((float) width / source.getWidth(), (float) height / source.getHeight());
        final Matrix m = new Matrix();
        m.postScale(scale, scale);
        m.postTranslate((width - source.getWidth() * scale) / 2f, (height - source.getHeight() * scale) / 2f);
        final Paint paint = new Paint(Paint.FILTER_BITMAP_FLAG);
        canvas.drawBitmap(source, m, paint);
        return out;
    }

    /** CRC-16/ARC over [12, 752) and [1008, end) of the data after byte 512, bytes 372-403 as 0xFF. */
    static void writeCrc(final byte[] b) {
        final byte[] body = new byte[b.length - 512];
        System.arraycopy(b, 512, body, 0, body.length);
        for (int i = 372; i < 404; i++) {
            body[i] = (byte) 0xFF;
        }
        int crc = crc(crc(0, body, 12, 752), body, 1008, body.length);
        if (crc == 0) {
            body[372] = 0;
            crc = crc(crc(0, body, 12, 752), body, 1008, body.length);
        }
        b[CRC_OFFSET] = (byte) (crc & 0xFF);
        b[CRC_OFFSET + 1] = (byte) ((crc >> 8) & 0xFF);
    }

    private static int crc(int crc, final byte[] data, final int from, final int to) {
        for (int i = from; i < to; i++) {
            crc ^= data[i] & 0xFF;
            for (int bit = 0; bit < 8; bit++) {
                crc = (crc & 1) != 0 ? (crc >>> 1) ^ 0xA001 : crc >>> 1;
            }
        }
        return crc;
    }

    private static int u16(final byte[] b, final int o) {
        return (b[o] & 0xFF) | ((b[o + 1] & 0xFF) << 8);
    }

    private static long u32(final byte[] b, final int o) {
        return (b[o] & 0xFFL) | ((b[o + 1] & 0xFFL) << 8) | ((b[o + 2] & 0xFFL) << 16) | ((b[o + 3] & 0xFFL) << 24);
    }
}
