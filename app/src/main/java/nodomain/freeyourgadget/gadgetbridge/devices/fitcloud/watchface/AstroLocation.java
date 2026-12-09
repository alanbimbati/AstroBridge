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

import android.Manifest;
import android.content.Context;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.location.Location;
import android.location.LocationManager;
import android.os.CancellationSignal;

import androidx.core.content.ContextCompat;
import androidx.core.location.LocationManagerCompat;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

/** Asks the phone for a fresh position before each face, so the sky follows the user when travelling. */
final class AstroLocation {
    private static final Logger LOG = LoggerFactory.getLogger(AstroLocation.class);

    static final String PREF_LATITUDE = "astro_face_latitude";
    static final String PREF_LONGITUDE = "astro_face_longitude";
    private static final long TIMEOUT_SECONDS = 30;

    private AstroLocation() {
    }

    /** Blocking, up to {@link #TIMEOUT_SECONDS}. Keeps the previous fix when none arrives. */
    static void refresh(final Context context, final SharedPreferences prefs) {
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_COARSE_LOCATION) != PackageManager.PERMISSION_GRANTED) {
            LOG.info("No location permission, keeping the stored position");
            return;
        }
        final LocationManager manager = (LocationManager) context.getSystemService(Context.LOCATION_SERVICE);
        if (manager == null || !LocationManagerCompat.isLocationEnabled(manager)) {
            LOG.info("Location is off, keeping the stored position");
            return;
        }
        // Network positioning is enough for a sky map and costs far less battery than GPS.
        final String provider = manager.isProviderEnabled(LocationManager.NETWORK_PROVIDER)
                ? LocationManager.NETWORK_PROVIDER : LocationManager.GPS_PROVIDER;
        final AtomicReference<Location> fix = new AtomicReference<>();
        final CountDownLatch done = new CountDownLatch(1);
        final CancellationSignal cancel = new CancellationSignal();
        try {
            LocationManagerCompat.getCurrentLocation(manager, provider, cancel, Executors.newSingleThreadExecutor(), location -> {
                fix.set(location);
                done.countDown();
            });
            if (!done.await(TIMEOUT_SECONDS, TimeUnit.SECONDS)) {
                cancel.cancel();
            }
        } catch (final SecurityException | InterruptedException e) {
            LOG.warn("Location request failed", e);
        }
        Location location = fix.get();
        if (location == null) {
            location = manager.getLastKnownLocation(LocationManager.PASSIVE_PROVIDER);
        }
        if (location == null) {
            LOG.info("No position from {}, keeping the stored one", provider);
            return;
        }
        LOG.info("Astro face position from {}: {}/{}", location.getProvider(), location.getLatitude(), location.getLongitude());
        prefs.edit()
                .putFloat(PREF_LATITUDE, (float) location.getLatitude())
                .putFloat(PREF_LONGITUDE, (float) location.getLongitude())
                .apply();
    }
}
