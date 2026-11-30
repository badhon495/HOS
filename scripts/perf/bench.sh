#!/usr/bin/env bash
# Performance check on a connected phone, against the .bench build (own package id: never touches the real app).
#
# One-time setup:
#   python3 scripts/perf/heavy_backup.py && adb push heavy-backup.json /sdcard/Download/
#   ./gradlew :app:assemblePlayBenchmark && adb install -r app/build/outputs/apk/play/benchmark/app-play-benchmark.apk
#   open the .bench app, skip onboarding, Settings > Backup & data > Restore from backup > heavy-backup.json
#
# Run:  scripts/perf/bench.sh [apk]   (with an apk: installs it first, keeping the restored data)
# Prints cold start, scroll frame times per tab, and app CPU per habit tick / month switch.
# Compare runs before and after a change; janky % and CPU per action matter more than single numbers.
set -u
P=com.badhon495.hos.bench

nodes() { adb shell uiautomator dump /sdcard/ui.xml >/dev/null; adb shell cat /sdcard/ui.xml; }
# Centre "x y" of the last node whose text or content-desc starts with $1.
xy() {
  local b
  b=$(nodes | grep -oE "(text|content-desc)=\"$1[^\"]*\"[^>]*bounds=\"\[[0-9]+,[0-9]+\]\[[0-9]+,[0-9]+\]\"" \
    | grep -oE '\[[0-9]+,[0-9]+\]\[[0-9]+,[0-9]+\]' | tail -1)
  [ -z "$b" ] && { echo "not found: $1" >&2; return 1; }
  set -- $(echo "$b" | tr '[],' '   ')
  echo "$(( ($1 + $3) / 2 )) $(( ($2 + $4) / 2 ))"
}
tap() { local p; p=$(xy "$1") && adb shell input tap $p; }
frames() { adb shell dumpsys gfxinfo $P | grep -E 'Total frames|Janky frames:|50th|90th|99th|Slow UI' | head -6 | tr '\n' '|'; echo; }
cpu_ms() { adb shell cat /proc/"$(adb shell pidof $P)"/stat | awk '{print ($14 + $15) * 10}'; }
per_action() { # label, repeats, command
  local label=$1 n=$2 total=0 a b; shift 2
  for _ in $(seq "$n"); do a=$(cpu_ms); eval "$@"; sleep 2.5; b=$(cpu_ms); total=$((total + b - a)); done
  echo "$label: $((total / n)) ms CPU per action"
}

if [ $# -ge 1 ]; then
  adb install -r "$1" >/dev/null || exit 1
  # Like a real install: first launch lets ProfileInstaller write the baseline profile, then compile with it.
  # Without this the app runs interpreted and every number is meaningless.
  adb shell am start -W -n $P/com.hos.app.MainActivity >/dev/null; sleep 12; adb shell am force-stop $P
  adb shell cmd package compile -m speed-profile -f $P >/dev/null
fi
adb shell dumpsys package dexopt | grep -A3 "\[$P\]" | grep -o 'status=[a-z-]*'

echo "== cold start"
for _ in 1 2 3 4 5; do adb shell am force-stop $P; sleep 1; adb shell am start -W -n $P/com.hos.app.MainActivity | grep TotalTime; done
sleep 4
for t in Home Budget Habits Tasks; do
  adb shell dumpsys gfxinfo $P reset >/dev/null; tap "$t" || continue; sleep 2.5
  for _ in 1 2 3 4; do adb shell input swipe 540 1900 540 500 120; sleep 0.7; done
  for _ in 1 2; do adb shell input swipe 540 500 540 1900 120; sleep 0.7; done
  echo "== $t scroll"; frames
done

tap Habits; sleep 3
per_action idle 3 true
# Find targets first: a UI dump during timing would add the app's accessibility work to the numbers.
tick=$(xy "Habit 2, Today")
per_action "habit tick (Habit 2, today)" 6 "adb shell input tap $tick"
tap Budget; sleep 2; tap Stats; sleep 3
prev=$(xy "Previous month"); next=$(xy "Next month")
per_action "stats month back+forward" 3 "adb shell input tap $prev; sleep 1.2; adb shell input tap $next"
