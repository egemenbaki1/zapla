package com.zapla.tv;

import android.media.MediaDataSource;

import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.Map;
import java.util.TreeMap;

/**
 * A video file read over HTTP in small pieces, only where the reader asks (Range requests).
 *
 * MediaExtractor given a URL downloads the file in order, video and all: reading 4 minutes of sound from a 6-minute
 * 720p file took 253 MB. Given this source it asks only for the sound's chunks and the video between them is not
 * fetched. Files differ in how finely sound and picture are interleaved (one 550-byte sound packet between every two
 * video frames, or half a second of sound in one run), so a request starts small and grows while the reads follow on
 * from each other. Servers that do not answer ranges are refused here (the caller falls back to the plain URL).
 */
final class RangeSource extends MediaDataSource {
    static final int MIN_FETCH = 4 * 1024, MAX_FETCH = 1024 * 1024;
    /** A far server: round trips cost more than bytes, so a jump fetches this much at least. */
    static final int FAR_FETCH = 128 * 1024, FAR_MS = 20;
    private static final long KEEP_BYTES = 4L << 20;   // pieces kept: the reader goes back to headers and indexes now and then

    private String url;   // after the probe: where it was redirected, so each piece is one round trip
    private final long deadline;
    private long spentMs;
    private final Map<String, String> headers;
    private final long size;
    private long fetched, kept, lastEnd = -1;
    private int requests, failures, grow = MIN_FETCH;
    /** Pieces by their first byte; oldest dropped first past KEEP_BYTES. */
    private final TreeMap<Long, byte[]> pieces = new TreeMap<>();
    private final java.util.ArrayDeque<Long> order = new java.util.ArrayDeque<>();

    /** @throws IOException when the server does not give byte ranges (or the file's size) */
    RangeSource(String url, Map<String, String> headers, long deadline) throws IOException {
        this.url = url;
        this.headers = headers;
        this.deadline = deadline;
        HttpURLConnection c = open(0, 0);
        try {
            int code = c.getResponseCode();
            this.url = c.getURL().toString();
            String cr = c.getHeaderField("Content-Range");
            if (code != 206 || cr == null || !cr.contains("/")) throw new IOException("no ranges");
            String total = cr.substring(cr.lastIndexOf('/') + 1).trim();
            if (total.equals("*")) throw new IOException("unknown size");
            size = Long.parseLong(total);
        } finally {
            c.disconnect();
        }
    }

    private HttpURLConnection open(long from, long to) throws IOException {
        long left = deadline - android.os.SystemClock.uptimeMillis();
        if (left < 500) throw new IOException("out of time");   // the decoder stops; what was read is used
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        c.setConnectTimeout((int) Math.min(6000, left));
        c.setReadTimeout((int) Math.min(6000, left));
        for (Map.Entry<String, String> e : headers.entrySet()) c.setRequestProperty(e.getKey(), e.getValue());
        c.setRequestProperty("Range", "bytes=" + from + "-" + to);
        c.setRequestProperty("Accept-Encoding", "identity");
        requests++;
        return c;
    }

    /** The piece holding byte p, fetched if none does. */
    private Map.Entry<Long, byte[]> piece(long p, int want) throws IOException {
        Map.Entry<Long, byte[]> e = pieces.floorEntry(p);
        if (e != null && p < e.getKey() + e.getValue().length) return e;
        // reads that follow on from the last piece are a run of sound: ask for more each time; a jump starts small again
        int jump = requests > 3 && spentMs / requests > FAR_MS ? FAR_FETCH : MIN_FETCH;
        grow = p == lastEnd ? Math.min(MAX_FETCH, Math.max(jump, grow * 2)) : jump;
        int len = (int) Math.min(size - p, Math.max(want, grow));
        Map.Entry<Long, byte[]> next = pieces.higherEntry(p);
        if (next != null && next.getKey() > p) len = (int) Math.min(len, Math.max(want, next.getKey() - p));
        IOException last = null;
        for (int attempt = 0; attempt < 2; attempt++) {   // a dropped connection now and then is not the end of the file
            try {
                byte[] got = fetch(p, len);
                pieces.put(p, got);
                order.add(p);
                kept += got.length;
                while (kept > KEEP_BYTES && order.size() > 1) { byte[] old = pieces.remove(order.poll()); if (old != null) kept -= old.length; }
                lastEnd = p + got.length;
                return new java.util.AbstractMap.SimpleEntry<>(p, got);
            } catch (IOException ex) { last = ex; failures++; }
        }
        throw last;
    }

    private byte[] fetch(long from, int len) throws IOException {
        long t0 = android.os.SystemClock.uptimeMillis();
        HttpURLConnection c = open(from, from + len - 1);
        try {
            if (c.getResponseCode() != 206) throw new IOException("range refused: " + c.getResponseCode());
            String cr = c.getHeaderField("Content-Range");   // "bytes 1000-4999/123": the piece must start where asked
            if (cr != null && !cr.replace("bytes", "").trim().startsWith(from + "-")) throw new IOException("wrong range: " + cr);
            byte[] out = new byte[len];
            int n = 0;
            try (InputStream in = c.getInputStream()) {
                while (n < len) {
                    int r = in.read(out, n, len - n);
                    if (r < 0) break;
                    n += r;
                }
            }
            if (n <= 0) throw new IOException("empty read");
            fetched += n;
            spentMs += android.os.SystemClock.uptimeMillis() - t0;
            return n < len ? java.util.Arrays.copyOf(out, n) : out;   // a server that caps one answer: keep what came
        } finally {
            c.disconnect();
        }
    }

    @Override public synchronized int readAt(long position, byte[] buffer, int offset, int length) throws IOException {
        if (position >= size) return -1;
        int done = 0;
        while (done < length && position + done < size) {
            long p = position + done;
            Map.Entry<Long, byte[]> e = piece(p, length - done);
            int in = (int) (p - e.getKey());
            int n = Math.min(length - done, e.getValue().length - in);
            System.arraycopy(e.getValue(), in, buffer, offset + done, n);
            done += n;
        }
        return done;
    }

    @Override public long getSize() { return size; }

    @Override public synchronized void close() { pieces.clear(); order.clear(); kept = 0; }

    long fetched() { return fetched; }

    int requests() { return requests; }

    int failures() { return failures; }
}
