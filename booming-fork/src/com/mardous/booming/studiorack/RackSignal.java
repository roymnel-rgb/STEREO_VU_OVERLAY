package com.mardous.booming.studiorack;

import android.os.SystemClock;

public final class RackSignal {
    record Reading(double left, double right, double peakLeft, double peakRight) {}
    private static final Reading SILENCE = new Reading(-90, -90, -90, -90);
    private record Block(Reading reading, long time) {}
    private static volatile Block latest = new Block(SILENCE, 0);
    private static volatile boolean playing;

    private RackSignal() {}

    public static void publish(double left, double right, double peakLeft, double peakRight) {
        latest = new Block(new Reading(left, right, peakLeft, peakRight), SystemClock.uptimeMillis());
    }

    public static void clear() {
        latest = new Block(SILENCE, 0);
    }

    public static void setPlaying(boolean active) {
        playing = active;
        if (!active) clear();
    }

    static Reading read() {
        Block block = latest;
        return playing && SystemClock.uptimeMillis() - block.time() < 250 ? block.reading() : SILENCE;
    }
}
