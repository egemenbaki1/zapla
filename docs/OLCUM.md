# Zapla ölçümleri

## Gönderimden ilk kareye

Telefonun `/play` isteği TV'ye ulaştığı andan ilk görüntünün ekrana çizildiği ana kadar geçen süre
(`PlayerActivity.firstFrameMs`, `/status` içinde `firstFrameMs`). Ölçüm: `scripts/olc.sh <adb-seri> <video-adresi> [tekrar]`
(`ZAPLA_TOKEN` ortam değişkeninde; betik onu hiçbir yere yazmaz).

| Tarih | Cihaz | Kaynak | Tekrar | Ortanca | En kötü |
|---|---|---|---|---|---|
| 23 Ara 2026 | Emülatör, Google TV 16 (x86_64) | Yerel ağ, MP4 H.264 720p | 5 | 355 ms | 618 ms (ilk açılış) |
| 23 Ara 2026 | Emülatör, Google TV 16 (x86_64) | Yerel ağ, MKV (2 ses + 2 SRT) | 5 | 379 ms | 402 ms |

## Ağ kopması sonrası toparlanma

Video oynarken sunucu kapatıldı, ileri sarıldı (yeni veri gereksin diye), 20 sn sonra sunucu geri açıldı
(emülatör, yerel ağ, 4 dk MP4).

| Sürüm | Kopukken | Sunucu dönünce |
|---|---|---|
| Önce (2070fd0) | ~12 sn sonra `ERROR_CODE_IO_NETWORK_CONNECTION_FAILED`, hata ekranı | Toparlanmadı; telefondan yeniden göndermek gerekti |
| Sonra (`Reconnect`) | "Bağlantı koptu · yeniden bağlanılıyor…", `/status` buffering + reconnecting | 5 sn içinde aynı yerden (170 sn) kendiliğinden devam |

Ölçülmesi gerekenler: Mi Box (gerçek cihaz, 4K TV), internetten HLS, 2 saatlik oturum.
Rakipler bu sayıyı yayımlamıyor; Web Video Caster ve LocalCast'te elle ölçülecek.

## Ad ayrıştırma, dördüncü kör set (23 Ara 2026)

`tv/src/test/resources/basliklar-kor4.tsv`, 90 başlık; ayrıştırıcının koduna bakılmadan yazıldı.

| Ölçüm | Sonuç |
|---|---|
| Kör | 78/90 = %86,7 |
| Etiket düzeltmesiyle (2 satır) | 80/90 = %88,9 |
| Düzeltmeden sonra | 90/90 = %100 |

Diğer setler de %100: kör 1 150/150, kör 2 150/150, kör 3 99/99, ayarlı set 126/126.

Düzeltilen ıskalar:
- Etiketli yayın başlığında anime biçimi "Ad - 05" (dosya uzantısı olmadan).
- "S2 B48" ve "S2 Ep12".
- "Ad - E03".
- `/season/4/episode/8` adresi.
- "Watch" ve "Player" gibi genel başlıklarda ad artık adresten alınıyor.
- "Bölüm 5 Canlı Yayın" artık dizi sayılmıyor.

Kör sonuç, yeni biçimlerin hâlâ kaçabildiğini gösteriyor. Asıl ölçü gerçek kullanıcı başlıkları olacak.

