# Google Play'e hazırlık

Henüz Play hesabı yok. Bu belge, hesap açıldığı gün iki uygulamanın da gönderilebilmesi için gerekenleri ve verilecek yanıtları toplar. İki ayrı mağaza kaydı vardır: `com.zapla.app` (telefon) ve `com.zapla.tv` (TV).

## Mağaza derlemesi

`store` derleme türü (`:tv:bundleStore`, `:phone:bundleStore`) ADB yollarını çıkarır; ayrıntı RELEASE.md'de. Play'e yalnızca bu derleme yüklenir.
- TV'de kumanda tuşları kendi ADB'si üzerinden gitmez; telefon TV'nin kendi kumanda servisiyle eşleşir.
- Yazı yalnızca erişilebilirlik yardımcısıyla gider.
- Telefonda ADB ile TV'ye kurulum yok.

Not: Kumandanın TV'nin kumanda servisiyle eşleşmesi gerçek bir Google TV'de henüz denenmedi. Mağaza sürümünde kumanda tuşları yalnızca bu yoldan çalıştığı için, yüklemeden önce bu deneme şart.

## Mağaza metinleri

`fastlane/<uygulama>/metadata/android/<dil>/` altında, fastlane `supply` düzeninde:
- `title.txt` (≤ 30), `short_description.txt` (≤ 80), `full_description.txt` (≤ 4000);
- `changelogs/<versionCode>.txt` (≤ 500).

Diller: tr-TR ve en-US. Sınırları `StoreListingTest` (tv birim testleri) denetler.

Metinde yalnızca kodda olan ve denenmiş özellikler yazılır. Kumandanın Google TV kumanda servisiyle eşleşmesi gerçek bir TV'de denenene kadar metne girmez.

## Görseller (henüz yok)

| Dosya | Boyut | Uygulama |
|---|---|---|
| `images/icon.png` | 512×512 PNG | ikisi |
| `images/featureGraphic.png` | 1024×500 | ikisi |
| `images/tvBanner.png` | 1280×720 | TV |
| `images/tvScreenshots/` | 1920×1080, en az 1 | TV |
| `images/phoneScreenshots/` | en az 2, 9:16 | telefon |

Ekran görüntüleri yalnızca açık lisanslı örnek medyayla alınır (HEDEF.md, kural 2). Test kayıtları (127.0.0.1, bozuk adlar) görünmemeli.

## Veri güvenliği formu

Gizlilik politikasıyla aynı yanıtlar:
- **Veri toplanıyor mu?** Hayır. Uygulamanın sunucusu yok, geliştiriciye hiçbir veri gönderilmiyor.
- **Veri paylaşılıyor mu?** Hayır.
  - TMDB ve JustWatch isteklerinde yalnızca başlık ve yıl gider, kullanıcı kimliği gitmez.
  - Bu istekler doğrudan cihazdan yapılır. Play'in tanımına göre "toplama" sayılmaz; bu, formda açıklama olarak yazılır.
- **Aktarım şifreli mi?** TMDB ve JustWatch istekleri HTTPS. Telefon ile TV arasındaki trafik ev ağında kalır. TV eşleşme anahtarı olmayan isteği kabul etmez, ama bu trafik şifreli değil; formda "şifrelenmiyor" seçilir.
- **Silme isteği:** Hesap yok. Uygulama verisi Ayarlar'dan ya da uygulama kaldırılarak silinir.

## Özel izin beyanları

| İzin / servis | Uygulama | Neden | Play'de gereken |
|---|---|---|---|
| Erişilebilirlik servisi | TV | İsteğe bağlı "telefondan yaz": odaktaki metin kutusuna telefondan gelen yazıyı ekler. Parola alanlarını atlar. | Uygulama içi açık onay ekranı (Bağlan altında var), Play Console erişilebilirlik beyanı ve kısa video. |
| `SYSTEM_ALERT_WINDOW` | TV | Başka uygulama açıkken gelen gönderimde oynatıcıyı açmak (Android arka plandan açmaya yalnızca bu izinle izin veriyor); telefondan gelen bildirimi üstte göstermek. | Play'de beyan formu yok; açıklama mağaza metnine yazılabilir. |
| Ön plan servisi `connectedDevice` | ikisi | TV: gönderimleri dinleyen yayın alıcısı. Telefon: TV bağlantısını oynatma sürerken açık tutmak. | Play Console ön plan servisi beyanı ve kısa video. |
| `WRITE_EPG_DATA` | TV | Google TV "İzlemeye devam" satırı (Watch Next). | Beyan gerekmez. |
| `ACCESS_LOCAL_NETWORK` | ikisi | Ev ağında TV'yi bulmak (Android 17, hedef 37). | Uygulama içi açıklama hazır (ACIKLAR #11). |

## Diğer formlar

- **İçerik derecelendirmesi:** Yardımcı program; kullanıcıya ait içeriği oynatır, uygulamanın kendi içeriği yok.
- **Hedef kitle:** 13 yaş üstü.
- **Reklam:** Yok.
- **Uygulama erişimi:** Giriş gerekmez. İncelemeci için iki cihazın eşleşme adımları yazılır.
- **Geliştirici doğrulaması:** Hesap açılınca (ACIKLAR #15).
