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

    @Test public void fivePointOneKeepsDialogueDropsBass() {
        float[] w = MonoMix.weights(6);
        assertEquals(707, Math.round(MonoMix.mixF(new short[]{0, 0, 1000, 0, 0, 0}, w)));   // centre: dialogue
        assertEquals(0, Math.round(MonoMix.mixF(new short[]{0, 0, 0, 1000, 0, 0}, w)));     // LFE left out
        assertEquals(500, Math.round(MonoMix.mixF(new short[]{1000, 0, 0, 0, 0, 0}, w)));
    }

    @Test public void quadHasNoCentre() {
        assertEquals(350, Math.round(MonoMix.mixF(new short[]{0, 0, 1000, 0}, MonoMix.weights(4))));
    }

    @Test public void loudMixIsClipped() {
        assertEquals(Short.MAX_VALUE, MonoMix.clip(MonoMix.mixF(new short[]{30000, 30000, 30000, 0, 30000, 30000}, MonoMix.weights(6))));
    }
}
