#!/usr/bin/env bash
# Drives Fog of War down a made-up route in central Cairo on an emulator and takes pictures.
# Fails if it crashes, or if its own map check can't load a map picture.
set -u
mkdir -p smoke
shot() { adb shell screencap -p /sdcard/s.png && adb pull /sdcard/s.png "smoke/$1.png" >/dev/null; }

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
# Stand still, so the parked buttons come back.
for i in 1 2 3; do adb emu geo fix 31.23546 30.0401 20 8 0 >/dev/null; sleep 2; done
sleep 6
shot parked
# "Map check" is the fourth of the five buttons: 56 dp above the bottom edge, 72 dp tall.
read -r w h <<<"$(adb shell wm size | grep -oE '[0-9]+x[0-9]+' | tail -1 | tr x ' ')"
d=$(adb shell wm density | grep -oE '[0-9]+' | tail -1)
adb shell input tap $((w * 7 / 10)) $((h - 92 * d / 160))
sleep 20
shot mapcheck
adb shell input keyevent KEYCODE_BACK
# No internet, somewhere the map hasn't been loaded yet: the card should say so.
adb shell svc wifi disable; adb shell svc data disable; sleep 3
for i in $(seq 0 9); do
  adb emu geo fix "$(awk "BEGIN{print 31.3300+$i*0.00012}")" 30.0900 20 8 24 >/dev/null; sleep 1
done
sleep 45
shot offline
# Now Sekka is installed next to it, as in the car. It should bring the roads over and record by itself.
adb shell svc wifi enable; adb shell svc data enable; sleep 5
adb install -r -g app/build/outputs/apk/debug/app-debug.apk
adb shell am start -W -n dev.carapps.ambient/.MainActivity
sleep 12
shot sekka
adb shell dumpsys activity services dev.carapps.ambient > smoke/services.txt
# The map isn't open to other apps, so only root can start it from here.
adb root; sleep 3; adb wait-for-device
adb shell am start -W -n dev.carapps.ambient/dev.carapps.fog.MainActivity
for i in $(seq 0 14); do
  adb emu geo fix 31.23546 "$(awk "BEGIN{print 30.0401+$i*0.00011}")" 20 8 24 >/dev/null; sleep 1
done
# Zooming out must work while driving: the "−" button sits halfway down the right edge.
adb shell input tap $((w - 72 * d / 160)) $((h / 2))
adb emu geo fix 31.23546 30.04175 20 8 24 >/dev/null; sleep 2
shot drivezoom
for i in 1 2 3; do adb emu geo fix 31.23546 30.04175 20 8 0 >/dev/null; sleep 2; done
sleep 8
shot sekkafog
# The car's clock was hours behind, which makes the map server's stapled "still valid" note (OCSP) look
# like it comes from the future. Put the clock just before that note was signed and check the map again.
note() { echo | timeout 15 openssl s_client -connect "$1:443" -servername "$1" -status 2>/dev/null; }
for host in tile.openstreetmap.org github.com release-assets.githubusercontent.com; do
  echo "== note from $host"; note "$host" | grep -E "OCSP response:|OCSP Response Status|This Update|Next Update" || echo "nothing"
done
signed=$(note tile.openstreetmap.org | sed -n 's/^ *This Update: //p' | head -1)
if [ -n "$signed" ]; then
  adb shell settings put global auto_time 0
  adb shell date -u "@$(( $(date -d "$signed" +%s) - 7200 ))"
  # A fresh start, or it would reuse the connection it already trusts.
  adb shell am force-stop dev.carapps.ambient
  adb shell am start -W -n dev.carapps.ambient/dev.carapps.fog.MainActivity
  sleep 12
  adb shell input tap $((w * 7 / 10)) $((h - 92 * d / 160))
  sleep 25
  adb shell date -u
  shot wrongclock
fi
adb logcat -d > smoke/logcat.txt
# In the job log too, so a failure can be read without downloading anything.
echo "== map log"; grep -iE "OsmDroid|FogRecorder|FogMap|WebTrust| Fog " smoke/logcat.txt | sort -u -k6 | tail -30
pip install -q pillow 2>/dev/null || pip install -q --break-system-packages pillow
python3 - <<'PY'
import base64, io, os
from PIL import Image
for f in ("driving", "parked", "mapcheck", "offline", "sekka", "sekkafog", "drivezoom", "wrongclock"):
    if os.path.exists(f"smoke/{f}.png"):
        im = Image.open(f"smoke/{f}.png").convert("RGB")
        im.thumbnail((640, 1400))
        b = io.BytesIO()
        im.save(b, "JPEG", quality=70)
        print("PICTURE", f, base64.b64encode(b.getvalue()).decode())
PY
grep -n -A40 "FATAL EXCEPTION" smoke/logcat.txt && { echo "::error::Fog of War crashed"; exit 1; }
adb shell pidof dev.carapps.ambient || { echo "::error::Sekka is not running"; exit 1; }
grep -q "RecorderService" smoke/services.txt || { echo "::error::Sekka isn't recording"; exit 1; }
grep -qE "Roads brought over from the separate app: [1-9]" smoke/logcat.txt || { echo "::error::The roads did not come over to Sekka"; exit 1; }
adb shell pidof dev.carapps.fog || { echo "::error::Fog of War is not running"; exit 1; }
grep -q "FogMap.*The map server works" smoke/logcat.txt || { echo "::error::Map check did not pass"; exit 1; }
grep -q "FogMap.*The screen has no internet" smoke/logcat.txt || { echo "::error::Map check did not notice the missing internet"; exit 1; }
if [ -n "$signed" ]; then
  grep -q "WebTrust.*doesn't fit this clock" smoke/logcat.txt || { echo "::error::The wrong clock didn't reproduce the refused note"; exit 1; }
  grep -q "FogMap.*The map server works, but the screen's clock is wrong" smoke/logcat.txt || { echo "::error::The map doesn't load with a wrong clock"; exit 1; }
else
  echo "::warning::The map server sent no note, so the wrong clock was not tested"
fi
