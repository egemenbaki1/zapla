package com.zapla.tv;

import androidx.media3.common.PlaybackException;

/**
 * Live streams that freeze are the most common live complaint about casting apps ("it stops after a minute"). Two
 * cases are recovered here instead of ending on an error screen:
 * - the player fell behind the stream's window (BEHIND_LIVE_WINDOW): go back to the live edge;
 * - it has been loading for a long time with no error: jump to the live edge and load again.
 * At most a few times in a short while, so a stream that is really gone still gets its explanation.
 */
final class LiveRecover {
    static final long STALL_MS = 20_000L, WINDOW_MS = 5 * 60_000L;
    static final int MAX_IN_WINDOW = 4;

    private final long[] at = new long[MAX_IN_WINDOW];
    private int n;

    static boolean behind(int code) {
        return code == PlaybackException.ERROR_CODE_BEHIND_LIVE_WINDOW;
    }

    /** A live stream loading this long, while it should play, counts as frozen. */
    static boolean stalled(boolean live, boolean wantsToPlay, long bufferingSinceMs, long now) {
        return live && wantsToPlay && bufferingSinceMs > 0 && now - bufferingSinceMs >= STALL_MS;
    }

    /** Whether another recovery is allowed now; counts it if so. */
    boolean allow(long now) {
        int recent = 0;
        for (int i = 0; i < n; i++) if (now - at[i] < WINDOW_MS) at[recent++] = at[i];
        n = recent;
        if (n >= MAX_IN_WINDOW) return false;
        at[n++] = now;
        return true;
    }
}
