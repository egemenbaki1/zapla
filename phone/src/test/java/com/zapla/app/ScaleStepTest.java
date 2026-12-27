package com.zapla.app;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

public class ScaleStepTest {
    @Test public void aScreenReaderStepIsATwentieth() {
        assertEquals(135, Hifi.Scale.step(0, 2700));   // a 45-minute episode: 2 min 15 s a swipe
        assertEquals(5, Hifi.Scale.step(0, 100));
        assertEquals(1, Hifi.Scale.step(0, 10));       // never zero
    }
}
