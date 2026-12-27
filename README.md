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

---

# Car Player

A full-screen remote for whatever music app is playing (built around Spotify). It lives in the `player/` folder and builds as its own APK (`CarPlayer-apk` in the run's Artifacts).

- **Now playing:** big cover, title, artist, seek bar, previous / play-pause / next. Colours come from the cover. Swipe the cover to skip, tap it to play or pause.
- **App buttons:** extra buttons the music app publishes itself (for Spotify: like, shuffle, repeat), drawn with the app's own icons. Only shown if the app sends them.
- **Lyrics:** from [LRCLIB](https://lrclib.net) (free, no account). Synced lyrics highlight the current line and scroll with the song; tap a line to jump there. Each song's lyrics are saved on the device, so they work offline after the first time.
- **Up next:** the app's queue. The tab only appears when the app shares its queue.
- **Debug:** tap the clock to see what the music app sends (cover size and link, queue pictures, app buttons).
- **Play from cold:** with nothing playing, "Resume music" sends a play key to the last music app.
- **Updates:** builds from `main` are published as the `player-latest` release. The app checks it on launch and shows an "Update" button next to the clock.

It needs notification access too. If settings hide it:

```
adb shell cmd notification allow_listener dev.carapps.player/dev.carapps.player.MediaListenerService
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
- **Car data:** gear (CONFIRMED) decides parked vs driving. GPS speed decides when to reveal, so drift while standing still can't paint blobs. No speed is shown.
- **Map check:** a button (parked) that tests the internet and the map server and says what failed, made to be photographed. When map pictures stay missing, the top card says why by itself.
- **Modules:** `fog` is the map as a library; `fogapp` is the separate app around it.
- It only reads car data.

GitHub Actions uploads it as the **FogOfWar-apk** artifact.

### Maps and offline

The base map is OpenStreetMap's standard map, darkened in the app and loaded through osmdroid. It needs no API key. Every tile it downloads is kept in the app's storage (up to about 700 MB), so anywhere you've already looked at shows with no signal. Somewhere you've never viewed shows as a dark background until there's internet; the fog and your revealed roads still draw on top, and recording never needs internet.

### Your location stays on the head unit

The revealed map is a grid of ~17 m cells in `files/fog.bin`, in the app's private storage. Backups are off, nothing is uploaded, and the repo ignores `*.fog` and `fog.bin` files. Reset erases it.

### Where the position comes from

The head unit has no working GPS, so the position comes from the phone, the same way as in Ambient: the **Ambient GPS** phone app (`phonegps`) sends it over Bluetooth. Version 0.2 or later feeds Ambient and Fog of War at the same time.

1. Install **AmbientGPS-phone-apk** on the phone. Open it, set location to **Allow all the time** and pick the car.
2. Open Fog of War on the head unit with recording on. The top card says **Recording from your phone** once positions arrive.

After that it starts by itself when the car's Bluetooth connects. Recording also restarts when the head unit boots; no adb command is needed. The location permission it asks for is only a fallback for devices with their own GPS.

## Quiz Duel (`quiz`)

A trivia game for two teams on the touch screen, in Arabic or English.

- **13 categories, 231 built-in questions**, each in both languages, plus 11 more in the first online pack. Seven are Egyptian: cinema, Ramadan TV and series, music, star nicknames, football, food and streets, and history and places. The rest are general knowledge, science, world geography, world sports, cars, and world movies and music.
- **Take turns:** each team gets its own question. A miss lets the other team steal it for 50 points.
- **Buzzer race:** both teams see the question and the first to tap their buzzer answers. A wrong answer hands the other team a steal.
- **Scoring:** 100 points plus up to 50 for speed. The last two questions count double. Each team has one 50:50 per game. A tie goes to buzzer tiebreakers.
- **Categories:** the team on turn picks from three, or questions come at random. Questions aren't repeated until a category runs out.
- **Get new questions:** downloads the Arabic and English packs in [`quiz/packs`](quiz/packs) (add a pack there to update every car), plus English questions from [Open Trivia DB](https://opentdb.com).
- Park only: it pauses behind a "Shift to P" screen when the car leaves P.

GitHub Actions uploads it as the **QuizDuel-apk** artifact.
