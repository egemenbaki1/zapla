package com.zapla.tv;

import android.os.SystemClock;

/**
 * "Still watching?" protection: someone who fell asleep should not have episodes playing until morning.
 * After three episodes in a row started by the countdown, or two hours without a key press or a command
 * from the phone, the next episode waits for an answer instead of starting by itself (Plex: two hours).
 */
final class Watching {
    static final int MAX_AUTO = 3;
    static final long MAX_IDLE_MS = 2 * 60 * 60_000L;

    /** -1 until the first check: the player starting counts as someone being there. */
    private static volatile long lastInput = -1;
    private static volatile int autoNexts;

    private Watching() { }

    /** A key on the remote or a command from the phone: someone is there. */
    static void touch() {
        lastInput = SystemClock.elapsedRealtime();
        autoNexts = 0;
    }

    /** The countdown started the next episode by itself. */
    static void autoStarted() { autoNexts++; }

    /** Ask before the next episode instead of counting down. */
    static boolean shouldAsk() {
        long now = SystemClock.elapsedRealtime();
        if (lastInput < 0) lastInput = now;
        return shouldAsk(autoNexts, now - lastInput);
    }

    static boolean shouldAsk(int autoInARow, long idleMs) {
        return autoInARow >= MAX_AUTO || idleMs >= MAX_IDLE_MS;
    }

    /** Unanswered this long, the player closes: the decoder is freed and the TV can go to sleep. */
    static final long GIVE_UP_MS = 10 * 60_000L;

    static boolean shouldGiveUp(long askingForMs) { return askingForMs >= GIVE_UP_MS; }

    /**
     * Keep the screen on only while a video plays or loads to play (like Netflix and YouTube). Paused, ended,
     * failed or waiting for "Still watching?", the TV's own screensaver and sleep timer work again.
     */
    static boolean keepAwake(boolean playWhenReady, boolean loadingOrPlaying) { return playWhenReady && loadingOrPlaying; }
}
