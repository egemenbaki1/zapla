package com.zapla.tv;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import androidx.media3.common.PlaybackException;

import org.junit.Test;

public class LiveRecoverTest {
    @Test public void behindTheWindowIsRecovered() {
        assertTrue(LiveRecover.behind(PlaybackException.ERROR_CODE_BEHIND_LIVE_WINDOW));
        assertFalse(LiveRecover.behind(PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS));
    }

    @Test public void onlyALongLiveStallCounts() {
        assertTrue(LiveRecover.stalled(true, true, 1_000, 21_000));
        assertFalse(LiveRecover.stalled(true, true, 1_000, 15_000));   // still a normal wait
        assertFalse(LiveRecover.stalled(false, true, 1_000, 60_000));  // a film: the user may be on slow Wi-Fi
        assertFalse(LiveRecover.stalled(true, false, 1_000, 60_000));  // paused
        assertFalse(LiveRecover.stalled(true, true, 0, 60_000));       // not loading
    }

    @Test public void aStreamThatIsGoneGivesUp() {
        LiveRecover r = new LiveRecover();
        for (int i = 0; i < LiveRecover.MAX_IN_WINDOW; i++) assertTrue(r.allow(i * 1000L));
        assertFalse(r.allow(10_000));
        assertTrue(r.allow(10_000 + LiveRecover.WINDOW_MS));   // much later: a new freeze is recovered again
    }
}
