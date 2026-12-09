package nodomain.freeyourgadget.gadgetbridge.service.devices.fitcloud.ak102;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import nodomain.freeyourgadget.gadgetbridge.util.GB;

public class RealtekDfuSenderTest {
    @Test
    public void checksumXorsWordsAndSwapsBytes() {
        // Words 0x0201 ^ 0x0403 = 0x0602, swapped to 0x0206; the trailing odd byte is ignored.
        assertEquals(0x0206, RealtekDfuSender.checksum(new byte[]{1, 2, 3, 4, 9}));
    }

    @Test
    public void findsHeaderBehindTlvBlock() {
        final byte[] f = new byte[512 + 1024 + 100];
        f[0] = 1;
        f[2] = 2;
        f[512] = 5;
        f[512 + 8] = (byte) (f.length - 512 - 1024);
        assertEquals(512, RealtekDfuSender.imageOffset(f));
        assertTrue(RealtekDfuSender.isImage(f));
        f[512 + 8]++;
        assertFalse(RealtekDfuSender.isImage(f));
    }

    @Test
    public void flagsFollowProtocolType() {
        // EF14: FFF1 as read from the watch, protocol type 0x0014
        final byte[] info = GB.hexStringToByteArray("0B001D005A0100F70000000000");
        assertEquals(0x1D, RealtekDfuSender.flags(info, new byte[]{0x14, 0}));
        assertEquals(0x00, RealtekDfuSender.flags(info, new byte[]{0x10, 0}));
        assertEquals(0x00, RealtekDfuSender.flags(null, null));
    }
}
