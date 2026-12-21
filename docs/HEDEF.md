# Zapla: hedef ve çıtalar

Kabul tarihi 21 Aralık 2026. Bu belge her geliştirme turunun ölçütüdür. Değerler her turda güncellenir (bkz. `docs/OLCUM.md`).

## Amaç

Telefonda bulunan her videoyu tek dokunuşla TV'de oynatmak. Gönderilenler TV'de kendiliğinden düzenli bir kataloğa dönüşür: dizi, sezon, bölüm, film. Kullanıcı nerede kaldığını hiç düşünmez.

## Çalışma mantığı

"Bul, gönder, izle, devam et."
- Telefonun işi bulmak ve göndermek.
- TV'nin işi kusursuz oynatmak ve hatırlamak.
- Her adımda en az dokunuş.

## İki temel kural

1. Sıradan kullanıcı geliştirici ayarı açmaz.
   - Gönderme, oynatma ve katalog USB hata ayıklama ya da API anahtarı gerektirmez.
   - TMDB için uygulama kendi anahtarıyla gelir.
   - ADB isteyen kumanda ve kurulum "İleri" diye ayrılır.
2. Yasal kullanım. Ürün, örnekler ve tanıtım korsan içeriğe yaslanmaz. Örnekler açık lisanslı medyadır.

## Rakipler

| Boyut | En iyisi | Hedef |
|---|---|---|
| Sayfadan bulup gönderme | Web Video Caster | Daha yüksek bulma oranı, reklamsız, daha az adım |
| Biçim desteği | VLC, Kodi | ExoPlayer + libVLC: her biçim, altyazı, ses izi |
| Katalog tasarımı | Infuse, Plex | Infuse düzeninde katalog, Android TV'de |
| Kaldığın yer, sıradaki bölüm | Stremio, Trakt | Kendiliğinden, hesapsız |
| Nerede izlenir | JustWatch | Dizi sayfasında hazır |

## Ölçülebilir çıtalar

| Ölçü | Çıta |
|---|---|
| Bulup gönderme | ≤ 3 dokunuş |
| Gönderimden ilk kareye (ev ağı) | < 2 sn |
| Bulma başarısı (yasal test site seti) | Her sürümde ölçülür, artar |
| Ad ayrıştırma doğruluğu (test seti) | ≥ %98 |
| Devam noktası | ± 2 sn |
| İlk eşleşme | < 30 sn, sonra kendiliğinden yeniden bağlanma |
| Kumanda gecikmesi | < 100 ms |
| Zapla TV çökme yaşanmayan oturum | ≥ %99,9, ANR 0 |

## Kusursuz olması gereken akışlar

1. İlk kurulum ve eşleşme.
2. Sayfadan gönderme.
3. Telefondaki videoyu gönderme.
4. Oynatma: ileri/geri sarma, altyazı, ses izi.
5. Sıradaki bölüm.
6. Katalogdan devam.
7. Bağlantı kopunca toparlanma.

## Test düzeni

- **Ayrıştırıcı:** Gerçek dosya adı ve adres setiyle doğruluk ölçümü (`tv/src/test`).
- **Biçim matrisi:** HLS, DASH, MP4, MKV ve SRT/VTT/ASS altyazılar.
- **Telefon matrisi:** Android 8'den 15'e kadar sürümler.
- **Ağ testleri:** Yavaş Wi-Fi ve kopma.
- **Uzun oynatma:** 2 saat kesintisiz.
- **Zapla TV:** Otomatik kumanda gezintisi ve Geri tuşu.

## Döngü

1. Ölç.
2. Rakiple karşılaştır.
3. En büyük açığı kapat.
4. Gerçek cihazda doğrula.
5. GitHub'a gönder.
6. Tekrarla.
