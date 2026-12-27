package com.zapla.tv;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class ArtRetryTest {
    private static final long MIN = 60_000L, HOUR = 3600_000L;

    @Test public void noWaitBeforeAnyFailure() {
        assertEquals(0, Library.artWait(0));
    }

    /** One dropped connection costs minutes, not the 6 hours it used to; repeated failures back off to 6 h. */
    @Test public void waitGrowsWithFailuresInARow() {
        assertEquals(2 * MIN, Library.artWait(1));
        assertEquals(8 * MIN, Library.artWait(2));
        assertEquals(32 * MIN, Library.artWait(3));
        assertEquals(128 * MIN, Library.artWait(4));
        assertEquals(6 * HOUR, Library.artWait(5));
        assertEquals(6 * HOUR, Library.artWait(40));
        for (int n = 1; n < 12; n++) assertTrue(Library.artWait(n + 1) >= Library.artWait(n));
    }

    @Test public void networkAndServerFailuresAreWorthARetry() {
        assertEquals(Library.ART_NET, Library.artOutcome(-1, false));    // no connection, cut, timed out
        assertEquals(Library.ART_NET, Library.artOutcome(503, false));
        assertEquals(Library.ART_NET, Library.artOutcome(429, false));
        assertEquals(Library.ART_NONE, Library.artOutcome(404, false));  // gone: no quick retry
        assertEquals(Library.ART_ABORT, Library.artOutcome(-2, false));  // the screen closed: record nothing
        assertEquals(Library.ART_OK, Library.artOutcome(200, true));
    }

    /** A page without a poster waits from the fourth step on; a network failure starts at two minutes. */
    @Test public void failuresCountedByKind() {
        assertEquals(1, Library.failsAfter(0, Library.ART_NET));
        assertEquals(4, Library.failsAfter(0, Library.ART_NONE));
        assertEquals(128 * MIN, Library.artWait(Library.failsAfter(0, Library.ART_NONE)));
        assertEquals(6, Library.failsAfter(5, Library.ART_NONE));
        assertEquals(0, Library.failsAfter(7, Library.ART_OK));
    }
}
