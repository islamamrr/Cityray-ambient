# Car Rules (`rules`)

A small background app that opens other apps by itself:

- **Idle screen → Ambient.** After 90 s with no touch, in Park, it opens Car Ambient.
- **Car switched on → Player.** When the ignition goes on, it waits 6 s (so Geely's own media app opens first) and then opens our Player on top.
- **Your own rules.** Triggers: screen idle for N seconds, car switched on, shifted into a gear (P, R, N, D), shifted out of Park, shifted into Park. Each rule can require "only in Park" or "only out of Park", wait some seconds first, press Play after opening, and skip opening over apps you list (for example a video app).
- **Music requests.** Apps that ask Android for "the music app" (`CATEGORY_APP_MUSIC`, `MUSIC_PLAYER`, `MEDIA_PLAY_FROM_SEARCH`) are sent to the music app you choose (Player by default).

It reads gear and ignition only, through `carlib`. It never writes a car setting.

GitHub Actions uploads it as the **CarRules-apk** artifact.

## One-time setup over adb

Run these once after the first install, from a laptop or Kamel's installer shell. The app also shows them on its main screen, with a Copy button.

```sh
# 1. Allow "draw over other apps". This lets it notice touches, and it is what lets
#    Android 10+ open apps from the background at all.
adb shell appops set dev.carapps.rules SYSTEM_ALERT_WINDOW allow

# 2. Keep the service alive (battery and background exemptions).
adb shell dumpsys deviceidle whitelist +dev.carapps.rules
adb shell cmd appops set dev.carapps.rules RUN_IN_BACKGROUND allow
adb shell cmd appops set dev.carapps.rules RUN_ANY_IN_BACKGROUND allow

# 3. Optional: let it see which app is in front, so "don't open over" lists work
#    and it doesn't reopen what's already showing.
adb shell appops set dev.carapps.rules GET_USAGE_STATS allow

# 4. Open it once. After that it starts by itself at every boot.
adb shell am start -n dev.carapps.rules/.MainActivity
```

The app's **Permissions** card shows which of 1 to 3 are in place, with buttons to the matching Settings screens in case the head unit shows them.

### Optional: the screensaver route

Android can also start a "screensaver" (a dream) when the screen times out. Car Rules has one that opens Car Ambient and wakes the screen. It needs no overlay permission, but it depends on the head unit's screen timeout:

```sh
adb shell settings put secure screensaver_enabled 1
adb shell settings put secure screensaver_components dev.carapps.rules/.AmbientDream
adb shell settings put secure screensaver_activate_on_sleep 1
adb shell settings put secure screensaver_activate_on_dock 0
# Screen timeout in ms (here 2 minutes). Note the current value first, to undo:
adb shell settings get system screen_off_timeout
adb shell settings put system screen_off_timeout 120000
```

**Caution:** if the ECARX build ignores screensavers, the last line just makes the screen go dark after 2 minutes. Undo with the value you noted (or `adb shell settings put system screen_off_timeout 2147483647` for "never") and `adb shell settings put secure screensaver_enabled 0`. The overlay route is the main one; use this only if the overlay route doesn't work.

### Undo everything

```sh
adb shell appops set dev.carapps.rules SYSTEM_ALERT_WINDOW default
adb shell dumpsys deviceidle whitelist -dev.carapps.rules
adb uninstall dev.carapps.rules
```

## How it works

| Piece | What it does |
| --- | --- |
| `RulesService` | Foreground service. Holds the car listener, the touch watcher and a 1 s tick. Started at boot, after an update, and by a 15-minute keep-alive alarm. |
| `TouchWatcher` | A 1×1 pixel invisible overlay with `FLAG_WATCH_OUTSIDE_TOUCH`. Android sends it `ACTION_OUTSIDE` for every touch elsewhere, while the touch still reaches the app below. It can't see where you touched, only that you did. |
| `RuleEngine` | Pure logic: which rules fire on a touch, a gear or ignition change, or a tick. Unit-tested (`RuleEngineTest`). |
| `Apps` | Opens apps, presses Play, finds the app in front (usage access). |
| `MusicActivity` | Invisible; forwards "music app" requests to the chosen player. |
| `AmbientDream` | The optional screensaver. |

Safety and noise rules in the engine:

- The first gear reading after start is not a "shift"; repeated readings (~10 per second) are ignored.
- On the car, an unknown gear never counts as Park, so the idle rule can't open Ambient while driving if car data drops.
- Each rule fires at most once per 10 s. An idle rule fires once per idle period (until the next touch).
- "Car switched on" fires on an off → on change, or on the first "on" reading within 3 minutes of boot (the head unit boots with the car).
- After a rule's delay, its gear condition and skip list are checked again.

## What is verified and what is not

Verified (in the cloud, not on the car):

- `RuleEngine` logic, by 10 JVM unit tests.
- The APK builds in GitHub Actions.

**Not tested on the Cityray yet.** Each of these is a reasonable expectation from Android 11, not a measurement:

1. That the overlay gets `ACTION_OUTSIDE` for touches on ECARX's own launcher and system windows.
2. That "draw over other apps" lets `startActivity` from the service bring an app to the front on this build. Use **Test in 10 s** on a rule, switch to another app, and see if it opens.
3. That the ECARX memory cleaner leaves the service running with the exemptions above. Check the log after a drive: it shows "Service started" each time it was restarted.
4. That the ignition sensor reports an off → on change, or a first "on" right after boot, when the car is started. Ignition +3/+5/+7 were OBSERVED with Car Probe, but not at the moment of starting the car.
5. That ours lands on top of Geely's media app after the 6 s delay. If Geely's app opens later, raise the delay.
6. That anything on the head unit sends `APP_MUSIC` / play-from-search requests. Geely's own media buttons most likely open Geely's app by name, which no app can redirect.
7. The screensaver route, entirely.

The steering-wheel Play key goes to the app that owns the active media session (Spotify, when Player is in use), so it already controls our music. Taking over the wheel keys with `EcarxKeys` would be possible but takes them from the head unit; not done here.
