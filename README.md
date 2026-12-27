# Zapla

**1.1 beta** · Phone alarm sharing and ARM32 + ARM64 TV playback. [Changes](CHANGELOG.md) · [Distribution](docs/RELEASE.md)

**Send any video from your phone to your Android TV, and keep everything you sent in a tidy catalog.**
A free, open-source (GPL-3.0) alternative to Web Video Caster. No account, no ads, no tracking.

*Türkçe: [aşağıda](#türkçe).*

| | |
|---|---|
| **Zapla** (phone) | Browser that finds the video on a page and sends it to the TV, with ads blocked. Plays videos stored on the phone. Full remote control with keyboard. |
| **Zapla TV** (TV) | Player (ExoPlayer, with libVLC as a fallback for any format), resume where you left off, audio tracks and subtitles, and the **catalog**. |

## The catalog

Every video you send is sorted on the TV by itself:

- **Series**: grouped by show, season and episode (`S02E05`, `2x05`, `5. Sezon 164. Bölüm`, `/dizi-2-sezon-5-bolum`...). The next unwatched episode is one click away.
- **Films**: by name and year.
- **Other**: everything else.

Posters, genres and summaries come from [TMDB](https://www.themoviedb.org) by themselves; only the series or film name is sent, and you can turn it off in Zapla on the phone (Settings › Catalog). Release builds carry Zapla's own key, read at build time from `tmdb.key` in `local.properties` or the `TMDB_KEY` environment variable and never committed; a build without one asks for the user's own key.

## With Sedir Launcher

[Sedir Launcher](https://github.com/egemenbaki1/sedir) is the TV home screen from the same author. With both installed, Sedir shows Zapla's *continue watching* shelf and catalog on the home screen and opens videos in Zapla TV. Each works fully on its own.

## Install

1. Download `Zapla.apk` (phone) and `Zapla-TV.apk` (TV) from [Releases](../../releases/latest).
2. Install Zapla on the phone. To put Zapla TV on the TV from the phone: on the TV turn on *Settings › Device Preferences › Developer options › USB debugging*, then in Zapla open *Settings › Install on TV*.
3. Open Zapla TV once, send a video from the phone and enter the 4-digit code shown on the TV.

**Remote control:** the remote keys go through the TV's own network debugging; accept *Allow USB debugging?* on the TV once with *Always allow*. For accented letters turn on *Settings › Accessibility › Zapla TV keyboard* on the TV.

## Build

```sh
./gradlew :phone:assembleRelease :tv:assembleRelease
./gradlew :tv:testDebugUnitTest
```

Release signing reads `keystore.properties` (never committed) or the `SEDIR_STORE_FILE`, `SEDIR_STORE_PASSWORD`, `SEDIR_KEY_ALIAS`, `SEDIR_KEY_PASSWORD` environment variables; Zapla and Sedir Launcher must be signed with the same key to share the shelf. The phone ↔ TV protocol is in [docs/PROTOCOL.md](docs/PROTOCOL.md).

Only play content you have the right to watch. Zapla does not host, index or link to any content.

---

## Türkçe

**Telefondaki her videoyu Android TV'ye gönderir, gönderdiklerinizi TV'de düzenli bir katalogda tutar.**
Web Video Caster'ın ücretsiz, açık kaynak (GPL-3.0) alternatifi. Hesap yok, reklam yok, takip yok.

- **Zapla (telefon):** Sayfadaki videoyu bulup TV'ye gönderen, reklam engelleyen tarayıcı; telefondaki videolar; klavyeli tam kumanda.
- **Zapla TV:** Oynatıcı (her biçim için yedek libVLC), kaldığın yerden devam, ses ve altyazı seçimi, **katalog**.
- **Katalog:** Gönderilen her video kendiliğinden **Diziler** (dizi, sezon, bölüm), **Filmler** (ad, yıl) ve **Diğer** olarak ayrılır. Afiş, tür ve özet TMDB'den kendiliğinden gelir; TMDB'ye yalnızca dizi/film adı gider, telefondaki Ayarlar › Katalog'dan kapatılabilir.
- **Sedir Launcher ile:** İkisi birlikte kuruluysa Sedir ana ekranı Zapla'nın "izlemeye devam et" rafını ve kataloğunu gösterir. Biri yoksa diğeri tek başına eksiksiz çalışır.

Kurulum: [Sürümler](../../releases/latest) sayfasından `Zapla.apk` (telefon) ve `Zapla-TV.apk` (TV) dosyalarını indirin. TV'ye telefondan kurmak için TV'de *USB hata ayıklama*yı açıp Zapla'da *Ayarlar › TV'ye kur*'u kullanın.

Yalnızca izleme hakkınız olan içerikleri oynatın. Zapla hiçbir içeriği barındırmaz, dizinlemez ya da bağlantı vermez.

This product uses the TMDB API but is not endorsed or certified by TMDB.
