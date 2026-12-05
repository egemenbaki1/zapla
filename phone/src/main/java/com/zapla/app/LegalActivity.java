package com.zapla.app;

import android.app.Activity;
import android.os.Bundle;
import android.text.method.LinkMovementMethod;
import android.view.Gravity;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

/** Gizlilik politikası, kullanım koşulları ve açık kaynak lisansları (çevrimdışı, uygulamayla gelir). */
public class LegalActivity extends Activity {
    static final String EXTRA_DOC = "doc";

    private TextView body;
    private final TextView[] tabs = new TextView[3];
    private static final String[] DOCS = {Legal.PRIVACY, Legal.TERMS, Legal.LICENSES};

    @Override
    protected void attachBaseContext(android.content.Context base) {
        android.content.Context c = Lang.wrap(base);
        L.ctx = c;
        super.attachBaseContext(c);
    }

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        Look.init(this);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(Look.BG);
        root.setFitsSystemWindows(true);
        root.setPadding(Look.dp(this, 16), Look.dp(this, 6), Look.dp(this, 16), 0);

        TextView back = Look.text(this, 14, Look.DIM, 700);
        back.setText("←   " + getString(R.string.legal_title));
        back.setMinHeight(Look.dp(this, 48));
        back.setGravity(Gravity.CENTER_VERTICAL);
        back.setOnClickListener(v -> finish());
        root.addView(back);

        LinearLayout row = new LinearLayout(this);
        int[] labels = {R.string.legal_privacy, R.string.legal_terms, R.string.legal_licenses};
        for (int i = 0; i < 3; i++) {
            final int k = i;
            TextView t = Look.text(this, 14, Look.WHITE, 700);
            t.setText(labels[i]);
            t.setGravity(Gravity.CENTER);
            t.setMinHeight(Look.dp(this, 44));
            t.setOnClickListener(v -> show(k));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, -2, 1);
            if (i < 2) lp.rightMargin = Look.dp(this, 8);
            row.addView(t, lp);
            tabs[i] = t;
        }
        root.addView(row);

        ScrollView sv = new ScrollView(this);
        body = Look.text(this, 15, Look.INK, 500);
        body.setLineSpacing(Look.dp(this, 4), 1f);
        body.setLinkTextColor(Look.WHITE);
        body.setMovementMethod(LinkMovementMethod.getInstance());
        body.setPadding(Look.dp(this, 4), Look.dp(this, 16), Look.dp(this, 4), Look.dp(this, 32));
        sv.addView(body);
        root.addView(sv, new LinearLayout.LayoutParams(-1, 0, 1));
        setContentView(root);
        getWindow().setStatusBarColor(Look.BG);
        getWindow().setNavigationBarColor(Look.BG);

        String doc = getIntent().getStringExtra(EXTRA_DOC);
        int start = 0;
        for (int i = 0; i < DOCS.length; i++) if (DOCS[i].equals(doc)) start = i;
        show(start);
    }

    private void show(int k) {
        for (int i = 0; i < 3; i++) {
            tabs[i].setBackground(i == k ? Look.key(this, 12) : Look.round(this, Look.PANEL, 12));
            tabs[i].setTextColor(i == k ? Look.WHITE : Look.DIM);
        }
        body.setText(Legal.spanned(this, DOCS[k]));
    }
}
