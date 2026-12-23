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
