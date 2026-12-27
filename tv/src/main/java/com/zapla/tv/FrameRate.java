package com.zapla.tv;

/**
 * Frame-rate matching (Kodi, Just Player): a 23.976 fps film on a 60 Hz screen judders (3:2 pulldown). When the
 * viewer turns it on, the player asks the TV for a display mode of the same resolution whose refresh rate is a whole
 * multiple of the video's frame rate: 23.976 → 23.976 (or 47.95), 25 → 50, 29.97 → 59.94. Pure logic, unit tested;
 * PlayerActivity applies the choice with the window's preferred display mode and drops it on leaving.
 *
 * The tolerance is 0.05 %: 24 Hz for a 23.976 fps video (0.1 % apart) would still drop a frame every 41 s, so it is
 * not a match. When the current mode already fits, or no mode does, nothing changes: switching costs the viewer a
 * second or two of black screen while the TV resyncs.
 */
final class FrameRate {
    private FrameRate() { }

    static final double TOLERANCE = 0.0005;

    /** The viewer's setting (phone → Player settings), shared by both players. */
    static boolean on(android.content.Context c) {
        return c.getSharedPreferences("player", android.content.Context.MODE_PRIVATE).getBoolean("matchFrameRate", false);
    }

    /**
     * Asks the window for the fitting mode (or, with the setting off, for none). asked: the mode this player asked
     * for so far (0: none); returns the new one. tag: the player, for the log.
     */
    static int apply(android.app.Activity a, double fps, int asked, String tag) {
        if (!on(a)) return drop(a, asked);
        android.view.Display d = a.getWindowManager().getDefaultDisplay();
        android.view.Display.Mode[] all = d.getSupportedModes();
        double[][] modes = new double[all.length][];
        for (int i = 0; i < all.length; i++)
            modes[i] = new double[]{all[i].getModeId(), all[i].getPhysicalWidth(), all[i].getPhysicalHeight(), all[i].getRefreshRate()};
        int id = pick(modes, d.getMode().getModeId(), fps);
        android.util.Log.i("ZaplaFps", tag + ": video " + fps + " fps, display " + d.getMode().getRefreshRate() + " Hz, "
                + all.length + " modes -> " + (id < 0 ? "keep" : "mode " + id));
        if (id < 0 || id == asked) return asked;
        android.view.WindowManager.LayoutParams lp = a.getWindow().getAttributes();
        lp.preferredDisplayModeId = id;
        a.getWindow().setAttributes(lp);
        return id;
    }

    /** Gives the TV back its own mode; returns 0. */
    static int drop(android.app.Activity a, int asked) {
        if (asked == 0) return 0;
        android.view.WindowManager.LayoutParams lp = a.getWindow().getAttributes();
        lp.preferredDisplayModeId = 0;
        a.getWindow().setAttributes(lp);
        return 0;
    }

    /** True when {@code hz} shows {@code fps} without pulldown: hz is a whole multiple of fps. */
    static boolean fits(double hz, double fps) {
        if (hz <= 0 || fps <= 0) return false;
        long k = Math.round(hz / fps);
        return k >= 1 && Math.abs(hz - k * fps) <= hz * TOLERANCE;
    }

    /**
     * modes: one {id, width, height, refreshHz} per supported display mode; current: the id in use. Returns the id of
     * the mode to ask for, or -1 to leave the screen as it is.
     */
    static int pick(double[][] modes, int current, double fps) {
        if (fps < 10 || fps > 121 || modes == null) return -1;   // unknown or implausible (Format.NO_VALUE is -1)
        double[] cur = null;
        for (double[] m : modes) if ((int) m[0] == current) cur = m;
        if (cur == null) return -1;
        if (fits(cur[3], fps)) return -1;   // already right: no needless resync
        int best = -1;
        double bestHz = Double.MAX_VALUE;
        for (double[] m : modes) {
            if (m[1] != cur[1] || m[2] != cur[2]) continue;   // same resolution only: never lower the picture
            if (!fits(m[3], fps) || m[3] < 23) continue;
            if (m[3] < bestHz) { bestHz = m[3]; best = (int) m[0]; }   // the lowest fitting rate: 24 rather than 120
        }
        return best;
    }
}
