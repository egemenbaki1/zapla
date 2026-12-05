package com.zapla.app;

import android.content.Context;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.util.Locale;

/** Uygulamayla gelen yasal metinler (kökteki legal/ klasörü): dil seçimi ve yer tutucuların doldurulması. */
final class Legal {
    static final String PRIVACY = "privacy", TERMS = "terms", LICENSES = "licenses";

    static String html(Context c, String doc) {
        boolean tr = "tr".equals(c.getResources().getConfiguration().getLocales().get(0).getLanguage());   // other languages: English text
        String file = doc.equals(LICENSES) ? "licenses.html" : doc + (tr ? "_tr" : "_en") + ".html";
        String s = read(c, file);
        return s.replace("{{PUBLISHER}}", c.getString(R.string.legal_publisher))
                .replace("{{CONTACT}}", c.getString(R.string.legal_contact))
                .replace("{{DATE}}", c.getString(R.string.legal_date));
    }

    private static String read(Context c, String name) {
        try (InputStream in = c.getAssets().open(name)) {
            ByteArrayOutputStream b = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) > 0) b.write(buf, 0, n);
            return b.toString("UTF-8");
        } catch (Exception e) {
            return "";
        }
    }

    static CharSequence spanned(Context c, String doc) {
        return android.text.Html.fromHtml(html(c, doc), android.text.Html.FROM_HTML_MODE_COMPACT);
    }
}