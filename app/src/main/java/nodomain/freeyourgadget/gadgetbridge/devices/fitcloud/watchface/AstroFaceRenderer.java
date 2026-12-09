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
import android.graphics.Color;
import android.graphics.DashPathEffect;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PointF;
import android.graphics.RadialGradient;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.Typeface;

import java.util.Locale;

/** Draws the astronomical watch face backgrounds for a given screen and sky. */
public final class AstroFaceRenderer {

    public enum Face {
        ASTROLABE,
        ORLOJ,
        MOON,
        GLEASON
    }

    private static final int GOLD = 0xFFE8C36A;
    private static final int GOLD_DIM = 0x99E8C36A;
    private static final int PALE = 0xFFF2E2B0;

    private static final String ZODIAC = "♈♉♊♋♌♍♎♏♐♑♒♓";
    private static final String[] ROMAN = {"XII", "I", "II", "III", "IV", "V", "VI", "VII", "VIII", "IX", "X", "XI"};

    // J2000 right ascension (hours), declination; precession since 2000 is below a pixel here.
    private static final Object[][] STARS = {
            {"Sirius", 6.752, -16.716}, {"Arcturus", 14.261, 19.182}, {"Vega", 18.616, 38.784},
            {"Capella", 5.278, 45.998}, {"Rigel", 5.242, -8.202}, {"Procyon", 7.655, 5.225},
            {"Betelgeuse", 5.919, 7.407}, {"Altair", 19.846, 8.868}, {"Aldebaran", 4.599, 16.509},
            {"Spica", 13.420, -11.161}, {"Antares", 16.490, -26.432}, {"Pollux", 7.755, 28.026},
            {"Deneb", 20.690, 45.280}, {"Regulus", 10.140, 11.967},
    };

    private AstroFaceRenderer() {
    }

    public static Bitmap render(final Face face, final int width, final int height, final boolean round, final Sky sky) {
        final Bitmap bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888);
        final Canvas canvas = new Canvas(bitmap);
        canvas.drawColor(Color.BLACK);
        switch (face) {
            case ASTROLABE:
                drawAstrolabe(canvas, width, height, sky);
                break;
            case ORLOJ:
                drawOrloj(canvas, width, height, sky);
                break;
            case MOON:
                drawMoonFace(canvas, width, height, sky);
                break;
            case GLEASON:
                GleasonMap.draw(canvas, width, height, sky);
                break;
        }
        if (round) {
            final Path outside = new Path();
            outside.setFillType(Path.FillType.INVERSE_WINDING);
            outside.addCircle(width / 2f, height / 2f, Math.min(width, height) / 2f, Path.Direction.CW);
            canvas.drawPath(outside, fill(Color.BLACK));
        }
        return bitmap;
    }

    // Astrolabe --------------------------------------------------------------------------

    private static void drawAstrolabe(final Canvas c, final int w, final int h, final Sky sky) {
        final float cx = w / 2f;
        final float cy = h / 2f;
        final float r = Math.min(w, h) / 2f * 0.98f;
        final float plate = r * 0.84f;

        c.drawColor(0xFF0B1A33);
        c.drawCircle(cx, cy, r, fill(0xFF1C1408));
        c.drawCircle(cx, cy, r, stroke(GOLD, r * 0.012f));
        c.drawCircle(cx, cy, plate, stroke(GOLD, r * 0.012f));

        final Paint label = text(GOLD, r * 0.075f, Typeface.SERIF, true);
        for (int i = 0; i < 96; i++) {
            final double a = i * 3.75;
            final float len = i % 4 == 0 ? r * 0.035f : r * 0.015f;
            line(c, cx, cy, a, r - len, r, stroke(GOLD_DIM, r * 0.006f));
        }
        for (int hour = 0; hour < 24; hour++) {
            final String s = ROMAN[hour % 12];
            final double angle = (hour - 12) * 15.0;
            drawUpright(c, s, cx, cy, angle, (r + plate) / 2f, label);
        }

        final Stereo st = new Stereo(cx, cy, plate, sky.latitude);
        final Path plateClip = circlePath(cx, cy, plate);
        c.save();
        c.clipPath(plateClip);
        final double sunAlt = sky.sunAltitude();
        c.drawCircle(cx, cy, plate, fill(0xFF2A1E10));
        c.drawOval(st.altitudeCircle(-18), fill(0xFF141E36));
        c.drawOval(st.altitudeCircle(0), fill(sunAlt > 0 ? 0xFF2F6FB3 : sunAlt > -6 ? 0xFF24406E : 0xFF0E1E3D));

        final Paint alm = stroke(GOLD_DIM, r * 0.005f);
        for (int alt = 10; alt < 90; alt += 10) {
            c.drawOval(st.altitudeCircle(alt), alm);
        }
        c.drawOval(st.altitudeCircle(0), stroke(GOLD, r * 0.01f));
        final Paint twilight = stroke(GOLD_DIM, r * 0.005f);
        twilight.setPathEffect(new DashPathEffect(new float[]{r * 0.02f, r * 0.02f}, 0));
        c.drawOval(st.altitudeCircle(-18), twilight);
        final Paint tropic = stroke(0x997FA7D9, r * 0.005f);
        c.drawCircle(cx, cy, st.decRadius(0), tropic);
        c.drawCircle(cx, cy, st.decRadius(Sky.OBLIQUITY), tropic);
        c.drawLine(cx, cy - plate, cx, cy + plate, tropic);
        c.drawLine(cx - plate, cy, cx + plate, cy, tropic);
        final PointF zenith = st.zenith();
        c.drawCircle(zenith.x, zenith.y, r * 0.012f, fill(GOLD));
        c.restore();

        drawZodiacBand(c, st, sky, r * 0.075f, 0x66C9A24A, GOLD, PALE);
        drawStars(c, st, sky, r, true);
        c.drawCircle(cx, cy, plate, stroke(GOLD, r * 0.01f));

        final double[] sunEq = sky.sunEquatorial();
        final PointF sun = st.project(sky.hourAngle(sunEq[0]), sunEq[1]);
        final double ruleAngle = sky.hourAngle(sunEq[0]);
        final Paint rule = stroke(GOLD, r * 0.02f);
        line(c, cx, cy, ruleAngle, 0, r * 0.97f, rule);
        line(c, cx, cy, ruleAngle + 180, 0, r * 0.97f, rule);

        drawSun(c, sun.x, sun.y, r * 0.045f);
        drawMoonDisc(c, st.ecliptic(sky, sky.moonLongitude), r * 0.06f, sky.moonElongation());
        c.drawCircle(cx, cy, r * 0.03f, fill(GOLD));
        c.drawCircle(cx, cy, r * 0.012f, fill(0xFF1C1408));
    }

    // Prague orloj -----------------------------------------------------------------------

    private static void drawOrloj(final Canvas c, final int w, final int h, final Sky sky) {
        final float cx = w / 2f;
        final float cy = h / 2f;
        final float r = Math.min(w, h) / 2f * 0.98f;
        final float bohemian = r * 0.86f;
        final float plate = r * 0.72f;

        c.drawCircle(cx, cy, r, fill(0xFF050505));
        c.drawCircle(cx, cy, r, stroke(GOLD, r * 0.012f));
        c.drawCircle(cx, cy, bohemian, fill(0xFF10204A));
        c.drawCircle(cx, cy, bohemian, stroke(GOLD, r * 0.01f));

        // Old Bohemian hours: the ring turns through the year so that 24 sits at sunset.
        final double sunset = sky.semiDiurnalArc(sky.sunEquatorial()[1]);
        final double sunsetAngle = Double.isNaN(sunset) ? 90 : sunset;
        final Paint bohemianText = text(GOLD, r * 0.07f, Typeface.SERIF, true);
        for (int hour = 1; hour <= 24; hour++) {
            drawUpright(c, Integer.toString(hour), cx, cy, sunsetAngle + hour * 15.0, (r + bohemian) / 2f, bohemianText);
        }

        final Paint romanText = text(GOLD, r * 0.072f, Typeface.SERIF, true);
        for (int hour = 0; hour < 24; hour++) {
            drawUpright(c, ROMAN[hour % 12], cx, cy, (hour - 12) * 15.0, (bohemian + plate) / 2f, romanText);
        }

        final Stereo st = new Stereo(cx, cy, plate, sky.latitude);
        c.save();
        c.clipPath(circlePath(cx, cy, plate));
        c.drawCircle(cx, cy, plate, fill(0xFF000000));
        c.drawOval(st.altitudeCircle(-18), fill(0xFF6B3A12));
        c.drawOval(st.altitudeCircle(0), fill(0xFF2F72C2));
        drawUnequalHours(c, st, sky, r);
        final Paint tropic = stroke(GOLD, r * 0.007f);
        c.drawCircle(cx, cy, st.decRadius(0), tropic);
        c.drawCircle(cx, cy, st.decRadius(Sky.OBLIQUITY), tropic);
        c.drawOval(st.altitudeCircle(0), stroke(GOLD, r * 0.008f));
        final Paint latin = text(0xCCE8C36A, r * 0.045f, Typeface.SERIF, true);
        c.drawText("AVRORA", cx - plate * 0.55f, cy + plate * 0.45f, latin);
        c.drawText("CREPVSCVLVM", cx + plate * 0.5f, cy + plate * 0.45f, latin);
        c.drawText("ORTVS", cx - plate * 0.72f, cy + plate * 0.1f, latin);
        c.drawText("OCCASVS", cx + plate * 0.7f, cy + plate * 0.1f, latin);
        c.restore();
        c.drawCircle(cx, cy, plate, stroke(GOLD, r * 0.01f));

        drawZodiacBand(c, st, sky, r * 0.09f, 0xCC0A1430, GOLD, PALE);

        // Star hand: points the vernal equinox to the sidereal time on the Roman ring.
        final Paint starHand = stroke(GOLD, r * 0.008f);
        line(c, cx, cy, sky.lst, 0, bohemian * 0.98f, starHand);
        final PointF star = polar(cx, cy, sky.lst, bohemian * 0.98f);
        drawStarGlyph(c, star.x, star.y, r * 0.035f, GOLD);

        final double[] sunEq = sky.sunEquatorial();
        final double sunHa = sky.hourAngle(sunEq[0]);
        drawHand(c, cx, cy, sunHa, bohemian, r);
        final PointF sun = st.project(sunHa, sunEq[1]);
        drawSun(c, sun.x, sun.y, r * 0.05f);
        drawMoonDisc(c, st.ecliptic(sky, sky.moonLongitude), r * 0.055f, sky.moonElongation());
        c.drawCircle(cx, cy, r * 0.03f, fill(GOLD));
    }

    private static void drawUnequalHours(final Canvas c, final Stereo st, final Sky sky, final float r) {
        final Paint linePaint = stroke(0xFF000000, r * 0.008f);
        final Paint numbers = text(0xFF000000, r * 0.055f, Typeface.SERIF, true);
        for (int k = 1; k < 12; k++) {
            final Path path = new Path();
            boolean first = true;
            for (double dec = -Sky.OBLIQUITY; dec <= Sky.OBLIQUITY + 0.01; dec += 1) {
                final double arc = sky.semiDiurnalArc(dec);
                if (Double.isNaN(arc)) {
                    continue;
                }
                final PointF p = st.project(-arc + k * arc / 6, dec);
                if (first) {
                    path.moveTo(p.x, p.y);
                    first = false;
                } else {
                    path.lineTo(p.x, p.y);
                }
            }
            c.drawPath(path, linePaint);
        }
        final double dec = -Sky.OBLIQUITY + 3;
        final double arc = sky.semiDiurnalArc(dec);
        if (!Double.isNaN(arc)) {
            for (int k = 1; k <= 12; k++) {
                final PointF p = st.project(-arc + (k - 0.5) * arc / 6, dec);
                c.drawText(Integer.toString(k), p.x, p.y + numbers.getTextSize() / 3, numbers);
            }
        }
    }

    private static void drawHand(final Canvas c, final float cx, final float cy, final double angle,
                                 final float length, final float r) {
        final Paint gold = fill(GOLD);
        line(c, cx, cy, angle, 0, length * 0.92f, stroke(GOLD, r * 0.018f));
        final PointF tip = polar(cx, cy, angle, length * 1.02f);
        final PointF left = polar(cx, cy, angle - 2.5, length * 0.9f);
        final PointF right = polar(cx, cy, angle + 2.5, length * 0.9f);
        final Path hand = new Path();
        hand.moveTo(tip.x, tip.y);
        hand.lineTo(left.x, left.y);
        hand.lineTo(right.x, right.y);
        hand.close();
        c.drawPath(hand, gold);
    }

    // Moon phase face --------------------------------------------------------------------

    private static void drawMoonFace(final Canvas c, final int w, final int h, final Sky sky) {
        final float cx = w / 2f;
        final float cy = h / 2f;
        final float s = Math.min(w, h);
        final Paint glow = new Paint(Paint.ANTI_ALIAS_FLAG);
        glow.setShader(new RadialGradient(cx, cy, s * 0.5f, 0xFF16213F, 0xFF000000, Shader.TileMode.CLAMP));
        c.drawRect(0, 0, w, h, glow);

        final float radius = s * 0.27f;
        drawMoonDisc(c, new PointF(cx, cy - s * 0.04f), radius, sky.moonElongation());

        final boolean it = "it".equals(Locale.getDefault().getLanguage());
        final Paint title = text(PALE, s * 0.065f, Typeface.SERIF, true);
        final Paint small = text(GOLD, s * 0.045f, Typeface.SANS_SERIF, false);
        c.drawText(phaseName(sky.moonElongation(), it), cx, cy - s * 0.36f, title);
        final int sign = (int) (sky.moonLongitude / 30);
        c.drawText(String.format(Locale.ROOT, "%d%%  %s", Math.round(sky.moonIlluminated() * 100), ZODIAC.substring(sign, sign + 1) + "\uFE0E"),
                cx, cy + s * 0.32f, small);
        final long full = Math.round(sky.daysUntilElongation(180));
        final long newMoon = Math.round(sky.daysUntilElongation(0));
        c.drawText(it ? String.format(Locale.ROOT, "piena tra %d g · nuova tra %d g", full, newMoon)
                        : String.format(Locale.ROOT, "full in %d d · new in %d d", full, newMoon),
                cx, cy + s * 0.385f, small);
    }

    private static String phaseName(final double elongation, final boolean it) {
        final String[] names = it
                ? new String[]{"Luna nuova", "Falce crescente", "Primo quarto", "Gibbosa crescente",
                "Luna piena", "Gibbosa calante", "Ultimo quarto", "Falce calante"}
                : new String[]{"New Moon", "Waxing Crescent", "First Quarter", "Waxing Gibbous",
                "Full Moon", "Waning Gibbous", "Last Quarter", "Waning Crescent"};
        return names[(int) (Sky.norm(elongation + 22.5) / 45) % 8];
    }

    // Shared pieces ----------------------------------------------------------------------

    private static void drawZodiacBand(final Canvas c, final Stereo st, final Sky sky, final float band,
                                       final int fillColor, final int edge, final int glyph) {
        final RectF outer = st.eclipticCircle(sky);
        final float ecx = outer.centerX();
        final float ecy = outer.centerY();
        final float er = outer.width() / 2;
        final Path ring = new Path();
        ring.setFillType(Path.FillType.EVEN_ODD);
        ring.addCircle(ecx, ecy, er, Path.Direction.CW);
        ring.addCircle(ecx, ecy, er - band, Path.Direction.CW);
        c.drawPath(ring, fill(fillColor));
        final Paint edgePaint = stroke(edge, band * 0.08f);
        c.drawCircle(ecx, ecy, er, edgePaint);
        c.drawCircle(ecx, ecy, er - band, edgePaint);

        final Paint glyphPaint = text(glyph, band * 0.62f, Typeface.DEFAULT, false);
        for (int sign = 0; sign < 12; sign++) {
            final PointF p = st.ecliptic(sky, sign * 30);
            final float[] in = towards(p, ecx, ecy, band);
            c.drawLine(p.x, p.y, in[0], in[1], edgePaint);
            final PointF m = st.ecliptic(sky, sign * 30 + 15);
            final float[] mid = towards(m, ecx, ecy, band / 2);
            c.drawText(ZODIAC.substring(sign, sign + 1) + "\uFE0E", mid[0], mid[1] + glyphPaint.getTextSize() / 3, glyphPaint);
        }
    }

    private static void drawStars(final Canvas c, final Stereo st, final Sky sky, final float r, final boolean labels) {
        final Paint pointer = fill(GOLD);
        final Paint name = text(PALE, r * 0.04f, Typeface.SANS_SERIF, false);
        name.setTextAlign(Paint.Align.LEFT);
        for (final Object[] star : STARS) {
            final double dec = (double) star[2];
            if (dec < -Sky.OBLIQUITY) {
                continue;
            }
            final PointF p = st.project(sky.hourAngle((double) star[1] * 15), dec);
            drawStarGlyph(c, p.x, p.y, r * 0.022f, GOLD);
            c.drawCircle(p.x, p.y, r * 0.006f, pointer);
            if (labels) {
                c.drawText((String) star[0], p.x + r * 0.03f, p.y + r * 0.012f, name);
            }
        }
    }

    private static void drawStarGlyph(final Canvas c, final float x, final float y, final float size, final int color) {
        final Path path = new Path();
        for (int i = 0; i < 8; i++) {
            final double a = Math.toRadians(i * 45);
            final float len = i % 2 == 0 ? size : size * 0.4f;
            final float px = (float) (x + len * Math.sin(a));
            final float py = (float) (y - len * Math.cos(a));
            if (i == 0) {
                path.moveTo(px, py);
            } else {
                path.lineTo(px, py);
            }
        }
        path.close();
        c.drawPath(path, fill(color));
    }

    static void drawSun(final Canvas c, final float x, final float y, final float radius) {
        final Paint rays = stroke(0xFFFFB840, radius * 0.18f);
        for (int i = 0; i < 12; i++) {
            final double a = Math.toRadians(i * 30);
            c.drawLine((float) (x + radius * 1.15 * Math.sin(a)), (float) (y - radius * 1.15 * Math.cos(a)),
                    (float) (x + radius * 1.6 * Math.sin(a)), (float) (y - radius * 1.6 * Math.cos(a)), rays);
        }
        c.drawCircle(x, y, radius, fill(0xFFFFC94A));
        c.drawCircle(x, y, radius, stroke(0xFFB07818, radius * 0.12f));
    }

    /** Northern-hemisphere view: lit on the right while waxing. */
    static void drawMoonDisc(final Canvas c, final PointF center, final float radius, final double elongation) {
        final float x = center.x;
        final float y = center.y;
        c.drawCircle(x, y, radius, fill(0xFFE9E4D4));
        final Paint maria = fill(0x33707070);
        c.drawCircle(x - radius * 0.25f, y - radius * 0.2f, radius * 0.28f, maria);
        c.drawCircle(x + radius * 0.2f, y + radius * 0.25f, radius * 0.22f, maria);
        c.drawCircle(x + radius * 0.3f, y - radius * 0.3f, radius * 0.15f, maria);

        final double e = Math.toRadians(Sky.norm(elongation));
        final boolean waxing = elongation < 180;
        final float halfWidth = (float) Math.abs(Math.cos(e)) * radius;
        final Path half = new Path();
        final RectF disc = new RectF(x - radius, y - radius, x + radius, y + radius);
        half.addArc(disc, waxing ? 90 : 270, 180);
        half.close();
        final Path ellipse = new Path();
        ellipse.addOval(new RectF(x - halfWidth, y - radius, x + halfWidth, y + radius), Path.Direction.CW);
        final boolean crescent = Math.cos(e) > 0;
        half.op(ellipse, crescent ? Path.Op.UNION : Path.Op.DIFFERENCE);
        c.drawPath(half, fill(0xF0101420));
        // Near new moon the disc is all shadow and sits on the Sun: the rim keeps it findable.
        c.drawCircle(x, y, radius, stroke(0xFFE9E4D4, radius * 0.12f));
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

    private static Paint text(final int color, final float size, final Typeface face, final boolean bold) {
        final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        p.setColor(color);
        p.setTextSize(size);
        p.setTextAlign(Paint.Align.CENTER);
        p.setTypeface(Typeface.create(face, bold ? Typeface.BOLD : Typeface.NORMAL));
        return p;
    }

    private static Path circlePath(final float cx, final float cy, final float r) {
        final Path p = new Path();
        p.addCircle(cx, cy, r, Path.Direction.CW);
        return p;
    }

    /** Angle in degrees clockwise from the top, matching {@link Stereo#project}. */
    private static PointF polar(final float cx, final float cy, final double angle, final float radius) {
        final double a = Math.toRadians(angle);
        return new PointF((float) (cx + radius * Math.sin(a)), (float) (cy - radius * Math.cos(a)));
    }

    private static void line(final Canvas c, final float cx, final float cy, final double angle,
                             final float from, final float to, final Paint paint) {
        final PointF a = polar(cx, cy, angle, from);
        final PointF b = polar(cx, cy, angle, to);
        c.drawLine(a.x, a.y, b.x, b.y, paint);
    }

    private static void drawUpright(final Canvas c, final String s, final float cx, final float cy,
                                    final double angle, final float radius, final Paint paint) {
        final PointF p = polar(cx, cy, angle, radius);
        c.drawText(s, p.x, p.y + paint.getTextSize() / 3, paint);
    }

    private static float[] towards(final PointF p, final float tx, final float ty, final float distance) {
        final float dx = tx - p.x;
        final float dy = ty - p.y;
        final float len = (float) Math.hypot(dx, dy);
        return new float[]{p.x + dx / len * distance, p.y + dy / len * distance};
    }
}
