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

import android.content.SharedPreferences;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.ViewGroup;
import android.widget.AdapterView;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.RadioButton;
import android.widget.RadioGroup;
import android.widget.ScrollView;
import android.widget.Spinner;
import android.widget.TextView;

import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import nodomain.freeyourgadget.gadgetbridge.GBApplication;
import nodomain.freeyourgadget.gadgetbridge.R;
import nodomain.freeyourgadget.gadgetbridge.activities.AbstractGBActivity;
import nodomain.freeyourgadget.gadgetbridge.devices.fitcloud.ak102.Ak102Constants;
import nodomain.freeyourgadget.gadgetbridge.devices.fitcloud.ak102.FitCloudDialInfo;
import nodomain.freeyourgadget.gadgetbridge.impl.GBDevice;
import nodomain.freeyourgadget.gadgetbridge.util.GB;

public class AstroFacesActivity extends AbstractGBActivity {
    private static final int[] REFRESH_MINUTES = {0, 180, 360, 1440};
    private static final int PREVIEW_SIZE = 466;

    private final ExecutorService executor = Executors.newSingleThreadExecutor();
    private final Handler main = new Handler(Looper.getMainLooper());
    private GBDevice device;
    private SharedPreferences prefs;
    private ImageView preview;
    private TextView status;

    @Override
    protected void onCreate(final Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        device = getIntent().getParcelableExtra(GBDevice.EXTRA_DEVICE);
        if (device == null) {
            finish();
            return;
        }
        prefs = GBApplication.getDeviceSpecificSharedPrefs(device.getAddress());
        setTitle(R.string.astro_faces_title);

        final int pad = dp(16);
        final LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(pad, pad, pad, pad);

        preview = new ImageView(this);
        preview.setAdjustViewBounds(true);
        root.addView(preview, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(300)));

        final RadioGroup faces = new RadioGroup(this);
        final AstroFaceRenderer.Face selected = AstroFaceSender.selectedFace(prefs);
        final int[] names = {R.string.astro_face_astrolabe, R.string.astro_face_orloj, R.string.astro_face_moon};
        for (final AstroFaceRenderer.Face face : AstroFaceRenderer.Face.values()) {
            final RadioButton button = new RadioButton(this);
            button.setId(face.ordinal() + 1);
            button.setText(names[face.ordinal()]);
            button.setChecked(face == selected);
            faces.addView(button);
        }
        faces.setOnCheckedChangeListener((group, id) -> {
            prefs.edit().putString(AstroFaceSender.PREF_FACE, AstroFaceRenderer.Face.values()[id - 1].name()).apply();
            renderPreview();
        });
        root.addView(faces);

        final TextView refreshLabel = new TextView(this);
        refreshLabel.setText(R.string.astro_face_refresh);
        refreshLabel.setPadding(0, pad, 0, 0);
        root.addView(refreshLabel);
        final Spinner refresh = new Spinner(this);
        refresh.setAdapter(new ArrayAdapter<>(this, android.R.layout.simple_spinner_dropdown_item,
                getResources().getStringArray(R.array.astro_face_refresh_entries)));
        final int current = AstroFaceWorker.minutes(this, device, prefs);
        for (int i = 0; i < REFRESH_MINUTES.length; i++) {
            if (REFRESH_MINUTES[i] == current) {
                refresh.setSelection(i);
            }
        }
        refresh.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            @Override
            public void onItemSelected(final AdapterView<?> parent, final android.view.View view, final int position, final long id) {
                final int minutes = REFRESH_MINUTES[position];
                if (minutes != prefs.getInt(AstroFaceSender.PREF_REFRESH_MINUTES, 0)) {
                    prefs.edit().putInt(AstroFaceSender.PREF_REFRESH_MINUTES, minutes).apply();
                    AstroFaceWorker.schedule(AstroFacesActivity.this, device, minutes);
                }
            }

            @Override
            public void onNothingSelected(final AdapterView<?> parent) {
            }
        });
        root.addView(refresh);

        final Button send = new Button(this);
        send.setText(R.string.astro_face_send);
        send.setOnClickListener(v -> sendNow(send));
        final LinearLayout.LayoutParams sendParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        sendParams.topMargin = pad;
        root.addView(send, sendParams);

        status = new TextView(this);
        status.setPadding(0, pad, 0, 0);
        status.setGravity(Gravity.START);
        root.addView(status);

        final ScrollView scroll = new ScrollView(this);
        scroll.addView(root);
        setContentView(scroll);
        executor.execute(() -> {
            AstroLocation.refresh(this, prefs);
            main.post(() -> showStatus(null));
        });
        renderPreview();
        showStatus(null);
    }

    @Override
    protected void onDestroy() {
        executor.shutdownNow();
        super.onDestroy();
    }

    private void renderPreview() {
        final AstroFaceRenderer.Face face = AstroFaceSender.selectedFace(prefs);
        executor.execute(() -> {
            final Sky sky = AstroFaceSender.currentSky(this, prefs);
            final android.graphics.Bitmap bitmap = AstroFaceRenderer.render(face, PREVIEW_SIZE, PREVIEW_SIZE,
                    AstroFaceSender.isRound(prefs, PREVIEW_SIZE, PREVIEW_SIZE), sky);
            main.post(() -> preview.setImageBitmap(bitmap));
        });
    }

    private void sendNow(final Button button) {
        if (!device.isInitialized()) {
            showStatus(getString(R.string.astro_face_not_connected));
            return;
        }
        button.setEnabled(false);
        showStatus(getString(R.string.astro_face_preparing));
        executor.execute(() -> {
            String result;
            try {
                AstroFaceSender.send(this, device);
                result = getString(R.string.astro_face_sent);
            } catch (final Exception e) {
                result = getString(R.string.astro_face_error, e.getMessage());
            }
            final String message = result;
            main.post(() -> {
                button.setEnabled(true);
                showStatus(message);
            });
        });
    }

    private void showStatus(final String message) {
        final Sky sky = AstroFaceSender.currentSky(this, prefs);
        final String hex = prefs.getString(Ak102Constants.PREF_DIAL_INFO, null);
        final FitCloudDialInfo info = hex == null ? null : FitCloudDialInfo.parse(GB.hexStringToByteArray(hex), null);
        final StringBuilder sb = new StringBuilder();
        if (message != null) {
            sb.append(message).append("\n\n");
        }
        sb.append(String.format(Locale.ROOT, "%.3f°, %.3f°", sky.latitude, sky.longitude));
        if (info != null) {
            sb.append(String.format(Locale.ROOT, "\nlcd %d · tool %s", info.lcd, info.toolVersion));
        }
        sb.append('\n').append(AstroFaceSender.platformSummary(prefs));
        status.setText(sb);
    }

    private int dp(final int value) {
        return (int) TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, value, getResources().getDisplayMetrics());
    }
}
