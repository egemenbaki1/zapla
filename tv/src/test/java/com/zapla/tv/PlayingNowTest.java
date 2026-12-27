package com.zapla.tv;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import androidx.media3.common.Player;
import org.junit.Test;

public class PlayingNowTest {
    @Test public void anErrorScreenIsNotPlaying() {
        assertTrue(PlayerActivity.playingNow(true, Player.STATE_READY, false));
        assertTrue(PlayerActivity.playingNow(true, Player.STATE_BUFFERING, false));
        assertFalse(PlayerActivity.playingNow(true, Player.STATE_IDLE, false));    // stopped on an error
        assertTrue(PlayerActivity.playingNow(true, Player.STATE_IDLE, true));      // reconnecting: still on its way
        assertFalse(PlayerActivity.playingNow(true, Player.STATE_ENDED, false));
        assertFalse(PlayerActivity.playingNow(false, Player.STATE_READY, false));
    }
}
