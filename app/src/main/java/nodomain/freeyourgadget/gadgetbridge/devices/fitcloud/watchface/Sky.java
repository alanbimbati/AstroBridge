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

/**
 * Low-precision sky state (about 0.01 deg for the Sun, 0.3 deg for the Moon), enough for a
 * watch face a few hundred pixels wide. Angles are in degrees.
 */
public final class Sky {
    public static final double OBLIQUITY = 23.4393;

    public final long millis;
    public final double latitude;
    public final double longitude;
    public final double sunLongitude;
    public final double moonLongitude;
    /** Local sidereal time. */
    public final double lst;

    private Sky(final long millis, final double latitude, final double longitude) {
        this.millis = millis;
        this.latitude = latitude;
        this.longitude = longitude;
        final double d = millis / 86400000.0 + 2440587.5 - 2451545.0;
        final double t = d / 36525.0;

        final double sunMean = norm(280.46646 + 36000.76983 * t);
        final double sunAnomaly = Math.toRadians(357.52911 + 35999.05029 * t);
        sunLongitude = norm(sunMean
                + (1.914602 - 0.004817 * t) * Math.sin(sunAnomaly)
                + 0.019993 * Math.sin(2 * sunAnomaly)
                + 0.000289 * Math.sin(3 * sunAnomaly));

        final double moonMean = 218.3165 + 481267.8813 * t;
        final double elong = Math.toRadians(297.8502 + 445267.1115 * t);
        final double moonAnomaly = Math.toRadians(134.9634 + 477198.8676 * t);
        final double latArg = Math.toRadians(93.2721 + 483202.0175 * t);
        moonLongitude = norm(moonMean
                + 6.289 * Math.sin(moonAnomaly)
                + 1.274 * Math.sin(2 * elong - moonAnomaly)
                + 0.658 * Math.sin(2 * elong)
                + 0.214 * Math.sin(2 * moonAnomaly)
                - 0.186 * Math.sin(sunAnomaly)
                - 0.114 * Math.sin(2 * latArg));

        lst = norm(280.46061837 + 360.98564736629 * d + longitude);
    }

    public static Sky at(final long millis, final double latitude, final double longitude) {
        return new Sky(millis, latitude, longitude);
    }

    public static double norm(final double deg) {
        final double r = deg % 360.0;
        return r < 0 ? r + 360.0 : r;
    }

    /** Ecliptic longitude (latitude 0) to {right ascension, declination}. */
    public static double[] eclipticToEquatorial(final double lambda) {
        final double l = Math.toRadians(lambda);
        final double e = Math.toRadians(OBLIQUITY);
        final double ra = Math.toDegrees(Math.atan2(Math.cos(e) * Math.sin(l), Math.cos(l)));
        final double dec = Math.toDegrees(Math.asin(Math.sin(e) * Math.sin(l)));
        return new double[]{norm(ra), dec};
    }

    public double hourAngle(final double ra) {
        return norm(lst - ra);
    }

    public double[] sunEquatorial() {
        return eclipticToEquatorial(sunLongitude);
    }

    public double[] moonEquatorial() {
        return eclipticToEquatorial(moonLongitude);
    }

    /** Sun minus Moon elongation, 0 = new moon, 180 = full moon. */
    public double moonElongation() {
        return norm(moonLongitude - sunLongitude);
    }

    public double moonIlluminated() {
        return (1 - Math.cos(Math.toRadians(moonElongation()))) / 2;
    }

    public double sunAltitude() {
        final double[] eq = sunEquatorial();
        final double h = Math.toRadians(hourAngle(eq[0]));
        final double d = Math.toRadians(eq[1]);
        final double p = Math.toRadians(latitude);
        return Math.toDegrees(Math.asin(Math.sin(p) * Math.sin(d) + Math.cos(p) * Math.cos(d) * Math.cos(h)));
    }

    /** Half-length of the day arc for a declination, NaN when the body never rises or sets. */
    public double semiDiurnalArc(final double dec) {
        final double c = -Math.tan(Math.toRadians(latitude)) * Math.tan(Math.toRadians(dec));
        return c < -1 || c > 1 ? Double.NaN : Math.toDegrees(Math.acos(c));
    }

    /** Mean synodic days until the Moon next reaches the given elongation. */
    public double daysUntilElongation(final double target) {
        return norm(target - moonElongation()) / 360.0 * 29.530589;
    }
}
