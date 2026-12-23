# Zapla: açık listesi

`docs/HEDEF.md`'deki çıtalara göre. Kaynaklar: rakip incelemesi (Web Video Caster, LocalCast, 2kit, Castify, VLC, Kodi, Plex, Stremio, Infuse; 21 Aralık 2026) ve kod denetimi.

**Öncelik:** P0 ürünün amacını engelliyor · P1 en iyi rakibin gerisinde · P2 iyileştirme.

## Zaten güçlü olanlar (kodda doğrulandı)

- **Başlıkları koruyan oynatma:** Referer, User-Agent ve çerezler TV'ye taşınıyor. Rakiplerin 1 yıldızlık yorumlarının başlıca sebebi bu konu.
- **Akışı listelemeden önce yoklama:** `Probe` (çözünürlük ve bit hızı tahmini).
- **YouTube:** Akış çıkarılmıyor, resmî YouTube uygulamasına devrediliyor (Play kuralına uygun).
- **Eşleşme bir kez:** Jeton saklanıyor; her oturumda kod sorulmuyor.
- **Sıradaki bölüm:** Geri sayım kartı ve gizli tarayıcıyla bir sonraki bölümü bulma.
- **Reklam engelleme:** Yalnızca kendi tarayıcısında (Play'de izinli olan biçim).
- **Ad ayrıştırma:** Kör sette %87,3'ten %100'e çıktı (d3c89ca). **Üçüncü kör set (23 Ara, 99 başlık): kör %97,0 (96/99; bir ıska etiket hatasıydı), düzeltmeyle %100.** Kalan: gerçek kullanıcı başlıklarından (izin verilirse, anonim) dördüncü set.

## Açıklar

| # | Öncelik | Açık | Bugün | Ne yapılacak |
|---|---|---|---|---|
| 1 | P0 | **Kumanda ve TV'ye kurulum USB hata ayıklama istiyor.** Sıradan kullanıcı bu adımı yapmaz. | ADB zorunlu. | Kurulum Play'den yapılacak (ADB'ye gerek kalmaz). Kumanda için Android TV Remote v2 protokolü kullanılacak; Google TV uygulamasının yolu bu, bir kez kodla eşleşiyor. ADB yalnızca "İleri" seçeneği olacak. |
| 2 | P0 | **"Hâlâ izliyor musunuz?" koruması.** Uyuyan kullanıcıda bölümler sabaha kadar akmamalı (Plex: 2 saat). | **Yapıldı:** `Watching` (3 otomatik bölüm ya da 2 saat etkileşimsiz → sor; 10 dk yanıt yoksa oynatıcı kapanır). Ekran yalnızca oynarken açık tutuluyor (duraklat/bitti/hata/soru → TV uyuyabilir). | Etkileşimsiz 3 bölümden ya da 2 saatten sonra sıradaki bölümde sor. Cevap gelmezse dur. |
| 3 | P0 | **Mağaza sürümünde indirme yok.** Google, Web Video Caster'a Aralık 2026'da indirmeyi kısıtlattı. | Telefonda web videosu indirme yok (doğrulanacak). | Mağaza sürümü denetimi. |
| 4 | P0 | **Ölçüm:** gönderimden ilk kareye süre, 2 saatlik oturum, kopma sonrası toparlanma. | **Gönderimden ilk kareye ölçülüyor:** `scripts/olc.sh` + `docs/OLCUM.md` (emülatör, yerel ağ: ortanca 355 ms MP4, 379 ms MKV). | **Kopma sonrası toparlanma yapıldı** (`Reconnect`: 4 sn arayla 3 dk; emülatörde 20 sn kopmadan sonra aynı yerden devam). Kalan: Mi Box, internetten HLS, 2 saatlik oturum; rakiplerle aynı videoda karşılaştırma. |
| 5 | P1 | **Eşleşmeyi düzelt.** TMDB yanlış afiş bulursa ilk 5 aday ve arama kutusu; seçim bütün diziye uygulanır. | **Yapıldı:** dizi sayfasında "TMDB: ad (yıl)" satırı ve "Eşleşmeyi düzelt": ilk 6 aday (yıl, özet), "Başka adla ara…", "Hiçbiri". Seçim bütün diziye uygulanıyor, "elle seçildi" diye işaretleniyor. Emülatörde yerel TMDB benzeriyle doğrulandı (2008 → 2024, türler değişti). | **Filmler de yapıldı:** ana ekrandaki film kartında "TMDB: ad (yıl)" ve aynı düğme; seçimden sonra Filmler rafları hemen doğru türe geçiyor (emülatörde Western → Dram). İki türlü filmin bıraktığı boş raf başlığı da düzeldi. | Kalan yok. |
| 6 | P1 | **"Neden oynamadı?"** HTTP durumu, DRM, desteklenmeyen kodek, eksik başlık, ağ yalıtımı. Düz dille. | **TV tarafı yapıldı:** `Why` sınıfı (10 tür, birim testli), oynatıcı ve ön denetim düz dille; yerel cihaz yanıt vermezse anında. | **Telefon da gösteriyor** (/status `why`, `whyAdvice`). **VLC de** (ilk oynatıcının kodu taşınıyor; hiç okunamayan dosya artık sessizce kapanmıyor) ve VLC telefondan yönetiliyor (durum, oynat/duraklat, sarma). Kalan: telefon arayüzü gerçek telefonda görülecek. |
| 7 | P1 | **Altyazı:** gömülü MKV izleri, siyah kutusuz kenarlıklı stil, zaman kaydırma, dizi başına dil hatırlama. | Sayfa altyazıları, boyut/konum ve gecikme (ayrı dosyada) var; dizi başına dil hatırlanıyor (#8). Kutusuz kenarlıklı stil varsayılan; telefondan beyaz kenarlıklı / koyu kutulu / sarı kenarlıklı seçilir. Kalan: gömülü izlerde gecikme. | Oynatıcı ayarları. |
| 8 | P1 | **Ses izi tercihi dizi başına hatırlansın.** | **Yapıldı:** `TrackPrefs` ses ve altyazı dilini dizi anahtarına göre saklıyor (telefon ve TV menüsü); Türkçe seste Türkçe altyazı kendiliğinden açılmıyor. Emülatörde 3 senaryo doğrulandı. | |
| 9 | P1 | **İzlendi eşiği** (%90 ya da jenerik), **devam koşulu** (1 dakikadan fazla izlenmiş ve %95'ten az). | **Yapıldı:** `History.finished`: %90 ya da (20 dk ve üstü videoda) son 3 dk; kayıt 1 dk sonra başlar. Eski kural 4 dk'lık klibi 1. dakikada "izlendi" sayıyordu. Birim testli, emülatörde devam doğrulandı. | |
| 10 | P1 | **Katalog düzeni Infuse seviyesinde:** dizi başına tek "Devam" kartı (sıradaki bölümü gösterir), "Telefondan yeni gelenler", eşleşmeyenler için düzeltme çağrısı. | **Dizi başına tek Devam kartı yapıldı** (`UpNext`): yarım bölüm ya da bitince sıradaki, son izlenme sırasına göre; Ana Sayfa'daki ayrı "Sıradaki bölümler" rafı kalktı. Emülatörde 1. bölüm bitince 2. bölüm rafın başına geldi. | Kalan: "Telefondan yeni gelenler" rafı; eşleşmeyenler için düzeltme çağrısı. |
| 11 | P1 | **Android 17 yerel ağ izni.** Hedef 37 olunca `ACCESS_LOCAL_NETWORK` ve açıklama ekranı gerekecek. | Hedef 36. | **Hazır:** iki uygulama da `ACCESS_LOCAL_NETWORK` bildiriyor; `LocalNet` izni yalnızca hedef 37 + Android 17'de istiyor (telefon TV'yi aramadan önce, TV açılışta), izin gelince telefon aramayı yeniden başlatıyor. Hedef 36'da sistem izni INTERNET ile kendisi veriyor; bugün davranış aynı. Kaynak: developer.android.com/privacy-and-security/local-network-permission. Kalan: hedef 37'ye geçince Android 17 cihazda reddetme senaryosu (açıklama ekranı). |
| 12 | P2 | **Google TV "İzlemeye devam".** | **TvProvider Watch Next yayımlanıyor** (WatchNextSync, ArtProvider; emülatörde Sedir rafında doğrulandı). | Kalan: Play'e çıkınca Engage SDK (yeni Google TV sürümleri onu da okuyor); Google TV ana ekranında görünürlük gerçek cihazda denetlenecek. |
| 13 | P2 | **OpenSubtitles karma eşleşme, otomatik senkron.** | Yok. | |
| 14 | P2 | **Geçmişi dışa ve içe aktarma** (yeniden kurulumda kaybolmasın). | **Denetlendi ve kapatıldı:** `Backup` geri yükleyebiliyor ama hiçbir yerde yedek almıyordu; dosya da uygulamayla birlikte siliniyordu. Şimdi telefon her TV'nin kitaplığını saklıyor (`GET /backup`), boş TV'ye "Kitaplığın bu TV'ye gelsin mi?" diye öneriyor (`POST /restore`, girdi girdi birleştirme). Ses ve altyazı dili (`track_prefs`) ve dil seçimi de yedekte. Emülatörde TV ucu doğrulandı (9 → 10 kayıt; 400 ve 401). | Kalan: telefondaki öneri penceresini gerçek telefonda denemek. |
| 15 | P2 | **Geliştirici doğrulaması (Eylül 2026'dan beri).** GitHub APK'ları için de kayıtlı kimlik gerekiyor. | Hesap yok. | Kullanıcının hesabı açılınca. |
