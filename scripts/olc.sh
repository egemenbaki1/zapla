#!/usr/bin/env bash
# Zapla: time from the phone's "send" (/play) to the first picture on the TV.
#   scripts/olc.sh <adb-serial> <video-url> [runs=5]
# Needs: Zapla TV paired, its token in $ZAPLA_TOKEN (never written to disk by this script), adb.
# Each run: open Zapla's home, POST /play, poll /status for firstFrameMs, stop. Prints every run, median and worst.
set -euo pipefail
SERIAL=${1:?adb serial}; URL=${2:?video url}; RUNS=${3:-5}
: "${ZAPLA_TOKEN:?set ZAPLA_TOKEN}"
ADB="adb -s $SERIAL"
$ADB forward tcp:8686 tcp:8686 >/dev/null
H="X-Zapla-Token: $ZAPLA_TOKEN"
times=()
for i in $(seq 1 "$RUNS"); do
  MSYS_NO_PATHCONV=1 $ADB shell am start -n com.zapla.tv/.ReadyActivity >/dev/null; sleep 4
  curl -s -o /dev/null -H "$H" -H "Content-Type: application/json" \
       -d "{\"url\":\"$URL\",\"title\":\"olcum $i\"}" http://127.0.0.1:8686/play
  ms=""
  for _ in $(seq 1 60); do
    ms=$(curl -s -H "$H" http://127.0.0.1:8686/status | sed -n 's/.*"firstFrameMs":\([0-9]*\).*/\1/p')
    [ -n "$ms" ] && break; sleep 0.5
  done
  echo "run $i: ${ms:-timeout} ms"; [ -n "$ms" ] && times+=("$ms")
  curl -s -o /dev/null -H "$H" -H "Content-Type: application/json" -d '{"action":"stop"}' http://127.0.0.1:8686/control; sleep 2
done
printf '%s\n' "${times[@]}" | sort -n | awk '{a[NR]=$1} END {if (NR) printf "median %d ms, worst %d ms (%d runs)\n", a[int((NR+1)/2)], a[NR], NR}'
