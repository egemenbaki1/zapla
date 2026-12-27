package com.zapla.tv;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

public class AudioDelayTest {
    @Test public void laterSoundMeansThePictureRunsAhead() {
        assertEquals(10_200_000L, AudioDelay.clock(10_000_000L, 200_000L));   // sound 200 ms later
        assertEquals(9_500_000L, AudioDelay.clock(10_000_000L, -500_000L));   // sound 500 ms earlier
        assertEquals(10_000_000L, AudioDelay.clock(10_000_000L, 0));
    }

    @Test public void delayIsKeptWithinThreeSeconds() {
        assertEquals(3000, AudioDelay.clamp(9000));
        assertEquals(-3000, AudioDelay.clamp(-9000));
        assertEquals(250, AudioDelay.clamp(250));
    }
}
