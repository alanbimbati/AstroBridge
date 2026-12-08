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

import java.util.Arrays;

/** Popularity palette over 4-bit-per-channel bins; good enough for a small dial preview. */
final class Palette {
    private Palette() {
    }

    static int[] of(final int[] pixels, final int max) {
        final long[] sum = new long[4096 * 3];
        final int[] count = new int[4096];
        for (final int p : pixels) {
            final int bin = ((p >> 12) & 0xF00) | ((p >> 8) & 0xF0) | ((p >> 4) & 0xF);
            count[bin]++;
            sum[bin * 3] += (p >> 16) & 0xFF;
            sum[bin * 3 + 1] += (p >> 8) & 0xFF;
            sum[bin * 3 + 2] += p & 0xFF;
        }
        final Integer[] bins = new Integer[4096];
        for (int i = 0; i < bins.length; i++) {
            bins[i] = i;
        }
        Arrays.sort(bins, (a, b) -> Integer.compare(count[b], count[a]));
        int used = 0;
        while (used < Math.min(max, bins.length) && count[bins[used]] > 0) {
            used++;
        }
        final int[] palette = new int[Math.max(used, 1)];
        for (int i = 0; i < used; i++) {
            final int bin = bins[i];
            final int n = count[bin];
            palette[i] = 0xFF000000 | (int) (sum[bin * 3] / n) << 16 | (int) (sum[bin * 3 + 1] / n) << 8 | (int) (sum[bin * 3 + 2] / n);
        }
        return palette;
    }

    static int nearest(final int[] palette, final int p) {
        final int r = (p >> 16) & 0xFF, g = (p >> 8) & 0xFF, b = p & 0xFF;
        int best = 0;
        int bestDistance = Integer.MAX_VALUE;
        for (int i = 0; i < palette.length; i++) {
            final int dr = r - ((palette[i] >> 16) & 0xFF), dg = g - ((palette[i] >> 8) & 0xFF), db = b - (palette[i] & 0xFF);
            final int d = dr * dr + dg * dg + db * db;
            if (d < bestDistance) {
                bestDistance = d;
                best = i;
            }
        }
        return best;
    }
}
