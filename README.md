# Sekka (the ambient app)

Sekka (سكة) is Egyptian for the road. Its id is still `dev.carapps.ambient`, so it installs over the older "Ambient".

A full-screen ambient clock for the Geely Cityray's vertical 13" screen, with a now-playing card.

- **Themes:** fifteen, swipe left or right to switch: three plain clocks (Minimal, Gauge, Aurora) and twelve pixel worlds. In all the worlds the sky follows the real time, place and date: sunrise and sunset, the moon's phase, planets, meteor showers and eclipses. Weather comes live from Open-Meteo when online, otherwise from the settings.
  - **Road trip** (the default): a white Cityray drives through nine landscapes, joined by tunnels, that change every 10 minutes. Traffic, people, animals, road signs and, now and then, an easter egg.
  - **Driver's seat:** the same landscapes through the windscreen, with the real speed on the dash.
  - **Cairo rooftop, Khan el-Khalili, Nile ferry, Delta train, Balloon over Luxor, Alexandria, Desert camp, Red Sea, On the moon:** your car in nine other places.
  - **Map of Egypt:** the grand tour. Real kilometres carry you round 30 stops, 5,457 km in all.
- **The car on screen follows yours:** speed, lights, indicators, wipers, windows and horn, where the head unit reports them. It gathers dust with real kilometres; rub it clean.
- **Fog of War:** a dark map that clears only along the roads you have driven, in the settings. See [below](#fog-of-war-fog).
- **Special days:** Ramadan, the Eids, Sham El-Nessim, 6 October, New Year and others dress up the road, and so can your own days.
- **Things to touch:** nearly everything. Rare sights go into the Spotter's album. Tap the clock to watch a day go by in 40 seconds. Hold anywhere for settings, where "Show me" plays any weather, festival, sky event or easter egg, and "Play a game" has two small games for when the car is parked. Three things to find each day earn stars, which unlock stickers for the car.
- **Updates by itself:** "Check for updates" in the settings gets the newest version over the internet and hands it to Android, which asks before installing. If the car screen won't, the APK is saved in Downloads for a file explorer. The app also looks quietly twice a day and mentions a new version once.
- **What's new is a road:** after an update the car drives past big screens, each playing something new. Swipe to drive, tap a screen to go there. Some stay behind a curtain until you find them.
- **Previews:** `docs/road-trip/`; to render your own, `cd tools/scene-preview && gradle run --args="out"`. The "Ambient app check" workflow also runs the real screens and menus on Android 11 and keeps the screenshots.
- **Dim:** double-tap anywhere outside the music controls.
- **Now playing:** shows title, artist and art from whichever app is playing, with previous / play-pause / next.
- **Park aware:** on the Cityray, shifting out of Park sends the app to the background, so the car's normal screen comes back.
- Keeps the screen on, hides the system bars, and nudges the layout a few pixels each minute to avoid burn-in.

## Build

GitHub Actions builds the APK on every push. Download it from the run's **Artifacts** section.

## Release

`app/release.json` holds the version. To release the ambient app:

1. Raise `versionCode` and `versionName` in `app/release.json`, and write its `title` and `teaser` (shown when an update is offered).
2. Add a release with the same `versionCode` at the top of `app/src/main/java/dev/carapps/ambient/scene/News.kt`. A test fails if you forget.
3. Merge to `main`. The build publishes the APK and `ambient.json` to the [`ambient-latest`](https://github.com/islamamrr/cityray-ambient/releases/tag/ambient-latest) release, where the app looks. Nothing is published while the `versionCode` stays the same, or from other branches.

Keep the application id and `debug.keystore` as they are, or updates won't install over the old version.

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

Part of Sekka since 2.1: hold the screen, then **Fog of War**. A map of the world under thick fog. The fog lifts about 150 m to each side of the roads the car has actually driven, and those streets are marked in soft amber, so over weeks the map fills in with your own city.

- **Score:** total ground explored in km², what this drive added, and how much of the current view you've uncovered.
- **Parked (gear P):** a normal map. Pan, zoom, **Follow me**, **Show all** (zoom to everything you've explored), turn recording on or off, and **Reset** (asks first).
- **Driving (any other gear, or moving):** the map follows the car and ignores touches. Three big buttons stay: zoom in, zoom out, and **Show all**, which goes back to the car by itself after 15 seconds. One big chip says **NEW GROUND** (amber) while you're lifting fog or **Known road** when you aren't. 
- **Records in the background** with a quiet notification, so it keeps working while navigation or music is on screen.
- **Car data:** gear (CONFIRMED) decides parked vs driving. GPS speed decides when to reveal, so drift while standing still can't paint blobs. No speed is shown.
- **Map check:** a button (parked) that tests the internet and the map server and says what failed, made to be photographed. When map pictures stay missing, the top card says why by itself. It also says when the screen's clock or time zone is wrong.
- **Works on a wrong clock:** the map server attaches a signed "still valid" note (OCSP) that Android refuses when the clock is hours behind. `WebTrust` then checks the certificate again without that note, as Android does for servers that send none. Every other certificate check still applies.
- **Modules:** `fog` is the map as a library, used by Sekka. `fogapp` is the old separate app around it, kept so that Sekka can bring its cleared roads over: Sekka does that once, the first time it runs next to version 0.4 of the old app. After that the old app can be uninstalled.
- It only reads car data.

GitHub Actions uploads it as the **FogOfWar-apk** artifact.

### Maps and offline

The base map is OpenStreetMap's standard map, darkened in the app and loaded through osmdroid. It needs no API key. Every tile it downloads is kept in the app's storage (up to about 700 MB), so anywhere you've already looked at shows with no signal. Somewhere you've never viewed shows as a dark background until there's internet; the fog and your revealed roads still draw on top, and recording never needs internet.

### Your location stays on the head unit

The driven roads are a grid of ~17 m cells in `files/fog.bin` (the wider cleared ground is worked out from them), in the app's private storage. Backups are off, nothing is uploaded, and the repo ignores `*.fog` and `fog.bin` files. Reset erases it.

### Where the position comes from

The head unit has no working GPS, so the position comes from the phone, the **Ambient GPS** phone app (`phonegps`) sends it over Bluetooth. Sekka has one receiver for it (`PhoneGps`), shared by the fog and the saved places. The separate Fog of War app listens on its own id, which needs version 0.2 or later on the phone.

1. Install **AmbientGPS-phone-apk** on the phone. Open it, set location to **Allow all the time** and pick the car.
2. Open Fog of War in Sekka with recording on. The top card says **Recording from your phone** once positions arrive.

After that it starts by itself when the car's Bluetooth connects. Recording also restarts when the head unit boots, when Sekka opens and after an update; no adb command is needed. The location permission it asks for is only a fallback for devices with their own GPS.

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
