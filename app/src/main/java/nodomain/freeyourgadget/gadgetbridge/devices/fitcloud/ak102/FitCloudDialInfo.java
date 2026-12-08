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

import androidx.annotation.Nullable;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

/** Watch-face slots reported by KEY_DIAL_INFO_RESPONSE. */
public final class FitCloudDialInfo {
    public final int uiNum;
    public final int uiSerial;
    public final int currentDial;
    public final int lcd;
    public final String toolVersion;
    public final List<Slot> slots;

    public static final class Slot {
        public final int index;
        public final int dialType;
        /** -1 when the slot is empty. */
        public final int dialNumber;
        public final int binVersion;
        /** 0 for slots that cannot be overwritten. */
        public final int binFlag;
        public final int sizeBytes;

        Slot(final int index, final int dialType, final int dialNumber, final int binVersion,
             final int binFlag, final int sizeBytes) {
            this.index = index;
            this.dialType = dialType;
            this.dialNumber = dialNumber;
            this.binVersion = binVersion;
            this.binFlag = binFlag;
            this.sizeBytes = sizeBytes;
        }

        @Override
        public String toString() {
            return String.format(Locale.ROOT, "slot%d(type=%d, dial=%d, ver=%d, flag=0x%02X, %d bytes)",
                    index, dialType, dialNumber, binVersion, binFlag, sizeBytes);
        }
    }

    private FitCloudDialInfo(final int uiNum, final int uiSerial, final int currentDial, final int lcd,
                             final String toolVersion, final List<Slot> slots) {
        this.uiNum = uiNum;
        this.uiSerial = uiSerial;
        this.currentDial = currentDial;
        this.lcd = lcd;
        this.toolVersion = toolVersion;
        this.slots = Collections.unmodifiableList(slots);
    }

    /** The first slot a new face may be written to, or null if the watch has none. */
    @Nullable
    public Slot firstPushableSlot() {
        for (final Slot slot : slots) {
            if (slot.binFlag != 0) {
                return slot;
            }
        }
        return null;
    }

    @Nullable
    public static FitCloudDialInfo parse(final byte[] b, @Nullable final byte[] deviceInfo) {
        if (b == null || b.length < 11) {
            return null;
        }
        final boolean threeByteNumbers = Ak102Constants.isFeatureSupported(deviceInfo, Ak102Constants.FEATURE_DIAL_3BYTE_NUMBER);
        final boolean hasSlots = Ak102Constants.isFeatureSupported(deviceInfo, Ak102Constants.FEATURE_DIAL_SLOTS);
        final boolean hasComponents = Ak102Constants.isFeatureSupported(deviceInfo, Ak102Constants.FEATURE_DIAL_COMPONENTS);

        final int uiNum = u16(b, 0);
        final int uiSerial = u16(b, 2);
        final int currentDial = threeByteNumbers
                ? ((b[6] & 0xFF) << 16) | ((b[4] & 0xFF) << 8) | (b[5] & 0xFF)
                : u16(b, 4);
        final int lcd = b[8] & 0xFF;
        final String toolVersion = (b[9] & 0xFF) + "." + (b[10] & 0xFF);

        final List<Slot> slots = new ArrayList<>();
        if (hasSlots && b.length > 11) {
            final int count = b[11] & 0xFF;
            int offset = 12;
            int pushable = 0;
            for (int i = 0; i < count && offset < b.length; i++) {
                final int dialType = b[offset] & 0xFF;
                int number;
                final int version;
                if (threeByteNumbers) {
                    number = ((b[offset + 3] & 0xFF) << 16) | ((b[offset + 1] & 0xFF) << 8) | (b[offset + 2] & 0xFF);
                    if (number == 0xFFFFFF) {
                        number = -1;
                    }
                    version = b[offset + 4] & 0xFF;
                } else {
                    number = u16(b, offset + 1);
                    if (number == 0xFFFF) {
                        number = -1;
                    }
                    version = u16(b, offset + 3);
                }
                final int size = (b[offset + 5] & 0xFF) * 32;
                offset += 6;
                if (hasComponents) {
                    final int components = b[offset] & 0xFF;
                    offset += 1 + components * 7;
                }
                int binFlag = 0;
                if (dialType != 0) {
                    pushable++;
                    if (pushable == 1) {
                        binFlag = 0xA1;
                    } else if (pushable <= 8) {
                        binFlag = 0xA3 + pushable;
                    }
                }
                slots.add(new Slot(i, dialType, number, version, binFlag, size));
            }
        }
        return new FitCloudDialInfo(uiNum, uiSerial, currentDial, lcd, toolVersion, slots);
    }

    private static int u16(final byte[] b, final int o) {
        return ((b[o] & 0xFF) << 8) | (b[o + 1] & 0xFF);
    }

    @Override
    public String toString() {
        return String.format(Locale.ROOT, "DialInfo(ui=%d/%d, current=%d, lcd=%d, tool=%s, %s)",
                uiNum, uiSerial, currentDial, lcd, toolVersion, slots);
    }
}
