# Zapla protocol

The phone talks to two small HTTP servers on the TV over the local network. Nothing passes through a cloud
service. You can write your own client (a desktop app, a script, a home-automation bridge) from this page.

| Server | App | Port | Finds it by | Auth |
|---|---|---|---|---|
| Cast | Zapla TV (`com.zapla.tv`) | 8686 | mDNS `_zapla._tcp` | `X-Zapla-Token` header from PIN pairing |

Both servers speak plain HTTP/1.1 with `Connection: close`. Request bodies are UTF-8. There is no TLS: the
servers are meant for a trusted home network and only answer clients that hold a key.

> The cast header is still called `X-Zapla-Token` (the project's earlier name). It will be renamed only with a
> protocol version bump; check `v` in `/info`.

---

## 1. Cast server (Zapla TV, port 8686)

Since 1.0 the cast server also carries the remote control and the catalog:

| Endpoint | Body | Answer |
|---|---|---|
| `POST /key` | `{"key":"up"}` (up, down, left, right, ok, back, home, menu, play, rew, ff, del, enter, volup, voldown, mute, settings, sleep) | `{"ok":true,"error":""}`; `error` is set while the TV's debugging prompt is not accepted |
| `POST /text` | `{"text":"..."}` | `{"ok":true,"mode":"full"}` or `"ascii"` when the accessibility keyboard is off |
| `POST /tmdb` | `{"key":"..."}` (empty turns it off) | `{"ok":bool,"enabled":bool}` |
| `GET /catalog` | | `{"shows":[{"kind","name","count","genres","year"}],"tmdb":bool}` |


### Discovery

Zapla TV registers a DNS-SD service of type `_zapla._tcp.` on port 8686. The service name is the TV's
device name (*Settings › Device Preferences › About › Device name*, or the model name). Resolve it to get the
TV's IP address. If discovery is blocked on the network, the user can type the IP address.

### Responses

Every response is JSON with `Content-Type: application/json; charset=utf-8` and CORS headers
(`Access-Control-Allow-Origin: *`). `OPTIONS` returns `{}`. Errors use status 401 or 404 with
`{"error": "..."}`. A command that the TV can't carry out returns 200 with `{"ok": false, "error": "..."}`.

### Pairing

```
GET  /pair/start                    -> {"ok": true}          TV shows a 4-digit code for 60 s
POST /pair/confirm  {"pin":"1234"}  -> {"ok": true, "token": "<uuid>"}
                                    -> {"ok": false, "error": "wrong or expired code"}
```

- Five wrong codes cancel the current code; start again.
- Store the token and send it on every other request: `X-Zapla-Token: <uuid>`.
- Without a valid token the server answers **401** with `{"error": "pairing required", "pair": true}`.
- The TV keeps every token it issued until its app data is cleared.

### Endpoints

| Method | Path | Body | Returns |
|---|---|---|---|
| GET | `/info` | – | `{"name", "v": 3, "pairing": true, "ready"}` (no token needed) |
| GET | `/status` | – | player state, see below |
| GET | `/tracks` | – | audio, subtitle and quality lists |
| POST | `/play` | play request | `{"ok"}` |
| POST | `/youtube` | `{"id", "t"}` | `{"ok"}` |
| POST | `/control` | `{"action", "value"}` | `{"ok"}` |

`ready` is `false` when Android won't let Zapla TV open a window right now: another app is in front and the
user hasn't allowed *Display over other apps*. `/play` and `/youtube` then return `"error": "tv_app_closed"`, and
the TV shows a toast asking the user to open Zapla TV.

#### `POST /play`

```json
{
  "url": "https://example.org/video/master.m3u8",
  "title": "Big Buck Bunny",
  "page": "https://example.org/watch/42",
  "type": "hls",
  "headers": {"Referer": "https://example.org/", "User-Agent": "..."},
  "subtitles": [{"url": "https://example.org/en.vtt", "lang": "en", "label": "English"}],
  "videoUrls": ["https://.../1080.m3u8", "https://.../720.m3u8"],
  "audioUrl": "", "audioUrls": []
}
```

Only `url` is required, and it must start with `http`. `headers` are sent by the TV with every media request.
`page` is the web page the video came from: it is the key for resume positions and the "continue watching"
shelf. `videoUrls` and `audioUrls` offer separate quality or language streams. `type` is an optional hint (`hls`,
`dash`, `file`); the TV also sniffs the first bytes, because some sites serve HLS without a matching extension.
`subtitles` items take `url`, `lang` and `label`. HLS, DASH and progressive files such as MP4 play in ExoPlayer;
if ExoPlayer fails, the TV retries in its libVLC backup player.

To play a file stored on the phone, the phone serves it itself and sends that address as `url` (see §3).

#### `POST /youtube`

`{"id": "aqz-KE-bpKQ", "t": 95}` opens the video in the TV's own YouTube app, `t` seconds in. `id` must be an
11-character video ID. Errors: `invalid video`, `no_youtube`, `tv_app_closed`.

#### `POST /control`

| `action` | `value` |
|---|---|
| `toggle`, `play`, `pause`, `stop` | – |
| `seek` | absolute position, seconds |
| `seekBy` | relative, seconds (negative rewinds) |
| `volUp`, `volDown` | – (system volume; works without a video) |
| `audio`, `text` | track index from `/tracks` (`text` -1 turns subtitles off) |
| `video` | quality index from `/tracks` (-1 automatic) |
| `speed` | playback speed, e.g. `1.25` |
| `sleep` | minutes until the player stops, `0` cancels |
| `subsize`, `subpos` | subtitle size / vertical position |
| `subdelay` | subtitle delay, seconds |
| `aspect` | aspect mode index |

Actions are case-insensitive.

#### `GET /status`

```json
{"active": true, "playing": true, "buffering": false, "position": 312.4, "duration": 5400.0,
 "title": "Big Buck Bunny", "audio": "English · 5.1", "quality": "1080p", "speed": 1.0,
 "sleepMin": 0, "subDelay": 0.0, "aspect": 0, "error": null}
```

`active` is `false` when no player is open. Clients poll this about once a second while their player screen
is visible.

#### `GET /tracks`

```json
{"audio": [{"label": "English", "selected": true}],
 "text":  [{"label": "Türkçe", "selected": false}], "textOff": true,
 "video": [{"label": "1080p · 4.8 Mbps", "selected": false}], "videoAuto": true, "videoMode": "tracks"}
```

The index of an entry in its array is the `value` for `/control`.

---

## 2. Sharing with Sedir Launcher

On the TV itself, Sedir Launcher reads Zapla TV's history and catalog through a content provider protected by the
signature permission `com.zapla.tv.permission.SHARE`. Both apps must be signed with the same key.

```
content://com.zapla.tv.share/library   continue-watching shelf: kind, show, episode, page, pos, dur
content://com.zapla.tv.share/history   watch history: title, pos, dur
content://com.zapla.tv.share/catalog   catalog shows (?kind=series|film|other): kind, name, count, genres, year,
                                       poster, last, episode (next to watch), pos, dur, key
delete(history, "title=?", [title])    remove one entry
```

To open a shelf card, Sedir Launcher starts Zapla TV's ready screen with the action `com.zapla.tv.OPEN` and the
extra `page` (the shelf item's `page`, or a catalog row's `key`). Zapla TV resumes it from the saved position.
To open the catalog screen, start the action `com.zapla.tv.CATALOG` (optional extra `kind`).

---

## Example

```sh
TV=192.168.1.20
curl -s http://$TV:8686/info
curl -s http://$TV:8686/pair/start                       # read the code on the TV
TOKEN=$(curl -s -X POST -d '{"pin":"1234"}' http://$TV:8686/pair/confirm | sed 's/.*"token":"\([^"]*\)".*/\1/')
curl -s -X POST -H "X-Zapla-Token: $TOKEN" \
     -d '{"url":"https://test-streams.mux.dev/x36xhzz/x36xhzz.m3u8","title":"Test stream"}' http://$TV:8686/play
curl -s -X POST -H "X-Zapla-Token: $TOKEN" -d '{"action":"seekBy","value":30}' http://$TV:8686/control
curl -s -X POST -H "X-Zapla-Token: $TOKEN" -d '{"key":"home"}' http://$TV:8686/key
```

## Library backup

- `GET /backup` → `{"zapla_backup":1,"prefs":{…}}`: the TV's library (history, favourites, catalog matches, new-episode marks, player and track preferences, language). Pairing tokens are never included.
- `POST /restore` with that object → `{"merged":n}`. Lists (history, favourites) are merged entry by entry; nothing on the TV is removed. Anything without `"zapla_backup":1` gets 400.
- Both need a paired phone (401 otherwise). The phone keeps one copy per TV and offers it to a TV whose library is empty.

## Watch later

`POST /later` with `{"page": "https://…", "title": "…"}` (paired, `X-Zapla-Token`). The TV stores the page, newest first, at most 40, a page sent twice moves to the top. Home lists it under "Sent from your phone"; when the viewer picks it, the TV finds the video on the page and plays it, and the page leaves the list. Answers `{"ok": true}`, or `{"ok": false, "error": "page"}` for anything but an http(s) address up to 2000 characters.
