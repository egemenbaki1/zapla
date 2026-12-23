package com.zapla.tv;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.net.nsd.NsdManager;
import android.net.nsd.NsdServiceInfo;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.util.Log;

import org.json.JSONObject;

import java.io.BufferedInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Iterator;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Telefondaki Zapla uygulamasından gelen komutları alan küçük HTTP sunucusu.
 * Ağda "_zapla._tcp" olarak duyurulur; telefon TV'yi kendiliğinden bulur.
 *
 *   GET  /info                 -> TV adı
 *   POST /play     {url,title,headers{}}
 *   POST /control  {action: toggle|play|pause|seek|seekBy|stop|volUp|volDown, value}
 *   GET  /status               -> {active,playing,position,duration,title,error}
 */
public class CastService extends Service {
    static final int PORT = 8686;
    private static final String TAG = "Zapla";
    private static final String SEDIR_PKG = "app.sedir.home";
    private static final android.net.Uri SEDIR_THEME = android.net.Uri.parse("content://app.sedir.home.theme");
    private static final long THEME_MAX_BYTES = 30_000_000L;
    private static final Object THEME_LOCK = new Object();

    private final Handler main = new Handler(Looper.getMainLooper());
    private ExecutorService pool;
    private ServerSocket server;
    private NsdManager nsd;
    private NsdManager.RegistrationListener reg;
    private volatile boolean running;

    /**
     * Ekranlar kapandı: uygulama da kapansın. Yalnızca "başka uygulama açıkken de yayın açılsın" izni varsa
     * küçük alıcı arka planda kalır (telefondan gelen yayını o zaman doğrudan açabilir).
     */
    static void idle(Context c) {
        if (visibleScreens > 0 || android.provider.Settings.canDrawOverlays(c)) return;
        try { c.stopService(new Intent(c, CastService.class)); } catch (Exception ignored) { }
    }

    /** Açılışta başlasın mı: yalnızca arka planda yayın açabiliyorsa. */
    static boolean keepInBackground(Context c) {
        return android.provider.Settings.canDrawOverlays(c);
    }

    static void start(Context c) {
        try {
            Intent i = new Intent(c, CastService.class);
            if (Build.VERSION.SDK_INT >= 26) c.startForegroundService(i); else c.startService(i);
        } catch (Exception e) {
            Log.w(TAG, "servis başlatılamadı", e);
        }
    }

    @Override
    protected void attachBaseContext(Context base) {
        Context c = Lang.wrap(base);
        if (L.ctx == null) L.ctx = c;
        super.attachBaseContext(c);
    }

    @Override
    public void onCreate() {
        super.onCreate();
        NotificationManager nm = getSystemService(NotificationManager.class);
        NotificationChannel ch = new NotificationChannel("cast", L.t("Yayın alıcı", "Cast receiver"), NotificationManager.IMPORTANCE_MIN);
        nm.createNotificationChannel(ch);
        Notification n = new Notification.Builder(this, "cast")
                .setSmallIcon(R.drawable.app_icon)
                .setContentTitle(Ui.BRAND + L.t(" TV hazır", " TV is ready"))
                .build();
        if (Build.VERSION.SDK_INT >= 29) startForeground(1, n, android.content.pm.ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE);
        else startForeground(1, n);

        running = true;
        pool = Executors.newFixedThreadPool(4);
        pool.execute(this::serve);
        register();
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) { return START_STICKY; }

    @Override
    public IBinder onBind(Intent intent) { return null; }

    @Override
    public void onDestroy() {
        running = false;
        try { if (server != null) server.close(); } catch (Exception ignored) { }
        try { if (nsd != null && reg != null) nsd.unregisterService(reg); } catch (Exception ignored) { }
        if (pool != null) pool.shutdownNow();
        super.onDestroy();
        // Hiçbir ekran açık değilse süreci de bitir: bellekte boş bir süreç kalmasın
        new android.os.Handler(android.os.Looper.getMainLooper()).postDelayed(() -> {
            if (visibleScreens == 0) android.os.Process.killProcess(android.os.Process.myPid());
        }, 1500);
    }

    // ------------------------------------------------------------------ ağda duyuru
    private void register() {
        try {
            nsd = getSystemService(NsdManager.class);
            NsdServiceInfo info = new NsdServiceInfo();
            info.setServiceName(deviceName(this));
            info.setServiceType("_zapla._tcp.");
            info.setPort(PORT);
            reg = new NsdManager.RegistrationListener() {
                @Override public void onServiceRegistered(NsdServiceInfo s) { Log.i(TAG, "duyuruldu: " + s.getServiceName()); }
                @Override public void onRegistrationFailed(NsdServiceInfo s, int e) { Log.w(TAG, "duyuru hatası " + e); }
                @Override public void onServiceUnregistered(NsdServiceInfo s) { }
                @Override public void onUnregistrationFailed(NsdServiceInfo s, int e) { }
            };
            nsd.registerService(info, NsdManager.PROTOCOL_DNS_SD, reg);
        } catch (Exception e) {
            Log.w(TAG, "NSD kullanılamıyor", e);
        }
    }

    // ------------------------------------------------------------------ HTTP
    private void serve() {
        try {
            server = new ServerSocket(PORT);
            server.setReuseAddress(true);
            while (running) {
                Socket s = server.accept();
                pool.execute(() -> handle(s));
            }
        } catch (Exception e) {
            if (running) Log.w(TAG, "sunucu durdu", e);
        }
    }

    private void handle(Socket s) {
        try (Socket sock = s) {
            sock.setSoTimeout(8000);
            InputStream in = new BufferedInputStream(sock.getInputStream());
            String requestLine = readLine(in);
            if (requestLine == null) return;
            String[] parts = requestLine.split(" ");
            if (parts.length < 2) return;
            String method = parts[0], path = parts[1];
            long len = 0;
            String line, token = "";
            while ((line = readLine(in)) != null && !line.isEmpty()) {
                int c = line.indexOf(':');
                if (c <= 0) continue;
                String k = line.substring(0, c).trim();
                if (k.equalsIgnoreCase("content-length")) {
                    try { len = Long.parseLong(line.substring(c + 1).trim()); } catch (Exception ignored) { len = -1; }
                }
                if (k.equalsIgnoreCase("x-zapla-token") || k.equalsIgnoreCase("x-sedir-token") || k.equalsIgnoreCase("x-egemen-token")) token = line.substring(c + 1).trim();
            }
            if (method.equals("POST") && path.startsWith("/theme")) {
                handleTheme(sock, in, len, token);
                return;
            }
            int cap = len <= 0 ? 0 : (int) Math.min(len, 1L << 20);
            byte[] body = new byte[cap];
            int off = 0;
            while (off < body.length) {
                int r = in.read(body, off, body.length - off);
                if (r < 0) break;
                off += r;
            }
            String bodyStr = new String(body, 0, off, StandardCharsets.UTF_8);

            JSONObject res;
            int code = 200;
            if (method.equals("OPTIONS")) res = new JSONObject();
            else if (method.equals("GET") && (path.equals("/") || path.startsWith("/?") || path.startsWith("/gonder"))) {
                respondPage(sock.getOutputStream());   // bilgisayardan gönderme sayfası (tarayıcıda açılır)
                return;
            }
            else if (path.startsWith("/info")) res = new JSONObject().put("name", deviceName(this)).put("v", 4).put("remote", true).put("keyboard", TypeService.ready()).put("tmdb", Tmdb.enabled(this)).put("tmdbBuiltin", Tmdb.builtIn()).put("pairing", true).put("ready", canOpenPlayer()).put("sedir", sedirInstalled());
            else if (path.startsWith("/pair/start")) res = pairStart();
            else if (path.startsWith("/pair/confirm") && method.equals("POST")) res = pairConfirm(new JSONObject(bodyStr));
            else if (!trusted(token)) { code = 401; res = new JSONObject().put("error", L.t("eşleştirme gerekli", "pairing needed")).put("pair", true); }
            else if (path.equals("/alarm-song") && method.equals("POST")) {
                JSONObject input = new JSONObject(bodyStr);
                String id = input.optString("id", "");
                String query = input.optString("query", "").trim();
                boolean valid = id.matches("[a-zA-Z0-9_-]{11}") && query.isEmpty()
                        || id.isEmpty() && !query.isEmpty() && query.length() <= 120;
                boolean ok = false;
                if (valid && sedirInstalled()) {
                    android.os.Bundle args = new android.os.Bundle();
                    args.putString("id", id);
                    args.putString("query", query);
                    args.putBoolean("music", input.optBoolean("music"));
                    try {
                        android.os.Bundle reply = getContentResolver().call(SEDIR_THEME, "alarm-song", null, args);
                        ok = reply != null && reply.getBoolean("ok");
                    } catch (RuntimeException ignored) { }
                }
                res = new JSONObject().put("ok", ok);
                if (!ok) res.put("error", valid ? "sedir_update" : "invalid_song");
            }
            else if (path.equals("/backup")) res = Backup.toJson(this);
            else if (path.equals("/restore") && method.equals("POST")) {
                JSONObject b = new JSONObject(bodyStr);
                if (b.optInt("zapla_backup") != 1) { code = 400; res = new JSONObject().put("error", "not a Zapla backup"); }
                else res = new JSONObject().put("merged", Backup.restore(this, b));
            }
            else if (path.startsWith("/status")) res = PlayerActivity.status();
            else if (path.startsWith("/tracks")) res = PlayerActivity.tracks();
            else if (path.startsWith("/play") && method.equals("POST")) { Watching.touch(); PlayerActivity.sentAt = android.os.SystemClock.elapsedRealtime(); PlayerActivity.firstFrameMs = -1; res = play(new JSONObject(bodyStr)); }
            else if (path.startsWith("/later") && method.equals("POST")) res = later(new JSONObject(bodyStr));
            else if (path.startsWith("/sendstatus")) res = sendState;
            else if (path.startsWith("/send") && method.equals("POST")) { Watching.touch(); res = send(new JSONObject(bodyStr)); }
            else if (path.startsWith("/youtube") && method.equals("POST")) res = youtube(new JSONObject(bodyStr));
            else if (path.startsWith("/control") && method.equals("POST")) { Watching.touch(); res = control(new JSONObject(bodyStr)); }
            else if (path.startsWith("/tmdb") && method.equals("POST")) {
                JSONObject tb = new JSONObject(bodyStr);
                boolean ok = true;
                if (tb.has("off")) Tmdb.setEnabled(this, !tb.optBoolean("off"));
                if (tb.has("key")) {
                    String k = tb.optString("key").trim();
                    ok = k.isEmpty() || Tmdb.test(k);
                    if (ok) Tmdb.setKey(this, k);
                }
                res = new JSONObject().put("ok", ok).put("enabled", Tmdb.enabled(this))
                        .put("builtin", Tmdb.builtIn()).put("own", !Tmdb.ownKey(this).isEmpty());
            }
            else if (path.startsWith("/catalog")) {
                org.json.JSONArray a = new org.json.JSONArray();
                for (String kind : new String[]{TitleParser.SERIES, TitleParser.FILM, TitleParser.OTHER})
                    for (Index.Show sh : Index.shows(this, kind))
                        a.put(new JSONObject().put("kind", sh.kind).put("name", sh.name).put("count", sh.items.size())
                                .put("genres", new org.json.JSONArray(sh.genres)).put("year", sh.year));
                res = new JSONObject().put("shows", a).put("tmdb", Tmdb.enabled(this));
            }
            else if (path.startsWith("/key") && method.equals("POST")) {
                boolean ok = Keys.press(this, new JSONObject(bodyStr).optString("key"));
                res = new JSONObject().put("ok", ok).put("error", Keys.lastError());
            }
            else if (path.startsWith("/text") && method.equals("POST")) res = new JSONObject().put("ok", true).put("mode", Keys.type(this, new JSONObject(bodyStr).optString("text")));
            else if (path.startsWith("/notify") && method.equals("POST")) {   // telefondan bildirim
                JSONObject n = new JSONObject(bodyStr);
                Notice.show(this, n.optString("app"), n.optString("title"), n.optString("text"));
                res = new JSONObject().put("ok", true);
            }
            else { code = 404; res = new JSONObject().put("error", L.t("bulunamadı", "not found")); }
            respond(sock.getOutputStream(), code, res.toString());
        } catch (Exception e) {
            Log.w(TAG, "istek hatası", e);
        }
    }

    private boolean sedirInstalled() {
        try { getPackageManager().getPackageInfo(SEDIR_PKG, 0); return true; }
        catch (Exception ignored) { return false; }
    }

    /** Drains up to limit bytes of an unread request body so closing the socket does not send TCP RST. */
    private static void drain(InputStream in, long len, long limit) {
        if (len <= 0 || len > limit) return;
        try {
            byte[] buf = new byte[8192];
            long left = len;
            while (left > 0) {
                int r = in.read(buf, 0, (int) Math.min(buf.length, left));
                if (r < 0) break;
                left -= r;
            }
        } catch (Exception ignored) { }
    }

    private static void respondAndFinish(Socket sock, InputStream in, long contentLen, int code, JSONObject body) throws Exception {
        drain(in, contentLen, 1 << 20);
        respond(sock.getOutputStream(), code, body.toString());
        try { sock.shutdownOutput(); } catch (Exception ignored) { }
    }

    /** Streams a .sedirtema upload up to 30 MB and hands it to Sedir Launcher's protected provider. */
    private void handleTheme(Socket sock, InputStream in, long contentLen, String token) throws Exception {
        if (!trusted(token)) {
            respondAndFinish(sock, in, contentLen, 401, new JSONObject().put("ok", false).put("error", L.t("eşleştirme gerekli", "pairing needed")).put("pair", true));
            return;
        }
        if (!sedirInstalled()) {
            respondAndFinish(sock, in, contentLen, 404, new JSONObject().put("ok", false).put("error", L.t("TV'de Sedir Launcher kurulu değil", "Sedir Launcher is not installed on the TV")));
            return;
        }
        if (contentLen <= 0) {
            respondAndFinish(sock, in, contentLen, 400, new JSONObject().put("ok", false).put("error", L.t("Tema dosyası boş", "Theme file is empty")));
            return;
        }
        if (contentLen > THEME_MAX_BYTES) {
            respondAndFinish(sock, in, contentLen, 413, new JSONObject().put("ok", false).put("error", L.t("Tema 30 MB sınırını aşıyor", "Theme exceeds the 30 MB limit")));
            return;
        }
        sock.setSoTimeout(30_000);
        synchronized (THEME_LOCK) {
            File tmp = new File(getCacheDir(), "incoming-theme.sedirtema");
            try {
                long remaining = contentLen;
                byte[] buf = new byte[16384];
                try (FileOutputStream out = new FileOutputStream(tmp)) {
                    while (remaining > 0) {
                        int want = (int) Math.min(buf.length, remaining);
                        int r = in.read(buf, 0, want);
                        if (r < 0) break;
                        out.write(buf, 0, r);
                        remaining -= r;
                    }
                }
                if (remaining > 0) {
                    respond(sock.getOutputStream(), 400, new JSONObject().put("ok", false).put("error", L.t("Tema aktarımı yarım kaldı", "Theme transfer was incomplete")).toString());
                    return;
                }
                android.os.Bundle args = new android.os.Bundle();
                android.os.Bundle res;
                try (android.os.ParcelFileDescriptor pfd = android.os.ParcelFileDescriptor.open(tmp, android.os.ParcelFileDescriptor.MODE_READ_ONLY)) {
                    args.putParcelable("zip", pfd);
                    res = getContentResolver().call(SEDIR_THEME, "install", null, args);
                } catch (SecurityException | IllegalArgumentException e) {
                    // Old Sedir without the provider, or an app signed with another key: answer instead of dropping the socket
                    Log.w("Zapla", "theme provider refused", e);
                    respond(sock.getOutputStream(), 500, new JSONObject().put("ok", false).put("error", L.t("Sedir temayı kabul etmedi (Sedir güncel değil ya da farklı imzalı)", "Sedir refused the theme (Sedir is outdated or signed differently)")).toString());
                    return;
                }
                if (res == null) {
                    respond(sock.getOutputStream(), 500, new JSONObject().put("ok", false).put("error", L.t("Sedir yanıt vermedi (Sedir sürümü eski olabilir)", "Sedir did not respond (Sedir may need an update)")).toString());
                    return;
                }
                if (res.getBoolean("ok")) {
                    respond(sock.getOutputStream(), 200, new JSONObject().put("ok", true).put("id", res.getString("id", "")).put("name", res.getString("name", "")).toString());
                } else {
                    respond(sock.getOutputStream(), 400, new JSONObject().put("ok", false).put("error", res.getString("error", L.t("Tema yüklenemedi", "Theme install failed"))).toString());
                }
            } finally {
                //noinspection ResultOfMethodCallIgnored
                tmp.delete();
            }
        }
    }

    private static String readLine(InputStream in) throws java.io.IOException {
        ByteArrayOutputStream b = new ByteArrayOutputStream();
        int c;
        while ((c = in.read()) != -1) {
            if (c == '\n') break;
            if (c != '\r') b.write(c);
            if (b.size() > 16384) break;
        }
        if (c == -1 && b.size() == 0) return null;
        return b.toString("UTF-8");
    }

    private static void respond(OutputStream out, int code, String json) throws java.io.IOException {
        byte[] b = json.getBytes(StandardCharsets.UTF_8);
        String head = "HTTP/1.1 " + code + (code == 200 ? " OK" : " ERR") + "\r\n"
                + "Content-Type: application/json; charset=utf-8\r\n"
                + "Access-Control-Allow-Origin: *\r\n"
                + "Access-Control-Allow-Headers: *\r\n"
                + "Content-Length: " + b.length + "\r\n"
                + "Connection: close\r\n\r\n";
        out.write(head.getBytes(StandardCharsets.US_ASCII));
        out.write(b);
        out.flush();
    }

    /** TV'nin adı: Android TV ayarlarındaki cihaz adı (Ayarlar › Cihaz tercihleri › Hakkında), yoksa model adı. */
    static String deviceName(android.content.Context c) {
        String n = null;
        try { n = android.provider.Settings.Global.getString(c.getContentResolver(), "device_name"); } catch (Exception ignored) { }
        if (n == null || n.trim().isEmpty()) n = android.os.Build.MODEL;
        return n == null || n.trim().isEmpty() ? "TV" : n.trim();
    }

    // ------------------------------------------------------------------ ekranda mıyız?
    /** Hazır ekranı ya da oynatıcı görünür mü (Android arka plandan pencere açmaya izin vermez). */
    static volatile int visibleScreens = 0;

    private boolean canOpenPlayer() {
        return visibleScreens > 0 || android.provider.Settings.canDrawOverlays(this);
    }

    // ------------------------------------------------------------------ eşleştirme
    private volatile String pin;
    private volatile long pinUntil;
    private volatile int wrongTries;

    private boolean trusted(String token) {
        if (token == null || token.isEmpty()) return false;
        return getSharedPreferences("pair", MODE_PRIVATE).getStringSet("tokens", new java.util.HashSet<>()).contains(token);
    }

    /** TV ekranında 4 haneli kod gösterir (60 sn geçerli). */
    private JSONObject pairStart() throws Exception {
        pin = String.format(Locale.ROOT, "%04d", new java.security.SecureRandom().nextInt(10000));
        pinUntil = System.currentTimeMillis() + 60_000;
        final String shown = pin;
        shownPin = shown;
        notifyPair();
        main.postDelayed(() -> { if (shown.equals(shownPin)) { shownPin = null; notifyPair(); } }, 60_000);
        for (int i = 0; i < 16; i++) {   // her toast ~3.5 sn: kod yaklaşık 55 sn görünür kalır
            main.postDelayed(() -> {
                // Hazır ekranı açıksa kod zaten orada büyük gösteriliyor
                if (!ReadyActivity.visible && shown.equals(pin) && System.currentTimeMillis() < pinUntil)
                    android.widget.Toast.makeText(this, Ui.BRAND + L.t(" eşleştirme kodu:  ", " pairing code:  ") + shown, android.widget.Toast.LENGTH_LONG).show();
            }, i * 3500L);
        }
        return new JSONObject().put("ok", true);
    }

    /** Ekranda gösterilecek eşleştirme kodu (yoksa null) ve değişince çağrılacak dinleyici. */
    static volatile String shownPin;
    static volatile Runnable pairListener;

    private void notifyPair() {
        Runnable r = pairListener;
        if (r != null) main.post(r);
    }

    private JSONObject pairConfirm(JSONObject req) throws Exception {
        String p = req.optString("pin", "");
        if (pin == null || System.currentTimeMillis() > pinUntil || !pin.equals(p)) {
            if (pin != null && ++wrongTries >= 5) { pin = null; wrongTries = 0; }   // tahmin denemelerine karşı
            return new JSONObject().put("ok", false).put("error", L.t("kod yanlış ya da süresi doldu", "wrong or expired code"));
        }
        wrongTries = 0;
        pin = null;
        shownPin = null;
        notifyPair();
        String token = java.util.UUID.randomUUID().toString();
        java.util.Set<String> set = new java.util.HashSet<>(getSharedPreferences("pair", MODE_PRIVATE).getStringSet("tokens", new java.util.HashSet<>()));
        set.add(token);
        getSharedPreferences("pair", MODE_PRIVATE).edit().putStringSet("tokens", set).apply();
        main.post(() -> android.widget.Toast.makeText(this, L.t("Telefon eşleştirildi ✓", "Phone paired ✓"), android.widget.Toast.LENGTH_SHORT).show());
        return new JSONObject().put("ok", true).put("token", token);
    }

    // ------------------------------------------------------------------ komutlar
    private static final String[] YT_PACKAGES = {"com.google.android.youtube.tv", "com.google.android.youtube.googletv",
            "com.amazon.firetv.youtube", "com.google.android.youtube"};

    /** YouTube videosunu TV'nin kendi YouTube uygulamasında, telefondaki saniyeden açar (en iyi kalite ve reklamsız Premium). */
    private JSONObject youtube(JSONObject req) throws Exception {
        String id = req.optString("id");
        if (!id.matches("[A-Za-z0-9_-]{11}")) return new JSONObject().put("ok", false).put("error", L.t("geçersiz video", "invalid video"));
        if (!canOpenPlayer()) return new JSONObject().put("ok", false).put("error", "tv_app_closed");
        int t = Math.max(0, req.optInt("t", 0));
        String pkg = null;
        for (String p : YT_PACKAGES) {
            try { getPackageManager().getPackageInfo(p, 0); pkg = p; break; } catch (Exception ignored) { }
        }
        if (pkg == null) return new JSONObject().put("ok", false).put("error", "no_youtube");
        Intent i = new Intent(Intent.ACTION_VIEW, android.net.Uri.parse("https://www.youtube.com/watch?v=" + id + (t > 5 ? "&t=" + t + "s" : "")))
                .setPackage(pkg)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        final Intent fi = i;
        main.post(() -> {
            try { startActivity(fi); } catch (Exception e) { Log.w(TAG, "YouTube açılamadı", e); }
        });
        return new JSONObject().put("ok", true);
    }

    private JSONObject play(JSONObject req) throws Exception {
        String url = req.optString("url", "");
        if (!url.startsWith("http")) return new JSONObject().put("ok", false).put("error", L.t("geçersiz adres", "invalid address"));
        if (!canOpenPlayer()) {
            // TV'de başka bir uygulama açık ve "üstte göster" izni yok: kullanıcıya bildir
            main.post(() -> android.widget.Toast.makeText(this, L.t("Telefondan yayın geldi — " + Ui.BRAND + " TV'yi açın", "A cast arrived from your phone — open " + Ui.BRAND + " TV"), android.widget.Toast.LENGTH_LONG).show());
            return new JSONObject().put("ok", false).put("error", "tv_app_closed");
        }
        HashMap<String, String> headers = new HashMap<>();
        JSONObject h = req.optJSONObject("headers");
        if (h != null) {
            Iterator<String> it = h.keys();
            while (it.hasNext()) { String k = it.next(); headers.put(k, h.optString(k)); }
        }
        Intent i = new Intent(this, PlayerActivity.class)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP)
                .putExtra("url", url)
                .putExtra("title", req.optString("title", ""))
                .putExtra("page", req.optString("page", ""))
                .putExtra("type", req.optString("type", ""))
                .putExtra("audioUrl", req.optString("audioUrl", ""))
                .putExtra("videoUrls", req.optJSONArray("videoUrls") != null ? req.optJSONArray("videoUrls").toString() : "")
                .putExtra("audioUrls", req.optJSONArray("audioUrls") != null ? req.optJSONArray("audioUrls").toString() : "")
                .putExtra("subtitles", req.optJSONArray("subtitles") != null ? req.optJSONArray("subtitles").toString() : "")
                .putExtra("headers", headers);
        main.post(() -> {
            try { startActivity(i); } catch (Exception e) { Log.w(TAG, "oynatıcı açılamadı", e); }
        });
        return new JSONObject().put("ok", true);
    }

    // ------------------------------------------------------------------ bilgisayardan gönderme
    private void respondPage(OutputStream out) throws java.io.IOException {
        byte[] b;
        try (InputStream in = getAssets().open("gonder.html")) {
            ByteArrayOutputStream o = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int r;
            while ((r = in.read(buf)) > 0) o.write(buf, 0, r);
            b = o.toByteArray();
        }
        String head = "HTTP/1.1 200 OK\r\n"
                + "Content-Type: text/html; charset=utf-8\r\n"
                + "Cache-Control: no-store\r\n"
                + "Content-Length: " + b.length + "\r\n"
                + "Connection: close\r\n\r\n";
        out.write(head.getBytes(StandardCharsets.US_ASCII));
        out.write(b);
        out.flush();
    }

    /** Son gönderimin durumu: sayfa bunu sorarak "bölümler aranıyor… / dizi ekranı açıldı" gösterir. */
    private volatile JSONObject sendState = state(0, "idle", "", null);
    private volatile int sendSeq;

    private static JSONObject state(int id, String phase, String text, JSONObject extra) {
        try {
            JSONObject o = extra != null ? extra : new JSONObject();
            return o.put("id", id).put("phase", phase).put("text", text).put("done", phase.equals("done") || phase.equals("error"));
        } catch (Exception e) {
            return new JSONObject();
        }
    }

    private static final java.util.regex.Pattern DIRECT = java.util.regex.Pattern.compile(
            "(?i)^[^?#]+\\.(mp4|m4v|m3u8|mkv|webm|mov|avi|wmv|flv|ts|mpd)([?#].*)?$");

    /**
     * POST /send {url, play}: bilgisayardan gelen bağlantı.
     *  - Doğrudan video dosyası/akışı: oynatıcıda açılır.
     *  - Dizi bölümü sayfası: sitedeki tüm sezon ve bölümler çıkarılır, TV'de dizi ekranı açılır (play=true ise bölüm hemen oynar).
     *  - Diğer sayfalar (film vb.): TV sayfayı kendisi açıp videoyu yakalar ve oynatır.
     */
    /** "Watch later on TV": the phone saves a page; the TV lists it on Home and plays it from the page when chosen. */
    private JSONObject later(JSONObject req) throws Exception {
        String page = req.optString("page", "").trim();
        if (!page.matches("(?i)^https?://[^\\s]+$") || page.length() > 2000)
            return new JSONObject().put("ok", false).put("error", "page");
        String title = req.optString("title", "").trim();
        if (title.length() > 300) title = title.substring(0, 300);
        Library.addLater(this, page, title);
        final String shown = title.isEmpty() ? Library.host(page) : title;
        main.post(() -> android.widget.Toast.makeText(this, L.t("Sonra izle: ", "Watch later: ") + shown, android.widget.Toast.LENGTH_SHORT).show());
        return new JSONObject().put("ok", true);
    }

    private JSONObject send(JSONObject req) throws Exception {
        String url = req.optString("url", "").trim();
        if (!url.matches("(?i)^https?://[^\\s]+$") || url.length() > 2000)
            return new JSONObject().put("ok", false).put("error", L.t("Geçerli bir http(s) bağlantısı yapıştırın", "Paste a valid http(s) link"));
        if (!canOpenPlayer()) {
            main.post(() -> android.widget.Toast.makeText(this, L.t("Bilgisayardan video geldi — " + Ui.BRAND + " TV'yi açın", "A video arrived from your computer — open " + Ui.BRAND + " TV"), android.widget.Toast.LENGTH_LONG).show());
            return new JSONObject().put("ok", false).put("error", Ui.BRAND + L.t(" TV açık değil. TV'de uygulamayı açıp yeniden gönderin.", " TV isn't open. Open the app on the TV and send again."));
        }
        final int id = ++sendSeq;
        final boolean playNow = req.optBoolean("play", false);
        sendState = state(id, "work", L.t("Bağlantı TV'ye ulaştı", "The link reached the TV"), null);
        main.post(() -> android.widget.Toast.makeText(this, L.t("Bilgisayardan bağlantı geldi — hazırlanıyor…", "A link arrived from your computer — preparing…"), android.widget.Toast.LENGTH_SHORT).show());
        pool.execute(() -> {
            try { doSend(id, url, playNow); }
            catch (Exception e) {
                Log.w(TAG, "gönderim hatası", e);
                if (id == sendSeq) sendState = state(id, "error", L.t("TV bu bağlantıyı açamadı", "The TV couldn't open this link"), null);
            }
        });
        return new JSONObject().put("ok", true).put("id", id);
    }

    private void doSend(int id, String url, boolean playNow) throws Exception {
        if (DIRECT.matcher(url).matches()) {
            String name = android.net.Uri.parse(url).getLastPathSegment();
            play(new JSONObject().put("url", url).put("title", name == null ? "Video" : name));
            sendState = state(id, "done", L.t("Video TV'de oynatılıyor", "Playing on the TV"), null);
            return;
        }
        sendState = state(id, "work", L.t("Sayfa okunuyor…", "Reading the page…"), null);
        Library.Page p = Library.fetch(url);
        String page = p.code > 0 && p.code < 400 && p.url != null ? p.url : url;   // alan adı değiştiyse yenisi
        String title = p.title == null ? "" : p.title;
        if (id != sendSeq) return;

        if (Catalog.episodeOf(page) != null && Library.seriesKey(page) != null) {
            sendState = state(id, "work", L.t("Dizi bölümü tanındı — sezonlar ve bölümler aranıyor…", "Episode recognised — looking up seasons and episodes…"), null);
            Catalog.Series s = Catalog.ensure(this, page, title);
            if (id != sendSeq) return;
            if (s != null && s.count() >= 2) {
                JSONObject info = new JSONObject().put("series", s.name).put("seasons", s.seasons.size()).put("episodes", s.count());
                if (!playNow) {
                    final String key = s.key;
                    main.post(() -> {
                        try {
                            startActivity(new Intent(this, SeriesActivity.class).putExtra(SeriesActivity.EXTRA_KEY, key)
                                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP));
                        } catch (Exception e) { Log.w(TAG, "dizi ekranı açılamadı", e); }
                    });
                    sendState = state(id, "done", L.t("Dizi ekranı TV'de açıldı", "The series screen opened on the TV"), info);
                    return;
                }
                openPage(page, title);
                sendState = state(id, "done", L.t("Bölüm TV'de açılıyor (dizi listesi de hazır)", "The episode is opening on the TV (the series list is ready too)"), info);
                return;
            }
        }
        openPage(page, title);
        sendState = state(id, "done", L.t("TV sayfayı açıyor, video yakalanınca oynayacak", "The TV is opening the page; it plays once the video is found"), null);
    }

    /** Sayfayı Zapla TV'nin kendi yakalayıcısıyla (Grabber) açar. */
    private void openPage(String page, String title) {
        ReadyActivity.allowedSend = page;
        Intent i = new Intent(this, ReadyActivity.class).setAction(ReadyActivity.ACTION_SEND)
                .putExtra("page", page).putExtra("title", title)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        main.post(() -> {
            try { startActivity(i); } catch (Exception e) { Log.w(TAG, "sayfa açılamadı", e); }
        });
    }

    private JSONObject control(JSONObject req) throws Exception {
        String action = req.optString("action", "").toLowerCase(Locale.ROOT);
        double value = req.optDouble("value", 0);
        main.post(() -> PlayerActivity.control(this, action, value));
        return new JSONObject().put("ok", true);
    }

    static Map<String, String> asMap(Object o) {
        //noinspection unchecked
        return o instanceof Map ? (Map<String, String>) o : new HashMap<>();
    }
}
