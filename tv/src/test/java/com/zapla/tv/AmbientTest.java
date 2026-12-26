package com.zapla.tv;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import java.util.Arrays;
import java.util.Random;

import org.junit.Test;

public class AmbientTest {
    private static final int BG = 0xFF0A0B0E, INK_DIM = 0xFF8A919B, INK = 0xFFE9EDF2;

    private static int[] fill(int argb) { int[] p = new int[144]; Arrays.fill(p, argb); return p; }

    @Test public void aRedPosterGivesARedLight() {
        int t = Ambient.tone(fill(0xFFD02020));
        int r = (t >> 16) & 255, g = (t >> 8) & 255, b = t & 255;
        assertTrue("red leads: " + Integer.toHexString(t), r > 2 * g && r > 2 * b);
        assertEquals(Math.round(Ambient.LIGHT_ALPHA * 255), t >>> 24);
    }

    @Test public void greyAndBlackPostersGiveNoLight() {
        assertEquals(0, Ambient.tone(fill(0xFF808080)));
        assertEquals(0, Ambient.tone(fill(0xFF000000)));
        assertEquals(0, Ambient.tone(fill(0xFF101010)));
    }

    @Test public void colourfulPixelsOutvoteAGreySky() {
        int[] p = fill(0xFF9A9A9A);                       // mostly a grey sky
        for (int i = 0; i < 30; i++) p[i] = 0xFF1060E0;   // a blue coat in a fifth of it
        int t = Ambient.tone(p);
        assertTrue("blue leads: " + Integer.toHexString(t), (t & 255) > ((t >> 16) & 255));
    }

    /** The dimmest text on the page stays at 4.5:1 or more wherever the light is strongest, for any poster. */
    @Test public void textKeepsItsContrastOverTheBrightestLight() {
        Random rnd = new Random(7);
        double worst = 99;
        int[] pure = {0xFFFFFF00, 0xFF00FF00, 0xFF00FFFF, 0xFFFFFFFF, 0xFFFF00FF, 0xFFFF8000, 0xFF0000FF, 0xFFFF0000};
        for (int k = 0; k < 2000; k++) {
            int[] p = k < pure.length ? fill(pure[k]) : new int[144];
            if (k >= pure.length) for (int i = 0; i < p.length; i++) p[i] = 0xFF000000 | rnd.nextInt(0x1000000);
            int t = Ambient.tone(p);
            if (t == 0) continue;
            assertTrue(Ambient.lum(t) <= Ambient.MAX_LUM + 1e-9);
            int lit = Ambient.over(t, BG);
            worst = Math.min(worst, Ambient.contrast(INK_DIM, lit));
            assertTrue(Ambient.contrast(INK, lit) >= 7);
        }
        assertTrue("INK_DIM over the light: " + worst, worst >= 4.5);
    }

    /**
     * The status line's worst case: a sharp white poster (no blur on Android 9) at .45 under the left fade (about .21
     * at the line's right end, x 1800) with no light (white is grey: tone 0), under the top shade at the text's
     * lowest row (y 108 of 170). The dim status text must still read at 4.5:1.
     */
    @Test public void statusLineReadsOverAWhitePoster() {
        int poster = Ambient.over(0x73FFFFFF, BG);                 // .45 white over the page
        poster = Ambient.over(0x360A0B0E, poster);                 // left fade, ~.21 there
        assertEquals(0, Ambient.tone(fill(0xFFFFFFFF)));
        double worst = 99;
        for (int y = 72; y <= 108; y += 4) {
            int a = shadeAlpha(y);
            worst = Math.min(worst, Ambient.contrast(INK_DIM, Ambient.over(a << 24 | 0x0A0B0E, poster)));
        }
        assertTrue("status line over white: " + worst, worst >= 4.5);
    }

    /** TOP_SHADE's alpha at row y of its 170 px (GradientDrawable spaces its colours evenly). */
    private static int shadeAlpha(int y) {
        int[] c = Ambient.TOP_SHADE;
        float pos = y / 170f * (c.length - 1);
        int i = Math.min(c.length - 2, (int) pos);
        float t = pos - i;
        return Math.round((c[i] >>> 24) * (1 - t) + (c[i + 1] >>> 24) * t);
    }

    @Test public void contrastArithmeticMatchesWcag() {
        assertEquals(21, Ambient.contrast(0xFFFFFFFF, 0xFF000000), 1e-6);
        assertEquals(0xFF808080 & 0xFFFFFF, Ambient.over(0x80FFFFFF, 0xFF000000) & 0xFFFFFF, 0x010101);
    }
}
