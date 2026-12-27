package com.zapla.tv;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class GrabberGiveUpTest {
    @Test public void aMissingPageGivesUpAtOnce() {
        assertEquals(2_000, Grabber.giveUpAfterMs(404));
        assertEquals(2_000, Grabber.giveUpAfterMs(410));
        assertEquals(2_000, Grabber.giveUpAfterMs(-1));
    }
    @Test public void aBrowserCheckGetsSomeTime() {
        assertEquals(20_000, Grabber.giveUpAfterMs(403));
        assertEquals(20_000, Grabber.giveUpAfterMs(503));
    }
    @Test public void aFinePageKeepsTheFullWait() { assertTrue(Grabber.giveUpAfterMs(0) >= 60_000); }
}
