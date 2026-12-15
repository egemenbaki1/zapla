#!/bin/sh
# Cuts a Zapla release: checks, version bump, tag. CI builds, signs and drafts the APKs from the tag.
#   sh scripts/release.sh 1.0.1
# Needs: a clean working tree on main, a "## <version>" section in CHANGELOG.md.
set -eu
V="${1:?usage: release.sh <version, e.g. 1.0.1>}"
cd "$(dirname "$0")/.."
[ "$(git branch --show-current)" = main ] || { echo "release from main only"; exit 1; }
echo "$V" | grep -Eq '^[0-9]+\.[0-9]+\.[0-9]+$' || { echo "version must look like 1.2.3"; exit 1; }
[ -z "$(git status --porcelain)" ] || { echo "commit or stash your changes first"; exit 1; }
grep -q "^## $V" CHANGELOG.md || { echo "add a '## $V' section to CHANGELOG.md first"; exit 1; }
git rev-parse "v$V" >/dev/null 2>&1 && { echo "tag v$V exists"; exit 1; }

./gradlew -q testDebugUnitTest lintDebug assembleRelease bundleRelease

code=$(sed -n 's/.*zaplaVersionCode = \([0-9]*\).*/\1/p' build.gradle)
sed -i "s/zaplaVersionCode = $code/zaplaVersionCode = $((code + 1))/; s/zaplaVersionName = '[^']*'/zaplaVersionName = '$V'/" build.gradle
git add build.gradle
git commit -q -m "Release $V"
git tag -a "v$V" -m "Zapla $V"
echo "Tagged v$V (versionCode $((code + 1))). Push with: git push origin main v$V"
