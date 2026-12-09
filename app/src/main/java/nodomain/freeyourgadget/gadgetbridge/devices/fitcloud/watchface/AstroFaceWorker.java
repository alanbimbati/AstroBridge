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
import androidx.work.WorkManager;
import androidx.work.Worker;
import androidx.work.WorkerParameters;

import nodomain.freeyourgadget.gadgetbridge.impl.GBDevice;

/** Periodic refreshes are gone: a job left over from an older version cancels itself on its next run. */
public class AstroFaceWorker extends Worker {
    public AstroFaceWorker(@NonNull final Context context, @NonNull final WorkerParameters params) {
        super(context, params);
    }

    public static void cancel(final Context context, final GBDevice device) {
        WorkManager.getInstance(context).cancelUniqueWork("astro_face_" + device.getAddress());
    }

    @NonNull
    @Override
    public Result doWork() {
        WorkManager.getInstance(getApplicationContext()).cancelWorkById(getId());
        return Result.success();
    }
}
