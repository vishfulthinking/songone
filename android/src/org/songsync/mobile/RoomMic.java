package org.songsync.mobile;

import android.content.Context;
import android.media.AudioRecord;

import java.io.File;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.file.Files;

/** Rehearsal only: a microphone that hears files/room.raw (48 kHz mono) instead of the device's. */
final class RoomMic extends AudioRecord {
    static final int RATE = 48000;
    static volatile long epochNs;
    private static short[] room;
    private final int rate;
    private long cursor = -1L;

    RoomMic(Context context, int source, int rate, int channels, int encoding, int bytes) {
        super(source, rate, channels, encoding, bytes);
        this.rate = rate;
        synchronized (RoomMic.class) {
            if (room == null) {
                try {
                    ByteBuffer data = ByteBuffer.wrap(Files.readAllBytes(new File(context.getFilesDir(), "room.raw").toPath()));
                    room = new short[data.remaining() / 2];
                    data.order(ByteOrder.LITTLE_ENDIAN).asShortBuffer().get(room);
                } catch (IOException error) {
                    throw new IllegalStateException(error);
                }
                epochNs = System.nanoTime();
            }
        }
    }

    @Override public int read(short[] out, int offset, int count) {
        int got = super.read(out, offset, count);
        if (got <= 0) return got;
        if (cursor < 0) cursor = Math.max(0L, Math.round((System.nanoTime() - epochNs) * (double) rate / 1e9) - got);
        for (int i = 0; i < got; i++) {
            long at = (cursor + i) * RATE / rate;
            out[offset + i] = at < room.length ? room[(int) at] : 0;
        }
        cursor += got;
        return got;
    }
}
