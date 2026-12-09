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

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.DashPathEffect;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PointF;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Typeface;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.DataInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.Locale;

/**
 * Gleason-style map: azimuthal equidistant around the North Pole, the observer's meridian pointing down,
 * so the Sun walks the 24-hour ring like a clock hand. Coastlines: Natural Earth 1:110m (public domain).
 */
final class GleasonMap {
    private static final Logger LOG = LoggerFactory.getLogger(GleasonMap.class);

    private static final int OCEAN = 0xFF173E66;
    private static final int LAND = 0xFFE3D3A6;
    private static final int GOLD = 0xFFE8C36A;
    private static final int GOLD_DIM = 0x99E8C36A;
    private static final int GRID = 0x55F2E2B0;
    private static final int OBSERVER = 0xFFE0453A;

    private static short[][] land;

    private GleasonMap() {
    }

    static synchronized void ensureLoaded(final Context context) {
        if (land != null) {
            return;
        }
        try (InputStream in = context.getAssets().open("astro_land.bin")) {
            load(in);
        } catch (final IOException e) {
            LOG.warn("Land outlines missing, drawing the map without continents", e);
        }
    }

    /** Big-endian: polygon count, then per polygon a point count and lon/lat pairs in hundredths of a degree. */
    static synchronized void load(final InputStream stream) throws IOException {
        final DataInputStream in = new DataInputStream(stream);
        final short[][] polygons = new short[in.readUnsignedShort()][];
        for (int i = 0; i < polygons.length; i++) {
            final short[] points = new short[in.readUnsignedShort() * 2];
            for (int j = 0; j < points.length; j++) {
                points[j] = in.readShort();
            }
            polygons[i] = points;
        }
        land = polygons;
    }

    static void draw(final Canvas c, final int w, final int h, final Sky sky) {
        final float cx = w / 2f;
        final float cy = h / 2f;
        final float r = Math.min(w, h) / 2f * 0.98f;
        final float map = r * 0.84f;
        final Projection p = new Projection(cx, cy, map, sky.longitude);

        c.drawColor(0xFF0B1A33);
        c.drawCircle(cx, cy, r, fill(0xFF1C1408));
        c.drawCircle(cx, cy, map, fill(OCEAN));
        drawLand(c, p);
        drawGrid(c, p);
        drawNight(c, p, sky, map);

        final double gmst = Sky.norm(sky.lst - sky.longitude);
        final double[] sunEq = sky.sunEquatorial();
        final double[] moonEq = sky.moonEquatorial();
        final PointF sun = p.project(sunEq[1], wrap(sunEq[0] - gmst));
        final PointF moon = p.project(moonEq[1], wrap(moonEq[0] - gmst));
        drawRing(c, cx, cy, r, map);

        final PointF me = p.project(sky.latitude, sky.longitude);
        drawCompass(c, me, cx, cy, r);
        AstroFaceRenderer.drawSun(c, sun.x, sun.y, r * 0.05f);
        AstroFaceRenderer.drawMoonDisc(c, moon, r * 0.055f, sky.moonElongation());
        c.drawCircle(me.x, me.y, r * 0.03f, fill(0x66E0453A));
        c.drawCircle(me.x, me.y, r * 0.016f, fill(OBSERVER));
        c.drawCircle(me.x, me.y, r * 0.016f, stroke(0xFFFFFFFF, r * 0.005f));

        c.drawCircle(cx, cy, map, stroke(GOLD, r * 0.012f));
        c.drawCircle(cx, cy, r, stroke(GOLD, r * 0.012f));
    }

    private static void drawLand(final Canvas c, final Projection p) {
        if (land == null) {
            return;
        }
        final Paint fill = fill(LAND);
        final Paint coast = stroke(0xFF9C8A5C, p.radius * 0.004f);
        for (final short[] polygon : land) {
            final Path path = new Path();
            boolean first = true;
            boolean wrapsPole = false;
            for (int i = 0; i < polygon.length; i += 2) {
                final double lat = polygon[i + 1] / 100.0;
                // Antarctica closes along latitude -90, which is the whole rim here: draw it as a ring instead.
                if (lat <= -89) {
                    wrapsPole = true;
                    continue;
                }
                final PointF q = p.project(lat, polygon[i] / 100.0);
                if (first) {
                    path.moveTo(q.x, q.y);
                    first = false;
                } else {
                    path.lineTo(q.x, q.y);
                }
            }
            path.close();
            if (wrapsPole) {
                path.addCircle(p.cx, p.cy, p.radius, Path.Direction.CW);
                path.setFillType(Path.FillType.EVEN_ODD);
            }
            c.drawPath(path, fill);
            c.drawPath(path, coast);
        }
    }

    private static void drawGrid(final Canvas c, final Projection p) {
        final Paint grid = stroke(GRID, p.radius * 0.004f);
        for (int lon = 0; lon < 360; lon += 15) {
            final PointF a = p.project(80, lon);
            final PointF b = p.project(-90, lon);
            c.drawLine(a.x, a.y, b.x, b.y, grid);
        }
        c.drawCircle(p.cx, p.cy, p.radius(0), stroke(0x99F2E2B0, p.radius * 0.007f));
        final Paint dashed = stroke(GRID, p.radius * 0.005f);
        dashed.setPathEffect(new DashPathEffect(new float[]{p.radius * 0.02f, p.radius * 0.02f}, 0));
        for (final double lat : new double[]{Sky.OBLIQUITY, -Sky.OBLIQUITY, 90 - Sky.OBLIQUITY}) {
            c.drawCircle(p.cx, p.cy, p.radius(lat), dashed);
        }
        c.drawCircle(p.cx, p.cy, p.radius * 0.012f, fill(GOLD));
    }

    // Shaded at a quarter of the resolution and scaled up: the terminator is soft anyway.
    private static void drawNight(final Canvas c, final Projection p, final Sky sky, final float map) {
        final int size = Math.max(16, (int) (map * 2 / 4));
        final Bitmap shade = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888);
        final double gmst = Sky.norm(sky.lst - sky.longitude);
        final double[] sunEq = sky.sunEquatorial();
        final double sinDec = Math.sin(Math.toRadians(sunEq[1]));
        final double cosDec = Math.cos(Math.toRadians(sunEq[1]));
        final double subLon = wrap(sunEq[0] - gmst);
        final int[] pixels = new int[size * size];
        final double half = size / 2.0;
        for (int y = 0; y < size; y++) {
            for (int x = 0; x < size; x++) {
                final double dx = (x + 0.5 - half) / half;
                final double dy = (y + 0.5 - half) / half;
                final double rho = Math.hypot(dx, dy);
                if (rho > 1.0) {
                    continue;
                }
                final double lat = 90 - rho * 180;
                final double lon = p.longitudeAt(Math.toDegrees(Math.atan2(dx, -dy)));
                final double phi = Math.toRadians(lat);
                final double alt = Math.toDegrees(Math.asin(Math.sin(phi) * sinDec
                        + Math.cos(phi) * cosDec * Math.cos(Math.toRadians(lon - subLon))));
                if (alt >= 0) {
                    continue;
                }
                final double depth = Math.min(1, -alt / 18.0);
                pixels[y * size + x] = ((int) (40 + 140 * depth) << 24) | 0x050A1E;
            }
        }
        shade.setPixels(pixels, 0, size, 0, 0, size, size);
        final Paint paint = new Paint(Paint.FILTER_BITMAP_FLAG);
        c.drawBitmap(shade, new Rect(0, 0, size, size),
                new RectF(p.cx - map, p.cy - map, p.cx + map, p.cy + map), paint);
    }

    // 24-hour ring: the Sun's bearing from the pole reads local solar time, noon at the bottom.
    private static void drawRing(final Canvas c, final float cx, final float cy, final float r, final float map) {
        final Paint ticks = stroke(GOLD_DIM, r * 0.006f);
        for (int i = 0; i < 96; i++) {
            final float len = i % 4 == 0 ? r * 0.035f : r * 0.015f;
            final double a = Math.toRadians(i * 3.75);
            c.drawLine((float) (cx + (r - len) * Math.sin(a)), (float) (cy - (r - len) * Math.cos(a)),
                    (float) (cx + r * Math.sin(a)), (float) (cy - r * Math.cos(a)), ticks);
        }
        final Paint label = new Paint(Paint.ANTI_ALIAS_FLAG);
        label.setColor(GOLD);
        label.setTextAlign(Paint.Align.CENTER);
        label.setTypeface(Typeface.create(Typeface.SERIF, Typeface.BOLD));
        final float mid = (r + map) / 2f;
        for (int hour = 0; hour < 24; hour++) {
            label.setTextSize(hour % 6 == 0 ? r * 0.075f : r * 0.055f);
            final double a = Math.toRadians(hour * 15.0);
            c.drawText(String.format(Locale.ROOT, "%d", hour), (float) (cx + mid * Math.sin(a)),
                    (float) (cy - mid * Math.cos(a)) + label.getTextSize() / 3, label);
        }
    }

    // On this map north always points at the pole, so the rose turns with the observer's position.
    private static void drawCompass(final Canvas c, final PointF me, final float cx, final float cy, final float r) {
        final double north = Math.atan2(cx - me.x, -(cy - me.y));
        final float size = r * 0.11f;
        final Paint text = new Paint(Paint.ANTI_ALIAS_FLAG);
        text.setTextAlign(Paint.Align.CENTER);
        text.setTypeface(Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD));
        text.setTextSize(r * 0.05f);
        final String[] names = {"N", "E", "S", "W"};
        final Paint arm = stroke(0xDDF2E2B0, r * 0.006f);
        for (int i = 0; i < 4; i++) {
            final double a = north + Math.toRadians(90 * i);
            final float ex = (float) (me.x + size * Math.sin(a));
            final float ey = (float) (me.y - size * Math.cos(a));
            c.drawLine(me.x, me.y, ex, ey, i == 0 ? stroke(OBSERVER, r * 0.01f) : arm);
            final float lx = (float) (me.x + size * 1.35 * Math.sin(a));
            final float ly = (float) (me.y - size * 1.35 * Math.cos(a));
            text.setColor(i == 0 ? 0xFFFF8A7A : 0xFFF2E2B0);
            c.drawCircle(lx, ly, r * 0.036f, fill(0xAA0B1A33));
            c.drawText(names[i], lx, ly + text.getTextSize() / 3, text);
        }
    }

    private static double wrap(final double lon) {
        final double n = Sky.norm(lon);
        return n > 180 ? n - 360 : n;
    }

    private static final class Projection {
        final float cx;
        final float cy;
        final float radius;
        final double observerLongitude;

        Projection(final float cx, final float cy, final float radius, final double observerLongitude) {
            this.cx = cx;
            this.cy = cy;
            this.radius = radius;
            this.observerLongitude = observerLongitude;
        }

        float radius(final double lat) {
            return (float) (radius * (90 - lat) / 180);
        }

        /** East is anticlockwise seen from above the pole; the observer's meridian points down. */
        PointF project(final double lat, final double lon) {
            final double a = Math.toRadians(180 - (lon - observerLongitude));
            final float rho = radius(lat);
            return new PointF((float) (cx + rho * Math.sin(a)), (float) (cy - rho * Math.cos(a)));
        }

        double longitudeAt(final double clockwiseFromTop) {
            return observerLongitude + 180 - clockwiseFromTop;
        }
    }

    private static Paint fill(final int color) {
        final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        p.setStyle(Paint.Style.FILL);
        p.setColor(color);
        return p;
    }

    private static Paint stroke(final int color, final float width) {
        final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(Math.max(1f, width));
        p.setColor(color);
        return p;
    }
}
