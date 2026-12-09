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
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.net.Uri;
import android.os.Bundle;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.util.List;

import nodomain.freeyourgadget.gadgetbridge.GBApplication;
import nodomain.freeyourgadget.gadgetbridge.R;
import nodomain.freeyourgadget.gadgetbridge.devices.fitcloud.ak102.Ak102Constants;
import nodomain.freeyourgadget.gadgetbridge.devices.fitcloud.ak102.FitCloudDialInfo;
import nodomain.freeyourgadget.gadgetbridge.impl.GBDevice;
import nodomain.freeyourgadget.gadgetbridge.util.GB;

/** Renders an astronomical face, packs it into the watch's custom-dial template and installs it. */
public final class AstroFaceSender {
    private static final Logger LOG = LoggerFactory.getLogger(AstroFaceSender.class);

    public static final String PREF_FACE = "astro_face";
    public static final String PREF_REFRESH_MINUTES = "astro_face_refresh_minutes";
    public static final String PREF_TEMPLATE_INDEX = "astro_face_template";
    public static final String PREF_ON_WATCH = "astro_face_on_watch";
    private static final String PREF_TEMPLATE_GUI = "astro_face_template_gui";

    // Milan, used until the user sets a location in the Gadgetbridge settings.
    private static final float DEFAULT_LATITUDE = 45.4642f;
    private static final float DEFAULT_LONGITUDE = 9.19f;

    private AstroFaceSender() {
    }

    public static AstroFaceRenderer.Face selectedFace(final SharedPreferences prefs) {
        try {
            return AstroFaceRenderer.Face.valueOf(prefs.getString(PREF_FACE, AstroFaceRenderer.Face.ASTROLABE.name()));
        } catch (final IllegalArgumentException e) {
            return AstroFaceRenderer.Face.ASTROLABE;
        }
    }

    public static Sky currentSky(final Context context, final SharedPreferences prefs) {
        if (prefs.contains(AstroLocation.PREF_LATITUDE)) {
            return Sky.at(System.currentTimeMillis(),
                    prefs.getFloat(AstroLocation.PREF_LATITUDE, DEFAULT_LATITUDE),
                    prefs.getFloat(AstroLocation.PREF_LONGITUDE, DEFAULT_LONGITUDE));
        }
        final float[] lonLat = GBApplication.getPrefs().getLongLat(context);
        final boolean unset = lonLat[0] == 0 && lonLat[1] == 0;
        return Sky.at(System.currentTimeMillis(),
                unset ? DEFAULT_LATITUDE : lonLat[1],
                unset ? DEFAULT_LONGITUDE : lonLat[0]);
    }

    public static boolean isRound(final SharedPreferences prefs, final int width, final int height) {
        final String shape = prefs.getString(Ak102Constants.PREF_SHAPE, null);
        if (shape != null && shape.length() >= 4) {
            return GB.hexStringToByteArray(shape)[1] != 0;
        }
        return width == height;
    }

    /** Blocking: network for the first template download, then rendering and file I/O. */
    public static void send(final Context context, final GBDevice device) throws IOException {
        final SharedPreferences prefs = GBApplication.getDeviceSpecificSharedPrefs(device.getAddress());
        final byte[] template = loadTemplate(context, prefs);
        final boolean gui = FitCloudGuiDialPatcher.isContainer(template) || prefs.getBoolean(PREF_TEMPLATE_GUI, false);
        final FitCloudDialPatcher.Size bg = gui ? FitCloudGuiDialPatcher.backgroundSize(template) : FitCloudDialPatcher.backgroundSize(template);
        final FitCloudDialPatcher.Size pv = gui ? FitCloudGuiDialPatcher.previewSize(template) : FitCloudDialPatcher.previewSize(template);
        final boolean round = isRound(prefs, bg.width, bg.height);
        AstroLocation.refresh(context, prefs);
        final Sky sky = currentSky(context, prefs);
        final AstroFaceRenderer.Face face = selectedFace(prefs);
        GleasonMap.ensureLoaded(context);
        final Bitmap background = AstroFaceRenderer.render(face, bg.width, bg.height, round, sky);
        final Bitmap preview = Bitmap.createScaledBitmap(background, pv.width, pv.height, true);
        final byte[] dial = gui ? FitCloudGuiDialPatcher.patch(template, background, preview)
                : FitCloudDialPatcher.patch(template, background, preview);

        final File out = new File(context.getCacheDir(), "astro_face.bin");
        try (FileOutputStream stream = new FileOutputStream(out)) {
            stream.write(dial);
        }
        LOG.info("Sending {} face {}x{} ({} bytes) to {}", face, bg.width, bg.height, dial.length, device.getAddress());
        GBApplication.deviceService(device).onInstallApp(Uri.fromFile(out), new Bundle());
        prefs.edit().putString(PREF_ON_WATCH, face.name()).apply();
    }

    private static byte[] loadTemplate(final Context context, final SharedPreferences prefs) throws IOException {
        final String hex = prefs.getString(Ak102Constants.PREF_DIAL_INFO, null);
        final FitCloudDialInfo info = hex == null ? null : FitCloudDialInfo.parse(GB.hexStringToByteArray(hex), null);
        if (info == null) {
            return cachedOr(context, context.getString(R.string.astro_face_no_dial_info));
        }
        final List<FitCloudDialTemplates.Template> templates;
        try {
            final List<FitCloudDialTemplates.Template> gui =
                    FitCloudDialTemplates.listCustomGui(info.lcd, info.toolVersion, guiPlatform(deviceInfo(prefs)));
            templates = !gui.isEmpty() ? gui : FitCloudDialTemplates.listCustom(info.lcd, info.toolVersion);
            prefs.edit().putBoolean(PREF_TEMPLATE_GUI, !gui.isEmpty()).apply();
        } catch (final IOException e) {
            LOG.warn("Template list failed, trying the cache", e);
            return cachedOr(context, context.getString(R.string.astro_face_template_download_failed, e.getMessage()));
        }
        if (templates.isEmpty()) {
            return cachedOr(context, context.getString(R.string.astro_face_no_template, info.lcd, info.toolVersion));
        }
        final int index = Math.min(prefs.getInt(PREF_TEMPLATE_INDEX, 0), templates.size() - 1);
        try {
            return FitCloudDialTemplates.fetch(context, templates.get(index));
        } catch (final IOException e) {
            LOG.warn("Template download failed, trying the cache", e);
            return cachedOr(context, context.getString(R.string.astro_face_template_download_failed, e.getMessage()));
        }
    }

    // Offline refreshes reuse the last template; without one, the real cause is what the user needs to see.
    private static byte[] cachedOr(final Context context, final String reason) throws IOException {
        if (!FitCloudDialTemplates.hasCached(context)) {
            throw new IOException(reason);
        }
        return FitCloudDialTemplates.latestCached(context);
    }

    static String platformSummary(final SharedPreferences prefs) {
        final byte[] info = deviceInfo(prefs);
        return (info == null ? "no device info" : "info " + info.length + "B")
                + " · " + guiPlatform(info)
                + " · OTA " + (Ak102Constants.isFeatureSupported(info, Ak102Constants.FEATURE_PLATFORM_OTA) ? "yes" : "no");
    }

    private static byte[] deviceInfo(final SharedPreferences prefs) {
        final String hex = prefs.getString(Ak102Constants.PREF_DEVICE_INFO, null);
        return hex == null ? null : GB.hexStringToByteArray(hex);
    }

    /** FitCloudPro's chip-family detection from the device-info blob, mapped to the server's name. */
    static String guiPlatform(final byte[] info) {
        int platform = 0;
        if (info != null && info.length > 38 && info.length > (info[38] & 0xFF) + 43) {
            final int marker = info[(info[38] & 0xFF) + 43] & 0xFF;
            platform = marker == 1 ? 6 : marker != 0 ? 1 : 0;
        }
        if (platform == 0) {
            platform = Ak102Constants.isFeatureSupported(info, 27) ? 5
                    : Ak102Constants.isFeatureSupported(info, 26) ? 4 : 1;
        }
        switch (platform) {
            case 4:
                return "gui-8773";
            case 5:
                return "gui-5681";
            case 6:
                return "gui-579X";
            default:
                return "gui";
        }
    }
}
