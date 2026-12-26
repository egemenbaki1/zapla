package com.zapla.tv;

import android.annotation.SuppressLint;
import android.app.Activity;
import android.content.Intent;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.os.Message;
import android.view.ViewGroup;
import android.webkit.CookieManager;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.FrameLayout;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Telefona gerek kalmadan videoyu TV'de yakalar: bölüm sayfasını görünmez bir WebView'de açar, sayfadaki oynatıcıyı
 * sessizce başlatır, yüklenen akışı (telefon uygulamasındaki aynı dinleyici ve kurallarla) yakalar ve oynatıcıya
 * telefonun göndereceği bilgilerle verir. Video adresleri çoğu sitede kısa ömürlü olduğundan geçmişten açarken de
 * sayfa her seferinde yeniden okunur.
 */
final class Grabber {
    interface Callback {
        void ready(Intent player);
        void failed(String why);
    }

    private static final long TIMEOUT_MS = 75_000;
    /** Son bulunan akıştan sonra bu kadar yeni akış gelmezse karar verilir (ses/kalite listeleri ardından gelir). */
    private static final long SETTLE_MS = 3_000;

    /** What the page itself answered: 0 = fine so far, an HTTP status, or -1 = could not connect. */
    private volatile int pageStatus;

    /**
     * How long to keep looking for a video after the page answered {@code status}. A page that is gone (404, 410) or
     * a site that cannot be reached will not grow a video: give up at once, so a saved copy can play instead of a
     * 75-second spinner. Other errors (403, 429, 503) are often a "checking your browser" page that goes on to load
     * the real one, so they get a little time.
     */
    static long giveUpAfterMs(int status) {
        if (status == -1 || status == 404 || status == 410) return 2_000;
        if (status >= 400) return 20_000;
        return TIMEOUT_MS;
    }

    /** Gömülü oynatıcıyı sessiz başlatır (tüm çerçevelerde, sayfa yüklenmeden eklenir). */
    private static final String AUTOPLAY = "(function(){if(window.__egAuto)return;window.__egAuto=1;var n=0;"
            + "var sel=['.jw-icon-display','.jw-display-icon-container','.vjs-big-play-button','.plyr__control--overlaid',"
            + "'.fp-play','.play-button','.playbtn','.play-btn','#play','.btn-play','[class*=big-play]','[aria-label=Play]','[aria-label=Oynat]'];"
            + "var t=setInterval(function(){try{"
            + "document.querySelectorAll('video,audio').forEach(function(v){v.muted=true;v.volume=0;if(v.paused&&v.readyState>0)v.play().catch(function(){});});"
            + "if(window.jwplayer){try{var j=jwplayer();if(j&&j.setMute){j.setMute(true);if(j.getState&&j.getState()!=='playing')j.play();}}catch(e){}}"
            + "if(n<30)for(var i=0;i<sel.length;i++){var e=document.querySelector(sel[i]);if(e&&e.offsetParent!==null){e.click();break;}}"
            + "}catch(e){}if(++n>45)clearInterval(t);},1500);})();";

    private final Activity activity;
    private final FrameLayout host;
    private final Handler ui = new Handler(Looper.getMainLooper());
    private final Sniff sniff = new Sniff();
    private WebView web;
    private Callback cb;
    private String page, pageSite, lastFrame, ua;
    private long startedAt, lastFound, failedAt;
    private boolean done;
    private final Set<String> seen = new HashSet<>();

    Grabber(Activity a, FrameLayout host) {
        this.activity = a;
        this.host = host;
    }

    boolean busy() { return web != null && !done; }

    void start(String pageUrl, Callback callback) {
        cancel();
        done = false;
        cb = callback;
        page = pageUrl;
        startedAt = System.currentTimeMillis();
        final Callback mine = callback;
        // Önce tarayıcısız hızlı yol (iframe zinciri / bilinen gömme oynatıcı): reklamsız ana akış, 1-2 sn
        new Thread(() -> {
            FastResolve.Result r = FastResolve.run(pageUrl);
            ui.post(() -> {
                if (done || cb != mine) return;
                if (r != null) {
                    android.util.Log.i("Zapla", "yakala: hızlı yol " + r.url);
                    finish(fastIntent(r), null);
                } else startWeb(pageUrl);
            });
        }).start();
    }

    private Intent fastIntent(FastResolve.Result r) {
        HashMap<String, String> h = new HashMap<>();
        h.put("User-Agent", FastResolve.UA);
        if (r.referer != null) {
            h.put("Referer", r.referer);
            Uri ru = Uri.parse(r.referer);
            if (ru.getScheme() != null && ru.getHost() != null) h.put("Origin", ru.getScheme() + "://" + ru.getHost());
        }
        String title = r.title == null || r.title.isEmpty() ? Uri.parse(page).getHost() : r.title;
        return new Intent(activity, PlayerActivity.class)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP)
                .putExtra("url", r.url).putExtra("title", title).putExtra("page", page).putExtra("type", "hls")
                .putExtra("audioUrl", "").putExtra("videoUrls", "").putExtra("audioUrls", "").putExtra("subtitles", "")
                .putExtra("headers", h);
    }

    @SuppressLint("SetJavaScriptEnabled")
    private void startWeb(String pageUrl) {
        pageSite = AdBlock.site(Uri.parse(pageUrl).getHost());
        lastFrame = null;
        sniff.clear();
        seen.clear();
        startedAt = System.currentTimeMillis();
        lastFound = 0;
        pageStatus = 0;

        web = new WebView(activity);
        web.setFocusable(false);
        web.setAlpha(0f);   // ekranda görünmez, ama oynatıcıların çalışması için pencereye bağlı
        android.webkit.WebSettings st = web.getSettings();
        st.setJavaScriptEnabled(true);
        st.setDomStorageEnabled(true);
        st.setMediaPlaybackRequiresUserGesture(false);
        st.setSupportMultipleWindows(true);            // açılır pencereler onCreateWindow'da reddedilir
        st.setJavaScriptCanOpenWindowsAutomatically(false);
        st.setLoadsImagesAutomatically(false);         // 2 GB cihaz: resimlere gerek yok
        st.setBlockNetworkImage(true);
        ua = st.getUserAgentString();
        CookieManager.getInstance().setAcceptCookie(true);
        CookieManager.getInstance().setAcceptThirdPartyCookies(web, true);
        host.addView(web, 0, new FrameLayout.LayoutParams(Ui.px(1280), Ui.px(720)));

        Set<String> all = new HashSet<>(java.util.Collections.singletonList("*"));
        boolean docStart = false;
        try {
            if (androidx.webkit.WebViewFeature.isFeatureSupported(androidx.webkit.WebViewFeature.WEB_MESSAGE_LISTENER))
                androidx.webkit.WebViewCompat.addWebMessageListener(web, "zapla", all, (view, msg, origin, isMain, reply) -> onHook(msg.getData()));
            if (androidx.webkit.WebViewFeature.isFeatureSupported(androidx.webkit.WebViewFeature.DOCUMENT_START_SCRIPT)) {
                androidx.webkit.WebViewCompat.addDocumentStartJavaScript(web, Hook.SCRIPT, all);
                androidx.webkit.WebViewCompat.addDocumentStartJavaScript(web, AUTOPLAY, all);
                docStart = true;
            }
        } catch (Exception ignored) { }
        final boolean fallback = !docStart;

        web.setWebChromeClient(new android.webkit.WebChromeClient() {
            @Override public boolean onCreateWindow(WebView v, boolean dialog, boolean gesture, Message m) { return false; }
        });
        web.setWebViewClient(new WebViewClient() {
            @Override
            public WebResourceResponse shouldInterceptRequest(WebView v, WebResourceRequest r) {
                Uri u = r.getUrl();
                if (r.isForMainFrame()) pageStatus = 0;   // a new page load (e.g. after a "checking your browser" page)
                if (AdBlock.blocked(u)) return AdBlock.replacement(u);
                Map<String, String> h = r.getRequestHeaders();
                String accept = h == null ? null : h.get("Accept");
                if (!r.isForMainFrame() && accept != null && accept.startsWith("text/html")) lastFrame = u.toString();
                String ref = lastFrame != null ? lastFrame : page;
                if (sniff.offer(u.toString(), h, ref)) found();
                else sniff.offerSubtitle(u.toString(), h, ref);
                return null;
            }

            @Override
            public boolean shouldOverrideUrlLoading(WebView v, WebResourceRequest r) {
                // Reklam yönlendirmeleri: başka siteye geçen ana sayfa gezintisi engellenir
                if (!r.isForMainFrame()) return false;
                String s = AdBlock.site(r.getUrl().getHost());
                if (r.isRedirect() && !AdBlock.blocked(r.getUrl())) { pageSite = s; return false; }   // site adres değiştirdi
                return !s.equals(pageSite);
            }

            @Override
            public void onReceivedHttpError(WebView v, WebResourceRequest r, WebResourceResponse res) {
                if (r.isForMainFrame() && res != null) { pageStatus = res.getStatusCode(); failedAt = System.currentTimeMillis(); }
            }

            @Override
            public void onReceivedError(WebView v, WebResourceRequest r, android.webkit.WebResourceError e) {
                if (r.isForMainFrame()) { pageStatus = -1; failedAt = System.currentTimeMillis(); }
            }

            @Override
            public void onPageFinished(WebView v, String url) {
                android.util.Log.i("Zapla", "yakala: sayfa yüklendi " + url + " | " + v.getTitle());
                if (fallback) { v.evaluateJavascript(Hook.SCRIPT, null); v.evaluateJavascript(AUTOPLAY, null); }
            }
        });

        Map<String, String> extra = new HashMap<>();
        android.util.Log.i("Zapla", "yakala: " + pageUrl);
        web.loadUrl(pageUrl, extra);
        ui.postDelayed(tick, 500);
    }

    private void found() {
        lastFound = System.currentTimeMillis();
        android.util.Log.i("Zapla", "yakala: akış bulundu (" + sniff.count() + ")");
    }

    private void onHook(String data) {
        if (data == null) return;
        try {
            JSONObject o = new JSONObject(data);
            String type = o.optString("type"), url = o.optString("url"), text = o.optString("text"), frame = o.optString("frame", page);
            switch (type) {
                case "list": if (sniff.offerList(url, text, frame)) found(); break;
                case "media": if (sniff.offerFile(url, frame)) found(); break;
                case "dash": if (sniff.offerDash(url, frame)) found(); break;
                case "sub": {
                    JSONObject meta = text.isEmpty() ? new JSONObject() : new JSONObject(text);
                    String lang = meta.optString("lang").toLowerCase(java.util.Locale.ROOT);
                    if (lang.length() > 2 && lang.startsWith("tur")) lang = "tr";
                    Map<String, String> sh = new HashMap<>();
                    sh.put("Referer", frame);
                    sniff.offerSubtitle(url, lang, meta.optString("label"), sh);
                    break;
                }
                // "blob": sayfada çözülmüş listeler TV'den ayrıca sunulamıyor; bu siteler telefondan gönderilmeli
            }
        } catch (Exception ignored) { }
    }

    private final Runnable tick = new Runnable() {
        @Override public void run() {
            if (done || web == null) return;
            long now = System.currentTimeMillis();
            boolean hasReal = false, classified = true;
            for (Sniff.Video v : sniff.list()) {
                if (v.likelyAd()) continue;
                hasReal = true;
                if (v.type.equals("hls") && v.kind.isEmpty()) classified = false;
            }
            if (hasReal && ((classified && now - lastFound > SETTLE_MS) || now - lastFound > 9_000)) { decide(); return; }
            if (!hasReal && pageStatus != 0 && now - failedAt > giveUpAfterMs(pageStatus)) {
                finish(null, pageStatus == -1 ? L.t("Site açılmadı", "The site didn't open")
                        : L.t("Sayfa açılmadı (HTTP " + pageStatus + ")", "The page didn't open (HTTP " + pageStatus + ")"));
                return;
            }
            if (now - startedAt > TIMEOUT_MS) {
                // Yalnızca reklam/kısa klip bulunduysa onu oynatma: vazgeç (geçmişteki bilgilerle denenir)
                finish(null, sniff.list().isEmpty() ? L.t("Bu sayfada video bulunamadı", "No video found on this page") : L.t("Sayfada yalnızca reklam bulundu", "Only ads found on the page"));
                return;
            }
            ui.postDelayed(this, 500);
        }
    };

    /** Telefon uygulamasının "TV'de oynat" seçimiyle aynı: tek ana liste > görüntü + ses listeleri > en iyi akış. */
    private void decide() {
        List<Sniff.Video> list = sniff.list();
        if (list.isEmpty()) { finish(null, L.t("Bu sayfada video bulunamadı", "No video found on this page")); return; }
        List<Sniff.Video> masters = new ArrayList<>();
        for (Sniff.Video v : list) if (v.kind.equals("master") && !v.likelyAd()) masters.add(v);
        if (masters.size() >= 1) { finish(build(masters.get(0), new ArrayList<>(), new ArrayList<>()), null); return; }
        list.removeIf(Sniff.Video::likelyAd);
        if (list.isEmpty()) { finish(null, L.t("Sayfada yalnızca reklam bulundu", "Only ads found on the page")); return; }

        List<Sniff.Video> pageVids = new ArrayList<>(), allVids = new ArrayList<>(), auds = new ArrayList<>();
        for (Sniff.Video v : list) {
            if (!v.type.equals("hls") || v.likelyAd()) continue;
            if (v.kind.equals("audio")) auds.add(v);
            else if (v.kind.equals("media")) { allVids.add(v); if (!v.sibling) pageVids.add(v); }
        }
        Sniff.Video main = !pageVids.isEmpty() ? pageVids.get(0) : allVids.isEmpty() ? null : allVids.get(0);
        if (main != null) {
            List<Sniff.Video> qualities = new ArrayList<>();
            qualities.add(main);
            for (Sniff.Video v : allVids) if (v != main) qualities.add(v);
            List<Sniff.Video> audios = new ArrayList<>(auds);
            audios.sort((a, b) -> Long.compare(a.time, b.time));
            if (audios.isEmpty() && pageVids.size() >= 2) audios.add(pageVids.get(1));
            finish(build(main, audios, qualities), null);
            return;
        }
        for (Sniff.Video v : list) if (!v.likelyAd()) { finish(build(v, new ArrayList<>(), new ArrayList<>()), null); return; }
        finish(null, L.t("Sayfada yalnızca reklam bulundu", "Only ads found on the page"));
    }

    private Intent build(Sniff.Video v, List<Sniff.Video> audios, List<Sniff.Video> qualities) {
        JSONArray aus = new JSONArray(), vus = new JSONArray(), subs = new JSONArray();
        for (Sniff.Video a : audios) aus.put(a.url);
        for (Sniff.Video q : qualities) vus.put(q.url);
        try {
            for (Sniff.Sub s : sniff.subtitles())
                subs.put(new JSONObject().put("url", s.url).put("lang", s.lang).put("label", s.label).put("headers", new JSONObject(s.headers)));
        } catch (Exception ignored) { }
        String title = web == null ? null : web.getTitle();
        if (title == null || title.isEmpty() || title.startsWith("http")) title = Uri.parse(page).getHost();
        return new Intent(activity, PlayerActivity.class)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP)
                .putExtra("url", v.url)
                .putExtra("title", title)
                .putExtra("page", page)
                .putExtra("type", v.type)
                .putExtra("audioUrl", "")
                .putExtra("videoUrls", vus.length() > 1 ? vus.toString() : "")
                .putExtra("audioUrls", aus.length() > 0 ? aus.toString() : "")
                .putExtra("subtitles", subs.length() > 0 ? subs.toString() : "")
                .putExtra("headers", headers(v));
    }

    /** Oynatıcı akışı sayfayla aynı tarayıcı kimliği ve çerezlerle istesin. */
    private HashMap<String, String> headers(Sniff.Video v) {
        HashMap<String, String> h = new HashMap<>(v.headers);
        if (!h.containsKey("User-Agent") && ua != null) h.put("User-Agent", ua);
        return h;
    }

    private void finish(Intent result, String why) {
        if (done) return;
        android.util.Log.i("Zapla", "yakala: " + (result != null ? "tamam " + result.getStringExtra("url") : "başarısız: " + why)
                + " (" + (System.currentTimeMillis() - startedAt) / 1000 + L.t(" sn)", " s)"));
        done = true;
        Callback c = cb;
        cb = null;
        destroyWeb();
        if (c == null) return;
        if (result != null) c.ready(result); else c.failed(why);
    }

    void cancel() {
        done = true;
        cb = null;
        destroyWeb();
    }

    private void destroyWeb() {
        ui.removeCallbacks(tick);
        if (web == null) return;
        WebView w = web;
        web = null;
        try {
            w.stopLoading();
            w.loadUrl("about:blank");
            ViewGroup p = (ViewGroup) w.getParent();
            if (p != null) p.removeView(w);
            w.destroy();
        } catch (Exception ignored) { }
    }
}
