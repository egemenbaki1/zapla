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

## Ad ayrıştırma, yedinci kör set (27 Ara 2026)

`tv/src/test/resources/basliklar-kor7.tsv`, 90 başlık (45 dizi, 25 film, 20 diğer); ayrıştırıcıyı ve önceki setleri hiç açmamış ayrı bir ajan yazdı. Konu: başka dillerin bölüm sözcükleri, yayın servisleri, Türk platformları, ev sunucusundaki dosyalar, adında sayı geçen yapımlar.

| Ölçüm | Sonuç |
|---|---|
| Kör | 64/90 = %71,1 (şimdiye kadarki en düşük) |
| Etiket düzeltmesiyle (1 satır: film adındaki uzun tire) | 65/90 = %72,2 |
| Düzeltmeden sonra | 90/90 = %100 |

Diğer setler yine %100 (kör 1–6, ayarlı set, film sitesi tuzakları). Yeni tuzak seti `basliklar-tuzak-yabanci.tsv` 33/33 (yazdığım 13 satır + bağımsız incelemenin denemelerinden 20).

Iskalar ve düzeltmeler (`TitleParser.canonical`, ayrıştırmadan önce bilinen biçime çeviriyor):
- Başka dillerin sezon ve bölüm sözcükleri (17 başlık): Almanca Staffel/Folge, İspanyolca ve Portekizce Temporada/Capítulo/Episodio/Episódio, Fransızca Saison/Épisode, İtalyanca Stagione, Rusça сезон/серия, Arapça الموسم/الحلقة ve başta "مسلسل", Farsça قسمت ve "سریال", Korece 시즌/화, Japonca 第N話. Arapça ve Farsça rakamlar 0–9'a çevriliyor.
- Yayın servisleri (4): Apple'ın "S2:E5"i, "Chapter Five:", "Episode One:", "E05 –".
- "Yeni Sezon |" gibi bant sözcükleri ad sayılmıyor; podcast bölümü dizi değil; sürüm dosyasında "Ezel.E45.720p".

Bağımsız inceleme ilk sürümde 64 denemeden 22 gerileme buldu (eski sürüm 42/64, ilk düzeltme 37/64): "BMW E46", "Mercedes E200", "TEM E80" dizi oluyordu; "Star Wars Episode One: … (1999)", "It: Capítulo 2 (2019)" filmleri dizi oluyordu; "제59회 백상예술대상" (59. tören) ve "第75回紅白" bölüm oluyordu; "BMW 3 серии" (3 Serisi), "Galaxy S24: E3". Düzeltmeler: E'li bölüm yalnızca baştaki sıfırla (E05) ya da 720p/WEB-DL taşıyan sürüm dosyasında; bölüm sözcükleri parantezde yıl ya da film sözcüğü varken çevrilmiyor; kelimeyle bölüm yalnızca önünde dizi adı varken; 제N회 ve 第N回 bölüm değil; Rusçada yalnızca tekil "серия". Kalıplar uygulamanın Unicode bayraklarıyla derleniyor (JVM testleri TV'nin ICU'su gibi okusun: bölünmez boşluklu başlık artık JVM'de de doğru). İkinci denemede 63/64; kalan bilinçli bedel: "… E01 | Teknoloji" bölüm sayılıyor.

**Bilerek kabul edilen:** dosya olmayan başlıkta sıfırsız "Kurtlar Vadisi E12 - Pusu" bölüm sayılmıyor ("Opel Astra E10 - Yakıt Tüketimi"nden ayırt edilemiyor; tuzak setinden çıkarıldı). Parantezde yılla gelen yabancı bölüm ("Dark (2017) - Folge 5") film çıkıyor (eski sürümde de böyleydi; İngilizce "Episode 5" dizi kalıyor). Yılsız "Star Wars Episode One: The Phantom Menace" dizi çıkıyor. "2024 영화 추천 TOP 10" gibi yıllı öneri listesi film çıkıyor (eskiden de).

Emülatörde (TV uygulaması, ART üstünde) telefondan gönderim yolu (`/play`, başlık + sayfa): Dark S2B5, 오징어 게임 S2B3, Stranger Things B5, La Casa de Papel S2B5, 葬送のフリーレン B5 katalogda doğru; "It Chapter Two (2019)" ve "It: Capítulo 2 (2019)" film, "BMW E46 - Restorasyon Projesi" diğer.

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

