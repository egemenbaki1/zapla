# Releasing Zapla

Zapla is published as signed APKs on GitHub Releases. There is no store listing, no account and no server.

## Every release

1. **Real-device check.**
   ```sh
   # on a real phone and TV: pair, send a page video and a phone video, remote keys and typing, catalog sorting
   ```
   Look at every screenshot; a release with a broken theme or a crash does not ship.
2. **Changelog.** Add a `## x.y.z — YYYY-MM-DD` section at the top of `CHANGELOG.md`: what changed, in plain words.
3. **Tag.** `sh scripts/release.sh x.y.z` runs the unit tests and the release build, bumps `zaplaVersionCode` /
   `zaplaVersionName` in `build.gradle`, commits and tags `vx.y.z`.
4. **Push.** `git push origin main vx.y.z`. The `build` workflow tests, builds, signs and publishes the release
   with the APKs, `SHA256SUMS.txt` and the changelog section as notes.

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
