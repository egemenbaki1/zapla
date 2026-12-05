package com.zapla.tv;

import android.app.Activity;
import android.os.Bundle;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

/** TV'de gizlilik politikası, kullanım koşulları ve lisanslar. Sol/sağ ile sekme, yukarı/aşağı ile kaydırma. */
public class LegalActivity extends Activity {
    private static final String[] DOCS = {Legal.PRIVACY, Legal.TERMS, Legal.LICENSES};
    private final TextView[] tabs = new TextView[3];
    private TextView body;
    private ScrollView scroll;
    private int current;

    @Override
    protected void attachBaseContext(android.content.Context base) {
        android.content.Context c = Lang.wrap(base);
        L.ctx = c;
        super.attachBaseContext(c);
    }

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN);
        if (Ui.sans600 == null) Ui.init(this, Math.max(getResources().getDisplayMetrics().widthPixels, getResources().getDisplayMetrics().heightPixels));

        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(0xFF0C0D10);
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setPadding(Ui.px(120), Ui.px(70), Ui.px(120), Ui.px(40));

        TextView title = Ui.text(this, Ui.sans700, 44, 0xFFFFFFFF);
        title.setText(R.string.legal_title);
        col.addView(title);

        LinearLayout row = new LinearLayout(this);
        row.setPadding(0, Ui.px(24), 0, Ui.px(24));
        int[] labels = {R.string.legal_privacy, R.string.legal_terms, R.string.legal_licenses};
        for (int i = 0; i < 3; i++) {
            final int k = i;
            TextView t = Ui.text(this, Ui.sans700, 24, Ui.INK);
            t.setText(labels[i]);
            t.setGravity(Gravity.CENTER);
            t.setPadding(Ui.px(34), Ui.px(16), Ui.px(34), Ui.px(20));
            t.setFocusable(true);
            t.setOnFocusChangeListener((v, has) -> { if (has) show(k); });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
            lp.rightMargin = Ui.px(16);
            row.addView(t, lp);
            tabs[i] = t;
        }
        col.addView(row);

        scroll = new ScrollView(this);
        scroll.setFocusable(false);
        body = Ui.text(this, Ui.sans500, 26, Ui.INK);
        body.setShadowLayer(0, 0, 0, 0);
        body.setLineSpacing(Ui.px(8), 1f);
        scroll.addView(body);
        col.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1));
        root.addView(col, new FrameLayout.LayoutParams(-1, -1));
        setContentView(root);
        tabs[0].requestFocus();
        show(0);
    }

    private void show(int k) {
        current = k;
        for (int i = 0; i < 3; i++) {
            boolean on = i == k;
            tabs[i].setBackground(on ? Ui.key(16, 0xFFFFFFFF, 0xFFD9DEE5) : Ui.key(16));
            tabs[i].setTextColor(on ? Ui.DARK : Ui.INK);
        }
        body.setText(Legal.spanned(this, DOCS[k]));
        scroll.scrollTo(0, 0);
    }

    @Override
    protected void onStop() {
        super.onStop();
        finish();
        CastService.idle(this);   // Ana ekrana çıkıldıysa uygulama kapanır
    }

    @Override
    public boolean dispatchKeyEvent(KeyEvent e) {
        // sekmeler odaktayken yukarı/aşağı metni kaydırır
        if (e.getAction() == KeyEvent.ACTION_DOWN) {
            if (e.getKeyCode() == KeyEvent.KEYCODE_DPAD_DOWN) { scroll.smoothScrollBy(0, Ui.px(320)); return true; }
            if (e.getKeyCode() == KeyEvent.KEYCODE_DPAD_UP) { scroll.smoothScrollBy(0, -Ui.px(320)); return true; }
        }
        return super.dispatchKeyEvent(e);
    }
}
