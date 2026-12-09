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
import android.graphics.Bitmap;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.HapticFeedbackConstants;
import android.view.View;
import android.view.ViewGroup;
import android.widget.AdapterView;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.GridLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Spinner;
import android.widget.TextView;
import android.widget.Toast;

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

/** Store-style gallery: tap a face to preview it, long-press to send it straight to the watch. */
public class AstroFacesActivity extends AbstractGBActivity {
    private static final int[] REFRESH_MINUTES = {0, 180, 360, 1440};
    private static final int HERO_SIZE = 466;
    private static final int THUMB_SIZE = 240;
    private static final int GOLD = 0xFFE8C36A;
    private static final int[] NAMES = {R.string.astro_face_astrolabe, R.string.astro_face_orloj,
            R.string.astro_face_moon, R.string.astro_face_gleason};
    private static final int[] DESCRIPTIONS = {R.string.astro_face_astrolabe_desc, R.string.astro_face_orloj_desc,
            R.string.astro_face_moon_desc, R.string.astro_face_gleason_desc};

    private final ExecutorService executor = Executors.newSingleThreadExecutor();
    private final Handler main = new Handler(Looper.getMainLooper());
    private final AstroFaceRenderer.Face[] faces = AstroFaceRenderer.Face.values();
    private GBDevice device;
    private SharedPreferences prefs;
    private ImageView hero;
    private TextView heroName;
    private TextView heroDescription;
    private TextView status;
    private Button send;
    private View[] cards;
    private ImageView[] thumbs;
    private TextView[] badges;

    @Override
    protected void onCreate(final Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        device = getIntent().getParcelableExtra(GBDevice.EXTRA_DEVICE);
        if (device == null) {
            finish();
            return;
        }
        prefs = GBApplication.getDeviceSpecificSharedPrefs(device.getAddress());
        GleasonMap.ensureLoaded(this);
        setTitle(R.string.astro_faces_title);

        final int pad = dp(16);
        final LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(pad, pad, pad, pad);

        hero = new ImageView(this);
        hero.setAdjustViewBounds(true);
        root.addView(hero, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(260)));
        heroName = text(20, true);
        heroName.setGravity(Gravity.CENTER);
        heroName.setPadding(0, dp(8), 0, 0);
        root.addView(heroName);
        heroDescription = text(14, false);
        heroDescription.setGravity(Gravity.CENTER);
        heroDescription.setAlpha(0.75f);
        root.addView(heroDescription);

        final TextView hint = text(13, false);
        hint.setText(R.string.astro_face_gallery_hint);
        hint.setAlpha(0.6f);
        hint.setPadding(0, pad, 0, dp(8));
        root.addView(hint);

        final GridLayout grid = new GridLayout(this);
        grid.setColumnCount(2);
        cards = new View[faces.length];
        thumbs = new ImageView[faces.length];
        badges = new TextView[faces.length];
        for (int i = 0; i < faces.length; i++) {
            grid.addView(card(i), gridParams());
        }
        root.addView(grid, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        final TextView refreshLabel = text(14, false);
        refreshLabel.setText(R.string.astro_face_refresh);
        refreshLabel.setPadding(0, pad, 0, 0);
        root.addView(refreshLabel);
        root.addView(refreshSpinner());

        send = new Button(this);
        send.setText(R.string.astro_face_send);
        send.setOnClickListener(v -> sendNow());
        final LinearLayout.LayoutParams sendParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        sendParams.topMargin = pad;
        root.addView(send, sendParams);

        status = text(13, false);
        status.setPadding(0, pad, 0, 0);
        status.setAlpha(0.7f);
        root.addView(status);

        final ScrollView scroll = new ScrollView(this);
        scroll.addView(root);
        setContentView(scroll);

        select(AstroFaceSender.selectedFace(prefs));
        refreshBadges();
        showStatus(null);
        executor.execute(() -> {
            AstroLocation.refresh(this, prefs);
            main.post(() -> showStatus(null));
            renderThumbs();
            renderHero();
        });
    }

    @Override
    protected void onDestroy() {
        executor.shutdownNow();
        super.onDestroy();
    }

    private View card(final int index) {
        final LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setGravity(Gravity.CENTER_HORIZONTAL);
        card.setPadding(dp(8), dp(10), dp(8), dp(10));
        card.setClickable(true);
        card.setLongClickable(true);

        final FrameLayout frame = new FrameLayout(this);
        final ImageView thumb = new ImageView(this);
        thumb.setAdjustViewBounds(true);
        frame.addView(thumb, new FrameLayout.LayoutParams(dp(130), dp(130), Gravity.CENTER));
        final TextView badge = text(11, true);
        badge.setText(R.string.astro_face_on_watch);
        badge.setTextColor(0xFF1C1408);
        badge.setPadding(dp(8), dp(2), dp(8), dp(2));
        badge.setBackground(rounded(GOLD, 0, 0, 10));
        frame.addView(badge, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP | Gravity.END));
        card.addView(frame, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(136)));

        final TextView name = text(14, true);
        name.setText(NAMES[index]);
        name.setGravity(Gravity.CENTER);
        name.setMaxLines(2);
        name.setPadding(0, dp(6), 0, 0);
        card.addView(name);

        card.setOnClickListener(v -> select(faces[index]));
        card.setOnLongClickListener(v -> {
            v.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS);
            select(faces[index]);
            sendNow();
            return true;
        });
        cards[index] = card;
        thumbs[index] = thumb;
        badges[index] = badge;
        return card;
    }

    private GridLayout.LayoutParams gridParams() {
        final GridLayout.LayoutParams params = new GridLayout.LayoutParams(
                GridLayout.spec(GridLayout.UNDEFINED, 1f), GridLayout.spec(GridLayout.UNDEFINED, 1f));
        params.width = 0;
        params.setMargins(dp(4), dp(4), dp(4), dp(4));
        return params;
    }

    private Spinner refreshSpinner() {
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
            public void onItemSelected(final AdapterView<?> parent, final View view, final int position, final long id) {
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
        return refresh;
    }

    private void select(final AstroFaceRenderer.Face face) {
        prefs.edit().putString(AstroFaceSender.PREF_FACE, face.name()).apply();
        final int index = face.ordinal();
        heroName.setText(NAMES[index]);
        heroDescription.setText(DESCRIPTIONS[index]);
        for (int i = 0; i < cards.length; i++) {
            cards[i].setBackground(i == index
                    ? rounded(0x33E8C36A, GOLD, dp(2), 16)
                    : rounded(0x14FFFFFF, 0x33FFFFFF, dp(1), 16));
        }
        renderHero();
    }

    private void refreshBadges() {
        final String onWatch = prefs.getString(AstroFaceSender.PREF_ON_WATCH, null);
        for (int i = 0; i < faces.length; i++) {
            badges[i].setVisibility(faces[i].name().equals(onWatch) ? View.VISIBLE : View.GONE);
        }
    }

    private void renderHero() {
        final AstroFaceRenderer.Face face = AstroFaceSender.selectedFace(prefs);
        executor.execute(() -> {
            final Bitmap bitmap = render(face, HERO_SIZE);
            main.post(() -> {
                if (face == AstroFaceSender.selectedFace(prefs)) {
                    hero.setImageBitmap(bitmap);
                }
            });
        });
    }

    private void renderThumbs() {
        for (int i = 0; i < faces.length; i++) {
            final int index = i;
            final Bitmap bitmap = render(faces[i], THUMB_SIZE);
            main.post(() -> thumbs[index].setImageBitmap(bitmap));
        }
    }

    private Bitmap render(final AstroFaceRenderer.Face face, final int size) {
        return AstroFaceRenderer.render(face, size, size, AstroFaceSender.isRound(prefs, size, size),
                AstroFaceSender.currentSky(this, prefs));
    }

    private void sendNow() {
        if (!device.isInitialized()) {
            showStatus(getString(R.string.astro_face_not_connected));
            return;
        }
        final String name = getString(NAMES[AstroFaceSender.selectedFace(prefs).ordinal()]);
        Toast.makeText(this, getString(R.string.astro_face_sending_named, name), Toast.LENGTH_SHORT).show();
        send.setEnabled(false);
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
                send.setEnabled(true);
                refreshBadges();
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

    private TextView text(final int sp, final boolean bold) {
        final TextView view = new TextView(this);
        view.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
        if (bold) {
            view.setTypeface(view.getTypeface(), Typeface.BOLD);
        }
        return view;
    }

    private GradientDrawable rounded(final int fill, final int stroke, final int strokeWidth, final int radiusDp) {
        final GradientDrawable d = new GradientDrawable();
        d.setColor(fill);
        d.setCornerRadius(dp(radiusDp));
        if (strokeWidth > 0) {
            d.setStroke(strokeWidth, stroke);
        }
        return d;
    }

    private int dp(final int value) {
        return (int) TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, value, getResources().getDisplayMetrics());
    }
}
