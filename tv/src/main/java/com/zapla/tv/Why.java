package com.zapla.tv;

import androidx.media3.common.PlaybackException;

/**
 * "Why didn't it play?" in plain words: what happened, and the one thing to try. The technical code stays as a
 * small last line, for support. Pure logic (codes in, words out) so it is unit tested.
 */
final class Why {
    private Why() { }

    enum Kind { DENIED, GONE, SERVER, NO_NETWORK, PHONE_UNREACHABLE, DRM, DECODER, BROKEN, LIVE_BEHIND, OTHER }

    /** The kind of failure from the player's code, the HTTP status when there was one, and the video's host. */
    static Kind classify(int code, int http, String host) {
        if (code >= 6000 && code < 7000) return Kind.DRM;
        if (code == PlaybackException.ERROR_CODE_BEHIND_LIVE_WINDOW) return Kind.LIVE_BEHIND;
        if (code == PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS || http > 0) {
            if (http == 401 || http == 403 || http == 451) return Kind.DENIED;
            if (http == 404 || http == 410) return Kind.GONE;
            if (http >= 500) return Kind.SERVER;
            if (http > 0) return Kind.DENIED;
        }
        if (code == PlaybackException.ERROR_CODE_IO_NO_PERMISSION || code == PlaybackException.ERROR_CODE_IO_CLEARTEXT_NOT_PERMITTED) return Kind.DENIED;
        if (code == PlaybackException.ERROR_CODE_IO_FILE_NOT_FOUND) return Kind.GONE;
        if (code == PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED || code == PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT)
            return isLocal(host) ? Kind.PHONE_UNREACHABLE : Kind.NO_NETWORK;
        if (code >= 4000 && code < 5000) return Kind.DECODER;
        if (code >= 3000 && code < 4000) return Kind.BROKEN;
        return Kind.OTHER;
    }

    /** A phone or computer on the home network (it serves its own files to the TV). */
    static boolean isLocal(String host) {
        if (host == null) return false;
        return host.startsWith("192.168.") || host.startsWith("10.") || host.matches("172\\.(1[6-9]|2\\d|3[01])\\..*")
                || host.endsWith(".local") || host.equals("localhost") || host.startsWith("127.");
    }

    /** Title line. */
    static String title(Kind k) {
        switch (k) {
            case DENIED: return L.t("Site videoyu TV'ye vermedi", "The site wouldn't give the video to the TV");
            case GONE: return L.t("Video artık bu adreste yok", "The video is no longer at this address");
            case SERVER: return L.t("Sitenin sunucusu yanıt vermiyor", "The site's server isn't answering");
            case NO_NETWORK: return L.t("TV siteye ulaşamadı", "The TV couldn't reach the site");
            case PHONE_UNREACHABLE: return L.t("TV telefona ulaşamadı", "The TV couldn't reach your phone");
            case DRM: return L.t("Bu video kopya korumalı", "This video is copy-protected");
            case DECODER: return L.t("Bu TV bu video biçimini çözemiyor", "This TV can't decode this video format");
            case BROKEN: return L.t("Video dosyası okunamadı", "The video file couldn't be read");
            case LIVE_BEHIND: return L.t("Canlı yayın ileri gitti", "The live stream moved on");
            default: return L.t("Video oynatılamadı", "Couldn't play the video");
        }
    }

    /** What it means and what to try, in one or two sentences. */
    static String advice(Kind k) {
        switch (k) {
            case DENIED: return L.t("Bağlantının süresi dolmuş olabilir ya da site videoyu yalnızca kendi sayfasında açıyor. Telefonda videoyu yeniden başlatıp tekrar gönderin.",
                    "The link may have expired, or the site only plays it on its own page. Start the video again on your phone and send it again.");
            case GONE: return L.t("Site videoyu kaldırmış ya da adresini değiştirmiş. Telefonda sayfayı yenileyip yeniden gönderin.",
                    "The site removed the video or changed its address. Reload the page on your phone and send it again.");
            case SERVER: return L.t("Sorun sitede. Birkaç dakika sonra deneyin ya da başka bir kaynak seçin.",
                    "The problem is on the site's side. Try again in a few minutes, or pick another source.");
            case NO_NETWORK: return L.t("TV'nin internet bağlantısını denetleyin. Telefonda VPN açıksa site TV'ye kapalı olabilir.",
                    "Check the TV's internet connection. If a VPN is on on your phone, the site may be closed to the TV.");
            case PHONE_UNREACHABLE: return L.t("Telefon ile TV aynı Wi-Fi ağında olmalı ve telefon ekranı açık kalmalı. Konuk ağı ve misafir modu cihazları birbirinden ayırır.",
                    "The phone and TV must be on the same Wi-Fi, with the phone's screen on. Guest networks keep devices apart.");
            case DRM: return L.t("Netflix ve benzeri hizmetler videolarını yalnızca kendi uygulamalarında oynatır. Bu videoyu o uygulamada açın.",
                    "Netflix and similar services only play their videos in their own app. Open it there.");
            case DECODER: return L.t("Telefonda daha düşük bir kalite seçin (ör. 1080p yerine 720p) ya da başka bir kaynak deneyin.",
                    "Pick a lower quality on your phone (720p instead of 1080p, say) or try another source.");
            case BROKEN: return L.t("Dosya bozuk ya da tanınmayan bir biçimde. Telefonda başka bir kaynak seçin.",
                    "The file is damaged or in a format Zapla doesn't know. Pick another source on your phone.");
            case LIVE_BEHIND: return L.t("Yayını yeniden gönderin; en güncel andan başlar.", "Send the stream again; it starts from now.");
            default: return L.t("Telefonda başka bir video kaynağı seçmeyi deneyin.", "Try another video source on your phone.");
        }
    }

    /** The HTTP status hidden in the cause chain, or 0. */
    static int httpStatus(Throwable t) {
        for (int i = 0; t != null && i < 6; i++, t = t.getCause())
            if (t instanceof androidx.media3.datasource.HttpDataSource.InvalidResponseCodeException)
                return ((androidx.media3.datasource.HttpDataSource.InvalidResponseCodeException) t).responseCode;
        return 0;
    }
}
