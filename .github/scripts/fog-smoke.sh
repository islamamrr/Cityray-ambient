#!/usr/bin/env bash
# Drives Fog of War down a made-up route in central Cairo on an emulator and takes pictures.
# Fails if it crashes, or if its own map check can't load a map picture.
set -u
mkdir -p smoke
shot() { adb shell screencap -p /sdcard/s.png && adb pull /sdcard/s.png "smoke/$1.png" >/dev/null; }
dump() { adb shell uiautomator dump /sdcard/w.xml >/dev/null 2>&1; adb pull /sdcard/w.xml "smoke/$1.xml" >/dev/null; }

adb install -r -g fogapp/build/outputs/apk/debug/fogapp-debug.apk
adb logcat -c
adb shell am start -W -n dev.carapps.fog/.MainActivity
sleep 5
# North along Qasr al-Aini, then east: about 12 m/s (24 knots), one position a second.
for i in $(seq 0 45); do
  if [ "$i" -lt 28 ]; then lat=$(awk "BEGIN{print 30.0370+$i*0.00011}"); lon=$(awk "BEGIN{print 31.2325+$i*0.00003}")
  else lat=30.0401; lon=$(awk "BEGIN{print 31.2333+($i-27)*0.00012}"); fi
  adb emu geo fix "$lon" "$lat" 20 8 24 >/dev/null
  sleep 1
done
shot driving
sleep 12
shot parked
dump parked
xy=$(grep -oE 'text="Map check"[^>]*bounds="[^"]*"' smoke/parked.xml | grep -oE '[0-9]+' | tail -4 | tr '\n' ' ')
if [ -n "$xy" ]; then set -- $xy; adb shell input tap $((($1+$3)/2)) $((($2+$4)/2)); sleep 20; shot mapcheck; dump mapcheck; fi
adb logcat -d > smoke/logcat.txt
# In the job log too, so a failure can be read without downloading anything.
for f in smoke/parked.xml smoke/mapcheck.xml; do
  echo "== $f"; grep -oE ' text="[^"]+"' "$f" 2>/dev/null
done
echo "== map log"; grep -iE "OsmDroid|FogRecorder| Fog " smoke/logcat.txt | sort -u -k6 | tail -30
if command -v convert >/dev/null; then
  for f in driving parked mapcheck; do
    [ -f "smoke/$f.png" ] || continue
    echo "PICTURE $f $(convert "smoke/$f.png" -resize 540x -quality 60 jpg:- | base64 -w0)"
  done
fi
grep -n -A40 "FATAL EXCEPTION" smoke/logcat.txt && { echo "::error::Fog of War crashed"; exit 1; }
adb shell pidof dev.carapps.fog || { echo "::error::Fog of War is not running"; exit 1; }
grep -q "The map server works" smoke/mapcheck.xml || { echo "::error::Map check did not pass"; exit 1; }
