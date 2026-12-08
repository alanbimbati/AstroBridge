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

import org.json.JSONArray;
import org.json.JSONObject;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

import nodomain.freeyourgadget.gadgetbridge.util.FileUtils;

/**
 * Custom-dial templates from TopStep's public dial service. Only the screen code and the
 * template tool version are sent; downloads are cached so later refreshes work offline.
 */
public final class FitCloudDialTemplates {
    private static final Logger LOG = LoggerFactory.getLogger(FitCloudDialTemplates.class);
    private static final String API = "https://fitcloud.hetangsmart.com";

    public static final class Template {
        public final String name;
        public final String binUrl;
        public final int binSize;

        Template(final String name, final String binUrl, final int binSize) {
            this.name = name;
            this.binUrl = binUrl;
            this.binSize = binSize;
        }
    }

    private FitCloudDialTemplates() {
    }

    public static List<Template> listCustom(final int lcd, final String toolVersion) throws IOException {
        return parse(post("/public/dial/custom", "lcd=" + lcd + "&toolVersion=" + enc(toolVersion)), "styleName");
    }

    /** GUI-format templates; platform is TopStep's chip family name (gui, gui-8773, gui-5681, gui-579X). */
    public static List<Template> listCustomGui(final int lcd, final String toolVersion, final String platform) throws IOException {
        return parse(post("/public/dial/customgui",
                "lcd=" + lcd + "&toolVersion=" + enc(toolVersion) + "&platform=" + enc(platform)), "name");
    }

    private static List<Template> parse(final String body, final String nameField) throws IOException {
        final List<Template> out = new ArrayList<>();
        try {
            final JSONObject root = new JSONObject(body);
            final JSONArray data = root.optJSONArray("data");
            for (int i = 0; data != null && i < data.length(); i++) {
                final JSONObject o = data.getJSONObject(i);
                final String url = o.optString("binUrl", "");
                if (!url.isEmpty()) {
                    out.add(new Template(o.optString(nameField, "style" + i), url, o.optInt("binSize")));
                }
            }
        } catch (final Exception e) {
            throw new IOException("unexpected template list: " + body, e);
        }
        LOG.info("Dial templates: {}", out.size());
        return out;
    }

    /** Downloads a template once and returns the cached bytes afterwards. */
    public static byte[] fetch(final Context context, final Template template) throws IOException {
        final File dir = new File(context.getFilesDir(), "fitcloud_templates");
        if (!dir.isDirectory() && !dir.mkdirs()) {
            throw new IOException("cannot create " + dir);
        }
        final String fileName = template.binUrl.replaceAll("[^A-Za-z0-9._-]", "_");
        final File cached = new File(dir, fileName.substring(Math.max(0, fileName.length() - 120)));
        if (cached.isFile() && cached.length() > 0) {
            return FileUtils.readAll(cached);
        }
        final HttpURLConnection conn = (HttpURLConnection) new URL(template.binUrl).openConnection();
        conn.setConnectTimeout(15000);
        conn.setReadTimeout(30000);
        final byte[] data;
        try (InputStream in = conn.getInputStream()) {
            data = FileUtils.readAll(in, 16 * 1024 * 1024);
        } finally {
            conn.disconnect();
        }
        try (FileOutputStream out = new FileOutputStream(cached)) {
            out.write(data);
        }
        return data;
    }

    public static boolean hasCached(final Context context) {
        final File[] files = new File(context.getFilesDir(), "fitcloud_templates").listFiles();
        return files != null && files.length > 0;
    }

    /** The most recently downloaded template, for refreshes while offline. */
    public static byte[] latestCached(final Context context) throws IOException {
        final File[] files = new File(context.getFilesDir(), "fitcloud_templates").listFiles();
        File newest = null;
        for (int i = 0; files != null && i < files.length; i++) {
            if (newest == null || files[i].lastModified() > newest.lastModified()) {
                newest = files[i];
            }
        }
        if (newest == null) {
            throw new IOException("no cached template");
        }
        return FileUtils.readAll(newest);
    }

    private static String post(final String path, final String form) throws IOException {
        final HttpURLConnection conn = (HttpURLConnection) new URL(API + path).openConnection();
        conn.setConnectTimeout(15000);
        conn.setReadTimeout(30000);
        conn.setRequestMethod("POST");
        conn.setDoOutput(true);
        conn.setRequestProperty("Content-Type", "application/x-www-form-urlencoded");
        try (OutputStream out = conn.getOutputStream()) {
            out.write(form.getBytes(StandardCharsets.UTF_8));
        }
        try (InputStream in = conn.getInputStream(); ByteArrayOutputStream buf = new ByteArrayOutputStream()) {
            final byte[] chunk = new byte[8192];
            int n;
            while ((n = in.read(chunk)) > 0) {
                buf.write(chunk, 0, n);
            }
            return buf.toString("UTF-8");
        } finally {
            conn.disconnect();
        }
    }

    private static String enc(final String s) throws IOException {
        return URLEncoder.encode(s, "UTF-8");
    }
}
