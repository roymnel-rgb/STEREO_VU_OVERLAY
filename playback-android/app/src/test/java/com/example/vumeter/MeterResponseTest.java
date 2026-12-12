package com.example.vumeter;

import org.junit.Test;
import static org.junit.Assert.assertEquals;

public class MeterResponseTest {
    @Test public void needleAttackAndDecayMatchLinuxTimeConstants() {
        assertEquals(1 - Math.exp(-1), MeterResponse.needle(0, 32767, 0.070), 1e-9);
        assertEquals(Math.exp(-1), MeterResponse.needle(1, 0, 0.155), 1e-9);
    }

    @Test public void appliesGainAndDialSpan() {
        int rms = 1000;
        double db = 20 * Math.log10(rms / (32767 / Math.sqrt(2)));
        assertEquals(1 + (db + 5) / 47, MeterResponse.needle(0, rms, 100), 1e-9);
    }

    @Test public void ledUsesEachPeakWithoutSmoothingOrHold() {
        assertEquals(0, MeterResponse.peakDb(32768), 0);
        assertEquals(-6.0205999, MeterResponse.peakDb(16384), 1e-6);
        assertEquals(-90.308999, MeterResponse.peakDb(0), 1e-6);
    }
}
