# Changelog

## Unreleased (next: 1.1.0-beta07)

- New (TV, accessibility): **Mono sound**. Every channel carries the mix of all of them, for viewers who hear with one ear; changes at once while playing. In the player menu, the phone's player settings and /control `mono`; off by default. Measured on the emulator with a left-only stereo clip: on, all frames with differing channels were made equal; off, none. Does not apply to Dolby passed through to the TV or receiver; not in VLC; the phone row was not run.
- Fixed (TV): spoken subtitles read overlapping lines only once and roll-up captions only for their new words; no endless retries without a speech engine; the film's sound no longer jumps up between two lines and comes back even if the engine never reports the end. Two quick subtitle-delay changes no longer lose hand-picked tracks, and putting them back is not saved as a new series preference.
- New (TV, accessibility): **Read subtitles aloud** (spoken subtitles). Each new line of the subtitle track that is on is read in that track's language while the film's sound drops to 30%; for viewers who cannot see or quickly read subtitles. In the player menu, the phone's player settings and /control `spokensubs`; off by default. Measured on the emulator (4 of 5 test lines read, the music-only line skipped, sound 0.3 → 1.0 around each line). The phone row was not run; not in VLC.
- Fixed (TV): track names no longer repeat a note the label already has ("Türkçe 5.1 · 5.1", a second Dolby or forced note, "BETİMLEME · sesli betimleme"); 8-channel audio is now called 7.1. In VLC, the player bars come back after the settings menu closes on a paused video (emulator screenshot).
- Fixed (TV): changing the subtitle delay no longer resets hand-picked audio and subtitle tracks (an audio description or SDH track fell back to the first track of that language); subtitles turned off stay off.
- TV: audio-description, hard-of-hearing (SDH) and commentary tracks now say so in their name in the player menu and on the phone, unless the name already does. Labels starting with the language name ("Türkçe …") were also missing the "forced" and Dolby notes; fixed.
- TV: the phone can now list and pick audio and subtitle tracks while VLC plays (/tracks was empty there). The VLC settings menu no longer opens on the error screen and hides the player controls while open.
- TV: videos that play in VLC (files ExoPlayer can't open) now have the same settings menu (subtitles, subtitle delay, speed, audio delay, sleep timer), and the phone's controls for these now work there too; before, VLC only understood play, pause and seek.
- TV: **the player's own settings menu** — Menu (or the remote's settings/captions key, or Up while the controls are hidden) opens subtitles, subtitle look (yellow outline for low vision), subtitle delay, audio track, subtitle size, speed, clear dialogue, audio delay, sleep timer and picture shape on the TV, so someone with just the remote no longer needs the phone. Left/Right change, Back closes only the menu; it never closes by itself, and each row is read by TalkBack and the spoken guide.
- New: **Clear dialogue** (Connect › Clear dialogue): lifts the speech band, lowers rumbling lows and holds down sudden loud sounds, for hard-of-hearing viewers and late nights. Changes the sound at once while playing (Android 9+; not for sound passed through to an amplifier or the VLC player).
- Phone settings: TalkBack now says which language is selected, and the posters button reads "Turn posters on" (it sounded like a status).
- Phone remote with TalkBack: the arrow keys, OK, volume and delete now work with a double tap (they only listened to touches before), and the position bar is a named slider that moves a twentieth at a time.
- The TV's spoken guide reads short messages (pairing code, "Phone paired", "Added to favourites"…) and notifications from the phone. Before, only focused items were read.
- Zapla TV follows the TV's text size setting (up to 1.3×): small text grows, titles keep their drawn size. Before, every text was a fixed size.
- The phone no longer shows a video stopped on the TV's error screen as playing.
- Sleep timer: a minute before the player closes, it says so (and the spoken guide reads it); any key gives 15 more minutes without also seeking or pausing. The player's notices are now read by TalkBack (live region) and the spoken guide.
- The TV's audio description setting also applies during the video: turning it on switches to the described soundtrack at once.
- The TV's caption settings now apply during the video too: turning captions on brings sound-describing subtitles on at once, turning them off goes back to Zapla's choice, and a new caption size or style shows straight away.
- Spoken guide on the TV: says what the remote's focus is on without TalkBack (Connect page, or Playback settings on the phone); silent while TalkBack runs.
- Subtitles use the caption style preset chosen in the TV's accessibility settings, unless a Zapla look was picked on the phone.
- The player follows the TV's accessibility settings: with captions on, subtitles stay on even in the soundtrack's language, sound-describing (SDH) tracks come first and the text uses the caption size set there; with audio description requested (Android 13+), the described soundtrack is chosen.
- On a video with no sound track and no subtitles the player's settings menu no longer shows an "Audio" row that opened an empty list and held the remote's focus.
- English counts read correctly ("1 season, 1 episode", not "1 seasons, 1 episodes"); screen-reader names checked on every TV screen, none missing.
- The player's settings menu (speed, audio, subtitles) is TV-sized: larger text and rows, no longer covering the gear.
- Match frame rate (off by default; phone → Player settings): the TV switches to a refresh rate that fits the video (23.976, 25, 29.97 fps), so films don't judder; it goes back when the player closes. Works in the VLC player too (not for WMV, which carries no frame rate).
- An episode counts as watched once the series' learned credits begin, so stopping at the credits no longer leaves it on the home as "5 min left". The library's watched mark uses the same rule (a 4-minute clip was marked watched after one minute).
- Accessibility: the player's centre message (connection lost, errors, preparing) sits on a dark panel instead of straight on the picture, and the VLC player's time bar has a darker shade so the time reads on a white frame. The VLC player no longer calls every file "LIVE".
- Accessibility: the player's title bar stays readable on bright pictures (a darker, longer shade behind it) and the red ZAPLA badge uses a deeper red so its small letters meet 4.5:1. New `scripts/kontrast.py` measures text contrast on the TV screens; the home pages and the series screen already passed.
- Audio delay (lip sync): phone › Playback settings › Audio delay, −1 to +0.5 s. Brings late Bluetooth, hearing-aid and soundbar sound back in line with the picture; applies at once, kept per TV. Measured: the gap between the picture shown and the sound moved by exactly the delay set.
- Live streams recover: falling behind the live window goes back to the live edge instead of an error (before, it switched to VLC, which crashed on it); a live stream stuck loading for 20 s jumps back to live and reloads. At most 4 times in 5 minutes.
- Credits, learned: skip a series' credits by hand once (a skip in the last 8 minutes that reaches the last minute) and the next-episode card comes as the credits begin in later episodes, instead of the fixed last 2.5 minutes.
- Skip intro, learned: skip an episode's intro by hand once (arrows or the phone) and the next episodes of that series offer "OK ⏭ Girişi atla" at the same moment. No database or account.
- Fix: quick Right/Left presses while the controls are open now all seek (before, the presses after the controls opened moved between buttons: 4 of 9 seeked).
- Title matching: a fifth blind set of 90 titles scored 83.3% before the fix and 100% after; the other five sets stay at 100%. Now understood: ordinal and roman-numeral seasons ("İkinci Sezon", "Season IV", "Mob Psycho 100 II - 03"), IPTV language prefixes ("TR |"), "Part 2 - Episode 4", "S4, Ep2", "#5", and film sites without a year ("Tek Parça izle").
- Measurement: `scripts/oturum.sh` records a long session minute by minute (position, frames shown/dropped, memory, still-watching prompt); `/status` now reports `framesShown` and `framesDropped`. A 125-minute emulator session played without a stop, buffering or memory growth (`docs/olcum/oturum-2saat-emulator.tsv`).
- Phone (Play build): the TV installer that downloads an APK from GitHub is compiled out entirely (it was already unreachable from the UI); the store APK carries no download address. No video download feature exists in either build.
- Screen reader: the Connect screen's settings are read with their state ("Phone keyboard, off. Select to turn on"), computed when read, so it is right after returning from system settings.
- Screen reader labels on the series page and on every button whose text changes (Play/Resume/Next, Favourite…): read without symbols; episode cards read "Episode 3, Season 1, watched".
- Zapla TV for screen readers: the menu and home cards now have spoken labels ("Home" instead of "⌂ Home"; "Gece Treni, season 1, episode 3, 1 minute left" instead of the S01E03 code, a placeholder letter and an IP address).
- Phone settings: "Install on TV" (USB debugging) is now folded under "Advanced"; most people pair the remote with a code and get Zapla TV from Play.
- Phone keyboard without Zapla TV: once the phone is paired with the TV's own remote service, typed text goes into the text box the TV shows, Turkish letters included (Android TV Remote v2 batch edit). Tested against a pretend TV; not yet on a real one.
- Better sorting of sent titles into series and films. A fourth blind set of 90 titles scored 86.7% before the fix and 100% after; the other four sets stay at 100%. Now understood:
  - anime release titles ("[Group] Name - 05 (1080p)");
  - "S2 B48", "S2 Ep12" and "Name - E03";
  - `/season/4/episode/8` addresses;
  - generic titles such as "Player", which now take the name from the address.

  Live streams numbered like episodes stay out of the series list.
- A Google Play build (`:tv:bundleStore`, `:phone:bundleStore`) without the ADB paths that Play's device-abuse policy rejects.
  - On the TV, remote keys go only through the TV's own remote service: `/key` answers `noadb` and the phone asks to pair the remote. Volume still works.
  - Typing goes only through the accessibility helper (`/text` answers `helper` otherwise).
  - The phone has no "Install on TV" section.
  - R8 leaves no ADB connection code in either store APK (checked in the APKs).
  - Tried on the Google TV emulator. GitHub releases are unchanged.
- Home has a "Waiting for a match" rail: series and films TMDB found nothing for (no poster, no genre), each marked FIX MATCH. Choosing one opens "Fix the match" at once (search under another name, pick, or "None of these"); a picked or dismissed title leaves the rail. "None of these" is now kept apart from TMDB's own empty answer, and the film and series lines say "TMDB: not found" for titles TMDB couldn't find. Tried on the emulator with a local stand-in for TMDB: an unknown film appeared in the rail, a search under another name matched it, and "None of these" removed another.
- Subtitle delay now works for subtitles inside the video file too (MKV, MP4), not only for separate subtitle files: the subtitle track is re-timed as it is read, earlier or later, and playback picks up where it was. Tried on the emulator with an MKV whose subtitle starts at 5 s: +4 s hid it at 6 s and showed it at 10 s; −3 s showed it at 3 s.
- Phone remote without USB debugging (first step). Settings › Remote › "Pair the remote" pairs once with the 6-character code that Google TV and Android TV show, using the TV's own remote service (the protocol the Google TV phone app uses: TLS on ports 6467/6466, this phone's own certificate). After that, remote keys, volume and the phone's volume buttons go straight to the TV, and Zapla TV does not have to be running. Without pairing, keys go through Zapla TV as before. Tested in unit tests against a pretend TV on the computer (pairing, code check, pings, keys, links) and the screen and the "didn't answer" path on the emulator; the emulators have no working remote service, so it is not yet tried on a real TV.
- Watch later on TV. On the phone, a long press on the send key saves the page to the TV instead of playing it now. Home shows it at once under "Sent from your phone" (marked WATCH LATER, with Remove); choosing it finds the video on the page and plays it, and it leaves the list as soon as it starts. The list is part of the library backup.
- Ready for Android 17's local network permission. Both apps declare ACCESS_LOCAL_NETWORK and ask for it when they target API 37 on an Android 17 device (the phone before it looks for the TV, the TV when it opens); below target 37 the system still grants it with internet access, so nothing changes today.
- Fix the match for films too. A film's card on Home and in Films shows its TMDB match ("TMDB: Silent Harbour (2023) · chosen by you") and has a "Fix the match" button with the same list as series; the Films rails move the film to its right genre at once. Films that belong to two genres no longer leave an empty heading in the second one.
- One "Continue watching" row on Home, as Infuse and Netflix do it: each series has one card, the half-watched episode or, once that is finished, the next one; films and other videos sit among them by when you last watched. The separate "Next episodes" row is gone from Home (the Series section keeps it).
- Fix the match. A series page now says which TMDB entry it was matched to ("TMDB: Night Train (2024)"), and "Fix the match" lists TMDB's first answers with year and a line of summary, plus "Search another name…" and "None of these". The choice holds for the whole series (genres, where it streams) and is marked "chosen by you"; automatic matching never overwrites it. Shown only when TMDB is on.
- Reopening a show no longer waits 75 seconds on a dead page. When Zapla reopens something from Google TV's or Sedir's "Continue" row, it first looks for the video on its page again; if that page is gone (404/410) or the site can't be reached, it now gives up after 2 seconds and plays the saved copy from where you left off. A "checking your browser" page (403, 429, 503) still gets 20 seconds. On the emulator: 75 s of "Preparing the video" became 4 s to the picture.
- Your library follows you to a new TV. The TV's watch history, favourites, series matches and track languages used to live only on the TV and were lost when Zapla was reinstalled or the TV replaced (Zapla could read a backup but never wrote one). Now the phone keeps a copy of each TV's library; when it meets a TV with an empty library it offers "Bring your library to this TV?", and the copy is merged entry by entry (nothing on the TV is replaced). New `GET /backup` and `POST /restore` on the TV (paired phones only).
- A dropped connection no longer ends the video. When Wi-Fi or the phone's connection drops in the middle of a video, Zapla shows "Connection lost · reconnecting…" and tries again every 4 seconds for up to 3 minutes, then carries on from the same spot. Before, it showed an error after about 12 seconds and stayed there even when the network came back.
- Measured speed: the TV now records how long it takes from the phone's "send" to the first picture (`firstFrameMs` in `/status`), and `scripts/olc.sh` repeats a send and reports the median and worst. First results in `docs/OLCUM.md` (emulator, local network: 355 ms median for MP4, 379 ms for MKV).
- Short videos are no longer marked watched too early. "Watched" meant "last 3 minutes", so a 4-minute clip counted as watched after one minute and started over next time. Now: 90 % seen (Plex), or the last 3 minutes only for videos of 20 minutes or more (credits).
- Subtitle look: white with a black outline and no box is now the default (Netflix and Infuse do this; it hides less of the picture). The phone's player settings has a new "Subtitle look" choice: white outline, dark box (the old look) or yellow outline. The choice is kept.
- Audio and subtitle choices are remembered per series. Pick the original audio with English subtitles (from the phone or the TV's own track menu) and the next episode starts that way, instead of going back to Turkish each time; subtitles switched off stay off. Turkish audio no longer switches Turkish subtitles on by itself (the player picked them whatever the audio); choosing them once keeps them for that series.
- The TV can sleep again when nothing plays. Zapla kept the screen on for as long as the player was open, so a paused, finished or failed video, or the "Still watching?" question, held the TV awake all night with a still frame on it. Now the screen is kept on only while a video plays or loads (both players, like Netflix and YouTube); paused, the TV's own screensaver and sleep timer work. If "Still watching?" gets no answer for 10 minutes, the player closes and frees the decoder. The phone no longer reads a finished video as "playing".
- The phone's remote now works while a video plays in VLC (wide format support). Before, the phone said "Playback ended" and play, pause and seek did nothing once a video had moved to VLC; now it shows position, length and pause state and its buttons act on VLC. When VLC cannot play a video either, the TV and the phone explain why in plain words (from the first player's reason), and a file VLC could not read at all no longer closes silently as if it had finished.
- Title matching measured on a third blind set (99 titles written without looking at the parser: SxxExx and 1x05 names, English "Season 2 Episode 8", channel tags, emoji, address-only pages): 96/99 = 97.0% blind, then 100%. Fixed: a page whose title only names the channel ("Kanal D canlı") now takes the show from its address, skipping folders such as /bolumler/; dotted names such as G.O.R.A. keep their capitals and dots.
- The phone's remote says why too. When the TV can't play a video, the phone shows the same plain reason and advice as the TV instead of "Your TV couldn't play this video", also when the TV refused before playing (it used to say "Playback ended"). An old error no longer shows after the player is closed.
- "Why didn't it play?" in plain words. A failed video now says what happened and the one thing to try: the site refused it (expired link), the video is gone (404), the site's server is down, the TV is offline, the TV can't reach your phone (same Wi-Fi, screen on, guest networks), copy protection (open it in its own app), a format this TV can't decode (pick a lower quality), a damaged file, or a live stream that moved on. The technical code stays as a small line for support. A phone at home that doesn't answer is reported at once instead of after a minute of retries.
- Continue watching outside Zapla. Half-watched videos and next episodes are published to Android's Watch Next list, so Google TV's own home and launchers such as Sedir show them; a card opens Zapla TV, which finds the video again on its page and resumes. Posters are shared through a read-only provider by hashed file name; the list follows the history (a finished video leaves it). Tested on the Google TV 16 emulator: a 4-minute-in test episode appeared in Sedir's Continue panel and opened Zapla TV.
- The catalog reads titles better: what is a film, which season and episode, what is a trailer, a review or music. On three sets of real titles (126 + 150 + 150, the last two not seen while writing the rules) it now sorts 100% correctly, also on the TV itself; it was 81.7%. Turkish letters (İ/ı) and word edges are handled the same on the TV as in tests.
- "Are you still watching?" After three episodes in a row with no key pressed, or two hours without one, Zapla TV asks before playing the next episode. Any key on the remote, or a command from the phone, counts as watching.
- The red LIVE badge appears only for real live streams. A file with no sound says so plainly instead of suggesting a different stream list.
- Posters and summaries can come with Zapla's own TMDB key, so users need not bring one (the key is added at build time and never committed).
- Tested on a Google TV 16 emulator: pairing works, and a sent 1080p video starts playing in about half a second.

## 1.1.0-beta06 — Candidate

- A series page shows where the series streams legally in your country ("Streaming on: Netflix · …", rent or buy when it does not stream), from TMDB's watch-provider data (JustWatch). Only with a TMDB key; cached for a week.
- Sedir Launcher (beta17) reads the "Continue watching" shelf again and opens it in Zapla TV.

## 1.1.0-beta05 — Candidate

- Manage optional TV keyboard consent from Connect. Read privacy disclosures on both devices.

- Share an alarm from the phone and navigate back with the system gesture.
- Find the Sedir QR transfer option even when Zapla TV is disconnected.
- Include 32-bit and 64-bit ARM playback libraries in the TV package.

Device verification pending. Use matching signed packages for Sedir and Zapla TV.

## 1.0.0 — 2026-12-06

First public release of **Zapla**, a free and open-source alternative to Web Video Caster.

- Phone: find the video on any page and send it to the TV with ads blocked; play videos stored on the phone; full
  remote with keyboard (keys and typing go to Zapla TV).
- TV: player with resume, audio and subtitle tracks, libVLC fallback for any format.
- Catalog: every video you send is sorted into Series (show, season, episode), Films (name, year) and Other.
  Optional genres, posters and summaries with your own free TMDB key.
- Turkish and English on the phone and the TV; the language follows the device or is picked in settings.
- Works with Sedir Launcher: its home screen shows Zapla's continue-watching shelf and opens the catalog.
- Fixed: the phone asked for the pairing code again and again.
