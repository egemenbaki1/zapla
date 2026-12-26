package com.zapla.tv;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The lines of a subtitle track inside the video file (MKV, MP4), noted as the player reads them, so auto sync can
 * match them to the speech without fetching the track again. Times are as written in the file (before any delay).
 * Only what the player has read is known: from where playback started (or the last seek) to a little ahead.
 */
final class EmbeddedCues {
    private EmbeddedCues() { }

    /** A line with no end of its own (MP4 text): until the next one, at most this long. */
    static final long DEFAULT_MS = 3000, MAX_MS = 8000;

    private static String url;
    /** Track (format id) → start ms → end ms, or −1 when the end is not known yet. */
    private static final Map<String, TreeMap<Long, Long>> tracks = new HashMap<>();

    /** A new video: what was noted for the old one goes. */
    static synchronized void video(String u) {
        if (u == null || !u.equals(url)) { tracks.clear(); url = u; }
    }

    /** One sample of a text track: its start in the file and its bytes. */
    static synchronized void sample(String trackId, long timeUs, byte[] data, int from, int len) {
        if (trackId == null || timeUs < 0) return;
        long start = timeUs / 1000;
        String text = new String(data, from, len, StandardCharsets.UTF_8);
        long dur = durationMs(text);
        TreeMap<Long, Long> t = tracks.get(trackId);
        if (t == null) tracks.put(trackId, t = new TreeMap<>());
        if (blank(text)) { endBefore(t, start); return; }   // an empty sample ends the line before it (some MP4 tracks)
        t.put(start, dur > 0 ? start + Math.min(dur, MAX_MS * 4) : -1);
    }

    /** A line the reader has already parsed: start and duration in µs (duration C.TIME_UNSET when unknown). */
    static synchronized void cue(String trackId, long startUs, long durationUs, boolean words) {
        if (trackId == null || startUs < 0) return;
        long start = startUs / 1000;
        TreeMap<Long, Long> t = tracks.get(trackId);
        if (t == null) tracks.put(trackId, t = new TreeMap<>());
        if (!words) { endBefore(t, start); return; }
        long dur = durationUs > 0 && durationUs != Long.MIN_VALUE + 1 ? durationUs / 1000 : 0;
        t.put(start, dur > 0 ? start + Math.min(dur, MAX_MS * 4) : -1);
    }

    /** An end marker closes the open line before it, unless a seek lies between them (the gap would become one long line). */
    private static void endBefore(TreeMap<Long, Long> t, long at) {
        Map.Entry<Long, Long> prev = t.lowerEntry(at);
        if (prev != null && prev.getValue() < 0 && at - prev.getKey() <= MAX_MS * 4) t.put(prev.getKey(), at);
    }

    /** The lines of one track between two times, as AutoSync wants them ({start, end} ms); ends guessed where unknown. */
    static synchronized List<long[]> between(String trackId, long fromMs, long toMs) {
        List<long[]> out = new ArrayList<>();
        TreeMap<Long, Long> t = find(trackId);
        if (t == null) return out;
        for (Map.Entry<Long, Long> e : t.subMap(fromMs, true, toMs, false).entrySet()) {
            long s = e.getKey(), end = e.getValue();
            if (end < 0) {
                Long next = t.higherKey(s);
                end = s + (next == null ? DEFAULT_MS : Math.min(MAX_MS, Math.max(500, next - s)));
            }
            out.add(new long[]{s, end});
        }
        return out;
    }

    /** The span the player has read of a track: {first start, last start}, or null. */
    static synchronized long[] span(String trackId) {
        TreeMap<Long, Long> t = find(trackId);
        return t == null || t.isEmpty() ? null : new long[]{t.firstKey(), t.lastKey()};
    }

    /** The player's track ids carry a prefix of their source ("0:3" for "3"); match either way. */
    private static TreeMap<Long, Long> find(String id) {
        if (id == null) return null;
        TreeMap<Long, Long> t = tracks.get(id);
        if (t != null) return t;
        for (Map.Entry<String, TreeMap<Long, Long>> e : tracks.entrySet())
            if (id.endsWith(":" + e.getKey()) || e.getKey().endsWith(":" + id)) return e.getValue();
        return null;
    }

    private static final Pattern SRT_END = Pattern.compile("-->\\s*(\\d+):(\\d\\d):(\\d\\d)[,.](\\d{3})");
    private static final Pattern SSA_END = Pattern.compile("^Dialogue:\\s*\\d+:\\d\\d:\\d\\d[.:]\\d\\d,(\\d+):(\\d\\d):(\\d\\d)[.:](\\d\\d)");

    /**
     * How long a line lasts, from the header the MKV reader writes in front of it: SubRip "00:00:00,000 --> 00:00:02,500"
     * and SSA "Dialogue: 0:00:00:00,0:00:02:50," both start at 0, so the end is the duration. 0 when there is none.
     */
    static long durationMs(String s) {
        Matcher m = SRT_END.matcher(s);
        if (m.find()) return ((Long.parseLong(m.group(1)) * 60 + Long.parseLong(m.group(2))) * 60 + Long.parseLong(m.group(3))) * 1000 + Long.parseLong(m.group(4));
        m = SSA_END.matcher(s);
        if (m.find()) return ((Long.parseLong(m.group(1)) * 60 + Long.parseLong(m.group(2))) * 60 + Long.parseLong(m.group(3))) * 1000 + Long.parseLong(m.group(4)) * 10;
        return 0;
    }

    /** No words: an empty line, or only a header. MP4 text samples begin with a 2-byte length. */
    static boolean blank(String s) {
        String t = s.replaceAll("^\\d+\\s*\\n", "").replaceAll("[\\d:,.]+\\s*-->\\s*[\\d:,.]+", "").replaceAll("^Dialogue:([^,]*,){9}", "");
        for (int i = 0; i < t.length(); i++) if (Character.isLetterOrDigit(t.charAt(i))) return false;
        return true;
    }

    /** Tests only. */
    static synchronized void clear() { tracks.clear(); url = null; }
}
