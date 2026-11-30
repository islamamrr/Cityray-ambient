# Car Ambient

A full-screen ambient clock for the Geely Cityray's vertical 13" screen, with a now-playing card.

- **Themes:** Road trip (the default), Minimal, Gauge, Aurora. Swipe left or right to switch.
- **Road trip:** a pixel-art car drives through a slowly changing world under a chunky pixel clock. The sky follows the real time with sunrise and sunset for Cairo's date, stars and the moon in its real phase. The landscape changes every 20 minutes (desert with pyramids, the Nile, the coast, the city, green hills), the weather every half hour, and a small event crosses the sky every few minutes (birds, a plane, a balloon, a shooting star, a satellite, and rarer surprises). The car's outside temperature is shown and steers the weather (no rain on hot days, snow near freezing, breath from the exhaust when it's cold), and the car's day / night signal dims the scene. It draws at 12 fps into a small bitmap that is scaled up, so it stays light on the CPU. Previews: `docs/road-trip/`; to render your own, `cd tools/scene-preview && gradle run --args="out"`.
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
