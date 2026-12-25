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

## Ad ayrıştırma, beşinci kör set (25 Ara 2026)

`tv/src/test/resources/basliklar-kor5.tsv`, 90 başlık; ayrıştırıcıyı ve önceki setleri hiç açmamış ayrı bir ajan yazdı.

| Ölçüm | Sonuç |
|---|---|
| Kör | 75/90 = %83,3 |
| Etiket düzeltmesiyle (1 satır: ASCII "Kis.Uykusu") | 76/90 = %84,4 |
| Düzeltmeden sonra | 90/90 = %100 |

Diğer setler yine %100: kör 1 150/150, kör 2 150/150, kör 3 99/99, kör 4 90/90, ayarlı set 126/126.

Düzeltilen ıskalar (`TitleParser.canonical`, ayrıştırmadan önce bilinen biçime çeviriyor):
- Sıra sözcüklü sezon: "İkinci Sezon", "Üçüncü Sezon", "Birinci Sezon" (3 başlık).
- Roma rakamı: "Season IV", "Season II", anime "Mob Psycho 100 II - 03" (3).
- IPTV dil öneki: "TR |", "TR:", "EN|" (3).
- "Part 2 - Episode 4" (bölümden önceki Part bir sezon; filmin "Part 2"si olduğu gibi kalıyor).
- "S4, Ep2".
- "Bizimkiler #5".
- Yılsız film siteleri: "Tek Parça izle", "Türkçe Dublaj izle" (2).

Son iki setin kör sonuçları (%86,7 ve %83,3), yeni yazanın her seferinde yeni biçim bulduğunu gösteriyor. Asıl ölçü gerçek kullanıcı başlıkları olacak.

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

