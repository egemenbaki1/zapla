# Releasing Zapla

Zapla is published as signed APKs on GitHub Releases. There is no store listing, no account and no server.

## Distribution candidates

Use a private signing properties file outside the checkout. Set `SEDIR_SIGNING_PROPERTIES`
to its absolute path and use an absolute `storeFile` path inside it. Run:

```sh
./gradlew -Pdistribution=true :phone:testDebugUnitTest :phone:lintDebug :phone:assembleRelease :phone:bundleRelease :tv:testDebugUnitTest :tv:lintDebug :tv:assembleRelease :tv:bundleRelease
```

Verify each APK with `apksigner verify --verbose --print-certs` against the
published 1.0.0 certificate SHA-256
`7465df511b398adf390a50b0af987129125bc6393cdf1b4113949373d811540d`.
Use APKs for direct installs. Keep AABs separate for store review.
A test-signed install cannot be updated in place with the distribution APK.
Do not remove user data to work around a signing mismatch.

## Every release

1. **Real-device check.**
   ```sh
   # on a real phone and TV: pair, send a page video and a phone video, remote keys and typing, catalog sorting
   ```
   Look at every screenshot; a release with a broken theme or a crash does not ship.
2. **Changelog.** Add a `## x.y.z — YYYY-MM-DD` section at the top of `CHANGELOG.md`: what changed, in plain words.
3. **Tag.** `sh scripts/release.sh x.y.z` runs the unit tests and the release build, bumps `zaplaVersionCode` /
   `zaplaVersionName` in `build.gradle`, commits and tags `vx.y.z`.
4. **Push.** `git push origin main vx.y.z`. The `build` workflow tests, builds, signs and drafts the release
   with the APKs, `SHA256SUMS.txt` and the changelog section as notes. Review the draft and device results before publication.

## Signing key

Sedir Launcher and Zapla are signed with **the same key**: Sedir reads Zapla's shelf through a signature permission.

- Locally: `keystore.properties` in the project root (ignored by git) with `storeFile`, `storePassword`, `keyAlias`,
  `keyPassword`. Without it the release build uses the debug key (local testing only).
- CI: repository secrets `SIGNING_KEY_BASE64` (the .jks file, base64), `SIGNING_STORE_PASSWORD`, `SIGNING_KEY_ALIAS`,
  `SIGNING_KEY_PASSWORD`.
- Without CI secrets (the current setup): build locally with the key, then create the release on GitHub by hand.
  ```sh
  SEDIR_STORE_FILE=C:/anahtarlar/sedir-upload.jks SEDIR_STORE_PASSWORD=... SEDIR_KEY_ALIAS=sedir   SEDIR_KEY_PASSWORD=... ./gradlew assembleRelease
  ```
  Upload the APKs and `SHA256SUMS.txt` to a new release for the tag. CI builds every push but publishes a release
  only when `SIGNING_KEY_BASE64` is set, so a pushed tag never ships debug-signed APKs.
- Keep two backups of the key file and its passwords. A lost key means users must uninstall to update.

## Versioning

`MAJOR.MINOR.PATCH`. Patch: fixes. Minor: new features, compatible. Major: a change that breaks the Sedir ↔ Zapla link
or the theme format (`docs/THEME-SPEC.md` `format`).

## Google Play build

`store` is a build type next to `release`: the same code and signing, without the ADB paths. Play's device-abuse policy rejects them.
- **Zapla TV** (`BuildConfig.SELF_ADB` false):
  - `/key` answers `"error":"noadb"` for every key except volume, and the phone then asks to pair the remote (Settings › Remote, the TV's own remote service).
  - `/text` types only through the accessibility helper and otherwise answers `"mode":"helper"`.
- **Zapla phone** (`BuildConfig.ADB_TOOLS` false): no "Install on TV" section, because Zapla TV comes from Play.

R8 removes the ADB connection code from both store APKs.

```sh
./gradlew -Pdistribution=true :phone:bundleStore :tv:bundleStore   # AABs for Play; assembleStore for test installs
```

GitHub releases stay on `release`, with every feature.
