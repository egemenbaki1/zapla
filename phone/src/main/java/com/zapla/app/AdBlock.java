package com.zapla.app;

import android.net.Uri;

import java.util.HashSet;
import java.util.Locale;
import java.util.Set;

/** Reklam, açılır pencere ve takip sunucularını alan adına göre engeller. */
final class AdBlock {
    private static final Set<String> HOSTS = new HashSet<>();

    static {
        String[] list = {
                // Google reklam / ölçüm
                "doubleclick.net", "googlesyndication.com", "googleadservices.com", "adservice.google.com",
                "pagead2.googlesyndication.com", "imasdk.googleapis.com", "google-analytics.com", "googletagmanager.com",
                "googletagservices.com", "adtrafficquality.google",
                // açılır pencere / yönlendirme ağları
                "popads.net", "popcash.net", "propellerads.com", "propellerclick.com", "onclickads.net", "onclicka.com",
                "onclickalgo.com", "onclickgenius.com", "onclickmax.com", "onclickperformance.com", "adsterra.com",
                "adsterratools.com", "highperformanceformat.com", "highcpmgate.com", "highcpmrevenuegate.com",
                "profitablegatecpm.com", "profitablecpmgate.com", "effectivegatecpm.com", "effectiveratecpm.com",
                "toprevenuegate.com", "revenuecpmgate.com", "displayvertising.com", "exoclick.com", "exosrv.com",
                "exdynsrv.com", "juicyads.com", "trafficjunky.net", "trafficjunky.com", "clickadu.com", "clickaine.com",
                "hilltopads.net", "hilltopads.com", "a-ads.com", "adcash.com", "monetag.com", "mnaspm.com",
                "galaksion.com", "realsrv.com", "tsyndicate.com", "adspyglass.com", "bidgear.com", "adsco.re",
                "pushnami.com", "richpush.co", "evadav.com", "pushame.com", "pushwhy.com", "rollerads.com",
                "adskeeper.com", "adskeeper.co.uk", "mgid.com", "taboola.com", "outbrain.com", "revcontent.com",
                "zeropark.com", "admaven.com", "ad-maven.com", "admeking.com", "popmyads.com", "poptm.com",
                "popunder.net", "clickpapa.com", "adnxs.com", "criteo.com", "criteo.net", "amazon-adsystem.com",
                "adform.net", "rubiconproject.com", "pubmatic.com", "openx.net", "smartadserver.com", "yieldmo.com",
                "33across.com", "sharethrough.com", "media.net", "zedo.com", "adblade.com", "infolinks.com",
                "vidoomy.com", "aniview.com", "spotxchange.com", "springserve.com", "teads.tv", "connatix.com",
                "primis.tech", "undertone.com", "adkernel.com", "bidvertiser.com", "adxpansion.com", "plugrush.com",
                "trafficstars.com", "tsyndicate.com", "chaturbate.com", "stripchat.com", "livejasmin.com",
                "go.ad2upapp.com", "adf.ly", "shorte.st", "linkvertise.com", "ouo.io",
                // Türkiye'de sık görülen reklam / bahis yönlendirmeleri
                "admatic.com.tr", "reklamstore.com", "reklamaction.com", "medyanet.net", "adsby.bidtheatre.com",
                "betboo.com", "bets10.com", "mobilbahis.com", "youwin.com", "superbetin.com",
                // takip
                "mc.yandex.ru", "an.yandex.ru", "yandexadexchange.net", "adfox.ru", "hotjar.com", "clarity.ms",
                "connect.facebook.net", "scorecardresearch.com", "quantserve.com", "histats.com", "statcounter.com",
                "onesignal.com", "pushengage.com", "sendpulse.com", "cloudflareinsights.com"
        };
        for (String h : list) HOSTS.add(h);
    }

    private static final String[] PATHS = {"/vast/", "vast.xml", "/vast.php", "/prebid", "adsbygoogle", "/pop.js", "popunder", "/ads.js", "/adserver"};

    static boolean blockedHost(String host) {
        if (host == null) return false;
        host = host.toLowerCase(Locale.ROOT);
        while (true) {
            if (HOSTS.contains(host)) return true;
            int dot = host.indexOf('.');
            if (dot < 0 || dot == host.length() - 1) return false;
            host = host.substring(dot + 1);
            if (host.indexOf('.') < 0) return false;
        }
    }

    static boolean blocked(Uri u) {
        if (u == null) return false;
        if (blockedHost(u.getHost())) return true;
        String p = u.getPath();
        if (p == null) return false;
        p = p.toLowerCase(Locale.ROOT);
        for (String s : PATHS) if (p.contains(s)) return true;
        return false;
    }

    /**
     * Engellenen isteğe verilecek cevap. Boş cevap bazı oynatıcıları kilitliyordu:
     *  - ölçüm betikleri (gtag, ga) yerine boş işlevler: sayfa betikleri hata verip durmasın
     *  - "ads.js" yerine "reklam engeli yok" işareti: reklam engeli duvarı videoyu gizlemesin
     *  - diğerleri 404: oynatıcının "reklam yüklenemedi, videoya geç" yolu çalışsın
     */
    static android.webkit.WebResourceResponse replacement(Uri u) {
        String host = u.getHost() == null ? "" : u.getHost().toLowerCase(Locale.ROOT);
        String path = u.getPath() == null ? "" : u.getPath().toLowerCase(Locale.ROOT);
        String js = null;
        if (host.endsWith("google-analytics.com") || host.endsWith("googletagmanager.com") || host.endsWith("googletagservices.com"))
            js = "window.dataLayer=window.dataLayer||[];window.gtag=window.gtag||function(){};window.ga=window.ga||function(){};"
                    + "window.googletag=window.googletag||{cmd:{push:function(f){try{f()}catch(e){}}},pubads:function(){return{enableSingleRequest:function(){},addEventListener:function(){},refresh:function(){},setTargeting:function(){return this}}},enableServices:function(){},defineSlot:function(){return{addService:function(){return this}}},display:function(){}};";
        else if (path.endsWith("/ads.js") || path.contains("adsbygoogle"))
            js = "window.canRunAds=true;window.isAdBlockActive=false;window.adsbygoogle=window.adsbygoogle||{push:function(){},loaded:true};";
        if (js != null)
            return new android.webkit.WebResourceResponse("application/javascript", "utf-8",
                    new java.io.ByteArrayInputStream(js.getBytes(java.nio.charset.StandardCharsets.UTF_8)));
        java.util.Map<String, String> h = new java.util.HashMap<>();
        h.put("Access-Control-Allow-Origin", "*");
        return new android.webkit.WebResourceResponse("text/plain", "utf-8", 404, "Not Found", h,
                new java.io.ByteArrayInputStream(new byte[0]));
    }

    /** "www.a.b.com.tr" -> "b.com.tr": yönlendirmenin başka siteye olup olmadığını anlamak için. */
    static String site(String host) {
        if (host == null) return "";
        String[] p = host.toLowerCase(Locale.ROOT).split("\\.");
        if (p.length <= 2) return host;
        String last2 = p[p.length - 2] + "." + p[p.length - 1];
        boolean sldSuffix = p[p.length - 2].length() <= 3 && p[p.length - 1].length() == 2; // com.tr, co.uk
        return sldSuffix ? p[p.length - 3] + "." + last2 : last2;
    }

    static boolean isSearchEngine(String host) {
        String s = site(host);
        return s.startsWith("google.") || s.startsWith("bing.") || s.startsWith("yandex.") || s.equals("duckduckgo.com")
                || s.startsWith("yahoo.") || s.equals("startpage.com") || s.equals("ecosia.org");
    }
}
