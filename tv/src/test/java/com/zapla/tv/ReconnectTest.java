package com.zapla.tv;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import androidx.media3.common.PlaybackException;

import org.junit.Test;

public class ReconnectTest {
    private static final int NET = PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED;

    @Test public void retriesADropMidVideo() { assertTrue(Reconnect.retry(NET, true, 0)); }
    @Test public void keepsTryingForAWhile() { assertTrue(Reconnect.retry(PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT, true, 170_000)); }
    @Test public void givesUpAfterThreeMinutes() { assertFalse(Reconnect.retry(NET, true, 180_000)); }
    @Test public void notBeforeTheFirstPicture() { assertFalse(Reconnect.retry(NET, false, 0)); }
    @Test public void notForAMissingVideo() { assertFalse(Reconnect.retry(PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS, true, 0)); }
    @Test public void notForAFormatProblem() { assertFalse(Reconnect.retry(PlaybackException.ERROR_CODE_DECODING_FAILED, true, 0)); }
}
