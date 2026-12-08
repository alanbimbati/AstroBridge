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
package nodomain.freeyourgadget.gadgetbridge.devices.fitcloud.ak102;

import android.app.Activity;
import android.content.Context;
import android.net.Uri;

import androidx.annotation.NonNull;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;

import nodomain.freeyourgadget.gadgetbridge.R;
import nodomain.freeyourgadget.gadgetbridge.activities.install.FwAppInstallerActivity;
import nodomain.freeyourgadget.gadgetbridge.activities.install.InstallActivity;
import nodomain.freeyourgadget.gadgetbridge.devices.InstallHandler;
import nodomain.freeyourgadget.gadgetbridge.impl.GBDevice;
import nodomain.freeyourgadget.gadgetbridge.model.GenericItem;

/** Accepts watch-face files packed in the TopStep "TOPSTEP" OTA container. */
public class FitCloudDialInstallHandler implements InstallHandler {
    private final Context context;
    private final boolean valid;

    public FitCloudDialInstallHandler(final Uri uri, final Context context) {
        this.context = context;
        boolean ok = false;
        try (InputStream in = context.getContentResolver().openInputStream(uri)) {
            final byte[] magic = new byte[7];
            ok = in != null && in.read(magic) == 7
                    && "TOPSTEP".equals(new String(magic, StandardCharsets.US_ASCII));
        } catch (final Exception ignored) {
        }
        valid = ok;
    }

    @NonNull
    @Override
    public Class<? extends Activity> getInstallActivity() {
        return FwAppInstallerActivity.class;
    }

    @Override
    public boolean isValid() {
        return valid;
    }

    @Override
    public void validateInstallation(@NonNull final InstallActivity installActivity, @NonNull final GBDevice device) {
        if (!device.isInitialized()) {
            installActivity.setInfoText(context.getString(R.string.fwapp_install_device_not_ready));
            installActivity.setInstallEnabled(false);
            return;
        }
        final GenericItem item = new GenericItem(context.getString(R.string.kind_watchface));
        item.setIcon(R.drawable.ic_watchface);
        installActivity.setInstallItem(item);
        installActivity.setInfoText(context.getString(R.string.fitcloud_dial_ready));
        installActivity.setInstallEnabled(true);
    }

    @Override
    public void onStartInstall(@NonNull final GBDevice device) {
    }
}
