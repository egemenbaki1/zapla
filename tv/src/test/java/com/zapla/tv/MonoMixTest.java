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
        float centre = MonoMix.mixF(new short[]{0, 0, 1000, 0, 0, 0}, w), left = MonoMix.mixF(new short[]{1000, 0, 0, 0, 0, 0}, w);
        assertEquals(0, Math.round(MonoMix.mixF(new short[]{0, 0, 0, 1000, 0, 0}, w)));     // LFE left out
        assertEquals(1.414f, centre / left, 0.01f);   // dialogue in the centre weighs more than one front side
    }

    @Test public void quadHasNoCentre() {
        float[] w = MonoMix.weights(4);
        assertEquals(w[2], w[3], 0f);
        assertEquals(1f, w[0] + w[1] + w[2] + w[3], 0.001f);
    }

    @Test public void loudestSceneStaysInRange() {   // every channel at full scale: no clipping needed
        float m = MonoMix.mixF(new short[]{32767, 32767, 32767, 32767, 32767, 32767}, MonoMix.weights(6));
        org.junit.Assert.assertTrue(m <= 32767.5f);
        float m8 = MonoMix.mixF(new short[]{32767, 32767, 32767, 32767, 32767, 32767, 32767, 32767}, MonoMix.weights(8));
        org.junit.Assert.assertTrue(m8 <= 32767.5f);
    }
}
