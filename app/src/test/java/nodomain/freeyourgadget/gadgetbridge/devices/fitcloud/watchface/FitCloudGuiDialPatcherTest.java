package nodomain.freeyourgadget.gadgetbridge.devices.fitcloud.watchface;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assume.assumeTrue;

import android.graphics.Bitmap;

import org.junit.Test;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;

import java.io.File;
import java.io.FileOutputStream;
import java.nio.file.Files;

import nodomain.freeyourgadget.gadgetbridge.test.TestBase;

@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = 35)
public class FitCloudGuiDialPatcherTest extends TestBase {
    @Test
    public void crcMatchesFitCloudPro() {
        // CRC-16/BUYPASS check value for "123456789".
        assertEquals(0xFEE8, FitCloudGuiDialPatcher.crc16("123456789".getBytes(), 0, 9));
    }

    // Real templates are TopStep's, so they are not checked in: point ASTRO_GUI_TEMPLATE at a downloaded one.
    @Test
    public void patchRealTemplate() throws Exception {
        final String path = System.getenv("ASTRO_GUI_TEMPLATE");
        assumeTrue(path != null);
        final byte[] template = Files.readAllBytes(new File(path).toPath());
        if (FitCloudGuiDialPatcher.isContainer(template)) {
            assertEquals((template[16] & 0xFF) | (template[17] & 0xFF) << 8, FitCloudGuiDialPatcher.crc16(template, 1024, template.length));
        } else {
            final byte[] copy = template.clone();
            FitCloudDialPatcher.writeCrc(copy);
            assertArrayEquals(template, copy);
        }

        final FitCloudDialPatcher.Size bg = FitCloudGuiDialPatcher.backgroundSize(template);
        final FitCloudDialPatcher.Size pv = FitCloudGuiDialPatcher.previewSize(template);
        final Sky sky = Sky.at(1798075680000L, 45.28, 10.87);
        final Bitmap face = AstroFaceRenderer.render(AstroFaceRenderer.Face.ASTROLABE, bg.width, bg.height, true, sky);
        final byte[] dial = FitCloudGuiDialPatcher.patch(template, face, Bitmap.createScaledBitmap(face, pv.width, pv.height, true));
        assertEquals(template.length, dial.length);
        try (FileOutputStream out = new FileOutputStream(path + ".patched")) {
            out.write(dial);
        }
    }
}
