package ru.aivoice;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Копит голос каждого игрока и отдаёт фразу целиком после паузы. */
public final class Ears {
    public record Phrase(String nick, short[] samples16k) {}

    private static final class Buffer {
        String nick;
        short[] data = new short[16000];
        int size;
        long last;
    }

    private final Map<UUID, Buffer> buffers = new HashMap<>();

    public synchronized void add(UUID id, String nick, short[] samples48k) {
        Buffer b = buffers.computeIfAbsent(id, k -> new Buffer());
        b.nick = nick;
        b.last = System.currentTimeMillis();
        int n = samples48k.length / 3;
        if (b.size + n > 16000 * 15) return; // не длиннее 15 секунд
        if (b.size + n > b.data.length) b.data = java.util.Arrays.copyOf(b.data, (b.size + n) * 2);
        for (int i = 0; i < n; i++) {
            b.data[b.size++] = (short) ((samples48k[i * 3] + samples48k[i * 3 + 1] + samples48k[i * 3 + 2]) / 3);
        }
    }

    public synchronized List<Phrase> finished() {
        List<Phrase> out = new ArrayList<>();
        long now = System.currentTimeMillis();
        buffers.values().removeIf(b -> {
            if (now - b.last < 700) return false;
            if (b.size > 6400) out.add(new Phrase(b.nick, java.util.Arrays.copyOf(b.data, b.size)));
            return true;
        });
        return out;
    }

    public synchronized void clear() {
        buffers.clear();
    }
}
