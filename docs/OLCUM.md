# Zapla ölçümleri

## Gönderimden ilk kareye

Telefonun `/play` isteği TV'ye ulaştığı andan ilk görüntünün ekrana çizildiği ana kadar geçen süre
(`PlayerActivity.firstFrameMs`, `/status` içinde `firstFrameMs`). Ölçüm: `scripts/olc.sh <adb-seri> <video-adresi> [tekrar]`
(`ZAPLA_TOKEN` ortam değişkeninde; betik onu hiçbir yere yazmaz).

| Tarih | Cihaz | Kaynak | Tekrar | Ortanca | En kötü |
|---|---|---|---|---|---|
| 23 Ara 2026 | Emülatör, Google TV 16 (x86_64) | Yerel ağ, MP4 H.264 720p | 5 | 355 ms | 618 ms (ilk açılış) |
| 23 Ara 2026 | Emülatör, Google TV 16 (x86_64) | Yerel ağ, MKV (2 ses + 2 SRT) | 5 | 379 ms | 402 ms |

Ölçülmesi gerekenler: Mi Box (gerçek cihaz, 4K TV), internetten HLS, 2 saatlik oturum, ağ kopması sonrası toparlanma.
Rakipler bu sayıyı yayımlamıyor; Web Video Caster ve LocalCast'te elle ölçülecek.
