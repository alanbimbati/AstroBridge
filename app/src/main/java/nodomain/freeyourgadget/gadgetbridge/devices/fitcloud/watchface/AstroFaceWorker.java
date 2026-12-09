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

import androidx.annotation.NonNull;
import androidx.work.ExistingPeriodicWorkPolicy;
import androidx.work.PeriodicWorkRequest;
import androidx.work.WorkManager;
import androidx.work.Worker;
import androidx.work.WorkerParameters;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.concurrent.TimeUnit;

import nodomain.freeyourgadget.gadgetbridge.GBApplication;
import nodomain.freeyourgadget.gadgetbridge.impl.GBDevice;

/** Re-sends the astronomical face so the sky on the watch keeps following the real one. */
public class AstroFaceWorker extends Worker {
    private static final Logger LOG = LoggerFactory.getLogger(AstroFaceWorker.class);
    private static final String KEY_ADDRESS = "address";
    private static final int MIN_MINUTES = 180;

    public AstroFaceWorker(@NonNull final Context context, @NonNull final WorkerParameters params) {
        super(context, params);
    }

    public static void schedule(final Context context, final GBDevice device, final int minutes) {
        final String name = "astro_face_" + device.getAddress();
        if (minutes <= 0) {
            WorkManager.getInstance(context).cancelUniqueWork(name);
            return;
        }
        final PeriodicWorkRequest request = new PeriodicWorkRequest.Builder(AstroFaceWorker.class, minutes, TimeUnit.MINUTES)
                .setInputData(new androidx.work.Data.Builder().putString(KEY_ADDRESS, device.getAddress()).build())
                .build();
        WorkManager.getInstance(context).enqueueUniquePeriodicWork(name, ExistingPeriodicWorkPolicy.UPDATE, request);
    }

    /** Each send takes about four minutes on the EF14, so shorter intervals from older versions keep the watch installing. */
    static int minutes(final Context context, final GBDevice device, final android.content.SharedPreferences prefs) {
        final int minutes = prefs.getInt(AstroFaceSender.PREF_REFRESH_MINUTES, 0);
        if (minutes > 0 && minutes < MIN_MINUTES) {
            prefs.edit().putInt(AstroFaceSender.PREF_REFRESH_MINUTES, MIN_MINUTES).apply();
            schedule(context, device, MIN_MINUTES);
            return MIN_MINUTES;
        }
        return minutes;
    }

    @NonNull
    @Override
    public Result doWork() {
        final String address = getInputData().getString(KEY_ADDRESS);
        for (final GBDevice device : GBApplication.app().getDeviceManager().getDevices()) {
            if (!device.getAddress().equals(address)) {
                continue;
            }
            if (!device.isInitialized() || device.isBusy()) {
                LOG.info("Skipping astro face refresh, {} not ready", address);
                return Result.success();
            }
            if (minutes(getApplicationContext(), device, GBApplication.getDeviceSpecificSharedPrefs(address)) == 0) {
                return Result.success();
            }
            try {
                AstroFaceSender.send(getApplicationContext(), device);
            } catch (final Exception e) {
                LOG.error("Astro face refresh failed", e);
            }
        }
        return Result.success();
    }
}
