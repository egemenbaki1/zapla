package com.zapla.tv;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

public class MonoMixTest {
    @Test public void averageOfChannels() {
        assertEquals(500, MonoMix.mix(new short[]{1000, 0}));   // a voice only on the left: half in each ear
        assertEquals(0, MonoMix.mix(new short[]{1000, -1000}));
    }

    @Test public void neverClips() {
        assertEquals(Short.MAX_VALUE, MonoMix.mix(new short[]{Short.MAX_VALUE, Short.MAX_VALUE}));
        assertEquals(Short.MIN_VALUE, MonoMix.mix(new short[]{Short.MIN_VALUE, Short.MIN_VALUE}));
    }

    @Test public void sixChannels() {
        assertEquals(100, MonoMix.mix(new short[]{600, 0, 0, 0, 0, 0}));
    }
}
