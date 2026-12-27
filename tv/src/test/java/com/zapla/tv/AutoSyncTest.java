package com.zapla.tv;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

import org.junit.Test;

public class AutoSyncTest {
    /** Lines of 1–4 s with 0.5–5 s between them, over 8 minutes. */
    private static List<long[]> lines(Random r) {
        List<long[]> out = new ArrayList<>();
        long t = 3000;
        while (t < 470_000) {
            long len = 1000 + r.nextInt(3000);
            out.add(new long[]{t, t + len});
            t += len + 500 + r.nextInt(4500);
        }
        return out;
    }

    /** Sound: speech (loud, varying) where the lines are, shifted by shiftMs; music and room noise elsewhere. */
    private static float[] sound(List<long[]> lines, long shiftMs, Random r, double speechGain) {
        int n = 4800;
        float[] e = new float[n];
        for (int f = 0; f < n; f++) e[f] = (float) (0.02 + 0.03 * r.nextDouble() + (r.nextInt(20) == 0 ? 0.5 * r.nextDouble() : 0));   // an effect now and then
        for (long[] c : lines) {
            int a = (int) ((c[0] + shiftMs) / 100), b = (int) ((c[1] + shiftMs) / 100);
            for (int f = Math.max(0, a); f < Math.min(n, b); f++) if (r.nextInt(5) != 0) e[f] += (float) (speechGain * (0.5 + r.nextDouble()));   // pauses between words
        }
        return e;
    }

    @Test public void findsLateAndEarlyFiles() {
        for (long shift : new long[]{2300, -4700, 0, 12_000, -27_500}) {
            Random r = new Random(shift);
            List<long[]> l = lines(r);
            AutoSync.Result res = AutoSync.best(sound(l, shift, r, 1.0), l);
            assertTrue(res.toString(), res.sure());
            assertEquals(res.toString(), shift / 1000.0, res.delaySec, 0.11);
        }
    }

    @Test public void quietSpeechUnderMusic() {
        Random r = new Random(7);
        List<long[]> l = lines(r);
        AutoSync.Result res = AutoSync.best(sound(l, 3100, r, 0.06), l);   // speech hardly louder than the music
        assertTrue(res.toString(), res.sure());
        assertEquals(3.1, res.delaySec, 0.11);
    }

    @Test public void unrelatedSoundIsNotTrusted() {
        Random r = new Random(3);
        List<long[]> l = lines(r);
        List<long[]> other = lines(new Random(99));   // speech of another film
        AutoSync.Result res = AutoSync.best(sound(other, 0, r, 1.0), l);
        assertFalse(res.toString(), res.sure());
    }

    @Test public void tooLittleSound() {
        Random r = new Random(5);
        List<long[]> l = lines(r);
        float[] e = sound(l, 1000, r, 1.0);
        for (int f = 200; f < e.length; f++) e[f] = Float.NaN;   // 20 s decoded
        assertFalse(AutoSync.best(e, l).sure());
    }

    @Test public void onlyLinesInTheDecodedStretchCount() {
        Random r = new Random(8);
        List<long[]> l = new ArrayList<>(lines(r));
        float[] e = sound(l, 2000, r, 1.0);
        // decoded only 40–80 s, and the lines there removed but three: the other lines of the film must not lend their weight
        for (int f = 0; f < e.length; f++) if (f < 400 || f >= 800) e[f] = Float.NaN;
        List<long[]> few = new ArrayList<>();
        int kept = 0;
        for (long[] c : l) if (c[0] < 40_000 || c[0] >= 80_000 || kept++ < 3) few.add(c);
        assertFalse(AutoSync.best(e, few).toString(), AutoSync.best(e, few).sure());
    }

    @Test public void peakAtTheEdgeIsNotTrusted() {
        Random r = new Random(9);
        List<long[]> l = lines(r);
        AutoSync.Result res = AutoSync.best(sound(l, 45_000, r, 1.0), l);   // 45 s late: beyond the range
        assertFalse(res.toString(), res.sure());
    }

    /** Two minutes of sound: the early bar is met by the right file, and never by another film's lines (30 seeds). */
    @Test public void earlyStopOnlyWhenClear() {
        int hits = 0;
        for (int seed = 0; seed < 30; seed++) {
            Random r = new Random(1000 + seed);
            List<long[]> l = lines(r);
            float[] e = sound(l, 2600, r, 1.0);
            for (int f = 1200; f < e.length; f++) e[f] = Float.NaN;
            if (AutoSync.earlyEnough(AutoSync.best(e, l))) hits++;
            // another film's lines, at every look the reading loop takes (120, 150, 180, 210 s)
            List<long[]> other = lines(new Random(5000 + seed));
            float[] full = sound(other, 0, r, 1.0);
            for (int cut = 1200; cut <= 2100; cut += 300) {
                float[] o = full.clone();
                for (int f = cut; f < o.length; f++) o[f] = Float.NaN;
                assertFalse("seed " + seed + " at " + cut / 10 + " s", AutoSync.earlyEnough(AutoSync.best(o, l)));
            }
        }
        assertTrue("early stops " + hits + "/30", hits >= 25);
    }

    @Test public void readsSrtAndVtt() {
        List<long[]> s = AutoSync.cues("1\r\n00:00:01,500 --> 00:00:03,250\r\nMerhaba\r\n\r\n2\r\n01:02:03,004 --> 01:02:04,000\r\nSelam\r\n");
        assertEquals(2, s.size());
        assertEquals(1500, s.get(0)[0]); assertEquals(3250, s.get(0)[1]);
        assertEquals(3723004, s.get(1)[0]);
        List<long[]> v = AutoSync.cues("WEBVTT\n\n00:05.000 --> 00:07.500 align:start\nHi\n\n01:00:00.000 --> 01:00:01.000\nx\n");
        assertEquals(2, v.size());
        assertEquals(5000, v.get(0)[0]); assertEquals(7500, v.get(0)[1]);
        assertEquals(3600000, v.get(1)[0]);
    }
}
