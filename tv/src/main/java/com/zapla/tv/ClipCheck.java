package com.zapla.tv;

import android.app.Activity;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewParent;
import android.widget.TextView;

import java.util.ArrayList;

/**
 * Debug check: focuses every focusable under a root in turn and logs (tag ZaplaClip) each one whose focused look
 * would be cut: its scaled bounds plus a glow margin reaching past an ancestor that clips its children, or past the
 * window. "clip <label> by <px> <side> (<ancestor>)" per cut, then "done <checked> cut <n>". Focus goes back at the end.
 */
final class ClipCheck {
    private ClipCheck() { }

    static void run(Activity a, View root) {
        final View back = a.getCurrentFocus();
        final ArrayList<View> all = root.getFocusables(View.FOCUS_FORWARD);
        final float glow = 12 * a.getResources().getDisplayMetrics().density;
        final Handler ui = new Handler(Looper.getMainLooper());
        final int[] i = {0}, cut = {0};
        final Runnable[] step = new Runnable[1];
        step[0] = () -> {
            if (i[0] > 0) {
                View v = all.get(i[0] - 1);
                if (v.isShown() && v.isFocused()) {
                    int[] at = new int[2];
                    v.getLocationInWindow(at);
                    float l0 = at[0] - glow, t0 = at[1] - glow;
                    float r0 = at[0] + v.getWidth() * v.getScaleX() + glow, b0 = at[1] + v.getHeight() * v.getScaleY() + glow;
                    for (ViewParent p = v.getParent(); p instanceof ViewGroup; p = p.getParent()) {
                        ViewGroup g = (ViewGroup) p;
                        boolean top = !(g.getParent() instanceof ViewGroup);
                        if (!g.getClipChildren() && !top) continue;
                        int[] ga = new int[2];
                        g.getLocationInWindow(ga);
                        float l = ga[0] - l0, t = ga[1] - t0, rr = r0 - (ga[0] + g.getWidth()), bb = b0 - (ga[1] + g.getHeight());
                        float worst = Math.max(Math.max(l, t), Math.max(rr, bb));
                        if (worst > 2) {
                            String side = worst == l ? "left" : worst == t ? "top" : worst == rr ? "right" : "bottom";
                            CharSequence cd = v.getContentDescription();
                            if (cd == null && v instanceof TextView) cd = ((TextView) v).getText();
                            if (cd == null && v instanceof ViewGroup) cd = firstText((ViewGroup) v);
                            Log.i("ZaplaClip", "clip " + (cd != null ? cd : v.getClass().getSimpleName()) + " by " + Math.round(worst) + " " + side
                                    + " (" + g.getClass().getSimpleName() + " " + g.getWidth() + "x" + g.getHeight() + ")");
                            cut[0]++;
                            break;
                        }
                    }
                }
            }
            if (i[0] >= all.size()) {
                Log.i("ZaplaClip", "done " + all.size() + " cut " + cut[0]);
                if (back != null) back.requestFocus();
                return;
            }
            View next = all.get(i[0]++);
            if (next.isShown()) next.requestFocus();
            ui.postDelayed(step[0], 360);
        };
        ui.post(step[0]);
    }

    private static CharSequence firstText(ViewGroup g) {
        for (int k = 0; k < g.getChildCount(); k++) {
            View c = g.getChildAt(k);
            if (c instanceof TextView && ((TextView) c).getText().length() > 0) return ((TextView) c).getText();
            if (c instanceof ViewGroup) { CharSequence t = firstText((ViewGroup) c); if (t != null) return t; }
        }
        return null;
    }
}
