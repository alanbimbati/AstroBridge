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

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.Arrays;

import javax.crypto.Cipher;
import javax.crypto.spec.SecretKeySpec;

import nodomain.freeyourgadget.gadgetbridge.util.GB;

/**
 * Realtek RTL8762 "silent" GATT DFU (DFU service 6287: control point 6487, data 6387), as the
 * Realsil SDK in FitCloudPro does it for watch faces.
 */
public final class RealtekDfuSender {
    private static final Logger LOG = LoggerFactory.getLogger(RealtekDfuSender.class);

    public interface Io {
        void writeControl(byte[] data);

        /** Queues data writes without response, then runs {@code after} once they went out. */
        void writeData(byte[] data, int chunkSize, Runnable after);

        void onProgress(int percent);

        void onFinished(boolean success, String error);
    }

    private static final int OP_START = 0x01;
    private static final int OP_OFFSET = 0x02;
    private static final int OP_VALIDATE = 0x03;
    private static final int OP_ACTIVATE = 0x04;
    private static final int OP_RESET = 0x05;
    private static final int OP_IMAGE_INFO = 0x06;
    private static final int OP_BUFFER_CHECK = 0x09;
    private static final int OP_BUFFER_CRC = 0x0A;
    private static final int RESPONSE = 0x10;
    private static final int STATUS_OK = 1;
    private static final int HEADER = 12;
    private static final int PLAIN_PACKET = 20;
    private static final int PLAIN_BATCH = 4096;
    private static final long REPLY_TIMEOUT_MS = 20000;
    private static final long BUFFER_CHECK_TIMEOUT_MS = 1600;
    private static final int MAX_RETRIES = 3;
    private static final int FLAG_BUFFER_CHECK = 1;
    private static final int FLAG_AES = 2;
    private static final int FLAG_AES_ALL_BLOCKS = 4;
    // Realsil SDK default image key (AES-256), used when the watch asks for encryption.
    private static final byte[] AES_KEY = GB.hexStringToByteArray("4e46f8c5092b29e29a971a0cd1f610fb1f6763df807a7e70960d4cd3118e601a");

    private enum State { IDLE, BUFFER_CHECK, IMAGE_INFO, START, BUFFERS, VALIDATE }

    private final Io io;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private State state = State.IDLE;
    private byte[] file;
    private int base;
    private int end;
    private int imageId;
    private int position;
    private int flags;
    private int maxBuffer;
    private int chunk;
    private int pendingLength;
    private int retries;
    private boolean skipHeader;
    private int protocol;
    private final Runnable timeout = this::onTimeout;

    public RealtekDfuSender(final Io io) {
        this.io = io;
    }

    public boolean isRunning() {
        return state != State.IDLE;
    }

    /** Offset of the 12-byte DFU header: FitCloud bins put a 512-byte TLV block in front of it. */
    public static int imageOffset(final byte[] f) {
        return f.length > 524 && f[0] == 1 && f[1] == 0 && f[2] == 2 ? 512 : 0;
    }

    public static boolean isImage(final byte[] f) {
        final int b = imageOffset(f);
        return f.length >= b + 1024 && u32(f, b + 8) + 1024 == f.length - b;
    }

    /**
     * {@code deviceInfo} is the OTA service FFF1 value and {@code protocolType} the FFF3 one
     * (either may be null); {@code mtu} the link MTU.
     */
    public void start(final byte[] image, final byte[] deviceInfo, final byte[] protocolType, final int mtu) {
        handler.post(() -> begin(image, deviceInfo, protocolType, mtu));
    }

    private static int type(final byte[] protocolType) {
        return protocolType != null && protocolType.length >= 2 ? u16(protocolType, 0) : 0;
    }

    /** The SDK parses FFF1 per protocol type: types 0x14/0x15 keep the flags in byte 2, the others in byte 3. */
    static int flags(final byte[] deviceInfo, final byte[] protocolType) {
        final int type = type(protocolType);
        final int at = type == 0x14 || type == 0x15 ? 2 : 3;
        return deviceInfo != null && deviceInfo.length > at ? deviceInfo[at] & 0xFF : 0;
    }

    private void begin(final byte[] image, final byte[] deviceInfo, final byte[] protocolType, final int mtu) {
        file = image;
        base = imageOffset(image);
        end = image.length;
        imageId = u16(image, base + 4);
        flags = flags(deviceInfo, protocolType);
        protocol = type(protocolType);
        // Protocol 0x14 streams the image from offset 0, header included; the older tasks skip it.
        skipHeader = protocol != 0x14;
        maxBuffer = 0;
        chunk = Math.max(16, (mtu - 3) / 16 * 16);
        retries = 0;
        LOG.info("Realtek DFU: image 0x{} ic {} {} bytes from {}, flags 0x{}, chunk {}",
                Integer.toHexString(imageId), image[base], end - base, base, Integer.toHexString(flags), chunk);
        if ((flags & FLAG_BUFFER_CHECK) != 0) {
            send(State.BUFFER_CHECK, BUFFER_CHECK_TIMEOUT_MS, OP_BUFFER_CHECK);
        } else {
            requestImageInfo();
        }
    }

    public void cancel() {
        handler.removeCallbacks(timeout);
        state = State.IDLE;
    }

    // GATT callbacks arrive on binder threads; all state lives on the main looper with the timeouts.
    public void onNotify(final byte[] v) {
        handler.post(() -> handleNotify(v));
    }

    private void handleNotify(final byte[] v) {
        if (state == State.IDLE || v.length < 2 || (v[0] & 0xFF) != RESPONSE) {
            return;
        }
        final int op = v[1] & 0xFF;
        final int status = v.length > 2 ? v[2] & 0xFF : -1;
        LOG.debug("Realtek DFU reply {} in {}", GB.hexdump(v), state);
        switch (state) {
            case BUFFER_CHECK:
                if (op != OP_BUFFER_CHECK) {
                    return;
                }
                handler.removeCallbacks(timeout);
                if (status == STATUS_OK && v.length >= 7) {
                    maxBuffer = Math.max(32, u16(v, 3));
                    chunk = Math.min(chunk, Math.max(16, (u16(v, 5) - 3) / 16 * 16));
                } else {
                    maxBuffer = 0;
                }
                LOG.info("Realtek DFU: buffer check {}, max buffer {}, chunk {}", status, maxBuffer, chunk);
                requestImageInfo();
                return;
            case IMAGE_INFO:
                if (op == OP_IMAGE_INFO) {
                    expectOk(status, this::startDfu);
                }
                return;
            case START:
                if (op == OP_START) {
                    expectOk(status, this::sendImage);
                }
                return;
            case BUFFERS:
                if (op == OP_BUFFER_CRC) {
                    onBufferReply(status, v.length >= 7 ? (int) u32(v, 3) : -1);
                }
                return;
            case VALIDATE:
                if (op == OP_VALIDATE) {
                    expectOk(status, this::activate);
                }
                return;
            default:
        }
    }

    private void requestImageInfo() {
        send(State.IMAGE_INFO, REPLY_TIMEOUT_MS, OP_IMAGE_INFO, imageId, imageId >> 8);
    }

    private void startDfu() {
        final byte[] header = new byte[16];
        System.arraycopy(file, base, header, 0, HEADER);
        if ((flags & FLAG_AES) != 0) {
            aes(header, 0);
        }
        final byte[] cmd = new byte[17];
        cmd[0] = OP_START;
        System.arraycopy(header, 0, cmd, 1, 16);
        state = State.START;
        arm(REPLY_TIMEOUT_MS);
        io.writeControl(cmd);
    }

    private void sendImage() {
        final int offset = skipHeader ? HEADER : 0;
        io.writeControl(new byte[]{OP_OFFSET, (byte) imageId, (byte) (imageId >> 8), (byte) offset, 0, 0, 0});
        position = base + offset;
        if (maxBuffer > 0) {
            state = State.BUFFERS;
            sendBuffer();
            return;
        }
        // Plain mode: 20-byte packets, no acknowledgement until validation.
        state = State.VALIDATE;
        arm(REPLY_TIMEOUT_MS);
        while (position < end) {
            final int n = Math.min(PLAIN_BATCH, end - position);
            final byte[] batch = Arrays.copyOfRange(file, position, position + n);
            for (int p = 0; p < n; p += PLAIN_PACKET) {
                encryptRange(batch, p, Math.min(PLAIN_PACKET, n - p));
            }
            position += n;
            final int percent = progress(position);
            final boolean last = position >= end;
            io.writeData(batch, PLAIN_PACKET, () -> handler.post(last ? this::validate : () -> {
                arm(REPLY_TIMEOUT_MS);
                io.onProgress(percent);
            }));
        }
    }

    private void sendBuffer() {
        if (position >= end) {
            validate();
            return;
        }
        // Like the SDK, the first buffer stops at maxBuffer so later ones stay aligned to it.
        final int room = position == base + HEADER ? maxBuffer - HEADER : maxBuffer;
        pendingLength = Math.min(room, end - position);
        final byte[] buffer = Arrays.copyOfRange(file, position, position + pendingLength);
        encryptRange(buffer, 0, buffer.length);
        final int crc = checksum(buffer);
        final int length = pendingLength;
        arm(REPLY_TIMEOUT_MS);
        io.writeData(buffer, chunk, () -> handler.post(() -> {
            arm(REPLY_TIMEOUT_MS);
            final byte[] cmd = {OP_BUFFER_CRC, (byte) length, (byte) (length >> 8), (byte) crc, (byte) (crc >> 8)};
            LOG.debug("Realtek DFU buffer at {}: {}", position - base, GB.hexdump(cmd));
            io.writeControl(cmd);
        }));
    }

    private void onBufferReply(final int status, final int deviceOffset) {
        handler.removeCallbacks(timeout);
        if (status == STATUS_OK) {
            retries = 0;
            position = deviceOffset > 0 ? base + deviceOffset : position + pendingLength;
            io.onProgress(progress(position));
            sendBuffer();
        } else if ((status == 5 || status == 6) && ++retries <= MAX_RETRIES) {
            LOG.warn("Realtek DFU: buffer at {} rejected ({}), resending from {}", position, status, deviceOffset);
            if (deviceOffset >= HEADER) {
                position = base + deviceOffset;
            }
            sendBuffer();
        } else {
            fail("buffer rejected, status " + status);
        }
    }

    private void validate() {
        final long size = end - base;
        final long timeoutMs = Math.max(30000, 5000 + 4000 * (size / (1024 * 1024) + 1));
        if (protocol == 0x14 || protocol == 0x15) {
            // Trailing 1 = last image of the session; the watch rejects the 3-byte form.
            send(State.VALIDATE, timeoutMs, OP_VALIDATE, imageId, imageId >> 8, 1);
        } else {
            send(State.VALIDATE, timeoutMs, OP_VALIDATE, imageId, imageId >> 8);
        }
    }

    private void activate() {
        state = State.IDLE;
        io.writeControl(protocol == 0x14 ? new byte[]{OP_ACTIVATE, 0} : new byte[]{OP_ACTIVATE});
        io.onProgress(100);
        io.onFinished(true, null);
    }

    private void expectOk(final int status, final Runnable next) {
        handler.removeCallbacks(timeout);
        if (status == STATUS_OK) {
            next.run();
        } else {
            fail("watch replied " + status + " in " + state);
        }
    }

    private void send(final State next, final long timeoutMs, final int... bytes) {
        final byte[] cmd = new byte[bytes.length];
        for (int i = 0; i < bytes.length; i++) {
            cmd[i] = (byte) bytes[i];
        }
        state = next;
        arm(timeoutMs);
        io.writeControl(cmd);
    }

    private void arm(final long ms) {
        handler.removeCallbacks(timeout);
        handler.postDelayed(timeout, ms);
    }

    private void onTimeout() {
        if (state == State.BUFFER_CHECK) {
            maxBuffer = 0;
            requestImageInfo();
            return;
        }
        fail("no reply from the watch in " + state);
    }

    private void fail(final String error) {
        LOG.warn("Realtek DFU failed: {}", error);
        handler.removeCallbacks(timeout);
        state = State.IDLE;
        io.writeControl(new byte[]{OP_RESET});
        io.onFinished(false, error);
    }

    private int progress(final int pos) {
        return (int) ((pos - base) * 100L / (end - base));
    }

    private void encryptRange(final byte[] data, final int from, final int length) {
        if ((flags & FLAG_AES) == 0) {
            return;
        }
        final int blocks = (flags & FLAG_AES_ALL_BLOCKS) != 0 ? length / 16 : Math.min(1, length / 16);
        for (int i = 0; i < blocks; i++) {
            aes(data, from + i * 16);
        }
    }


    private static void aes(final byte[] data, final int offset) {
        try {
            final Cipher cipher = Cipher.getInstance("AES/ECB/NoPadding");
            cipher.init(Cipher.ENCRYPT_MODE, new SecretKeySpec(AES_KEY, "AES"));
            final byte[] out = cipher.doFinal(data, offset, 16);
            System.arraycopy(out, 0, data, offset, 16);
        } catch (final Exception e) {
            throw new IllegalStateException("AES unavailable", e);
        }
    }

    /** XOR of little-endian 16-bit words, byte-swapped; a trailing odd byte is ignored. */
    static int checksum(final byte[] d) {
        int x = 0;
        for (int i = 0; i + 1 < d.length; i += 2) {
            x ^= (d[i] & 0xFF) | (d[i + 1] & 0xFF) << 8;
        }
        return ((x & 0xFF) << 8) | ((x >> 8) & 0xFF);
    }

    private static int u16(final byte[] b, final int o) {
        return (b[o] & 0xFF) | (b[o + 1] & 0xFF) << 8;
    }

    private static long u32(final byte[] b, final int o) {
        return (u16(b, o) | (long) u16(b, o + 2) << 16) & 0xFFFFFFFFL;
    }
}
