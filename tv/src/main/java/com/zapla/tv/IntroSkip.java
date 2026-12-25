package com.zapla.tv;

import android.content.Context;
import android.content.SharedPreferences;

/**
 * "Skip intro" without a database: when someone skips the start of an episode by hand (arrow presses, a seek from the
 * phone), the span is remembered for that series, and the next episodes offer the same jump at the same moment
 * (Netflix and Infuse show such a button; Infuse needs IntroDB, this needs nothing). Seeks the player makes itself
 * (resuming where you left off) are not learned.
 */
final class IntroSkip {
    static final long WINDOW_MS = 6 * 60_000L;   // an intro starts within the first six minutes
    static final long MIN_MS = 20_000L, MAX_MS = 3 * 60_000L;   // and is 20 s to 3 min long
    static final long CHAIN_MS = 4_000L;   // presses this close together are one skip
    static final long LEAD_MS = 10_000L, TAIL_MS = 5_000L;   // offered from 10 s before its start to 5 s before its end

    private long from = -1, to, at;

    /** A user's seek, from one position to another (ms), at time now (ms). */
    void seeked(long fromMs, long toMs, long now) {
        if (from >= 0 && now - at <= CHAIN_MS && Math.abs(fromMs - to) < 3_000L) to = toMs;   // the next press of the same skip
        else { from = fromMs; to = toMs; }
        at = now;
    }

    /** The finished skip as {start, end} once no press came for a while and it looks like an intro; else null. */
    long[] done(long now) {
        long[] c = chain(now);
        return c != null && learnable(c[0], c[1]) ? c : null;
    }

    /** The finished skip as {from, to}, whatever it was, once no press came for a while; reported once. */
    long[] chain(long now) {
        if (from < 0 || now - at <= CHAIN_MS) return null;
        long[] r = {from, to};
        from = -1;
        return r;
    }

    // ------------------------------------------------------------------ credits
    static final long CREDITS_MIN_MS = 30_000L, CREDITS_MAX_MS = 8 * 60_000L, END_MS = 60_000L;
    /** Without a learned length the next-episode card comes in the last 2.5 minutes. */
    static final long CREDITS_DEFAULT_MS = 150_000L;

    /**
     * A skip near the end that reaches the last minute: the credits began where it started. Returns how long before the
     * end they begin (ms), or -1.
     */
    static long creditsFrom(long fromMs, long toMs, long durMs) {
        if (durMs <= 0) return -1;
        long left = durMs - fromMs;
        return left >= CREDITS_MIN_MS && left <= CREDITS_MAX_MS && toMs >= durMs - END_MS && toMs > fromMs ? left : -1;
    }

    /** How long before the end the next-episode card shows: a learned credits length (a little earlier), or the default. */
    static long cardWindow(long learnedMs) {
        return learnedMs > 0 ? Math.max(learnedMs + 5_000L, 20_000L) : CREDITS_DEFAULT_MS;
    }

    static long credits(Context c, String series) {
        return series == null ? -1 : sp(c).getLong(series + "#credits", -1);
    }

    static void saveCredits(Context c, String series, long left) {
        if (series != null && left > 0) sp(c).edit().putLong(series + "#credits", left).apply();
    }

    static boolean learnable(long fromMs, long toMs) {
        long len = toMs - fromMs;
        return fromMs >= 0 && fromMs < WINDOW_MS && len >= MIN_MS && len <= MAX_MS;
    }

    /** Offer the jump at this position? */
    static boolean offer(long[] span, long posMs) {
        return span != null && posMs >= Math.max(0, span[0] - LEAD_MS) && posMs < span[1] - TAIL_MS;
    }

    private static SharedPreferences sp(Context c) { return c.getSharedPreferences("intro", Context.MODE_PRIVATE); }

    static long[] get(Context c, String series) {
        if (series == null) return null;
        String v = sp(c).getString(series, null);
        if (v == null) return null;
        try {
            String[] p = v.split(",");
            return new long[]{Long.parseLong(p[0]), Long.parseLong(p[1])};
        } catch (Exception e) { return null; }
    }

    static void save(Context c, String series, long[] span) {
        if (series == null || span == null) return;
        sp(c).edit().putString(series, span[0] + "," + span[1]).apply();
    }
}
