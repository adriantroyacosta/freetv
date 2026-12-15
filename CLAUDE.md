# TVos: notes for Claude

A home screen for TVs that replaces the stock one. Plain Android apps in Java, built without Gradle by `build.sh`.
There are two versions, and only two, of the same home screen:

- **TVos** (`./build.sh` → `FreeMyTV.apk`, package `io.freemytv`): Google TV and Android TV, Android 12+. With a
  settings app that switches between TVos and the TV's original home screen.
- **TVos Lite** (`./build.sh lite` → `FreeMyTVLite.apk`, package `io.freemytv.lite`): Fire TV sticks and Android TV
  boxes, Android 5.1+. It turns nothing off: uninstalling it is the way back.

The website is in `docs/`: static HTML, CSS and JS, no build step. A push to `main` that changes it publishes it to
GitHub Pages (`.github/workflows/pages.yml`). `docs/index.html` (English) and `docs/pt/index.html` (Brazilian
Portuguese) are the same page in two languages, so change both.

The person you're helping may not be technical. Keep it short and friendly, say what you're about to do on their TV
before you do it, and let them do the taps on the TV.

## Installing it for someone

1. **Ask** for the TV's IP address, if they didn't say. Fire TV or TV box: *TVos Lite*, below.
2. **Tools:** a JDK 17+, the Android SDK command-line tools (build-tools 34+, platform android-34) and adb. Check
   what's already there (`java -version`, `$ANDROID_HOME`, `adb version`) and install only what's missing.
   - macOS: `brew install --cask temurin android-commandlinetools android-platform-tools`, then
     `sdkmanager "build-tools;34.0.0" "platforms;android-34"`.
   - Linux: OpenJDK 17, Android's command-line tools and adb from the package manager, then the same `sdkmanager` line.
   - Windows: WSL, then as on Linux.
3. **Settings:** `./build.sh` creates `config.properties` the first time. Everything in it is optional.
4. **Build:** `./build.sh` → `FreeMyTV.apk`. Keep `freemytv.keystore`: updates must be signed with the same key.
5. **Install:** `adb connect <IP>:5555`. The TV asks *Allow USB debugging?*: tell them to accept and tick *Always
   allow*. Then `adb install -r FreeMyTV.apk`. On TCL, also `adb shell appops set io.freemytv AUTO_START allow`:
   TCL's `TclAppBoot` blocks background jobs by default, so the switch (and the watchdog) never run. The log shows
   `forbid bind service ... ModeJob`.
6. **Tell them what the switch does** before they make it: the home screen and screensaver change, a short list of
   promo apps is turned off (never uninstalled), and *Original* brings it all back. On some TVs the remote's
   shortcut buttons belong to the stock home screen (TCL: Netflix, YouTube, Prime), so they rest while TVos is on.
7. **They switch on the TV:** *TVos* → *Home Screen* → *TVos*. The app uses the TV's own ADB on
   127.0.0.1 with its own key, so the TV asks once more to allow debugging. Don't switch modes from the computer.
8. **Check:** `adb logcat -s FreeMyTV` shows what the switch did.

### TVos Lite

`./build.sh lite`, `adb install -r FreeMyTVLite.apk`, then:

- **Fire TV:** `adb shell pm grant io.freemytv.lite android.permission.READ_LOGS`, and they open *TVos* once. Fire OS
  allows no other home screen, so it reads Amazon's home log lines and covers it with an overlay (see `HomeButton`).
  Written for Fire OS 5; on newer ones check that the log line it waits for (`HOME_PRESS`) still exists.
- **TV box:** they open *TVos* once, press Home, and choose *TVos* → *Always*.
- **Check:** `adb logcat -s FreeMyTV FreeMyTVLite`.

## Adapting it to another TV

Read first, change after. Read-only commands that tell you what the TV has:

```bash
adb shell getprop ro.product.brand; adb shell getprop ro.product.model; adb shell getprop ro.build.version.release
adb shell cmd package query-activities --brief -a android.intent.action.MAIN -c android.intent.category.HOME
adb shell cmd role get-role-holders android.app.role.HOME
adb shell settings get secure screensaver_components; adb shell settings get secure screensaver_default_component
adb shell pm list packages -s     # system apps (-3 for the ones they installed)
```

Then, in the code:

- `HomeMode.DEBLOAT`: add the brand's promo, demo, store-mode and telemetry apps, one comment per line. Only those.
- `HomeMode.PROTECTED`: add the brand's system pieces: picture, sound, inputs and HDMI-CEC, the tuner and live TV,
  remote and Bluetooth pairing, setup, updates, system UI. When in doubt, protect it.
- `Device.SHELF` and `Device.HIDDEN`: the home screen's apps, apps to hide from All Apps.
- `TvInputs.LIVE_TV_APPS`: the brand's live TV app.
- Build, install, have them switch on the TV, read `adb logcat -s FreeMyTV`, then have them switch back to
  *Original* once and confirm everything returned.

TVs that don't run Google TV or Android TV (Samsung, LG and others): the way is a Google TV streamer on HDMI
(Chromecast with Google TV, Google TV Streamer, onn 4K, NVIDIA Shield). Set TVos up on the streamer.

**Uninstalled while in TVos mode?** The apps it turned off stay off. Bring them back with
`adb shell pm enable <package>` (the `DEBLOAT` list and the stock home screen), then
`adb shell cmd package set-home-activity <stock home activity>` and
`adb shell settings put secure screensaver_components <stock screensaver>`.

## The code

- Java 8 language level. No Gradle, no libraries: only the Android SDK.
- `core/` is the home screen, shared by both versions: `HomeView` (drawing and keys, on one Canvas), `HomeApps`,
  `AppMenu` (hold OK on an app), `ShelfOrder`, `Ui` and `Es` (text), `Symbols`. A change here changes both.
- `app/` is the rest of TVos and `lite/` the rest of TVos Lite. Each has its own `Device`, with what `core/` needs to
  know about it: app lists, buttons and shortcuts, how to free memory, and `LIGHT` (no animations, smaller cards).
- Live TV and HDMI inputs are only in TVos (`app/`, `TvInputs`): nothing about them goes in `core/` or `lite/`.
- `core/` and `lite/` must run on Android 5.1 (API 22): put anything newer behind `Build.VERSION.SDK_INT`.
- No allocations in `onDraw`, no work on the UI thread.
- `HomeMode` runs every switch as a background job (`ModeJob`) in the main process; the UI is in the `:home`
  process. `Watchdog` goes back to the stock home screen after 3 crashes in 5 minutes.
- On-screen text: `Ui.tr("pt", "en")`, plus the Spanish in `Es`. Comments in English, short, only where the why
  isn't obvious.
- Settings come from `config.properties` through the generated `Config.java` in `out/` (never edit that).
- After any change, `./test.sh` must print `OK`, and `./build.sh` and `./build.sh lite` must end with `Built …apk`.

## Always

- Never commit `config.properties`, `*.keystore` or any key.
- Never uninstall or clear the data of system apps; only `pm disable-user --user 0`, through `HomeMode`, so
  *Original* can bring it back.
- Don't change the TV's picture, sound, network or account settings.
- Keep the way back working: the *Original* mode and the watchdog.
