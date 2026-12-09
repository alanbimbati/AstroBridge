package nodomain.freeyourgadget.gadgetbridge.devices.fitcloud.watchface;

import static org.junit.Assert.assertEquals;
import static org.junit.Assume.assumeTrue;

import android.graphics.Bitmap;

import org.junit.Test;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;

import java.io.File;
import java.io.FileOutputStream;

import nodomain.freeyourgadget.gadgetbridge.test.TestBase;

@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = 35)
public class AstroFaceRendererTest extends TestBase {
    private static final String ENV_OUTPUT = "ASTRO_FACE_PREVIEW_DIR";

    @Test
    public void sunPositionAtJ2000() {
        // Meeus: apparent longitude near 280.37 deg at 2000-01-01 12:00 TT.
        final Sky sky = Sky.at(946728000000L, 45.46, 9.19);
        assertEquals(280.4, sky.sunLongitude, 0.1);
    }

    @Test
    public void fullMoonOn2026Dec24() {
        // Full moon 2026-12-24 01:28 UTC.
        final Sky sky = Sky.at(1798075680000L, 45.46, 9.19);
        assertEquals(180, sky.moonElongation(), 1.5);
    }

    @Test
    public void renderPreviews() throws Exception {
        final String output = System.getenv(ENV_OUTPUT);
        assumeTrue(output != null && !output.isEmpty());
        final File dir = new File(output);
        dir.mkdirs();
        try (java.io.InputStream land = new java.io.FileInputStream("src/main/assets/astro_land.bin")) {
            GleasonMap.load(land);
        }
        final long[] times = {1796760000000L, 1796792400000L, System.currentTimeMillis()};
        for (final AstroFaceRenderer.Face face : AstroFaceRenderer.Face.values()) {
            for (int t = 0; t < times.length; t++) {
                final Sky sky = Sky.at(times[t], 45.46, 9.19);
                write(AstroFaceRenderer.render(face, 466, 466, true, sky), new File(dir, face + "_round_" + t + ".png"));
                write(AstroFaceRenderer.render(face, 410, 502, false, sky), new File(dir, face + "_rect_" + t + ".png"));
            }
        }
    }

    private static void write(final Bitmap bitmap, final File file) throws Exception {
        try (FileOutputStream out = new FileOutputStream(file)) {
            bitmap.compress(Bitmap.CompressFormat.PNG, 100, out);
        }
    }
}
