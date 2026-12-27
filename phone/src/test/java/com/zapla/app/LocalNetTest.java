package com.zapla.app;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class LocalNetTest {
    @Test public void asksOnlyWhenTargetingAndroid17OnAndroid17() {
        assertTrue(LocalNet.mustAsk(37, 37, false));
        assertFalse(LocalNet.mustAsk(37, 36, false));   // implicit grant while the app targets 36
        assertFalse(LocalNet.mustAsk(36, 37, false));   // older Android: no such permission
        assertFalse(LocalNet.mustAsk(37, 37, true));
    }
}
