package com.zapla.tv;

import android.graphics.Bitmap;
import android.graphics.drawable.GradientDrawable;
import android.os.Handler;
import android.os.Looper;
import android.view.View;
import android.widget.ImageView;

/**
 * Ambiyans: the catalog's backdrop and room light follow the card in focus.
 *
 * Before this, the poster behind the info strip was swapped in one frame (the old picture vanished, the new one faded
 * from where the old one stood), and the page had one fixed colour. Now two picture layers cross-fade and a soft
 * light in the poster's own colour washes the room around it. (A slow zoom of the new picture was tried and dropped:
 * on a blurred picture it was hardly seen and it re-blurred the picture on every frame: 30-39 janky frames against
 * 28-29 without it, walking eight cards on the emulator; the screen before Ambiyans had 16-19.)
 *
 * Fast scrolling (the remote's arrow held down) does not repaint for every card it passes: the picture waits for the
 * focus to rest {@link #DWELL_MS}. The light is kept dark enough that the dimmest text on the page (INK_DIM) stays at
 * 4.5:1 or more over it ({@link #tone}). Every move here is an Animator, so the TV's "Remove animations" setting
 * (animator duration 0) shows each change at once.
 */
final class Ambient {
    static final long DWELL_MS = 110;
    static final long FADE_MS = 420;
    static final long LIGHT_MS = 700;
    static final long QUICK_MS = 100;
    private static final android.animation.TimeInterpolator EASE = new android.view.animation.AccelerateDecelerateInterpolator();
    /** The light's strongest point, over the page colour. */
    static final float LIGHT_ALPHA = .26f;
    /** The light's colour may be at most this bright (relative luminance): see {@link #tone}. */
    static final float MAX_LUM = .045f;
    /**
     * The shade behind the status line (dim text at y 72-108) over the picture's top edge, evenly spaced over its
     * 170 px. On a TV without blur (Android 9, the Mi Box) a sharp white poster gave the status line about 4.1:1
     * under a lighter shade; AmbientTest composites the worst case.
     */
    static final int[] TOP_SHADE = {0xE60A0B0E, 0xD90A0B0E, 0xBF0A0B0E, 0x000A0B0E};

    private final ImageView[] layers;
    private final float pictureAlpha;
    private final View[] rooms;
    private final GradientDrawable[] lights;
    private final Handler main = new Handler(Looper.getMainLooper());
    private int front;
    private Object shown;          // what the front layer shows now
    private Runnable pending;
    private int lightColor;        // the newest light's colour (transparent: none)

    /**
     * @param a,b the two picture layers, stacked in one box; @param roomA,roomB two full-page views, stacked, for the
     * light. Each light keeps one colour; a change cross-fades the two views' alpha. (The first version re-coloured one
     * gradient on every frame of a 700 ms fade, rebuilding its shader each frame; an alpha change is a property of the
     * view's render node and records nothing; with hasOverlappingRendering false the views need no offscreen layer
     * while they fade. Emulator, five interleaved rounds, walking eight cards: janky frames median 76 with the
     * per-frame colour, 59 with this, 32 on the screen before Ambiyans. The emulator's median frame is above 16 ms, so
     * every animated frame counts as janky there; the Mi Box is not measured yet.)
     */
    Ambient(ImageView a, ImageView b, float pictureAlpha, View roomA, View roomB) {
        layers = new ImageView[]{a, b};
        this.pictureAlpha = pictureAlpha;
        for (ImageView v : layers) v.setAlpha(0f);
        rooms = new View[]{roomA, roomB};
        lights = new GradientDrawable[2];
        for (int i = 0; i < 2; i++) {
            GradientDrawable g = new GradientDrawable();
            g.setGradientType(GradientDrawable.RADIAL_GRADIENT);
            g.setGradientCenter(.80f, .32f);   // behind the picture, below the status line (INK_DIM)
            g.setGradientRadius(Ui.px(1250));
            g.setColors(new int[]{0, 0});
            lights[i] = g;
            rooms[i].setBackground(g);
            rooms[i].setAlpha(0f);
        }
    }

    /**
     * Show this picture for {@code key} once the focus rests; the same key again changes nothing. Without a picture
     * the card's own tile colour ({@code tile}, the colour behind its initial) lights the room, so the light still
     * follows the focus in a library with no posters yet.
     */
    void show(Object key, java.util.function.Supplier<Bitmap> picture, int tile) {
        if (pending != null) main.removeCallbacks(pending);
        // the picture is decoded only once the focus rests: holding the arrow no longer decodes every card it passes
        pending = () -> { pending = null; apply(key, key == null || key.equals(shown) ? null : picture.get(), tile); };
        main.postDelayed(pending, DWELL_MS);
    }

    /** The screen is closing: nothing pending, nothing still fading. */
    void release() {
        if (pending != null) { main.removeCallbacks(pending); pending = null; }
        for (View v : layers) v.animate().cancel();
        for (View v : rooms) v.animate().cancel();
    }

    /** No picture and no light (the menu, a card without a poster): nothing waits for the dwell, both fade out. */
    void clear() {
        if (pending != null) { main.removeCallbacks(pending); pending = null; }
        apply(null, null, 0);
    }

    private void apply(Object key, Bitmap picture, int tile) {
        if (key != null && key.equals(shown)) return;   // the picture on screen already
        if (picture == null) {
            // no picture: the old one fades, the tile colour (or nothing) lights the room
            if (shown != null) fade(layers[front], 0f);
            shown = null;
            fadeLight(tile != 0 ? tone(new int[]{tile}) : 0);
            return;
        }
        shown = key;
        fade(layers[front], 0f);
        front = 1 - front;
        ImageView in = layers[front];
        in.animate().cancel();
        in.setImageBitmap(picture);
        in.setAlpha(0f);
        fade(in, pictureAlpha);
        fadeLight(tone(sample(picture)));
    }

    private static void fade(View v, float to) { fade(v, to, FADE_MS); }

    private static void fade(View v, float to, long ms) {
        v.animate().cancel();
        v.animate().alpha(to).setDuration(ms).setInterpolator(EASE).start();
    }

    /**
     * The new colour goes to the fainter room view, which fades in while the other fades out. Its gradient is set
     * once, not on every frame; no light (0) fades both out. Both fades share one duration
     * and curve and start with the two alphas adding up to 1 at most, so they stay at 1 at most: together the lights
     * never cover more than one full light ({@link #LIGHT_ALPHA}) and the contrast bound holds mid-fade too.
     */
    private void fadeLight(int to) {
        if (to == lightColor) return;
        lightColor = to;
        if (to == 0) { for (View v : rooms) fade(v, 0f, LIGHT_MS); return; }
        // the fainter view takes the new colour: settled, that is the one not lit; mid-fade (focus moved again
        // within 700 ms) re-colouring the fainter one shows the smaller jump
        int next = rooms[0].getAlpha() <= rooms[1].getAlpha() ? 0 : 1;
        View in = rooms[next];
        if (in.getAlpha() > .05f) {
            // still lit from the last change (focus moved again within the fade): re-colouring it now would jump,
            // so it fades out first (the other keeps its course; the sum only falls), then takes the colour
            in.animate().cancel();
            in.animate().alpha(0f).setDuration(QUICK_MS).setInterpolator(EASE).withEndAction(() -> cross(next, to)).start();
            return;
        }
        cross(next, to);
    }

    private void cross(int next, int to) {
        lights[next].setColors(new int[]{to, to & 0x00FFFFFF});
        fade(rooms[next], 1f, LIGHT_MS);
        fade(rooms[1 - next], 0f, LIGHT_MS);
    }

    /** A 12x12 sample of the picture, as ARGB. */
    private static int[] sample(Bitmap b) {
        Bitmap s = Bitmap.createScaledBitmap(b, 12, 12, true);
        int[] px = new int[144];
        s.getPixels(px, 0, 12, 0, 0, 12, 12);
        if (s != b) s.recycle();
        return px;
    }

    // ------------------------------------------------------------------ pure colour arithmetic (unit tested)

    /**
     * The room light for a poster: its pixels averaged with the colourful ones counting more (a grey sky does not
     * outvote the red coat), then darkened until its luminance is at most {@link #MAX_LUM}, and given
     * {@link #LIGHT_ALPHA}. A poster with no colour to speak of (black and white, dark) gives no light (0).
     */
    static int tone(int[] argb) {
        double r = 0, g = 0, b = 0, w = 0;
        for (int p : argb) {
            int pr = (p >> 16) & 255, pg = (p >> 8) & 255, pb = p & 255;
            int max = Math.max(pr, Math.max(pg, pb)), min = Math.min(pr, Math.min(pg, pb));
            if (max < 24) continue;                       // near-black adds nothing
            double sat = (max - min) / (double) max;
            double weight = .08 + sat * sat;
            r += pr * weight; g += pg * weight; b += pb * weight; w += weight;
        }
        if (w == 0) return 0;
        r /= w; g /= w; b /= w;
        double max = Math.max(r, Math.max(g, b)), min = Math.min(r, Math.min(g, b));
        if (max < 1 || (max - min) / max < .18) return 0; // grey: the page's own colour is better
        // push the hue a little so a muted poster still reads as its colour, then dim to the luminance ceiling
        double k = 1.25;
        r = min + (r - min) * k; g = min + (g - min) * k; b = min + (b - min) * k;
        double top = Math.max(r, Math.max(g, b));
        if (top > 255) { r *= 255 / top; g *= 255 / top; b *= 255 / top; }
        int ir = (int) Math.round(r), ig = (int) Math.round(g), ib = (int) Math.round(b);
        for (int i = 0; i < 64 && lum(ir, ig, ib) > MAX_LUM; i++) {
            ir = ir * 15 / 16; ig = ig * 15 / 16; ib = ib * 15 / 16;
        }
        int a = Math.round(LIGHT_ALPHA * 255);
        return a << 24 | ir << 16 | ig << 8 | ib;
    }

    /** WCAG relative luminance of an sRGB colour. */
    static double lum(int r, int g, int b) {
        return .2126 * lin(r) + .7152 * lin(g) + .0722 * lin(b);
    }

    static double lum(int rgb) { return lum((rgb >> 16) & 255, (rgb >> 8) & 255, rgb & 255); }

    private static double lin(int c) {
        double v = c / 255.0;
        return v <= .04045 ? v / 12.92 : Math.pow((v + .055) / 1.055, 2.4);
    }

    /** {@code top} (with its alpha) drawn over the opaque {@code under}. */
    static int over(int top, int under) {
        int a = (top >>> 24) & 255;
        int r = (((top >> 16) & 255) * a + ((under >> 16) & 255) * (255 - a)) / 255;
        int g = (((top >> 8) & 255) * a + ((under >> 8) & 255) * (255 - a)) / 255;
        int b = ((top & 255) * a + (under & 255) * (255 - a)) / 255;
        return 0xFF000000 | r << 16 | g << 8 | b;
    }

    static double contrast(int fg, int bg) {
        double a = lum(fg) + .05, b = lum(bg) + .05;
        return Math.max(a, b) / Math.min(a, b);
    }
}
