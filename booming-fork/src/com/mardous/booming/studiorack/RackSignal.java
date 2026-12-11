package com.mardous.booming.studiorack;

import android.os.SystemClock;
import java.util.ArrayDeque;

public final class RackSignal {
    record Reading(double left, double right, double peakLeft, double peakRight) {}
    private record Block(Reading reading, long startsAt, long endsAt) {}

    private static final Reading SILENCE = new Reading(-90, -90, -90, -90);
    private static final int MAX_BLOCKS = 32;
    private static final ArrayDeque<Block> blocks = new ArrayDeque<>(MAX_BLOCKS);
    private static long nextStart;
    private static boolean playing;

    private RackSignal() {}

    public static void publish(double left, double right, double peakLeft, double peakRight,
                               long durationNanos) {
        publishAt(new Reading(left, right, peakLeft, peakRight), durationNanos,
                SystemClock.elapsedRealtimeNanos());
    }

    static synchronized void publishAt(Reading reading, long durationNanos, long now) {
        discardExpired(now);
        // Decoders hand off several 10 ms blocks at once. Preserve their order and cadence.
        if (blocks.size() >= MAX_BLOCKS) return;
        long startsAt = Math.max(now, nextStart);
        nextStart = startsAt + durationNanos;
        blocks.addLast(new Block(reading, startsAt, nextStart));
    }

    public static synchronized void clear() {
        blocks.clear();
        nextStart = 0;
    }

    public static synchronized void setPlaying(boolean active) {
        playing = active;
        if (!active) clear();
    }

    static Reading read() {
        return readAt(SystemClock.elapsedRealtimeNanos());
    }

    static synchronized Reading readAt(long now) {
        if (!playing) return SILENCE;
        discardExpired(now);
        Block block = blocks.peekFirst();
        return block == null || block.startsAt() > now ? SILENCE : block.reading();
    }

    private static void discardExpired(long now) {
        while (!blocks.isEmpty() && blocks.getFirst().endsAt() <= now) {
            blocks.removeFirst();
        }
    }
}
