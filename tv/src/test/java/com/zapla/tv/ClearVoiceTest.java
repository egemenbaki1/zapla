package com.zapla.tv;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class ClearVoiceTest {
    @Test public void speechIsLiftedAndLowsLowered() {
        assertEquals(ClearVoice.EDGES.length, ClearVoice.GAINS.length);
        for (int i = 1; i < ClearVoice.EDGES.length; i++) assertTrue(ClearVoice.EDGES[i] > ClearVoice.EDGES[i - 1]);
        int speech = 2;   // the 1–4 kHz band
        assertEquals(4000f, ClearVoice.EDGES[speech], 0f);
        assertTrue(ClearVoice.GAINS[speech] > 0);
        assertTrue(ClearVoice.GAINS[0] < 0);
        for (float g : ClearVoice.GAINS) assertTrue(Math.abs(g) <= 6f);   // gentle: no band changed by more than 6 dB
    }
}
