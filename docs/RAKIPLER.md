# Zapla competitor research: phone→TV web-video casting + TV catalog

Date: 21 Dec 2026. Scope: Zapla (phone: video-sniffing browser, ad block, local video cast, TV remote) and Zapla TV (Android TV receiver/player, ExoPlayer + libVLC, resume, tracks, automatic Series/Season/Episode + Films catalog with TMDB art). No accounts, no ads, GPL.

## 0. Method and caveats

- Primary evidence came from **live Google Play listings and review dialogs** (US store, read on 21 Dec 2026 in a real browser), official help/FAQ pages, Google developer policy pages, GitHub, Plex/Firecore/Trakt forums, and press.
- **Reddit could not be read.** Reddit blocks this toolchain (both the search API and the browser refused it). Reddit sentiment here is second-hand only, through press and forum summaries. The Play reviews, which are very recent (Sep–Dec 2026), cover a lot of the same ground.
- XDA coverage was thin in search, so most of the evidence comes from Play reviews and official docs.
- Install and rating figures are Play's own badges unless marked as a tracker estimate (AppGoblin). Quotes are kept under 15 words, and most review evidence is paraphrased.

---

## 1. Snapshot (Google Play, US, 21 Dec 2026)

| App | Package | Installs | Rating (count) | Last update | Monetisation |
|---|---|---|---|---|---|
| Web Video Cast (WVC) | com.instantbits.cast.webvideo | 50M+ (AppGoblin: 87.9M) | 4.6 (2.42M) | 27 Nov 2026 | Ads + one-time Premium; in Play Pass |
| WVC Receiver (TV) | com.instantbits.cast.receiver | 10M+ | 3.8 (7.87K) | 5 Nov 2026 | free, Premium unlocks extras |
| LocalCast | de.stefanpledl.localcast | 10M+ (tracker ~17M) | 3.5 (172K) | 20 Dec 2026 | no ads; **casting = Pro** (trial → weekly/yearly/lifetime) |
| Video & TV Cast for Chromecast (2kit) | de.twokit.castbrowser | 10M+ | 4.0 (46.8K) | — | ads + Pro $6.99 per target; Ultimate $9.99; mirroring is a separate paid app |
| TV Cast for Android TV (2kit) | de.twokit.castbrowsernexusplayer | 10M+ | 3.76 (59K) | 28 Aug 2026 | ads + IAP |
| Castify | com.castify | 10M+ | 4.6 (87.6K) | recent | "All features free", Pro removes ads (lifetime option) |
| AllCast (ClockworkMod, original) | com.koushikdutta.cast | **404 – gone from Play** | — | — | — |
| "AllCast: Cast to TV" (unrelated clone) | com.allcast.app | 100+ | — | 27 Nov 2026 | ads |
| VLC for Android | org.videolan.vlc | 500M+ | 4.06 (2.0M) | 14 Oct 2026 | free, no ads |
| Kodi | org.xbmc.kodi | 50M+ | 3.74 (342K) | 5 Feb 2025 | free |
| Just (Video) Player | com.brouken.player | 1M+ | 3.9 (3.5K) | 22 Nov 2026 | free, GPL |
| Stremio | com.stremio.one | 10M+ | 3.98 (81K) | 7 Dec 2026 | free; optional supporter "Lifetime" (a reviewer cites ~$169) |
| Plex | com.plexapp.android | 100M+ | 3.45 (491K) | 15 Dec 2026 | ads (free FAST/AVOD) + Plex Pass; lifetime $749.99 since 1 Jul 2026 |
| Trakt | tv.trakt.trakt | 500K+ | 4.25 (9.5K) | 18 Dec 2026 | freemium, VIP ~$60/yr |
| JustWatch | com.justwatch.justwatch | 10M+ | 4.42 (92.7K) | 17 Dec 2026 | free + IAP |

Sources: Play listings, e.g. https://play.google.com/store/apps/details?id=com.instantbits.cast.webvideo, https://play.google.com/store/apps/details?id=de.stefanpledl.localcast, https://play.google.com/store/apps/details?id=de.twokit.castbrowser, https://play.google.com/store/apps/details?id=com.castify, https://play.google.com/store/apps/developer?id=2kit+consulting, https://appgoblin.info/apps/com.instantbits.cast.webvideo, https://www.plex.tv/ru/blog/new-lifetime-plex-pass-pricing/

What the table shows: the market leader has a 4.6 rating and 2.4M reviews, yet most recent 1-star reviews blame **breakage after updates, ads, and paywalls**, not missing features. Rating spread follows monetisation aggressiveness: Castify 4.6 and WVC 4.6 (mild ads, one-time price) versus LocalCast 3.5 (subscription paywall on casting) and 2kit 3.7–4.0 (ads plus several paid apps).

---

## 2. Sender-side competitors

### 2.1 Web Video Caster (InstantBits): the main benchmark

**Concept.** A browser that detects the media URL on a page and hands it to the TV, which then fetches the stream directly from the source. There is no screen mirroring and no transcoding (the listing says it does not decode or transcode). Targets: Chromecast, Roku, DLNA, Fire TV, LG/Samsung/Sony, Apple TV, VEWD/Foxxum/Vidaa, a browser receiver at cast2tv.app, and its own Android TV receiver. Supports local files, photos, audio, IPTV, and subtitles from the page, from a file, or from OpenSubtitles search. https://www.webvideocaster.com/receivers

**Top praised points (evidence)**
1. **Casts to almost anything.** Users list Apple TV, Roku, Blu-ray players and smart TVs, and many find it the only app that works with old TVs. (Play reviews: Bobby S, Jan 2026; Felipe De la Torre, Oct 2026)
2. **The TV plays independently of the phone**, so the phone is free and the Fire Stick returns to its previous app afterwards. (Otto Rocket, 2021; App Store review summary https://apps.apple.com/us/app/web-video-cast-browser-to-tv/id1400866497)
3. **Pop-up and redirect blocker** is called "nearly impenetrable" (Play review, 2021). App Store reviewers praise its ad-redirect blocking.
4. **One-time Premium price, not a subscription** ($3.99–$4.99). This is a recurring 5-star reason. (Nathan Flaherty, Nov 2026; The Shab47, Dec 2026)
5. **The free tier contains all playback features**, with no time limits or watermarks. https://www.androidpolice.com/2020/04/04/web-video-caster-can-stream-videos-from-android-and-ios-to-your-chromecast-roku-apple-tv-and-many-more-sponsored/
6. **Workarounds for hard sites**: "route through phone" (proxying headers and auth), a configurable user agent, and a mode for ads in the video. One user fixed drops after one minute by changing the user agent. (Солнечная Ночь, Nov 2026; shinuAbraham, Nov 2026)
7. **Audio track switching and manual subtitle timing.** (App Store summary)
8. **Streams smoothly over a mobile hotspot**, with no lag or A/V sync issues where VLC and Google Photos failed. (Nathan Flaherty, Nov 2026)
9. **Responsive developer support** by email. (Stephanie, 2022; many developer replies)
10. **Remembers watched videos** (history and resume), plus queue, bookmarks and playlists in Premium. (Otto Rocket; Play listing)

**Top complaints, bugs and missing features**
1. **Updates break casting.** Recent examples: casting to Samsung TVs broke and discovery vanished (Nathan Cartwright, Nov 2026); the cast button stopped appearing on any site (Yuck Fou, Nov 2026); no audio on the TV after an update (ETheKing1, Nov 2026); the app won't open (Bill Dozer, Sep 2026); pages freeze (Oct 2026).
2. **Detection lists URLs that won't play.** One reviewer asks why it lists videos it can't play (Johnny, Nov 2026). It also picks the wrong or first-parsed stream, so the user cannot choose server or quality first (Michael, Oct 2026). A third-party review describes "wrong media URL" and trial-and-error on protected streams. https://pigeoncast.com/blogs/web-video-caster-review
3. **Headers and auth: TV playback is "hit or miss"** because the TV fetches the URL without the page's headers. The fix ("route through phone") costs battery and needs the phone awake. (shinuAbraham, Nov 2026)
4. **Live streams freeze after about a minute** (Ray Shular, Dec 2026). Buffering is blamed on the source server in the listing's own disclaimer.
5. **Aggressive ads in the free tier**: full-screen interstitials every 5–10 minutes (developer's own reply), TikTok/Temu ads that open Chrome, and an ad with no close button (TortuousAugur, Dec 2026; JT McDonald, Nov 2026). Some users report pre-roll ads that block playback entirely (Daniel, Nov 2026; E C, Nov 2026).
6. **Download feature removed at Google's request.** The Dec 2026 "What's new" says: "At Google's request, downloading is now restricted." Users who paid for it are angry (Brandon Roper, Souvenir Spices, Dec 2026).
7. **Subtitles**: embedded subtitles often don't show, and the OpenSubtitles search matches the wrong file (App Store summary). Users ask for auto-generated captions (SimbiAni Love, Nov 2026).
8. **A/V latency or desync** on some videos (Peyton Bainbridge, Oct 2026; fixed later), and audio sometimes missing on certain services (Ken L., Oct 2026).
9. **Receiver UX** (WVC Receiver on TV): a pairing code must be typed each time, and users want an option to skip it (47 helpful votes). Pressing OK on the remote closes the stream. It won't load a new stream without backing out. The free tier disconnects every 1–2 hours. It's stuck on the connect screen (32 votes). Dolby Vision is downgraded to HDR10 on some TVs. https://play.google.com/store/apps/details?id=com.instantbits.cast.receiver
10. **Busy UI and a learning curve**: called "serviceable but not elegant" (pigeoncast), and App Store reviewers say it seems complex at first.

**How they handle key flows**
- *Discovery and pairing*: Google Cast SDK, DLNA/SSDP, the Roku ECP channel, the vendor's own receivers on every TV OS, and a browser receiver with a code. The Android TV receiver uses a code/invitation flow (a pain point).
- *First run*: a three-step "browse → play the video in the page → connect". Detection usually requires **playing the video in the page first**.
- *Special setup*: the receiver app on the TV for best results, user-agent tweaks, route-through-phone, and ad-video modes.
- *Monetisation*: banner plus interstitial ads, one-time Premium (no ads, bookmarks, history, queue, home page, shortcuts), Play Pass, and a 24-hour refund window only.
- *Play policy*: forced to restrict downloads (Dec 2026). Content rating is "Everyone" with an "Unrestricted Internet" label. The data-safety section declares location and personal info sharing because of ad SDKs (AppGoblin counts 11 ad networks).

### 2.2 LocalCast (Stefan Hurzlmeier)

**Concept.** A "cast anything" hub: web browser detection, local files with **on-phone transcoding** (MKV/AVI/HEVC/DTS on any receiver), SMB/FTP/WebDAV/DLNA/Plex, cloud via the system picker, IPTV with EPG, screen mirroring, subtitles (SRT/ASS/VTT, embedded MKV, OpenSubtitles), queue, sleep timer, and receivers for Android TV, Fire TV, Roku and the lcast.cc browser. It has no ads and no account. https://localcast.app/faq

**Praised**
1. Transcoding means "every receiver plays every format" (FAQ claim).
2. Works with old phones and old TVs (2019 review).
3. Casting downloaded series to Chromecast for years ("absolutely fantastic", 2019).
4. The DLNA/NAS to Chromecast workflow (Jan Katins, 2023).
5. Very responsive developer who ships requested features within days (Alex, Mar 2026: thumbnails toggle and folder sorting added).
6. Zoom feature.
7. Excellent help pages: the AP/client-isolation, VPN and Wi-Fi power-save troubleshooting is the best in class.
8. No ads in the current model.
9. Multi-device casting.
10. Broad device list (200+).

**Complaints**
1. **The 2025–26 full redesign broke things**: "converting video 0%" forever, no folder filter (Will Kallis, Oct 2025); black screen and endless buffering after an update (Sep 2026, developer confirmed a real bug); "doesn't work at all" (Steven Cook, Jul 2026).
2. **Purchases disappear after updates**, and lifetime licences fail to restore (Vatsal, Dec 2026; Kodi user, 2022).
3. **Confusing, excessive payment options.** Users ask for a simple one-time $4.99 (32 votes). The current model is a weekly or yearly subscription or lifetime, and **casting itself is paywalled** after the trial.
4. Historically, very aggressive ads (half-screen, loud, forced store visits), now removed.
5. Discovery and connection drops: struggles to find devices or stay connected (2019), and the cast stops when the phone screen turns off (Ion Stocke, 2023).
6. Subtitles have to be reloaded and only work if the video starts from the beginning (2019). Subtitles, zoom and rotation work **only on Chromecast** (FAQ).
7. **No resume / watched folders**, a long-standing request (2019).
8. Background battery drain, and no way to change the audio language (2023).
9. SMB "Nothing found" and DLNA timeouts on large folders.
10. "Audio here" (phone audio) is always desynced.

**Flows**: auto-discovery on the same Wi-Fi with no setup wizard. It auto-installs its Roku channel on first connect. Android TV has an optional full receiver (plain Google Cast works without it). Monetisation: free browse, paid cast.

### 2.3 Video & TV Cast (2kit consulting)

**Concept.** A browser sniffer that lists discovered videos under the page, with **one app per target** (Chromecast, Roku, Fire TV, Samsung, LG, Sony, DLNA, Android TV, VIDAA). Each costs $6.99 for Pro, Ultimate is $9.99, and mirroring is a separate $4.99 app. https://play.google.com/store/apps/developer?id=2kit+consulting

**Praised**: simple when it works; minimal permissions (the listing stresses this); a "report this site" feature; desktop mode fixes some sites (R.J. Birtch, 2020); was the best casting app for some users in 2019; free test edition; it works where Samsung Smart View fails; good picture when it works.

**Complaints (very consistent)**: ad and upsell bombardment ("carpet bombing of ads", Mike Donovan, Apr 2026); a persistent "UPGRADE NOW" banner after 30 minutes; watch an ad to cast; you pay for Pro and then pay again for mirroring (several 2026 reviews); failures on links that play on the phone (Ruben Martinez, Oct 2026); doesn't work with Sony Bravia / Android TV (Nov 2026); detection fails in mobile mode; the ad blocker loses the page; sound broke after updates; refund trouble (24-hour window); the receiver must be reinstalled or re-bought. The free→Pro funnel is the main reason for its ~3.8 rating on TV.

**Play policy**: survives with many near-duplicate listings (one per target). This is legal, but it is the pattern Google calls "repetitive content" if overdone. The disclaimers in the listing ("upgrading will NOT make it work magically") are a liability-shield pattern.

### 2.4 AllCast (ClockworkMod / Koushik Dutta)

**Concept.** A historic pioneer (2013): local media to Chromecast, Apple TV, Roku, Xbox and DLNA. Google broke its Chromecast support in 2013 and Dutta said it was deliberate. https://techcrunch.com/2013/08/26/google-just-killed-the-best-thing-about-the-chromecast-for-now
**Status**: the original package com.koushikdutta.cast now returns **404 on Play**. The "AllCast" name is now used by an unrelated 100+-install clone (com.allcast.app). Lesson: an unmaintained casting app dies, and a well-known name gets squatted. This shows how valuable **trademark plus a stable package name plus constant maintenance** are.

### 2.5 Castify

**Concept**: a browser sniffer plus local files, IPTV, DLNA/SMB, podcasts and screen mirroring, and **universal remote controls for Roku, Android TV, Samsung, LG and Fire TV**. It adds AI subtitle generation and translation, PiP, a Samsung TV app and a browser receiver. "All features free; Pro only removes ads" (lifetime option). https://play.google.com/store/apps/details?id=com.castify

**Praised**: easy, free and fair ("not money hungry"); the browser receiver needs no TV app, and you can lock the phone after the stream starts (Rajasekhar Reddy, Oct 2026); a pop-up blocker; subtitles loaded when the page has none; **resume of partially watched files** (added 2026 after a request); low battery use (10% for a whole movie); lifetime purchase instead of a subscription; works with Samsung via its own TV app.

**Complaints**: Roku casts audio without video or the reverse (Nov 2026); subtitles from the webpage don't appear and setup is "confusing" (Oct–Nov 2026); **ugly black subtitle box, and the seek overlay sits in the screen centre** (Lucky Goswami, Jul 2026); buffering and connection drops; the Fire Stick needs a reboot each time, with stutter (Sep 2026); "Rate this app" pop-up on pause; can't restore purchase; some Facebook video formats fail.

**Play note**: rated **Teen, "Diverse Content: Discretion Advised"**. It already bundles TV remote controls on Play, which is evidence that a remote plus caster combination is accepted.

### 2.6 FCast (FUTO), the open-source peer to watch

An MIT-licensed open protocol and receivers (Android TV on Play, Linux/Win/macOS, webOS, Tizen), used by the Grayjay sender. It pushes direct streaming to the receiver instead of proxying. AlternativeTo ranks it the top **open-source** Web Video Caster alternative. https://github.com/futo-org/fcast, https://alternativeto.net/software/web-video-caster
Relevance: it is the closest ideological competitor to Zapla (open, no ads). Zapla TV could **implement the FCast receiver protocol** as an interop bonus.

---

## 3. TV-side references

### 3.1 VLC for Android / Android TV
- **Concept**: a universal free player with libVLC. Its TV UI was redesigned with options in a sidebar for remote use, plus a "play next" row and MediaSession / Assistant voice control. https://developer.android.com/stories/apps/vlc-android-tv
- **Praised**: plays everything, free with no ads, SMB/network browsing, stable on low-end phones.
- **Complaints**: clunky UI and design (Play, 2025–26); the TV library filter shows the wrong albums (https://code.videolan.org/videolan/vlc-android/-/issues/1785); HW-accel freezes on some boxes (https://forum.videolan.org/viewtopic.php?p=513747); seek and aspect behaviour not unified between core and the Android UI; subtitles drop downward when maximised (Just Player reviewer comparing); it "flattens multichannel audio" (Just Player review, Oct 2026). There is no metadata catalog of the Infuse kind.

### 3.2 Kodi
- **Concept**: a full media centre with scrapers, skins and add-ons.
- **Praised**: power and customisation, NFO/scraper libraries, plugin ecosystem.
- **Complaints**: a "blank canvas" on first run; complex and not for beginners (https://www.makeuseof.com/tag/set-up-use-kodi-beginners/, https://www.techradar.com/how-to/how-to-install-kodi-on-android-and-android-tv/2); slow scraping on cheap boxes; the library breaks with bad naming; slow on low-end hardware; last Play update Feb 2025 (stale). Users report Kodi as heavy compared with Just Player (Play review, Oct 2026).

### 3.3 Just (Video) Player
- **Concept**: a minimal Media3/ExoPlayer player (GPL) with an ffmpeg audio extension, auto frame-rate matching, tunneled playback, HDR10+/DV, and external subtitles auto-loaded. https://github.com/moneytoo/Player (~2.9k stars)
- **Praised**: passes every audio codec, flawless HDR and DV detection, the preferred external player for Stremio on Shield, lightweight, better than VLC on subtitles and multichannel audio, works where others fail for HDR.
- **Complaints and limits**: no auto-play of the next file; no remembered aspect ratio or downloaded subtitles; no grid or library; no SD/USB access on TV (document providers broken on TV); limited ASS styling; no URL entry UI; skip-forward bugs reported. This defines the **player-quality bar** Zapla TV must meet on the ExoPlayer side, plus a library on top.

### 3.4 Stremio
- **Concept**: a catalog-first aggregator (TMDB/Cinemeta metadata) where add-ons supply streams. It has a Library, Continue Watching and next-episode flow, and internal players (Media3/ExoPlayer, VLC, MPV added 2026) or external players.
- **Praised**: "all in one place", free with no ads or paywalls, polished catalog, cross-device sync, a new downloads feature, Samsung TV app.
- **Complaints**: "All internal players failed to play" (Dec 2026); next episode shows a black loading screen (Batman, Dec 2026, later fixed); a dark screen after resume or pause on TV; buffering on Fire TV / Android TV; audio desync in the internal player (https://github.com/Stremio/stremio-bugs/issues/2228); subtitles missing on some devices; cast to TV removed or needing setup; search misses titles; steep setup ("requires a guide"); a Continue Watching row that keeps reappearing after dismissal; the "autoplay next episode always on" bug (Android TV 1.8.2 notes). Its legal grey zone comes from third-party add-ons.

### 3.5 Plex
- **Concept**: a server plus clients, with rich metadata, On Deck / Continue Watching, Up Next with autoplay, skip intro/credits, Plex Pass, plus free FAST/AVOD content.
- **Praised historically**: metadata and organisation, clients everywhere, a "rock-solid" server.
- **Complaints**: the 2025 "new experience" redesign was slammed as laggy, with too many taps, defaulting to recommendations, photos split into another app, and constant crashes and stutter on TV (Play 2025–26; https://forums.plex.tv/t/new-ui-is-an-awful-experience/931048). Plex **restored the left nav on Android TV after the backlash** (https://neowin.net/news/plex-reverts-tv-app-layout-after-intense-user-backlash/). Remote streaming became paywalled on 29 Apr 2025, prices went up, and lifetime rose to $749.99 (https://9to5mac.com/2025/03/19/plex-price-increase-remote-streaming-changes/). Changing subtitles requires stopping the video (2019). The Fire TV redesign was called "unusable" in 2026 (https://piunikaweb.com/2026/05/04/plex-fire-tv-redesign-unusable-users-slam-navigation/). Lesson: **a beloved catalog app can lose trust overnight with a UI rewrite plus monetisation creep.**

### 3.6 Infuse (Firecore, Apple only): the catalog design gold standard
- **Concept**: point it at files (SMB, NFS, DLNA, Plex, Emby, Jellyfin, cloud) and it builds a beautiful library automatically from TMDB metadata.
- **Praised**: "crisp movie posters and informative metadata" (https://www.idownloadblog.com/2015/12/03/review-infuse-4-for-apple-tv/), a minimalist and intuitive UI (Macworld), plays almost any file without conversion, and makes "your library look premium" (App Store user).
- **Free features**: auto categories, collections and playlists, favourites, filters (genre, rating, resolution, watched), Trakt scrobbling, Plex/Emby/Jellyfin sync, one-tap OpenSubtitles, and skip intro/credits via IntroDB.
- **Pro ($1.99/mo, $16.99/yr, $99.99 lifetime)**: extra formats, lossless audio, DV/Atmos, cloud, cast/AirPlay, full iCloud progress sync. https://firecore.com/infuse
- **Complaints**: occasional metadata flubs, slow initial fetch, weak manual metadata editing (Macworld), Trakt and Continue Watching sync bugs on tvOS (community.firecore.com).
- **Biggest finding**: **there is no Infuse for Android TV.** Long-running user requests (https://community.firecore.com/t/request-infuse-for-android-tv/13257) and threads saying there is "no android equivalent" make this a clear gap for Zapla TV.

### 3.7 Trakt and JustWatch
- **Trakt**: scrobbling, history, watchlist and the "Up Next" concept. In 2025 it tightened free limits (watchlist 100, later raised to 250 for 2026) and doubled VIP to ~$60/yr, with reports of one connected app on free accounts (https://alternativeto.net/news/2025/2/trakt-tv-has-set-stricter-limits-for-free-users-and-raised-vip-subscription-prices-by-100-, https://forums.trakt.tv/t/updating-trakt-limits-for-2026/101592). Lesson: optional Trakt sync is welcome, but **local-first tracking with no account** is a selling point.
- **JustWatch** (10M+, 4.42): the where-to-stream / watchlist pattern. Relevant only for title-page enrichment ("also available on…"), which is not core to Zapla.

---

## 4. Synthesis

### (a) The 15 things Zapla must do flawlessly, ranked

1. **Detect the right stream on the first try and let the user choose.** Show every candidate with resolution, duration, type (HLS/MP4/DASH), thumbnail and source domain, and pre-select the best (master playlist, highest bitrate). Never list a URL you have not probed. Today's #1 failure across WVC, 2kit and Castify is URLs that are listed but don't play, or the wrong stream.
2. **Header-faithful playback by default.** Carry Referer, Origin, User-Agent and cookies from the page to the TV (Zapla's own receiver can set headers, which Chromecast's default receiver cannot). Fall back automatically to a phone relay or proxy only when needed, and tell the user. This removes the "hit or miss" plus battery-drain trade-off.
3. **Zero-friction pairing.** Auto-discovery (NSD/mDNS) and one-time trust, with **no code on every session** (WVC Receiver's most-voted complaint). Remember TV names, and auto-wake and launch the receiver on cast.
4. **Never break on update.** Staged rollouts, a test matrix of 30+ real sites, crash-free sessions above 99.5%, and instant rollback. Updates that break casting are the #1 1-star trigger for WVC, LocalCast, 2kit and Plex.
5. **Stable long sessions.** No drops after 1 minute, 1 hour or 2 hours. Survive phone sleep, app switch and screen-off (the TV owns playback). Reconnect the remote silently. Handle live HLS refresh and HLS discontinuities.
6. **Subtitles that just work.** Scrape page tracks (VTT/SRT/ASS), embedded MKV tracks, sidecar files and OpenSubtitles with **hash-based** matching (not name-only). Offer timing offset, a clean outline style with no black box, positioning that avoids the controls, and a remembered per-show language.
7. **Audio and video track control with remembered preferences.** Per-series audio language, passthrough (AC3/E-AC3/DTS/TrueHD/Atmos), and no desync (Just Player is the bar). Use the libVLC fallback when ExoPlayer fails, automatically and invisibly.
8. **Exact resume everywhere.** Phone and TV, web and local, survives reinstall (export/import). Mark watched at 90% or at the start of credits.
9. **Automatic catalog accuracy.** Parse filenames and page titles (SxxEyy, 1x02, anime absolute numbering, year, `{tmdb-…}`). Use TMDB with a confidence threshold, offer a one-tap "Fix match" UI, handle specials as season 0, and add fallbacks for unknown items (a frame thumbnail, never an empty tile).
10. **Next episode in under a second.** An Up Next card with countdown during credits, skip intro/credits, and "still watching?" protection. The continue row orders by last watched with one item per show.
11. **A TV UI built for the D-pad.** Focus is always visible, OK never closes the stream (a WVC bug), Back is predictable, seek overlays stay at the bottom edge (a Castify complaint), and frame-rate and HDR matching works.
12. **Fast perceived performance.** Cast-to-first-frame under 2 s for MP4/HLS on LAN, catalog grid at 60 fps on a Mi Box-class device, cold start under 1.5 s, cached posters.
13. **Honest, simple business model.** No ads, no paywall, no account (Zapla's strongest differentiator against 2kit, LocalCast and WVC free). Make it visible in the store listing and the first-run screen.
14. **Built-in ad, pop-up and redirect blocking in the browser only**, with new-tab and redirect guards. Never block other apps' ads (Play policy, see (c)).
15. **Self-diagnosis.** A one-tap "why didn't it play?" that reports HTTP status, CORS, DRM, codec unsupported or headers needed. Add network checks for AP/client isolation, VPN, a 2.4/5 GHz SSID split and Wi-Fi power-save (LocalCast's FAQ shows these are the real-world causes). Include a "send report" flow that carries no personal data.

### (b) Pain points nobody has solved (opportunities)

- **An Infuse-quality catalog on Android TV**, fed automatically by everything the user casts. Nobody does "cast it, and it lands in a beautiful Series/Season/Episode library." This is Zapla TV's unique wedge.
- **Unified history across web and local sources.** Today a web video watched via WVC and a local file via LocalCast live in separate silos with weak or no resume.
- **Stream chooser with probing and quality selection before casting.** Users explicitly ask for this (WVC review: can't pick 720p or the server first).
- **Header- and auth-aware direct playback without phone relay.** Only possible with your own receiver. WVC and 2kit depend on Chromecast/DLNA limitations.
- **No per-session pairing codes, and no paid second app for mirroring.**
- **Subtitle quality**: hash-matched OpenSubtitles, auto-sync (audio-based offset), clean styling. AI-generated captions are requested (WVC, Castify already experimenting); on-device Whisper-class captioning could be a future differentiator.
- **Update stability and trust.** Every incumbent has the "an update broke it" story, so a transparent changelog plus beta channel plus rollback is a brand asset.
- **Purchase restore pain**: not applicable to Zapla (no purchases), but worth marketing as "nothing to lose on reinstall" together with a backup/export of the library.
- **The remote and the caster in one coherent app.** Castify bundles remotes but reviewers don't mention them. A first-class remote with keyboard, touchpad, voice and launcher shortcuts tied to the caster is unclaimed.
- **Android TV home integration**: publish Continue Watching to Google TV through the Engage SDK (most sideload-style receivers don't).

### (c) Google Play policy risks and how competitors stay on Play

1. **Video downloading.** WVC was forced in Dec 2026 to restrict downloads ("At Google's request…"). The IP policy bans apps that let users "download a local copy of copyrighted content without authorization" and apps that "encourage users to stream and download copyrighted works" (https://support.google.com/googleplay/android-developer/answer/9888072). **Recommendation**: ship no web-video download feature in the Play build. If wanted, keep it in an F-Droid/GitHub flavour only.
2. **YouTube and ToS of other services.** Device and Network Abuse prohibits accessing a service "in a manner that violates its terms of service" (https://support.google.com/googleplay/android-developer/answer/9888379). FrostWire and Floating Apps were removed over YouTube (https://torrentfreak.com/google-removes-frostwire-bittorrent-app-from-play-store-150408/). WVC users note "even stuff from YouTube you can't cast." **Recommendation**: don't extract YouTube streams. For YouTube URLs, hand off to the official YouTube app on the TV (intent or deep link), and don't block ads on youtube.com.
3. **Ad blocking.** The policy bans apps that "block or interfere with another app displaying ads" (9888379). In-app browser ad and pop-up blocking (WVC, Castify, 2kit) has survived for a decade because it only affects the app's own WebView (https://www.androidpolice.com/2016/03/01/google-explicitly-bans-ad-blockers-from-the-play-store-except-all-those-ad-blocking-web-browsers-apparently). **Recommendation**: frame it as "pop-up and redirect protection" plus a tracker/ad filter *inside the Zapla browser*. No VPN-based or system-wide blocking. Don't market it as "watch X without ads."
4. **Store listing wording and content rating.** Competitors carry long disclaimers (no DRM, no Netflix/HBO, not affiliated with providers, no control over content). Expect an "Unrestricted Internet" label; Castify is rated Teen. Avoid naming piracy sites or showing them in screenshots, and use public-domain demo content (WVC uses TED).
5. **DRM.** Explicitly don't circumvent Widevine. Detect it and show "this site uses DRM, use the official app." The Cast SDK terms also ban circumventing access protections (https://developers.google.com/cast/docs/terms).
6. **Google Cast SDK, if Zapla also sends to Chromecast.** You must use the standard controls. Receivers must not be cloned (YouMap Cast Receiver was removed from the Amazon store at Google's request, https://www.aftvnews.com/?p=9327). **Recommendation**: never make Zapla TV pretend to be a Cast receiver. Use your own protocol (and optionally FCast).
7. **AccessibilityService (TV remote).** Play restricts it to real accessibility tools or user-defined rule-based automation. Remote-control apps aren't listed as qualifying, so a remote would need a prominent disclosure plus a Play Console declaration plus a video, and launchers and assistants are explicitly excluded (https://support.google.com/googleplay/android-developer/answer/10964491). **Recommendation**: don't use Accessibility on the phone. On the TV side, if Zapla TV / Sedir need key injection, prefer the **Android TV Remote Service v2 protocol** (used by the Google TV app, no ADB needed, pairing code once; https://github.com/tronikos/androidtvremote2) or Zapla TV's own in-app control channel.
8. **ADB-over-network remotes.** These exist on Play and F-Droid, but they require developer mode, which is bad UX and gets a security review. Keep ADB as an "advanced" path, documented, never required.
9. **Local network permission (Android 17).** Apps targeting SDK 37 lose LAN access by default and need `ACCESS_LOCAL_NETWORK`. NSD discovery can use `FLAG_SHOW_PICKER` without the permission (https://developer.android.com/privacy-and-security/local-network-permission). Plan the permission rationale screen now.
10. **Developer verification (2026).** Since Sept 2026, Google is rolling out mandatory developer registration for apps installed on certified devices, including sideloaded ones (https://f-droid.org/en/2026/02/24/open-letter-opposing-developer-verification.html). Even GitHub APK releases will need a registered identity. Budget for it.
11. **Data safety.** Competitors with ad SDKs declare sharing location and personal info. Zapla can honestly declare "no data collected or shared", which is a listing differentiator. Keep it true: no crash SDK that phones home without opt-in.

### (d) Catalog, continue-watching and next-episode UX patterns (Infuse, Plex, Stremio, Google TV)

**Library structure**
- Infuse: automatic Movies / TV Shows / collections, favourites pinned, filters by genre/rating/resolution/watched, poster or list view, optional titles under posters, a watched-indicator overlay, logos instead of text titles, and "Picks of the Day" (https://support.firecore.com/hc/en-us/articles/360015608854).
- Show page: backdrop plus logo, a season picker, an episode list with still, title, runtime and a progress bar, and a big primary button whose label changes (Play S2E5 / Resume 23:14).
- Naming and matching: `Title (Year)`, `Show/Season N/…SxxEyy`, specials in Season 00, anime with an explicit season, `{tmdb-ID}` or `{imdb-ID}` overrides, and local metadata override when TMDB is wrong (https://support.firecore.com/hc/en-us/articles/215090947). For Zapla, web-sourced items need the same parser applied to page `<title>`, og:title, the URL slug and the episode labels on the page.

**Continue Watching / Up Next**
- Infuse "Up Next" home list with user-selectable sections (in progress, recently added, next episodes). "Auto-select next" highlights the next episode after finishing one. Continuous playback is a separate toggle.
- Plex: Continue Watching (in-progress) plus On Deck (the next unwatched episode of shows in progress). The Up Next screen appears at the end or **during final credits** (the TV default). Countdown presets are 5–60 s (15 s default on TV, 10 s on mobile). **Passout protection** stops autoplay after 2 h without interaction. Skip Intro / Skip Credits can be Disabled, Manual (button) or Automatic (https://support.plex.tv/articles/settings-android-tv/, https://forums.plex.tv/t/player-experience/857990). Known bugs to avoid: auto-skip credits breaks playlist advance, Up Next not firing across season boundaries, episodes not marked watched on Android TV.
- Stremio: a Continue Watching row synced across devices, a next-episode prompt from the meta page, and the ability to dismiss items. Bugs: dismissed items come back, and next episode loads a black screen.
- Google TV / Android TV: publish via the **Engage SDK** Continue Watching cluster (max 5 entities per partner; TYPE CONTINUE once watched > 1 min; 16:9 artwork ≥ 200 px tall; never add items the user didn't interact with). Legacy Watch Next loses support in H2 2027 (https://developer.android.com/guide/playcore/engage/faq, https://android-developers.googleblog.com/2026/05/increase-google-tv-app-discovery.html).

**Concrete patterns to copy into Zapla TV**
1. Home = a hero "Continue" row (one card per show, showing the next episode, not the last watched one), then "New from your phone" (recently cast, auto-grouped), then Series, then Films, then Unmatched (with a fix-match CTA).
2. Card states: unwatched (no badge), in-progress (bottom progress bar), watched (check, dimmed); the next episode is badged "S2·E6".
3. A primary button that always does the right thing: Resume / Play next / Play from start. Secondary actions: Episodes, Audio & Subtitles, Mark watched, Fix match.
4. Credits detection: use the IntroDB/TheIntroDB-style community timestamps where available, else the chapter markers, else the last 3–5% of runtime. Show "Next episode in 10" at the bottom right with Cancel focused second.
5. "Are you still watching?" after 3 episodes or 2 h without input.
6. Watched threshold at 90% or credits start. Resume only if more than 1 min watched and less than 95%.
7. Fix-match sheet: the top 5 TMDB candidates with poster and year, plus a search field. Apply the choice to the whole folder or series.
8. Optional, opt-in Trakt scrobble and export/import of history (no Zapla account).

---

## 5. Key sources (additional)
- WVC Play listing and reviews: https://play.google.com/store/apps/details?id=com.instantbits.cast.webvideo
- WVC Receiver: https://play.google.com/store/apps/details?id=com.instantbits.cast.receiver
- WVC receivers page: https://www.webvideocaster.com/receivers
- LocalCast listing and FAQ: https://play.google.com/store/apps/details?id=de.stefanpledl.localcast, https://localcast.app/faq
- 2kit apps: https://play.google.com/store/apps/details?id=de.twokit.castbrowser, https://play.google.com/store/apps/details?id=de.twokit.castbrowsernexusplayer
- Castify: https://play.google.com/store/apps/details?id=com.castify
- Stremio / Plex / Just Player / VLC Play listings (package IDs in section 1)
- Google Cast media support (containers, codecs, WebVTT/TTML, CORS requirement): https://developers.google.com/cast/docs/media
- Infuse: https://firecore.com/infuse
- Plex Android TV settings: https://support.plex.tv/articles/settings-android-tv/
- Stremio Android TV performance docs: https://stremio-docs.pages.dev/troubleshooting/android-tv-performance
- Just Player: https://github.com/moneytoo/Player
