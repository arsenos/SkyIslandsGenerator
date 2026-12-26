package com.skyislands.music;

import javax.annotation.Nonnull;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;

/** Pull #43: how long a song file is. Plain Java. */
final class OggLength {

    private OggLength() {
    }

    /** In seconds, rounded up, or 0 when it isn't an Ogg Vorbis file (the only kind the game plays). */
    static int seconds(@Nonnull byte[] f) {
        if (f.length < 100 || !page(f, 0)) return 0;
        ByteBuffer b = ByteBuffer.wrap(f).order(ByteOrder.LITTLE_ENDIAN);
        int id = 27 + (f[26] & 0xFF);   // the first packet, behind the page's own header
        if (id + 16 > f.length || f[id] != 1 || f[id + 1] != 'v' || f[id + 2] != 'o' || f[id + 3] != 'r' || f[id + 4] != 'b') return 0;
        int rate = b.getInt(id + 12);
        int last = f.length - 27;
        while (last > 0 && !page(f, last)) last--;
        long samples = b.getLong(last + 6);
        return rate <= 0 || samples <= 0 || samples / rate > 3600 ? 0 : (int) ((samples + rate - 1) / rate);
    }

    private static boolean page(byte[] f, int i) {
        return f[i] == 'O' && f[i + 1] == 'g' && f[i + 2] == 'g' && f[i + 3] == 'S';
    }
}
