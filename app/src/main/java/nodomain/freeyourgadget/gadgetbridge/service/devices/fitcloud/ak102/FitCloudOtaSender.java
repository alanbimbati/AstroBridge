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
package nodomain.freeyourgadget.gadgetbridge.service.devices.fitcloud.ak102;

import android.os.Handler;
import android.os.Looper;

import androidx.annotation.Nullable;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;

import nodomain.freeyourgadget.gadgetbridge.util.GB;

/**
 * TopStep native OTA over service 0x9966 (write ffb1, notify ffb2). Every command is a 12-byte
 * little-endian header [cmd][3 reserved][offset u32][crc16 u16][len u16] plus payload, and the
 * watch acks each one with cmd | 0x80 and a status byte.
 */
public final class FitCloudOtaSender {
    private static final Logger LOG = LoggerFactory.getLogger(FitCloudOtaSender.class);

    static final int HEADER_SIZE = 1024;
    private static final int CMD_START = 1;
    private static final int CMD_HEADER = 2;
    private static final int CMD_DATA = 3;
    private static final int CMD_END = 4;
    private static final int CMD_ERROR = 0xA0;
    private static final int STATUS_RETRY = 22;
    private static final int STATUS_NO_ACK = 128;
    private static final int MAX_ATTEMPTS = 3;
    private static final long ACK_TIMEOUT_MS = 10_000;

    public interface Io {
        void write(byte[] data, int chunkSize);

        int maxChunkSize();

        void onProgress(int percent);

        void onFinished(boolean success, @Nullable String error);
    }

    /** Parsed "TOPSTEP" container header. */
    public static final class Container {
        public final int totalLength;
        public final int crc;
        public final int entryType;

        Container(final int totalLength, final int crc, final int entryType) {
            this.totalLength = totalLength;
            this.crc = crc;
            this.entryType = entryType;
        }
    }

    private final Io io;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private byte[] file;
    private Container container;

    private int currentCmd;
    private byte[] currentFrame;
    private int currentChunk;
    private int attempts;
    private int pendingStatus = STATUS_NO_ACK;
    private int offset;
    private int packetSize;
    private int blockSize;
    private int lastBlockLength;
    private boolean running;

    private final Runnable timeout = this::onTimeout;

    public FitCloudOtaSender(final Io io) {
        this.io = io;
    }

    public boolean isRunning() {
        return running;
    }

    @Nullable
    public static Container parseContainer(final byte[] data) {
        if (data == null || data.length < HEADER_SIZE
                || !"TOPSTEP".equals(new String(data, 0, 7, StandardCharsets.US_ASCII))) {
            return null;
        }
        final ByteBuffer b = ByteBuffer.wrap(data).order(ByteOrder.LITTLE_ENDIAN);
        final int total = b.getInt(12);
        final int crc = b.getShort(16) & 0xFFFF;
        final int entries = data[19] & 0xFF;
        int type = 0;
        int pos = 32;
        for (int i = 0; i < entries && pos + 1 < data.length; i++) {
            final int entryType = data[pos + 1] & 0xFF;
            if (i == 0) {
                type = entryType;
            } else if (entryType != type) {
                type = 0;
            }
            final int size = data[pos] & 0xFF;
            if (size == 0) {
                break;
            }
            pos += size;
        }
        return new Container(total, crc, type);
    }

    /** CRC-16/ARC (reflected 0xA001, init 0), as used for every OTA payload. */
    public static int crc16(final byte[] data, final int from, final int to) {
        int crc = 0;
        for (int i = from; i < to; i++) {
            crc ^= data[i] & 0xFF;
            for (int bit = 0; bit < 8; bit++) {
                crc = (crc & 1) != 0 ? (crc >>> 1) ^ 0xA001 : crc >>> 1;
            }
        }
        return crc;
    }

    public void start(final byte[] data) {
        container = parseContainer(data);
        if (container == null) {
            io.onFinished(false, "not a TOPSTEP container");
            return;
        }
        if (container.totalLength != data.length) {
            io.onFinished(false, "container length " + container.totalLength + " != file " + data.length);
            return;
        }
        file = data;
        running = true;
        offset = 0;
        final byte[] reserved = new byte[]{(byte) container.entryType, 0, 0};
        send(CMD_START, reserved, 0, null);
    }

    public void cancel() {
        if (running) {
            finish(false, "cancelled");
        }
    }

    private void send(final int cmd, final byte[] reserved, final int fileOffset, @Nullable final byte[] payload) {
        final int len = payload == null ? 0 : payload.length;
        final ByteBuffer frame = ByteBuffer.allocate(12 + len).order(ByteOrder.LITTLE_ENDIAN);
        frame.put((byte) cmd);
        frame.put(reserved, 0, 3);
        frame.putInt(fileOffset);
        frame.putShort((short) (len == 0 ? 0 : crc16(payload, 0, len)));
        frame.putShort((short) len);
        if (payload != null) {
            frame.put(payload);
        }
        currentCmd = cmd;
        currentFrame = frame.array();
        currentChunk = Math.min(packetSize > 0 ? packetSize : 20, io.maxChunkSize());
        attempts = 1;
        transmit();
    }

    private void transmit() {
        pendingStatus = STATUS_NO_ACK;
        handler.removeCallbacks(timeout);
        handler.postDelayed(timeout, ACK_TIMEOUT_MS);
        io.write(currentFrame, currentCmd == CMD_START ? currentFrame.length : currentChunk);
    }

    private void onTimeout() {
        if (!running) {
            return;
        }
        if (pendingStatus == STATUS_RETRY && attempts < MAX_ATTEMPTS) {
            attempts++;
            LOG.warn("OTA cmd {} retry {}", currentCmd, attempts);
            transmit();
            return;
        }
        finish(false, "no ack for cmd " + currentCmd + " (status " + pendingStatus + ")");
    }

    public void onNotify(final byte[] value) {
        if (!running || value.length < 12) {
            return;
        }
        final ByteBuffer b = ByteBuffer.wrap(value).order(ByteOrder.LITTLE_ENDIAN);
        final int cmd = value[0] & 0xFF;
        final int len = b.getShort(10) & 0xFFFF;
        int status = len > 0 && value.length > 12 ? value[12] & 0xFF : STATUS_NO_ACK;

        if (cmd == CMD_ERROR) {
            pendingStatus = status == 0 ? STATUS_RETRY : status;
            LOG.warn("OTA error notification: {}", GB.hexdump(value));
            return;
        }
        if (cmd != currentCmd + 0x80) {
            LOG.warn("OTA unexpected ack {} while waiting for {}", cmd, currentCmd);
            return;
        }
        if (cmd == CMD_START + 0x80) {
            if (value.length < 32) {
                finish(false, "short start ack");
                return;
            }
            status = 0;
            onStartAck(b.getInt(16), b.getInt(20), b.getInt(24), (b.getShort(28) & 0xFFFF) / 10 * 10, b.getShort(30) & 0xFFFF);
            return;
        }
        if (status == STATUS_RETRY && attempts < MAX_ATTEMPTS) {
            attempts++;
            transmit();
            return;
        }
        if (status != 0) {
            finish(false, "watch refused cmd " + currentCmd + " with status " + status);
            return;
        }
        handler.removeCallbacks(timeout);
        switch (currentCmd) {
            case CMD_HEADER:
                offset = HEADER_SIZE;
                sendNextBlock();
                break;
            case CMD_DATA:
                offset += lastBlockLength;
                sendNextBlock();
                break;
            case CMD_END:
                finish(true, null);
                break;
        }
    }

    private void onStartAck(final int deviceLength, final int deviceCrc, final int resumeOffset,
                            final int packet, final int block) {
        handler.removeCallbacks(timeout);
        LOG.info("OTA start ack: length={} crc={} resume={} packet={} block={}",
                deviceLength, deviceCrc, resumeOffset, packet, block);
        packetSize = packet > 0 ? packet : 20;
        blockSize = block > 0 ? block : 4096;
        if (deviceLength != container.totalLength || deviceCrc != container.crc || resumeOffset == 0
                || resumeOffset > file.length) {
            send(CMD_HEADER, new byte[3], 0, Arrays.copyOfRange(file, 0, HEADER_SIZE));
        } else {
            offset = resumeOffset;
            sendNextBlock();
        }
    }

    private void sendNextBlock() {
        io.onProgress((int) Math.min(99, offset * 100L / file.length));
        if (offset >= file.length) {
            send(CMD_END, new byte[3], 0, null);
            return;
        }
        final byte[] block = Arrays.copyOfRange(file, offset, Math.min(offset + blockSize, file.length));
        lastBlockLength = block.length;
        send(CMD_DATA, new byte[3], offset, block);
    }

    private void finish(final boolean success, @Nullable final String error) {
        running = false;
        handler.removeCallbacks(timeout);
        if (success) {
            io.onProgress(100);
        }
        io.onFinished(success, error);
    }
}
