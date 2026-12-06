package com.zapla.app;

import android.content.Context;
import android.content.SharedPreferences;
import android.net.nsd.NsdManager;
import android.net.nsd.NsdServiceInfo;
import android.net.wifi.WifiManager;
import android.os.Handler;
import android.os.Looper;

import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Ağdaki TV'yi bulur ve ona komut gönderir. */
final class Tv {
    interface Listener { void onTvChanged(String name, String host); void onPairingRequired(); }

    static final int PORT = 8686;
    private final Context ctx;
    private final SharedPreferences prefs;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final ExecutorService io = Executors.newFixedThreadPool(3);
    private final Listener listener;
    private NsdManager nsd;
    private NsdManager.DiscoveryListener discovery;
    private WifiManager.MulticastLock lock;
    volatile String host, name;

    Tv(Context c, Listener l) {
        ctx = c.getApplicationContext();
        prefs = c.getSharedPreferences("tv", Context.MODE_PRIVATE);
        listener = l;
        host = prefs.getString("host", null);
        name = prefs.getString("name", null);
    }

    boolean connected() { return host != null; }

    /** The last TV that answered, even when it is not answering now. */
    String lastHost() { return prefs.getString("host", null); }

    void start() {
        // Kayıtlı TV hâlâ cevap veriyor mu?
        if (host != null) {
            final String h = host;
            io.execute(() -> {
                try { request("GET", h, "/info", null, 2500); notifyTv(name, h); }
                catch (Exception e) { if (h.equals(host)) { host = null; notifyTv(null, null); } }
            });
        }
        discover();
    }

    void stop() {
        try { if (nsd != null && discovery != null) nsd.stopServiceDiscovery(discovery); } catch (Exception ignored) { }
        discovery = null;
        try { if (lock != null && lock.isHeld()) lock.release(); } catch (Exception ignored) { }
    }

    void setManual(String ip) { setManual(ip, false); }

    /** Looks for a player at this address; quiet = no toast when nothing answers (background retries). */
    void setManual(String ip, boolean quiet) {
        io.execute(() -> {
            try {
                JSONObject info = request("GET", ip, "/info", null, 3000);
                save(info.optString("name", "TV"), ip);
            } catch (Exception e) {
                if (quiet) return;
                main.post(() -> android.widget.Toast.makeText(ctx, L.s(R.string.tv_not_found_at, Look.BRAND, ip), android.widget.Toast.LENGTH_LONG).show());
            }
        });
    }

    private void discover() {
        try {
            WifiManager wm = (WifiManager) ctx.getSystemService(Context.WIFI_SERVICE);
            lock = wm.createMulticastLock("zapla");
            lock.setReferenceCounted(false);
            lock.acquire();
            nsd = (NsdManager) ctx.getSystemService(Context.NSD_SERVICE);
            discovery = new NsdManager.DiscoveryListener() {
                @Override public void onDiscoveryStarted(String t) { }
                @Override public void onDiscoveryStopped(String t) { }
                @Override public void onStartDiscoveryFailed(String t, int e) { }
                @Override public void onStopDiscoveryFailed(String t, int e) { }
                @Override public void onServiceLost(NsdServiceInfo s) { }
                @Override public void onServiceFound(NsdServiceInfo s) {
                    try {
                        //noinspection deprecation
                        nsd.resolveService(s, new NsdManager.ResolveListener() {
                            @Override public void onResolveFailed(NsdServiceInfo i, int e) { }
                            @Override public void onServiceResolved(NsdServiceInfo i) {
                                if (i.getHost() != null) save(i.getServiceName(), i.getHost().getHostAddress());
                            }
                        });
                    } catch (Exception ignored) { }
                }
            };
            nsd.discoverServices("_zapla._tcp.", NsdManager.PROTOCOL_DNS_SD, discovery);
        } catch (Exception ignored) { }
    }

    private void save(String n, String h) {
        host = h;
        name = n;
        prefs.edit().putString("host", h).putString("name", n).apply();
        notifyTv(n, h);
    }

    private void notifyTv(String n, String h) { main.post(() -> listener.onTvChanged(n, h)); }

    // ------------------------------------------------------------------ komutlar
    interface Result { void done(JSONObject res, Exception err); }

    void post(String path, JSONObject body, Result r) {
        final String h = host;
        io.execute(() -> {
            JSONObject res = null;
            Exception err = null;
            try {
                if (h == null) throw new IllegalStateException(L.s(R.string.tv_not_found));
                res = request("POST", h, path, body, 6000);
            } catch (Exception e) { err = e; }
            final JSONObject fr = res; final Exception fe = err;
            if (fe instanceof PairingRequired) main.post(listener::onPairingRequired);
            if (r != null) main.post(() -> r.done(fr, fe));
        });
    }

    /** Ham veri gönderir (ör. arka plan fotoğrafı). */
    void postBytes(String path, byte[] data, String type, Result r) {
        final String h = host;
        io.execute(() -> {
            JSONObject res = null; Exception err = null;
            HttpURLConnection c = null;
            try {
                if (h == null) throw new IllegalStateException(L.s(R.string.tv_not_found));
                c = (HttpURLConnection) new URL("http://" + h + ":" + PORT + path).openConnection();
                c.setConnectTimeout(6000);
                c.setReadTimeout(20000);
                c.setRequestMethod("POST");
                c.setDoOutput(true);
                c.setRequestProperty("Content-Type", type);
                String tok = prefs.getString("token", "");
                auth(c, tok);
                c.setFixedLengthStreamingMode(data.length);
                try (OutputStream o = c.getOutputStream()) { o.write(data); }
                if (c.getResponseCode() == 401) throw new PairingRequired();
                try (InputStream in = c.getInputStream()) {
                    ByteArrayOutputStream out = new ByteArrayOutputStream();
                    byte[] buf = new byte[4096];
                    int n;
                    while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
                    res = new JSONObject(out.toString("UTF-8"));
                }
            } catch (Exception e) { err = e; }
            finally { if (c != null) c.disconnect(); }
            final JSONObject fr = res; final Exception fe = err;
            if (fe instanceof PairingRequired) main.post(listener::onPairingRequired);
            main.post(() -> r.done(fr, fe));
        });
    }

    /** Streams a file from disk (e.g. a .sedirtema theme up to 30 MB) without loading it into memory. */
    void postFile(String path, File file, String type, Result r) {
        final String h = host;
        io.execute(() -> {
            JSONObject res = null; Exception err = null;
            HttpURLConnection c = null;
            try {
                if (h == null) throw new IllegalStateException(L.s(R.string.tv_not_found));
                c = (HttpURLConnection) new URL("http://" + h + ":" + PORT + path).openConnection();
                c.setConnectTimeout(6000);
                c.setReadTimeout(35000);
                c.setRequestMethod("POST");
                c.setDoOutput(true);
                c.setRequestProperty("Content-Type", type);
                auth(c, prefs.getString("token", ""));
                c.setFixedLengthStreamingMode(file.length());
                byte[] buf = new byte[16384];
                try (FileInputStream fi = new FileInputStream(file); OutputStream o = c.getOutputStream()) {
                    int n;
                    while ((n = fi.read(buf)) > 0) o.write(buf, 0, n);
                }
                int status = c.getResponseCode();
                if (status == 401) throw new PairingRequired();
                InputStream stream = status >= 400 ? c.getErrorStream() : c.getInputStream();
                String body = "";
                if (stream != null) {
                    try (InputStream in = stream) {
                        ByteArrayOutputStream out = new ByteArrayOutputStream();
                        int n;
                        while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
                        body = out.toString("UTF-8");
                    }
                }
                res = body.isEmpty() ? new JSONObject() : new JSONObject(body);
                if (status >= 400 || !res.optBoolean("ok", true)) {
                    throw new ServerError(res.optString("error", "HTTP " + status));
                }
            } catch (Exception e) { err = e; }
            finally { if (c != null) c.disconnect(); }
            final JSONObject fr = res; final Exception fe = err;
            if (fe instanceof PairingRequired) main.post(listener::onPairingRequired);
            main.post(() -> r.done(fr, fe));
        });
    }

    /** TV ekranında kod gösterilmesini ister. */
    void pairStart(Result r) { get("/pair/start", r); }

    /** Kodu doğrular; başarılıysa belirteci saklar. */
    void pairConfirm(String pin, Result r) {
        try {
            post("/pair/confirm", new JSONObject().put("pin", pin), (res, err) -> {
                if (res != null && res.optBoolean("ok")) prefs.edit().putString("token", res.optString("token")).apply();
                r.done(res, err);
            });
        } catch (Exception e) { r.done(null, e); }
    }

    void get(String path, Result r) {
        final String h = host;
        io.execute(() -> {
            JSONObject res = null; Exception err = null;
            try {
                if (h == null) throw new IllegalStateException(L.s(R.string.tv_not_found));
                res = request("GET", h, path, null, 4000);
            } catch (Exception e) { err = e; }
            final JSONObject fr = res; final Exception fe = err;
            if (fe instanceof PairingRequired) main.post(listener::onPairingRequired);
            main.post(() -> r.done(fr, fe));
        });
    }

    void status(Result r) {
        final String h = host;
        if (h == null) return;
        io.execute(() -> {
            JSONObject res = null; Exception err = null;
            try { res = request("GET", h, "/status", null, 2500); } catch (Exception e) { err = e; }
            final JSONObject fr = res; final Exception fe = err;
            if (fe instanceof PairingRequired) main.post(listener::onPairingRequired);
            main.post(() -> r.done(fr, fe));
        });
    }

    /** TV bu telefonu henüz tanımıyor: eşleştirme kodu gerekli. */
    static final class PairingRequired extends Exception { }

    /** TV veya Sedir isteği reddetti (ör. geçersiz tema alanı). */
    static final class ServerError extends Exception {
        ServerError(String message) { super(message); }
    }

    /** Sends the pairing token. Older players read it from X-Sedir-Token or X-Egemen-Token, so all three go out. */
    private static void auth(HttpURLConnection c, String tok) {
        if (tok == null || tok.isEmpty()) return;
        c.setRequestProperty("X-Zapla-Token", tok);
        c.setRequestProperty("X-Sedir-Token", tok);
        c.setRequestProperty("X-Egemen-Token", tok);
    }

    private JSONObject request(String method, String host, String path, JSONObject body, int timeout) throws Exception {
        HttpURLConnection c = (HttpURLConnection) new URL("http://" + host + ":" + PORT + path).openConnection();
        c.setConnectTimeout(timeout);
        c.setReadTimeout(timeout);
        c.setRequestMethod(method);
        String tok = prefs.getString("token", "");
        auth(c, tok);
        if (body != null) {
            byte[] b = body.toString().getBytes(StandardCharsets.UTF_8);
            c.setDoOutput(true);
            c.setRequestProperty("Content-Type", "application/json; charset=utf-8");
            c.setFixedLengthStreamingMode(b.length);
            try (OutputStream o = c.getOutputStream()) { o.write(b); }
        }
        if (c.getResponseCode() == 401) { c.disconnect(); throw new PairingRequired(); }
        try (InputStream in = c.getInputStream()) {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buf = new byte[4096];
            int n;
            while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
            return new JSONObject(out.toString("UTF-8"));
        } finally {
            c.disconnect();
        }
    }
}
