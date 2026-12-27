package com.zapla.tv;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class FrameRateTest {
    // a typical TV: 1080p at 60, 59.94, 50, 24, 23.976 and 4K at 24
    private static final double[][] TV = {
            {1, 1920, 1080, 60}, {2, 1920, 1080, 59.94}, {3, 1920, 1080, 50},
            {4, 1920, 1080, 23.976}, {5, 1920, 1080, 24}, {6, 3840, 2160, 24}};

    @Test public void filmGoesToItsOwnRate() {
        assertEquals(4, FrameRate.pick(TV, 1, 23.976));
        assertEquals(5, FrameRate.pick(TV, 1, 24));
    }

    @Test public void palGoesToFifty() { assertEquals(3, FrameRate.pick(TV, 1, 25)); }

    @Test public void ntscGoesToFiftyNineNinetyFour() {
        assertEquals(2, FrameRate.pick(TV, 1, 29.97));
        assertEquals(2, FrameRate.pick(TV, 1, 59.94));
    }

    @Test public void alreadyRightStaysPut() {
        assertEquals(-1, FrameRate.pick(TV, 1, 30));
        assertEquals(-1, FrameRate.pick(TV, 1, 60));
        assertEquals(-1, FrameRate.pick(TV, 6, 24));
    }

    @Test public void unknownRateStaysPut() {
        assertEquals(-1, FrameRate.pick(TV, 1, -1));
        assertEquals(-1, FrameRate.pick(TV, 1, 0));
    }

    @Test public void noFittingModeStaysPut() {
        double[][] noFilm = {{1, 1920, 1080, 60}, {2, 1920, 1080, 59.94}, {3, 1920, 1080, 50}, {5, 1920, 1080, 24}};
        assertEquals(-1, FrameRate.pick(noFilm, 1, 23.976));   // 24 Hz is 0.1 % off: a dropped frame every 41 s
    }

    @Test public void neverChangesResolution() {
        double[][] only4k = {{1, 1920, 1080, 60}, {6, 3840, 2160, 24}};
        assertEquals(-1, FrameRate.pick(only4k, 1, 24));
    }

    @Test public void fitsIsStrict() {
        assertTrue(FrameRate.fits(47.952, 23.976));
        assertFalse(FrameRate.fits(24, 23.976));
        assertFalse(FrameRate.fits(60, 25));
    }
}
