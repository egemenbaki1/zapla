# Testing Zapla

Before a stable release, verify every item below. Prereleases must identify outstanding device tests. Run it again after any change to the area it covers.

## Automatic (CI runs these on every push)

- `./gradlew :tv:testDebugUnitTest` — the catalog's title parser: series (SxxExx, "N. Sezon M. Bölüm", NxM, Season/Episode,
  episode only, from the address), films (year, "film"), file names (`Show.S01E02.1080p.mkv`), trailers kept out of the
  episode list. Every wrongly sorted title found in real use becomes a new test here first.
- `./gradlew :phone:assembleRelease :tv:assembleRelease` — both apps build.

## On a real phone and TV

Pairing and connection
- [ ] A fresh phone finds the TV by itself (same Wi-Fi) and shows its name.
- [ ] Pairing: the code is asked **once**; after closing and reopening the app it is not asked again.
- [ ] TV restarted, or Zapla TV updated: the phone finds it without opening Zapla on the TV, and without a new code.
- [ ] First launch on a TV in English or Turkish asks no language question; it just uses the TV's language.
- [ ] TV on another app (YouTube, home screen): sending a video still opens it on the TV.

Sending and playback
- [ ] A video page (a Turkish series site, YouTube, a direct .mp4/.m3u8 link) plays on the TV; ads do not.
- [ ] A video from the phone's gallery plays on the TV.
- [ ] Stop half way, send it again: it resumes where it stopped.
- [ ] Audio and subtitle tracks can be changed; an unusual format falls back to libVLC and plays.

Remote
- [ ] Arrows, OK, Back, Home, Menu, volume and play/pause work from the phone.
- [ ] Typing: Latin letters always; Turkish letters (ç ğ ı ö ş ü) once Zapla's accessibility service is on.

Catalog
- [ ] A series episode appears under Series › the show, in season/episode order; the next unwatched one has focus.
- [ ] A film appears under Films with its year; anything else under Other.
- [ ] With a TMDB key: posters and genres appear; without one, nothing breaks.
- [ ] Long press / Menu on an item removes it.

With Sedir Launcher installed
- [ ] The home screen shows Zapla's continue-watching shelf (with posters when TMDB is on) and opens the item at the
      saved position.
- [ ] Sedir's Catalog key opens Zapla's catalog.
- [ ] Install order does not matter (Zapla first or Sedir first).

## Optional keyboard and privacy

- [ ] Connect → Privacy and licenses opens the policy and tabs on the TV.
- [ ] Connect → Phone keyboard explains access before opt-in. Cancel leaves the setting unchanged.
- [ ] Test consent and revocation on a dedicated device. Check that protected inputs are skipped by the accessibility helper.
- [ ] Upgrade the phone app from 1.0.0 and confirm the chosen language persists.
