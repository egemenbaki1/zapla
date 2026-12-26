package com.zapla.tv;

import androidx.media3.common.PlaybackException;

/**
 * A dropped connection in the middle of a video (Wi-Fi blip, the phone's hotspot, a router restart) is not the end
 * of it: YouTube and Netflix keep trying. Zapla retries every few seconds, from the same spot, for three minutes;
 * only a video that has already shown a picture qualifies (one that never started gets its explanation at once).
 */
final class Reconnect {
    static final long EVERY_MS = 4_000, GIVE_UP_MS = 3 * 60_000L;

    private Reconnect() { }

    static boolean network(int code) {
        return code == PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED
                || code == PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT
                || code == PlaybackException.ERROR_CODE_IO_UNSPECIFIED
                || code == PlaybackException.ERROR_CODE_TIMEOUT;
    }

    /** {@code failingForMs}: since the first failure of this outage (0 on the first one). */
    static boolean retry(int code, boolean hadPicture, long failingForMs) {
        return hadPicture && network(code) && failingForMs < GIVE_UP_MS;
    }
}
