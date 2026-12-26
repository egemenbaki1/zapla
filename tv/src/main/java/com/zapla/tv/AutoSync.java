package com.zapla.tv;

import android.media.MediaCodec;
import android.media.MediaExtractor;
import android.media.MediaFormat;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Subtitles in step with the speech, found from the sound itself (no service, no account).
 *
 * A subtitle file from another release is often a few seconds early or late all the way through. A deaf viewer depends
 * on it and has to guess the delay by trial. Here the video's sound is decoded for a few minutes around where the
 * viewer is, its loudness per 100 ms is compared with the times the subtitle lines are on screen, and the shift where
 * lines and speech overlap most is taken, if it clearly beats every other shift.
 */
final class AutoSync {
    private AutoSync() { }

    private static float[] snapshot(double[] sum, int[] count) {
        float[] out = new float[sum.length];
        for (int f = 0; f < sum.length; f++) out[f] = count[f] > 0 ? (float) (sum[f] / count[f]) : Float.NaN;
        return out;
    }

    /** A software decoder for this track (null if none): the player keeps the box's hardware decoders. */
    private static String softwareDecoder(MediaFormat f) {
        try {
            for (android.media.MediaCodecInfo ci : new android.media.MediaCodecList(android.media.MediaCodecList.REGULAR_CODECS).getCodecInfos()) {
                if (ci.isEncoder()) continue;
                boolean soft = android.os.Build.VERSION.SDK_INT >= 29 ? ci.isSoftwareOnly()
                        : ci.getName().startsWith("OMX.google.") || ci.getName().startsWith("c2.android.");
                if (!soft) continue;
                for (String t : ci.getSupportedTypes())
                    if (t.equalsIgnoreCase(f.getString(MediaFormat.KEY_MIME))) return ci.getName();
            }
        } catch (Exception ignored) { }
        return null;
    }

    /** 100 ms per frame. */
    static final int FRAME_MS = 100;
    /** Shifts tried: up to 30 s either way. */
    static final int MAX_SHIFT_FRAMES = 300;
    /** How much the best shift must stand out from the others (in standard deviations). */
    static final double MIN_CONFIDENCE = 4.0;
    /** Lines needed in the decoded stretch for a reliable answer. */
    static final int MIN_CUES = 8;

    static final class Result {
        final double delaySec, confidence;
        final int cues;
        Result(double delaySec, double confidence, int cues) { this.delaySec = delaySec; this.confidence = confidence; this.cues = cues; }
        boolean sure() { return cues >= MIN_CUES && confidence >= MIN_CONFIDENCE; }
        @Override public String toString() { return String.format(java.util.Locale.ROOT, "delay %.1f s, confidence %.1f, %d lines", delaySec, confidence, cues); }
    }

    private static final Pattern TIME = Pattern.compile("(?:(\\d{1,2}):)?(\\d{1,2}):(\\d{2})[,.](\\d{3})");

    /** The lines' times, in ms: {start, end} each, from an SRT or WebVTT text. */
    static List<long[]> cues(String text) {
        List<long[]> out = new ArrayList<>();
        if (text == null) return out;
        for (String line : text.split("\\r?\\n")) {
            int arrow = line.indexOf("-->");
            if (arrow < 0) continue;
            Matcher a = TIME.matcher(line.substring(0, arrow)), b = TIME.matcher(line.substring(arrow + 3));
            if (!a.find() || !b.find()) continue;
            long s = ms(a), e = ms(b);
            if (e > s) out.add(new long[]{s, e});
        }
        return out;
    }

    private static long ms(Matcher m) {
        long h = m.group(1) == null ? 0 : Long.parseLong(m.group(1));
        return ((h * 60 + Long.parseLong(m.group(2))) * 60 + Long.parseLong(m.group(3))) * 1000 + Long.parseLong(m.group(4));
    }

    /**
     * The shift that puts the lines on the speech.
     *
     * @param energy loudness per frame (frame f = time f×100 ms); NaN where nothing was decoded
     * @param cues   the lines' times in ms, as written in the file (no delay applied)
     * @return delaySec > 0: the lines must come later
     */
    static Result best(float[] energy, List<long[]> cues) {
        int n = energy.length;
        // loudness as a level against the stretch's own median: quiet scenes and loud scenes count alike
        float[] lv = new float[n];
        List<Float> have = new ArrayList<>();
        for (int i = 0; i < n; i++) if (!Float.isNaN(energy[i])) { lv[i] = (float) Math.log(1e-9 + energy[i]); have.add(lv[i]); }
        if (have.size() < 300) return new Result(0, 0, 0);   // under 30 s of sound
        float[] sorted = new float[have.size()];
        for (int i = 0; i < sorted.length; i++) sorted[i] = have.get(i);
        Arrays.sort(sorted);
        float med = sorted[sorted.length / 2];
        float[] dev = new float[sorted.length];
        for (int i = 0; i < sorted.length; i++) dev[i] = Math.abs(sorted[i] - med);
        Arrays.sort(dev);
        float mad = Math.max(1e-3f, dev[dev.length / 2]);
        float[] z = new float[n];
        boolean[] ok = new boolean[n];
        for (int i = 0; i < n; i++) if (!Float.isNaN(energy[i])) { ok[i] = true; z[i] = Math.max(-3f, Math.min(3f, (lv[i] - med) / mad)); }

        // the lines as on/off per frame, over the decoded stretch and the shifts around it
        int pad = MAX_SHIFT_FRAMES;
        float[] on = new float[n + 2 * pad];
        int inside = 0;
        for (long[] c : cues) {
            int a = (int) (c[0] / FRAME_MS), b = (int) ((c[1] + FRAME_MS - 1) / FRAME_MS);
            if (b <= 0 || a >= n) continue;
            if (a >= 0 && a < n && ok[a]) inside++;   // only lines inside the decoded stretch count
            for (int f = Math.max(-pad, a); f < Math.min(n + pad, b); f++) on[f + pad] = 1f;
        }
        int shifts = 2 * MAX_SHIFT_FRAMES + 1;
        double[] score = new double[shifts];
        double meanZ = 0;
        int all = 0;
        for (int f = 0; f < n; f++) if (ok[f]) { meanZ += z[f]; all++; }
        meanZ /= Math.max(1, all);
        for (int k = 0; k < shifts; k++) {
            int s = k - MAX_SHIFT_FRAMES;   // a line written at frame f is shown at f + s
            double sum = 0, onSum = 0;
            for (int f = 0; f < n; f++) {
                if (!ok[f]) continue;
                int src = f - s + pad;
                float c = src >= 0 && src < on.length ? on[src] : 0f;
                sum += z[f] * c; onSum += c;
            }
            // mean level while a line is on, minus the mean level overall: speech under the lines scores high
            score[k] = onSum < 1 ? 0 : sum / onSum - meanZ;
        }
        int bi = 0;
        for (int k = 1; k < shifts; k++) if (score[k] > score[bi]) bi = k;
        // how far it stands out from the shifts more than 1 s away from it
        double m = 0, m2 = 0;
        int cnt = 0;
        for (int k = 0; k < shifts; k++) {
            if (Math.abs(k - bi) <= 10) continue;
            m += score[k]; m2 += score[k] * score[k]; cnt++;
        }
        m /= Math.max(1, cnt);
        double sd = Math.sqrt(Math.max(1e-12, m2 / Math.max(1, cnt) - m * m));
        double conf = (score[bi] - m) / sd;
        if (bi <= 10 || bi >= shifts - 11) conf = 0;   // at the edge of the range: the real delay is probably beyond it
        return new Result((bi - MAX_SHIFT_FRAMES) * FRAME_MS / 1000.0, conf, inside);
    }

    /**
     * The sound's loudness per frame, from fromMs for up to lenMs, decoded apart from the player (the video keeps
     * playing). Speech is mostly above the hum and bass of music and effects: a simple pre-emphasis keeps the voice band.
     *
     * @return per frame from time 0 (NaN outside the decoded stretch), or null if the sound could not be read
     */
    /** Stop early: from 2 minutes of sound on, every 30 s the answer so far is tried with a stricter bar. */
    static final long EARLY_FROM_MS = 120_000, EARLY_STEP_MS = 30_000;
    static final double EARLY_CONFIDENCE = 5.0;
    static final int EARLY_CUES = 15;

    /** An answer good enough to stop reading: clearer than {@link Result#sure()} asks, from fewer lines. */
    static boolean earlyEnough(Result r) { return r.cues >= EARLY_CUES && r.confidence >= EARLY_CONFIDENCE; }

    static float[] loudness(String url, Map<String, String> headers, long fromMs, long lenMs, long budgetMs, String wantMime, String wantLang) {
        return loudness(url, headers, fromMs, lenMs, budgetMs, wantMime, wantLang, null);
    }

    static float[] loudness(String url, Map<String, String> headers, long fromMs, long lenMs, long budgetMs, String wantMime, String wantLang,
                            java.util.function.Predicate<float[]> enough) {
        MediaExtractor ex = new MediaExtractor();
        RangeSource source = null;
        MediaCodec dec = null;
        long until = android.os.SystemClock.uptimeMillis() + budgetMs;
        try {
            // over HTTP only the sound's chunks are fetched (RangeSource); a server without ranges gets the plain URL
            RangeSource rs = null;
            if (url.startsWith("http")) {
                try { rs = new RangeSource(url, headers, until); ex.setDataSource(rs); }
                catch (Exception noRanges) { rs = null; android.util.Log.i("ZaplaSync", "no ranges: " + noRanges.getMessage()); }
            }
            if (rs == null) ex.setDataSource(url, headers);
            source = rs;
            // the track that is playing if it can be told (same language and kind), else AAC, else the first a
            // software decoder can read: a Dolby or DTS track first in the list would want the box's only hardware decoder
            int track = -1, bestRank = -1;
            MediaFormat fmt = null;
            String codec = null;
            for (int i = 0; i < ex.getTrackCount(); i++) {
                MediaFormat f = ex.getTrackFormat(i);
                String mime = f.getString(MediaFormat.KEY_MIME);
                if (mime == null || !mime.startsWith("audio/")) continue;
                String name = softwareDecoder(f);
                if (name == null) continue;
                String lang = f.containsKey(MediaFormat.KEY_LANGUAGE) ? f.getString(MediaFormat.KEY_LANGUAGE) : null;
                int rank = (mime.equals(wantMime) ? 4 : 0) + (lang != null && wantLang != null && lang.startsWith(wantLang) ? 2 : 0)
                        + (mime.equals(MediaFormat.MIMETYPE_AUDIO_AAC) ? 1 : 0);
                if (rank > bestRank) { bestRank = rank; track = i; fmt = f; codec = name; }
            }
            if (track < 0) return null;
            ex.selectTrack(track);
            ex.seekTo(fromMs * 1000, MediaExtractor.SEEK_TO_PREVIOUS_SYNC);
            dec = MediaCodec.createByCodecName(codec);
            dec.configure(fmt, null, null, 0);
            dec.start();
            int frames = (int) ((fromMs + lenMs) / FRAME_MS) + 1;
            double[] sum = new double[frames];
            int[] count = new int[frames];
            int rate = fmt.containsKey(MediaFormat.KEY_SAMPLE_RATE) ? fmt.getInteger(MediaFormat.KEY_SAMPLE_RATE) : 48000;
            int chans = fmt.containsKey(MediaFormat.KEY_CHANNEL_COUNT) ? fmt.getInteger(MediaFormat.KEY_CHANNEL_COUNT) : 2;
            MediaCodec.BufferInfo info = new MediaCodec.BufferInfo();
            boolean inDone = false, outDone = false, floatPcm = false;
            float prev = 0;
            long nextCheck = fromMs + EARLY_FROM_MS, lastMs = fromMs;
            while (!outDone && android.os.SystemClock.uptimeMillis() < until) {
                if (enough != null && lastMs >= nextCheck) {   // enough already? the rest is not fetched
                    nextCheck += EARLY_STEP_MS;
                    if (enough.test(snapshot(sum, count))) { android.util.Log.i("ZaplaSync", "early stop at " + (lastMs - fromMs) / 1000 + " s"); break; }
                }
                if (!inDone) {
                    int ii = dec.dequeueInputBuffer(10_000);
                    if (ii >= 0) {
                        ByteBuffer ib = dec.getInputBuffer(ii);
                        int size = ib == null ? -1 : ex.readSampleData(ib, 0);
                        long t = ex.getSampleTime();
                        if (size < 0 || t / 1000 > fromMs + lenMs) { dec.queueInputBuffer(ii, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM); inDone = true; }
                        else { dec.queueInputBuffer(ii, 0, size, t, 0); ex.advance(); }
                    }
                }
                int oi = dec.dequeueOutputBuffer(info, 10_000);
                if (oi == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                    MediaFormat of = dec.getOutputFormat();
                    if (of.containsKey(MediaFormat.KEY_SAMPLE_RATE)) rate = of.getInteger(MediaFormat.KEY_SAMPLE_RATE);
                    if (of.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) chans = of.getInteger(MediaFormat.KEY_CHANNEL_COUNT);
                    int enc = of.containsKey(MediaFormat.KEY_PCM_ENCODING) ? of.getInteger(MediaFormat.KEY_PCM_ENCODING) : android.media.AudioFormat.ENCODING_PCM_16BIT;
                    if (enc != android.media.AudioFormat.ENCODING_PCM_16BIT && enc != android.media.AudioFormat.ENCODING_PCM_FLOAT) return null;   // 8, 24 or 32-bit integer: not read
                    floatPcm = enc == android.media.AudioFormat.ENCODING_PCM_FLOAT;
                } else if (oi >= 0) {
                    ByteBuffer ob = dec.getOutputBuffer(oi);
                    if (ob != null && info.size > 0) {
                        ob.position(info.offset); ob.limit(info.offset + info.size);
                        java.nio.ShortBuffer sb = floatPcm ? null : ob.order(ByteOrder.nativeOrder()).asShortBuffer();
                        java.nio.FloatBuffer fb = floatPcm ? ob.order(ByteOrder.nativeOrder()).asFloatBuffer() : null;
                        int total = (floatPcm ? fb.remaining() : sb.remaining()) / Math.max(1, chans);
                        for (int i = 0; i < total; i++) {
                            float mono = 0;
                            for (int ch = 0; ch < chans; ch++) mono += floatPcm ? fb.get(i * chans + ch) * 32767f : sb.get(i * chans + ch);
                            mono /= chans;
                            float hp = mono - 0.95f * prev;   // pre-emphasis: hum and bass out, voice kept
                            prev = mono;
                            long tMs = info.presentationTimeUs / 1000 + i * 1000L / rate;
                            int f = (int) (tMs / FRAME_MS);
                            if (tMs < fromMs || f < 0 || f >= frames) continue;
                            sum[f] += hp * (double) hp; count[f]++;
                            lastMs = tMs;
                        }
                    }
                    if ((info.flags & MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) outDone = true;
                    dec.releaseOutputBuffer(oi, false);
                }
            }
            if (source != null) android.util.Log.i("ZaplaSync", "read " + source.fetched() / 1024 + " KB in " + source.requests() + " requests (" + source.failures() + " retried) of " + source.getSize() / 1024 + " KB");
            float[] out = snapshot(sum, count);
            int got = 0;
            for (int c : count) if (c > 0) got++;
            return got < 300 ? null : out;   // under 30 s reached in time: "could not read", not "did not match"
        } catch (Exception | Error e) {
            android.util.Log.w("ZaplaSync", "sound not read: " + e);
            return null;
        } finally {
            try { if (dec != null) { dec.stop(); dec.release(); } } catch (Exception ignored) { }
            ex.release();
        }
    }
}
