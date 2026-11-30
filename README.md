# Car Ambient

A full-screen ambient clock for the Geely Cityray's vertical 13" screen, with a now-playing card.

- **Themes:** Minimal, Gauge, Aurora. Swipe left or right to switch.
- **Dim:** double-tap anywhere outside the music controls.
- **Now playing:** shows title, artist and art from whichever app is playing, with previous / play-pause / next.
- **Park aware:** on the Cityray, shifting out of Park sends the app to the background, so the car's normal screen comes back.
- Keeps the screen on, hides the system bars, and nudges the layout a few pixels each minute to avoid burn-in.

## Build

GitHub Actions builds the APK on every push. Download it from the run's **Artifacts** section.

## Install

```
adb install -r CarAmbient-debug.apk
```

## Music access

Showing what's playing needs notification access. If the car's settings screen hides that option, grant it over ADB:

```
adb shell cmd notification allow_listener dev.carapps.ambient/dev.carapps.ambient.MediaListenerService
```

## Car data (`carlib`) and Car Probe (`probe`)

`carlib` is a small shared library for reading car data on the Cityray head unit. It uses the ECARX car API that ships in the head unit's system image, and looks it up at runtime, so apps still run (without car data) on a phone.

- `ParkWatcher` reports the current gear (P, R, N, D). Gear values are confirmed in the car.
- `EcarxCar` reads sensors: ignition, gear, engine state, speed, RPM, fuel, odometer, steering angle. It's read-only.
- `EcarxKeys` listens to steering-wheel keys. While it holds a key, the head unit skips that key's normal action, so always call `release()`.

See [CAR_NOTES.md](CAR_NOTES.md) for every hook we know and how sure we are about each one.

`Car Probe` is a debug app built on `carlib`. It shows every sensor's raw value live, logs each change, and can listen to the wheel buttons for 20 seconds. We use it to learn what each raw value means (for example, which gear number is P) before building features on top. GitHub Actions uploads it as the **CarProbe-apk** artifact.

## Tumbler (`tumbler`)

A safecracking game where the car's steering wheel is the dial of a safe. Turn the wheel, listen to the clicks get heavier as you near each secret number, and hold still on the heaviest click to slide the bolt. Each pin must be approached from the direction its arrow shows, and the next pin turns the other way.

- **Vaults:** an endless run of vaults. Later ones add more pins, a narrower sweet spot, decoy clicks that jam the lock, and a worn dial with slack when you change direction. Your total haul is saved.
- **Pass the wheel:** 2 to 4 players crack the same vault in turn; fastest wins.
- **Stethoscope:** every click is also drawn on screen, so it still works with the sound low.
- **Wheel input:** reads the steering angle (sensor 0x101000). A one-time calibration (straight, then half a turn left) measures its units and sign. Without a wheel signal, drag the dial with a finger. Arrow keys and media next / previous nudge the dial by one number.
- Park only: it pauses behind a "Shift to Park" screen when the car leaves P and steps aside on the shift. It only reads car data.

GitHub Actions uploads it as the **Tumbler-apk** artifact.

## Fog of War (`fog`)

A map of the world under thick fog. The fog lifts only along the roads the car has actually driven, so over weeks the map fills in with your own city.

- **Score:** total ground explored in km², what this drive added, and how much of the current view you've uncovered.
- **Parked (gear P):** a normal map. Pan, zoom, **Follow me**, **Show all** (zoom to everything you've explored), turn recording on or off, and **Reset** (asks first).
- **Driving (any other gear, or moving):** the map follows the car and ignores touches, the buttons disappear, and one big chip says **NEW GROUND** (amber) while you're lifting fog or **Known road** when you aren't. Nothing to read or tap.
- **Records in the background** with a quiet notification, so it keeps working while navigation or music is on screen.
- **Car data:** gear (CONFIRMED) decides parked vs driving; the car's speed (0x100100, OBSERVED) decides when to reveal, so GPS drift while standing still can't paint blobs. On a phone it falls back to GPS speed.
- It only reads car data.

GitHub Actions uploads it as the **FogOfWar-apk** artifact.

### Maps and offline

The base map is CARTO's dark "Dark Matter" style of OpenStreetMap, loaded through osmdroid. Every tile it downloads is kept in the app's storage (up to about 700 MB) and reused for a month, so anywhere you've already looked at shows with no signal. Somewhere you've never viewed shows as a dark grid until there's internet; the fog and your revealed roads still draw on top, and recording never needs internet.

### Your location stays on the head unit

The revealed map is a grid of ~17 m cells in `files/fog.bin`, in the app's private storage. Backups are off, nothing is uploaded, and the repo ignores `*.fog` and `fog.bin` files. Reset erases it.

### Permissions

The first launch asks for location. To let recording restart by itself after the head unit boots, Android 11 also needs background location, which the head unit has no screen for:

```
adb shell pm grant dev.carapps.fog android.permission.ACCESS_BACKGROUND_LOCATION
```

Without it, recording starts the next time you open the app.
