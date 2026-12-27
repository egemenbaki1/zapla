package com.zapla.app;

import android.app.Activity;
import android.app.Dialog;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.util.List;

/** Alttan açılan sayfalar: seçim listeleri, kısa mesajlar ve metin girişi. Sistem iletişim kutularının yerine. */
final class Sheet {
    interface Input { void done(String value); }

    static final class Row {
        final String title, sub;
        final Runnable action;
        boolean selected, dim;
        String tag;

        Row(String title, String sub, Runnable action) { this.title = title; this.sub = sub; this.action = action; }

        Row selected(boolean s) { selected = s; return this; }
        Row dim(boolean d) { dim = d; return this; }
        Row tag(String t) { tag = t; return this; }
    }

    /** Ekran kapanıyor ya da kapandıysa true: o zaman pencere gösterilmez. */
    static boolean gone(Activity a) { return a.isFinishing() || a.isDestroyed(); }

    private static Dialog base(Activity a, LinearLayout body) {
        Dialog d = new Dialog(a);
        d.requestWindowFeature(Window.FEATURE_NO_TITLE);
        LinearLayout box = new LinearLayout(a);
        box.setOrientation(LinearLayout.VERTICAL);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(Look.SHEET);
        float r = Look.dp(a, 26);
        bg.setCornerRadii(new float[]{r, r, r, r, 0, 0, 0, 0});
        box.setBackground(bg);
        box.setPadding(Look.dp(a, 16), Look.dp(a, 10), Look.dp(a, 16), Look.dp(a, 20));
        View handle = new View(a);
        handle.setBackground(Look.round(a, Look.OFF, 2));
        LinearLayout.LayoutParams hlp = new LinearLayout.LayoutParams(Look.dp(a, 36), Look.dp(a, 4));
        hlp.gravity = Gravity.CENTER_HORIZONTAL;
        hlp.bottomMargin = Look.dp(a, 14);
        box.addView(handle, hlp);
        box.addView(body);
        d.setContentView(box);
        Window w = d.getWindow();
        if (w != null) {
            w.setBackgroundDrawable(new ColorDrawable(0));
            w.setGravity(Gravity.BOTTOM);
            w.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            w.setDimAmount(.6f);
            w.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
            w.setWindowAnimations(android.R.style.Animation_InputMethod);
            w.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
        }
        return d;
    }

    private static LinearLayout header(Activity a, String title, String message) {
        LinearLayout col = new LinearLayout(a);
        col.setOrientation(LinearLayout.VERTICAL);
        TextView t = Look.text(a, 19, Look.WHITE, 800);
        t.setText(title);
        t.setPadding(Look.dp(a, 4), 0, Look.dp(a, 4), Look.dp(a, message == null ? 12 : 6));
        col.addView(t);
        if (message != null) {
            TextView m = Look.text(a, 14, Look.DIM, 500);
            m.setText(message);
            m.setLineSpacing(Look.dp(a, 3), 1f);
            m.setPadding(Look.dp(a, 4), 0, Look.dp(a, 4), Look.dp(a, 14));
            col.addView(m);
        }
        return col;
    }

    /** Seçim listesi. Bir satıra dokununca sayfa kapanır ve satırın işi çalışır. */
    static Dialog list(Activity a, String title, String message, List<Row> rows) {
        if (gone(a)) return null;   // kapanmış ekranda gösterilen pencere BadTokenException ile çöker
        LinearLayout col = header(a, title, message);
        LinearLayout list = new LinearLayout(a);
        list.setOrientation(LinearLayout.VERTICAL);
        ScrollView sv = new ScrollView(a);
        sv.addView(list);
        int maxH = (int) (a.getResources().getDisplayMetrics().heightPixels * .62f);
        col.addView(sv, new LinearLayout.LayoutParams(-1, -2));
        Dialog d = base(a, col);
        for (Row r : rows) list.addView(row(a, d, r));
        sv.getViewTreeObserver().addOnGlobalLayoutListener(() -> {
            if (sv.getHeight() > maxH) { sv.getLayoutParams().height = maxH; sv.requestLayout(); }
        });
        d.show();
        return d;
    }

    private static View row(Activity a, Dialog d, Row r) {
        LinearLayout row = new LinearLayout(a);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setMinimumHeight(Look.dp(a, 58));
        row.setPadding(Look.dp(a, 14), Look.dp(a, 12), Look.dp(a, 14), Look.dp(a, 12));
        GradientDrawable bg = Look.round(a, r.selected ? Look.GREEN_BG : Look.PANEL, 14);
        if (r.selected) bg.setStroke(Look.dp(a, 1.5f), Look.GREEN);
        row.setBackground(bg);
        row.setAlpha(r.dim ? .5f : 1f);
        View led = Look.led(a, r.selected ? Look.GREEN : Look.OFF, 10);
        row.addView(led);
        LinearLayout texts = new LinearLayout(a);
        texts.setOrientation(LinearLayout.VERTICAL);
        texts.setPadding(Look.dp(a, 12), 0, Look.dp(a, 8), 0);
        TextView t = Look.text(a, 15, Look.WHITE, 700);
        t.setText(r.title);
        t.setMaxLines(2);
        t.setEllipsize(TextUtils.TruncateAt.END);
        texts.addView(t);
        if (r.sub != null && !r.sub.isEmpty()) {
            TextView s = Look.text(a, 12, Look.DIM, 500);
            s.setText(r.sub);
            s.setSingleLine(true);
            s.setEllipsize(TextUtils.TruncateAt.MIDDLE);
            s.setPadding(0, Look.dp(a, 4), 0, 0);
            texts.addView(s);
        }
        row.addView(texts, new LinearLayout.LayoutParams(0, -2, 1));
        if (r.tag != null) {
            TextView tag = Look.text(a, 12, r.selected ? Look.GREEN : Look.DIM, 700);
            tag.setText(r.tag);
            row.addView(tag);
        }
        row.setOnClickListener(v -> { d.dismiss(); if (r.action != null) r.action.run(); });
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.bottomMargin = Look.dp(a, 8);
        row.setLayoutParams(lp);
        return row;
    }

    /** Kısa bilgi: başlık, açıklama ve tek bir tuş. */
    static Dialog message(Activity a, String title, String message, String ok) {
        if (gone(a)) return null;   // kapanmış ekranda gösterilen pencere BadTokenException ile çöker
        LinearLayout col = header(a, title, message);
        Dialog d = base(a, col);
        col.addView(button(a, ok, true, v -> d.dismiss()));
        d.show();
        return d;
    }

    /** Evet/hayır: iki tuş; pencere tuşsuz kapanırsa "hayır" sayılmaz. */
    static Dialog confirm(Activity a, String title, String message, String yes, String no, Runnable onYes, Runnable onNo) {
        if (gone(a)) return null;
        LinearLayout col = header(a, title, message);
        Dialog d = base(a, col);
        LinearLayout btns = new LinearLayout(a);
        btns.setPadding(0, Look.dp(a, 14), 0, 0);
        LinearLayout.LayoutParams l1 = new LinearLayout.LayoutParams(0, -2, 1);
        l1.rightMargin = Look.dp(a, 10);
        btns.addView(button(a, no, false, v -> { d.dismiss(); if (onNo != null) onNo.run(); }), l1);
        btns.addView(button(a, yes, true, v -> { d.dismiss(); onYes.run(); }), new LinearLayout.LayoutParams(0, -2, 1.4f));
        col.addView(btns);
        d.show();
        return d;
    }

    /** Metin girişi (eşleştirme kodu, IP adresi). */
    static Dialog input(Activity a, String title, String message, String hint, int inputType, String prefill,
                        String ok, Input done, Runnable cancelled) {
        if (gone(a)) return null;   // kapanmış ekranda gösterilen pencere BadTokenException ile çöker
        LinearLayout col = header(a, title, message);
        EditText e = new EditText(a);
        e.setHint(hint);
        e.setHintTextColor(Look.MUTED);
        e.setTextColor(Look.WHITE);
        e.setTextSize(20);
        e.setTypeface(Look.weight(700));
        e.setInputType(inputType);
        e.setSingleLine(true);
        e.setBackground(Look.round(a, Look.PANEL, 14));
        e.setPadding(Look.dp(a, 16), Look.dp(a, 14), Look.dp(a, 16), Look.dp(a, 14));
        if (prefill != null) e.setText(prefill);
        col.addView(e, new LinearLayout.LayoutParams(-1, -2));
        Dialog d = base(a, col);
        final boolean[] sent = {false};
        Runnable submit = () -> { sent[0] = true; d.dismiss(); done.done(e.getText().toString().trim()); };
        e.setOnEditorActionListener((v, id, ev) -> { submit.run(); return true; });
        LinearLayout btns = new LinearLayout(a);
        btns.setPadding(0, Look.dp(a, 14), 0, 0);
        View cancel = button(a, L.s(R.string.cancel), false, v -> d.dismiss());
        View go = button(a, ok, true, v -> submit.run());
        LinearLayout.LayoutParams l1 = new LinearLayout.LayoutParams(0, -2, 1);
        l1.rightMargin = Look.dp(a, 10);
        btns.addView(cancel, l1);
        btns.addView(go, new LinearLayout.LayoutParams(0, -2, 1.4f));
        col.addView(btns);
        d.setOnDismissListener(x -> { if (!sent[0] && cancelled != null) cancelled.run(); });
        d.show();
        e.requestFocus();
        if (d.getWindow() != null) d.getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE | WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
        return d;
    }

    static TextView button(Activity a, String label, boolean primary, View.OnClickListener l) {
        TextView b = Look.text(a, 16, Look.WHITE, 800);
        b.setText(label);
        b.setGravity(Gravity.CENTER);
        b.setMinHeight(Look.dp(a, 54));
        b.setPadding(Look.dp(a, 16), 0, Look.dp(a, 16), Look.dp(a, 3));
        b.setBackground(primary ? Look.redKey(a, 14) : Look.key(a, 14));
        b.setOnClickListener(l);
        Look.pressable(b);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.topMargin = Look.dp(a, 4);
        b.setLayoutParams(lp);
        return b;
    }
}
