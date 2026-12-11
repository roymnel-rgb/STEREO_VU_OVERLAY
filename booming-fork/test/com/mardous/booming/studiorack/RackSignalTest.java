package com.mardous.booming.studiorack;

import static org.junit.Assert.assertEquals;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;

public class RackSignalTest {
    @Before @After public void reset() {
        RackSignal.setPlaying(false);
    }

    @Test public void burstKeepsPeakThenFallsOnNextBlock() {
        RackSignal.Reading peak = new RackSignal.Reading(-10, -30, -1, -20);
        RackSignal.Reading quiet = new RackSignal.Reading(-60, -60, -55, -55);
        RackSignal.setPlaying(true);
        RackSignal.publishAt(peak, 10, 100);
        RackSignal.publishAt(quiet, 10, 100);
        assertEquals(peak, RackSignal.readAt(109));
        assertEquals(quiet, RackSignal.readAt(110));
        assertEquals(-90, RackSignal.readAt(120).peakLeft(), 0);
    }

    @Test public void pauseClearsBufferedMeterReadings() {
        RackSignal.setPlaying(true);
        RackSignal.publishAt(new RackSignal.Reading(-10, -10, -1, -1), 10, 100);
        RackSignal.setPlaying(false);
        RackSignal.setPlaying(true);
        assertEquals(-90, RackSignal.readAt(100).peakLeft(), 0);
    }
}
