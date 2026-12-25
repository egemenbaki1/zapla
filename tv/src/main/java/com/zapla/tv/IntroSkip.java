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
        if (from < 0 || now - at <= CHAIN_MS) return null;
        long[] r = learnable(from, to) ? new long[]{from, to} : null;
        from = -1;
        return r;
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
