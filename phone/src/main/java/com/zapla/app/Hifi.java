package com.zapla.app;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.os.Build;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.View;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

/**
 * Zapla's visual system, "hi-fi catalogue": matte anodised black, warm off-white ink, one Braun orange
 * for the needle, the primary key, the active tab and changed state; green only for "connected".
 * Every adjustable value is a {@link Scale}: a calibrated tick scale with one orange needle.
 */
final class Hifi {
    private Hifi() { }

    static final int BG = 0xFF121212, PANEL = 0xFF1D1D1F, PANEL_DOWN = 0xFF2A2A2D, RULE = 0xFF2A2A2C,
            INK = 0xFFE8E4DC, INK2 = 0xFF9A958C, TICK = 0xFF4A4844, ORANGE = 0xFFFF6A13, ORANGE_DOWN = 0xFFE25A0B,
            ORANGE_TINT = 0xFF2B1A10, GREEN = 0xFF3DBE5E, NAV = 0xFF0C0C0C, ON_ORANGE = 0xFF140A03;

    private static Typeface regular, medium, semibold, bold;
    private static float density = 3f;

    static void init(Context c) {
        density = c.getResources().getDisplayMetrics().density;
        if (regular != null) return;
        regular = face(c, 400);
        medium = face(c, 500);
        semibold = face(c, 600);
        bold = face(c, 700);
    }

    private static Typeface face(Context c, int w) {
        if (Build.VERSION.SDK_INT >= 26) {
            try {
                Typeface t = new Typeface.Builder(c.getAssets(), "fonts/intertight.ttf").setFontVariationSettings("'wght' " + w).build();
                if (t != null) return t;
            } catch (Exception ignored) { }
        }
        return Typeface.create(w >= 600 ? "sans-serif-medium" : "sans-serif", Typeface.NORMAL);
    }

    static Typeface weight(int w) { return w >= 700 ? bold : w >= 600 ? semibold : w >= 500 ? medium : regular; }

    static int dp(float v) { return Math.round(v * density); }

    /** Turkish or English, following the app language. */
    static String t(String tr, String en) {
        Context c = L.ctx;
        return c != null && Lang.current(c).startsWith("tr") ? tr : en;
    }

    static TextView text(Context c, String s, float sp, int color, int weight) {
        TextView t = new TextView(c);
        t.setText(s);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
        t.setTextColor(color);
        t.setTypeface(weight(weight));
        t.setIncludeFontPadding(false);
        t.setFontFeatureSettings("tnum");   // every number in tabular figures
        return t;
    }

    /** Section heading: no eyebrow, more space above than below. */
    static TextView heading(Context c, String s) {
        TextView t = text(c, s, 17, INK, 600);
        t.setPadding(0, dp(30), 0, dp(12));
        return t;
    }

    static TextView note(Context c, String s) {
        TextView t = text(c, s, 13, INK2, 400);
        t.setLineSpacing(dp(3), 1f);
        return t;
    }

    static View rule(Context c) {
        View v = new View(c);
        v.setBackgroundColor(RULE);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, Math.max(1, dp(.75f)));
        v.setLayoutParams(lp);
        return v;
    }

    static GradientDrawable round(int fill, float r) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(fill);
        g.setCornerRadius(dp(r));
        return g;
    }

    private static Drawable pressable(int fill, int pressed, float r) {
        return new RippleDrawable(ColorStateList.valueOf(pressed), round(fill, r), round(0xFFFFFFFF, r));
    }

    static ImageView icon(Context c, int res, int color, float size) {
        ImageView v = new ImageView(c);
        Drawable d = c.getDrawable(res).mutate();
        d.setTint(color);
        v.setImageDrawable(d);
        v.setScaleType(ImageView.ScaleType.FIT_CENTER);
        v.setLayoutParams(new LinearLayout.LayoutParams(dp(size), dp(size)));
        return v;
    }

    static void tintIcon(ImageView v, int color) { v.getDrawable().setTint(color); }

    /** A key: icon and/or label on a panel. Primary keys are orange. 56 dp tall, haptic on press. */
    static LinearLayout key(Context c, int iconRes, String label, boolean primary, View.OnClickListener l) {
        LinearLayout k = new LinearLayout(c);
        k.setOrientation(LinearLayout.HORIZONTAL);
        k.setGravity(Gravity.CENTER);
        k.setMinimumHeight(dp(56));
        k.setPadding(dp(10), 0, dp(10), 0);
        int ink = primary ? ON_ORANGE : INK;
        k.setBackground(pressable(primary ? ORANGE : PANEL, primary ? 0x33000000 : 0x22FFFFFF, 12));
        if (iconRes != 0) k.addView(icon(c, iconRes, ink, 22));
        if (label != null && !label.isEmpty()) {
            TextView t = text(c, label, 14, ink, 600);
            t.setSingleLine(true);
            if (iconRes != 0) t.setPadding(dp(8), 0, 0, 0);
            k.addView(t);
            k.setContentDescription(label);
        }
        k.setClickable(true);
        k.setFocusable(true);
        if (l != null) k.setOnClickListener(v -> { v.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP); l.onClick(v); });
        return k;
    }

    /** Recolours a key as primary (orange) or quiet (panel), e.g. when the screen's main action changes. */
    static void primary(LinearLayout k, boolean on) {
        k.setBackground(pressable(on ? ORANGE : PANEL, on ? 0x33000000 : 0x22FFFFFF, 12));
        int ink = on ? ON_ORANGE : INK;
        for (int i = 0; i < k.getChildCount(); i++) {
            View v = k.getChildAt(i);
            if (v instanceof ImageView) tintIcon((ImageView) v, ink);
            else if (v instanceof TextView) ((TextView) v).setTextColor(ink);
        }
    }

    /** Marks the live state on a quiet key: orange hairline frame, no fill change. */
    static void mark(LinearLayout k, boolean on) {
        GradientDrawable g = round(PANEL, 12);
        if (on) g.setStroke(dp(1.25f), ORANGE);
        k.setBackground(new RippleDrawable(ColorStateList.valueOf(0x22FFFFFF), g, round(0xFFFFFFFF, 12)));
    }

    /** A key with no panel: a bare 48 dp icon (secondary or destructive actions in lists). */
    static FrameLayoutKey bare(Context c, int iconRes, String label, View.OnClickListener l) {
        FrameLayoutKey k = new FrameLayoutKey(c);
        k.addView(icon(c, iconRes, INK2, 22), new android.widget.FrameLayout.LayoutParams(dp(22), dp(22), Gravity.CENTER));
        k.setBackground(new RippleDrawable(ColorStateList.valueOf(0x22FFFFFF), null, round(0xFFFFFFFF, 24)));
        k.setContentDescription(label);
        k.setOnClickListener(v -> { v.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP); l.onClick(v); });
        return k;
    }

    static final class FrameLayoutKey extends android.widget.FrameLayout { FrameLayoutKey(Context c) { super(c); } }

    /**
     * Selectable cell (theme, speed, day…), set like a catalogue index: no fill, a hairline underneath.
     * Selected: the label turns white and the hairline becomes an orange rule.
     */
    static TextView chip(Context c, String label, View.OnClickListener l) {
        TextView t = text(c, label, 15, INK, 500);
        t.setGravity(Gravity.CENTER);
        t.setSingleLine(true);              // before the height: setSingleLine resets min/max lines
        t.setMinHeight(dp(48));
        t.setMinimumHeight(dp(48));
        t.setPadding(dp(4), 0, dp(4), 0);
        t.setEllipsize(android.text.TextUtils.TruncateAt.END);
        select(t, false);
        t.setClickable(true);
        if (l != null) t.setOnClickListener(v -> { v.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP); l.onClick(v); });
        return t;
    }

    static void select(TextView chip, boolean on) {
        chip.setBackground(new RippleDrawable(ColorStateList.valueOf(0x22FFFFFF), new Underline(on ? ORANGE : RULE, on ? dp(2) : Math.max(1, dp(.75f))), null));
        CharSequence s = chip.getText();
        String str = s.toString();
        // "07  Vitrin": the index number in secondary ink (orange when selected), the name in ink
        if (str.length() > 4 && Character.isDigit(str.charAt(0)) && Character.isDigit(str.charAt(1)) && str.startsWith("  ", 2)) {
            android.text.SpannableString sp = new android.text.SpannableString(str);
            sp.setSpan(new android.text.style.ForegroundColorSpan(on ? ORANGE : INK2), 0, 2, 0);
            chip.setText(sp);
        }
        chip.setTextColor(on ? 0xFFFFFFFF : INK);
        chip.setSelected(on);   // TalkBack says "selected": the underline and colour alone told only sighted users
    }

    /** Draws a single rule along the bottom edge. */
    private static final class Underline extends Drawable {
        private final Paint p = new Paint();
        private final int h;
        Underline(int color, int h) { p.setColor(color); this.h = h; }
        @Override public void draw(Canvas c) { android.graphics.Rect b = getBounds(); c.drawRect(b.left, b.bottom - h, b.right, b.bottom, p); }
        @Override public void setAlpha(int a) { }
        @Override public void setColorFilter(android.graphics.ColorFilter f) { }
        @Override public int getOpacity() { return android.graphics.PixelFormat.TRANSLUCENT; }
    }

    /** A colour swatch for the light: a 36 dp disc centred in a 48 dp cell. */
    static View swatch(Context c, int color, View.OnClickListener l) {
        android.widget.FrameLayout cell = new android.widget.FrameLayout(c);
        View v = new View(c);
        GradientDrawable g = new GradientDrawable();
        g.setShape(GradientDrawable.OVAL);
        g.setColor(color);
        v.setBackground(g);
        cell.addView(v, new android.widget.FrameLayout.LayoutParams(dp(36), dp(36), Gravity.CENTER));
        cell.setMinimumHeight(dp(48));
        cell.setClickable(true);
        cell.setOnClickListener(x -> { x.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP); l.onClick(x); });
        return cell;
    }

    static View lamp(Context c, int color) {
        View v = new View(c);
        GradientDrawable g = new GradientDrawable();
        g.setShape(GradientDrawable.OVAL);
        g.setColor(color);
        v.setBackground(g);
        v.setLayoutParams(new LinearLayout.LayoutParams(dp(7), dp(7)));
        return v;
    }

    static void setLamp(View v, int color) {
        GradientDrawable g = (GradientDrawable) v.getBackground();
        g.setColor(color);
        g.setStroke(0, 0);
    }

    /** Hollow lamp: not answering / unknown. */
    static void setLampRing(View v) {
        GradientDrawable g = (GradientDrawable) v.getBackground();
        g.setColor(0);
        g.setStroke(Math.max(1, dp(1.25f)), INK2);
    }

    /** Equal-width row. Two or four views sit on the 4-column grid directly. */
    static LinearLayout row(Context c, View... views) {
        int[] spans = new int[views.length];
        java.util.Arrays.fill(spans, 1);
        return spans(c, spans, views);
    }

    /** Row on the 4-column grid: spans[i] cells for views[i] (e.g. 1,2,1 for rewind / play / forward). */
    static LinearLayout spans(Context c, int[] spans, View... views) {
        LinearLayout r = new LinearLayout(c);
        r.setOrientation(LinearLayout.HORIZONTAL);
        int gap = dp(8);
        for (int i = 0; i < views.length; i++) {
            // weight by span, plus the gutters a multi-cell view swallows, so edges line up with the 4-column grid
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, -2, spans[i]);
            if (i > 0) lp.leftMargin = gap;
            r.addView(views[i], lp);
        }
        if (views.length == 3 && spans[0] == 1 && spans[1] == 2 && spans[2] == 1) {
            // a 1-2-1 row has one gutter fewer than four columns: widen the middle by exactly one gutter
            r.addOnLayoutChangeListener(new View.OnLayoutChangeListener() {
                @Override public void onLayoutChange(View v, int l, int t, int rr, int b, int ol, int ot, int or, int ob) {
                    if (rr - l == or - ol) return;
                    int cell = ((rr - l) - 3 * gap) / 4;
                    ((LinearLayout.LayoutParams) views[0].getLayoutParams()).width = cell;
                    ((LinearLayout.LayoutParams) views[0].getLayoutParams()).weight = 0;
                    ((LinearLayout.LayoutParams) views[2].getLayoutParams()).width = cell;
                    ((LinearLayout.LayoutParams) views[2].getLayoutParams()).weight = 0;
                    ((LinearLayout.LayoutParams) views[1].getLayoutParams()).weight = 1;
                    v.post(v::requestLayout);
                }
            });
        }
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.topMargin = dp(8);
        r.setLayoutParams(lp);
        return r;
    }

    static LinearLayout grid(Context c, int perRow, java.util.List<? extends View> views) {
        LinearLayout col = new LinearLayout(c);
        col.setOrientation(LinearLayout.VERTICAL);
        for (int i = 0; i < views.size(); i += perRow) {
            View[] part = new View[perRow];
            for (int k = 0; k < perRow; k++) part[k] = i + k < views.size() ? views.get(i + k) : new View(c);
            col.addView(row(c, part));
        }
        return col;
    }

    static android.widget.EditText input(Context c, String hint) {
        android.widget.EditText e = new android.widget.EditText(c);
        e.setHint(hint);
        e.setHintTextColor(0xFF8C8880);
        e.setTextColor(INK);
        e.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
        e.setTypeface(weight(400));
        GradientDrawable g = round(0xFF161617, 12);
        g.setStroke(dp(1), RULE);
        e.setBackground(g);
        e.setPadding(dp(14), dp(14), dp(14), dp(14));
        e.setSingleLine(true);
        if (Build.VERSION.SDK_INT >= 29) {
            e.setTextCursorDrawable(round(ORANGE, 1));
            e.setTextSelectHandle(tinted(c, ORANGE, android.R.drawable.ic_menu_edit));
        }
        e.setHighlightColor(0x66FF6A13);
        return e;
    }

    private static Drawable tinted(Context c, int color, int res) {
        Drawable d = c.getDrawable(res).mutate();
        d.setTint(color);
        return d;
    }

    static Toggle toggle(Context c, String label, boolean on) {
        Toggle s = new Toggle(c, label);
        s.setChecked(on);
        return s;
    }

    /**
     * Two-position switch drawn like a hi-fi slide switch: a hairline slot and a square ink block
     * (orange when on). The whole row is the touch target; the label sits on the left.
     */
    static final class Toggle extends LinearLayout {
        interface Change { void on(Toggle t, boolean checked); }
        private boolean checked;
        private Change change;
        private final View slot;

        Toggle(Context c, String label) {
            super(c);
            setGravity(Gravity.CENTER_VERTICAL);
            setMinimumHeight(dp(52));
            if (label != null && !label.isEmpty()) {
                TextView t = text(c, label, 15, INK, 500);
                addView(t, new LinearLayout.LayoutParams(0, -2, 1f));
                setContentDescription(label);
            }
            slot = new View(c) {
                private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
                @Override protected void onDraw(Canvas cv) {
                    float w = getWidth(), h = getHeight(), r = dp(5);
                    p.setStyle(Paint.Style.STROKE);
                    p.setStrokeWidth(dp(1));
                    p.setColor(checked ? ORANGE : TICK);
                    cv.drawRoundRect(dp(.5f), dp(.5f), w - dp(.5f), h - dp(.5f), r, r, p);
                    p.setStyle(Paint.Style.FILL);
                    p.setColor(checked ? ORANGE : INK2);
                    float bw = h - dp(6), x = checked ? w - dp(3) - bw : dp(3);
                    cv.drawRoundRect(x, dp(3), x + bw, h - dp(3), dp(3), dp(3), p);
                }
            };
            addView(slot, new LinearLayout.LayoutParams(dp(44), dp(24)));
            setClickable(true);
            setFocusable(true);
            setOnClickListener(v -> {
                v.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
                setChecked(!checked);
                if (change != null) change.on(this, checked);
            });
        }

        boolean isChecked() { return checked; }
        void setChecked(boolean on) { checked = on; slot.invalidate(); setSelected(on); }
        /** Fires only for the user's own taps, never for setChecked. */
        void setOnCheckedChangeListener(Change c) { change = c; }
    }

    static String time(double s) {
        int t = (int) Math.max(0, s), h = t / 3600, m = (t % 3600) / 60, sec = t % 60;
        return h > 0 ? String.format(java.util.Locale.ROOT, "%d:%02d:%02d", h, m, sec) : String.format(java.util.Locale.ROOT, "%d:%02d", m, sec);
    }

    // ================================================================== the signature: a calibrated scale
    /**
     * Tick scale with one orange needle. Minor tick every 4 dp, major tick every tenth; the part left of the
     * needle is drawn in ink, the rest in dim ticks. Drag or tap to set; release reports the final value.
     */
    static final class Scale extends View {
        interface Change { void on(int value, boolean released); }

        private final Paint tick = new Paint(Paint.ANTI_ALIAS_FLAG), lit = new Paint(Paint.ANTI_ALIAS_FLAG), needle = new Paint(Paint.ANTI_ALIAS_FLAG);
        int min, max, value;
        private Change change;
        private boolean dragging, enabledInput = true;

        Scale(Context c, int min, int max, int value) {
            super(c);
            this.min = min; this.max = Math.max(min + 1, max); this.value = value;
            tick.setColor(TICK); tick.setStrokeWidth(dp(1));
            lit.setColor(INK); lit.setStrokeWidth(dp(1));
            needle.setColor(ORANGE); needle.setStrokeWidth(dp(2.5f)); needle.setStrokeCap(Paint.Cap.ROUND);
            setMinimumHeight(dp(44));
            setFocusable(true);
        }

        void onChange(Change c) { change = c; }
        /** How a screen reader says the value ("12:30 / 45:00"); without it, the number itself. */
        java.util.function.IntFunction<String> spoken;
        void readOnly() { enabledInput = false; }
        void setInput(boolean on) { enabledInput = on; }
        /** Idle: ticks only, no needle and no lit run. */
        void setIdle(boolean idle) { if (this.idle != idle) { this.idle = idle; invalidate(); } }
        private boolean idle;
        void setRange(int mn, int mx) { min = mn; max = Math.max(mn + 1, mx); invalidate(); }
        void set(int v) { if (!dragging) { value = Math.max(min, Math.min(max, v)); invalidate(); } }
        boolean dragging() { return dragging; }

        @Override protected void onMeasure(int w, int h) {
            setMeasuredDimension(MeasureSpec.getSize(w), resolveSize(dp(44), h));
        }

        private float pad() { return dp(6); }

        @Override protected void onDraw(Canvas c) {
            float l = pad(), r = getWidth() - pad(), mid = getHeight() / 2f;
            int n = 50;                                   // calibrated: 50 intervals, a major tick every 10 %
            float step = (r - l) / n;
            float frac = (value - min) / (float) (max - min);
            float x = l + frac * (r - l);
            for (int i = 0; i <= n; i++) {
                float tx = l + i * step;
                boolean major = i % 5 == 0;
                float half = major ? dp(9) : dp(5);
                c.drawLine(tx, mid - half, tx, mid + half, !idle && tx <= x ? lit : tick);
            }
            if (!idle) c.drawLine(x, mid - dp(15), x, mid + dp(15), needle);
        }

        // TalkBack: a slider with a name and a value, moved a twentieth at a time with the volume keys or a swipe.
        // It was a nameless view: blind users could not find or move it.
        @Override public CharSequence getAccessibilityClassName() { return android.widget.SeekBar.class.getName(); }

        @Override public void onInitializeAccessibilityNodeInfo(android.view.accessibility.AccessibilityNodeInfo info) {
            super.onInitializeAccessibilityNodeInfo(info);
            info.setRangeInfo(android.view.accessibility.AccessibilityNodeInfo.RangeInfo.obtain(
                    android.view.accessibility.AccessibilityNodeInfo.RangeInfo.RANGE_TYPE_INT, min, max, value));
            if (Build.VERSION.SDK_INT >= 30) info.setStateDescription(spoken != null ? spoken.apply(value) : String.valueOf(value));
            if (enabledInput && !idle) {
                if (value < max) info.addAction(android.view.accessibility.AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_FORWARD);
                if (value > min) info.addAction(android.view.accessibility.AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_BACKWARD);
                if (Build.VERSION.SDK_INT >= 24) info.addAction(android.view.accessibility.AccessibilityNodeInfo.AccessibilityAction.ACTION_SET_PROGRESS);
            }
        }

        /** One screen-reader step: a twentieth of the range, at least 1. */
        static int step(int min, int max) { return Math.max(1, (max - min) / 20); }

        @Override public boolean performAccessibilityAction(int action, android.os.Bundle args) {
            if (enabledInput && !idle) {
                int to = value;
                if (action == android.view.accessibility.AccessibilityNodeInfo.ACTION_SCROLL_FORWARD) to = value + step(min, max);
                else if (action == android.view.accessibility.AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD) to = value - step(min, max);
                else if (Build.VERSION.SDK_INT >= 24 && action == android.R.id.accessibilityActionSetProgress && args != null)
                    to = Math.round(args.getFloat(android.view.accessibility.AccessibilityNodeInfo.ACTION_ARGUMENT_PROGRESS_VALUE, value));
                if (to != value || action == android.view.accessibility.AccessibilityNodeInfo.ACTION_SCROLL_FORWARD
                        || action == android.view.accessibility.AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD) {
                    value = Math.max(min, Math.min(max, to));
                    invalidate();
                    if (change != null) change.on(value, true);
                    if (Build.VERSION.SDK_INT >= 30) setStateDescription(spoken != null ? spoken.apply(value) : String.valueOf(value));
                    else announceForAccessibility(spoken != null ? spoken.apply(value) : String.valueOf(value));
                    return true;
                }
            }
            return super.performAccessibilityAction(action, args);
        }

        @Override public boolean onTouchEvent(MotionEvent e) {
            if (!enabledInput) return false;
            float l = pad(), r = getWidth() - pad();
            int v = Math.round(min + Math.max(0, Math.min(1, (e.getX() - l) / (r - l))) * (max - min));
            switch (e.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    dragging = true;
                    getParent().requestDisallowInterceptTouchEvent(true);
                    // fall through
                case MotionEvent.ACTION_MOVE:
                    if (v != value) {
                        if ((v - min) * 10 / (max - min) != (value - min) * 10 / (max - min)) performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
                        value = v;
                        invalidate();
                        if (change != null) change.on(value, false);
                    }
                    return true;
                case MotionEvent.ACTION_UP:
                case MotionEvent.ACTION_CANCEL:
                    dragging = false;
                    if (change != null) change.on(value, true);
                    return true;
            }
            return true;
        }
    }
}
