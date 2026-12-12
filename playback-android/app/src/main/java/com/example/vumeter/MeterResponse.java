package com.example.vumeter;

final class MeterResponse {
    private static final double ATTACK_SECONDS = 0.070;
    private static final double DECAY_SECONDS = 0.155;
    private static final double NEEDLE_GAIN_DB = 5.0;
    private static final double DIAL_SPAN_DB = 47.0;
    private static final double SINE_RMS = Short.MAX_VALUE / Math.sqrt(2);

    private MeterResponse() {}

    static double needle(double current, int rms, double elapsedSeconds) {
        double target = 0;
        if (rms > 0) {
            double db = 20 * Math.log10(rms / SINE_RMS) + NEEDLE_GAIN_DB;
            target = Math.max(0, Math.min(1, 1 + db / DIAL_SPAN_DB));
        }
        double time = target > current ? ATTACK_SECONDS : DECAY_SECONDS;
        return target + (current - target) * Math.exp(-elapsedSeconds / time);
    }

    static double peakDb(int peak) {
        return peak >= Short.MAX_VALUE ? 0 : 20 * Math.log10(Math.max(1, peak) / 32768.0);
    }
}
