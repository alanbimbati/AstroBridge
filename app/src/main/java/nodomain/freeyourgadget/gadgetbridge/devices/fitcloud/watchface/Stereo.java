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

import android.graphics.PointF;
import android.graphics.RectF;

/**
 * Stereographic projection from the south celestial pole onto the equator plane, laid out like
 * a northern astrolabe: south meridian up, east on the left, the Tropic of Capricorn as the rim.
 */
final class Stereo {
    final float cx;
    final float cy;
    final double equatorRadius;
    final double latitude;

    Stereo(final float cx, final float cy, final float capricornRadius, final double latitude) {
        this.cx = cx;
        this.cy = cy;
        this.latitude = latitude;
        equatorRadius = capricornRadius / Math.tan(Math.toRadians(90 + Sky.OBLIQUITY) / 2);
    }

    float decRadius(final double dec) {
        return (float) (equatorRadius * Math.tan(Math.toRadians(90 - dec) / 2));
    }

    PointF project(final double hourAngle, final double dec) {
        final double r = decRadius(dec);
        final double h = Math.toRadians(hourAngle);
        return new PointF((float) (cx + r * Math.sin(h)), (float) (cy - r * Math.cos(h)));
    }

    /** Circle of equal altitude; the two meridian points are found by their signed polar distance. */
    RectF altitudeCircle(final double altitude) {
        final double south = equatorRadius * Math.tan(Math.toRadians(180 - altitude - latitude) / 2);
        final double north = equatorRadius * Math.tan(Math.toRadians(altitude - latitude) / 2);
        final float centerY = (float) (cy - (south + north) / 2);
        final float r = (float) Math.abs(south - north) / 2;
        return new RectF(cx - r, centerY - r, cx + r, centerY + r);
    }

    PointF zenith() {
        final RectF z = altitudeCircle(89.999);
        return new PointF(z.centerX(), z.centerY());
    }

    /** Projected ecliptic circle: the solstice points are the ends of a diameter. */
    RectF eclipticCircle(final Sky sky) {
        final double[] cancer = Sky.eclipticToEquatorial(90);
        final double[] capricorn = Sky.eclipticToEquatorial(270);
        final PointF a = project(sky.hourAngle(cancer[0]), cancer[1]);
        final PointF b = project(sky.hourAngle(capricorn[0]), capricorn[1]);
        final float mx = (a.x + b.x) / 2;
        final float my = (a.y + b.y) / 2;
        final float r = (float) Math.hypot(a.x - b.x, a.y - b.y) / 2;
        return new RectF(mx - r, my - r, mx + r, my + r);
    }

    PointF ecliptic(final Sky sky, final double lambda) {
        final double[] eq = Sky.eclipticToEquatorial(lambda);
        return project(sky.hourAngle(eq[0]), eq[1]);
    }
}
