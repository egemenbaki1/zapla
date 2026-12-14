package com.zapla.tv;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

/**
 * TV language screen (D-pad list). Shown on first launch and from the Ready screen.
 * Every language in the world is listed; ones without a translation yet show English.
 */
public class LanguageActivity extends Activity {
    static final String EXTRA_FIRST_RUN = "first_run";

    @Override
    protected void attachBaseContext(Context base) {
        Context c = Lang.wrap(base);
        L.ctx = c;
        super.attachBaseContext(c);
    }

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        if (android.os.Build.VERSION.SDK_INT >= 33) {
            getOnBackInvokedDispatcher().registerOnBackInvokedCallback(
                    android.window.OnBackInvokedDispatcher.PRIORITY_DEFAULT, this::backAction);
        }
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN);
        if (Ui.sans600 == null) Ui.init(this, Math.max(getResources().getDisplayMetrics().widthPixels, getResources().getDisplayMetrics().heightPixels));

        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(0xFF0C0D10);
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setPadding(Ui.px(120), Ui.px(70), Ui.px(120), 0);

        TextView title = Ui.text(this, Ui.sans700, 48, 0xFFFFFFFF);
        boolean first = getIntent().getBooleanExtra(EXTRA_FIRST_RUN, false);
        title.setText(first ? R.string.lang_choose_title : R.string.lang_title);
        title.setPadding(0, 0, 0, Ui.px(28));
        col.addView(title);

        ScrollView sv = new ScrollView(this);
        sv.setClipToPadding(false);
        LinearLayout list = new LinearLayout(this);
        list.setOrientation(LinearLayout.VERTICAL);
        list.setPadding(Ui.px(10), Ui.px(10), Ui.px(10), Ui.px(60));
        sv.addView(list);
        col.addView(sv, new LinearLayout.LayoutParams(Ui.px(1100), -1));
        root.addView(col, new FrameLayout.LayoutParams(-1, -1));
        setContentView(root);

        String cur = Lang.tag(this);
        View focus = add(list, getString(R.string.lang_system), getString(R.string.lang_system_sub), "", cur.isEmpty(), true);
        for (String code : Lang.all()) {
            boolean done = Lang.translated(code);
            String own = Lang.nativeName(code), local = Lang.localName(this, code);
            View row = add(list, own, (own.equalsIgnoreCase(local) ? "" : local + " · ")
                    + getString(done ? R.string.lang_translated : R.string.lang_untranslated), code, code.equals(cur), done);
            if (code.equals(cur)) focus = row;
        }
        final View f = focus;
        f.post(f::requestFocus);
    }

    private View add(LinearLayout list, String name, String sub, String tag, boolean selected, boolean translated) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.VERTICAL);
        row.setFocusable(true);
        row.setClickable(true);
        row.setPadding(Ui.px(30), Ui.px(18), Ui.px(30), Ui.px(20));
        GradientDrawable bg = Ui.rounded(18, selected ? 0xFF1F2A22 : Ui.PANEL, 0);
        if (selected) bg.setStroke(Ui.px(3), Ui.GREEN);
        row.setBackground(bg);
        TextView n = Ui.text(this, Ui.sans700, 28, 0xFFFFFFFF);
        n.setText(name);
        row.addView(n);
        TextView s = Ui.text(this, Ui.sans500, 20, Ui.INK_DIM);
        s.setShadowLayer(0, 0, 0, 0);
        s.setText(sub);
        s.setPadding(0, Ui.px(6), 0, 0);
        row.addView(s);
        row.setAlpha(translated ? 1f : .6f);
        row.setOnFocusChangeListener((v, has) -> {
            bg.setColor(has ? 0xFFFFFFFF : selected ? 0xFF1F2A22 : Ui.PANEL);
            n.setTextColor(has ? Ui.DARK : 0xFFFFFFFF);
            s.setTextColor(has ? 0xFF3A3F47 : Ui.INK_DIM);
            v.setAlpha(has || translated ? 1f : .6f);
        });
        row.setOnClickListener(v -> choose(tag));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.bottomMargin = Ui.px(12);
        list.addView(row, lp);
        return row;
    }

    private void choose(String tag) {
        getSharedPreferences("settings", MODE_PRIVATE).edit().putString("lang", tag).putBoolean("lang_chosen", true).apply();
        // Reopen the Ready screen so every text switches language
        startActivity(new Intent(this, ReadyActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK));
        finish();
    }

    @Override
    // API 26–32 fallback. Android 13+ registers backAction with the platform dispatcher in onCreate.
    @android.annotation.SuppressLint("GestureBackNavigation")
    public void onBackPressed() { backAction(); }  // pre-33 navigation

    private void backAction() {
        Lang.markChosen(this);   // keep the current language
        finish();
    }

    @Override
    protected void onStop() {
        super.onStop();
        if (!isFinishing()) finish();
        CastService.idle(this);
    }
}
