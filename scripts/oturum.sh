#!/usr/bin/env bash
# Zapla: a long playback session on the TV, sampled every minute (ACIKLAR #4, "2 saatlik oturum").
#   scripts/oturum.sh <adb-serial> <video-url> [minutes=125] [out=build/oturum.tsv]
# Needs: Zapla TV paired, its token in $ZAPLA_TOKEN (never written to disk by this script), adb.
# Each minute: position, playing/buffering, frames shown and dropped (ExoPlayer decoder counters), Zapla TV's memory
# (total PSS), and whether the "still watching?" question is on screen. The video should be longer than the session.
set -uo pipefail
SERIAL=${1:?adb serial}; URL=${2:?video url}; MIN=${3:-125}; OUT=${4:-build/oturum.tsv}
: "${ZAPLA_TOKEN:?set ZAPLA_TOKEN}"
ADB="adb -s $SERIAL"
export MSYS_NO_PATHCONV=1
mkdir -p "$(dirname "$OUT")"
$ADB forward tcp:8686 tcp:8686 >/dev/null
H="X-Zapla-Token: $ZAPLA_TOKEN"
$ADB shell am start -n com.zapla.tv/.ReadyActivity >/dev/null; sleep 4
curl -s -o /dev/null -H "$H" -H "Content-Type: application/json" -d "{\"url\":\"$URL\",\"title\":\"oturum\"}" http://127.0.0.1:8686/play
printf 'minute\tposition_s\tplaying\tbuffering\tframes_shown\tframes_dropped\tpss_kb\tasking\n' > "$OUT"
start=$(date +%s)
for m in $(seq 1 "$MIN"); do
  sleep $(( start + m * 60 - $(date +%s) ))
  st=$(curl -s -m 5 -H "$H" http://127.0.0.1:8686/status)
  f() { echo "$st" | sed -n "s/.*\"$1\":\([^,}]*\).*/\1/p"; }
  pss=$($ADB shell dumpsys meminfo com.zapla.tv | sed -n 's/.*TOTAL PSS: *\([0-9]*\).*/\1/p; s/^ *TOTAL *\([0-9]*\).*/\1/p' | head -1)
  ask=$($ADB shell uiautomator dump /sdcard/o.xml >/dev/null 2>&1; $ADB exec-out cat /sdcard/o.xml | grep -ci "izliyor musunuz\|still watching")
  printf '%s\t%s\t%s\t%s\t%s\t%s\t%s\t%s\n' "$m" "$(f position)" "$(f playing)" "$(f buffering)" "$(f framesShown)" "$(f framesDropped)" "$pss" "$ask" >> "$OUT"
done
curl -s -o /dev/null -H "$H" -H "Content-Type: application/json" -d '{"action":"stop"}' http://127.0.0.1:8686/control
echo "done -> $OUT"
