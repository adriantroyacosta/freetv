<div align="center">

# TVos

**A fast, ad-free home screen for your TV.**

A clock and your apps. Nothing else. Open source, one button to undo.

</div>

## Two versions

| | TVos | TVos Lite |
|---|---|---|
| For | Google TV and Android TV | Fire TV sticks and Android TV boxes |
| Needs | Android 12 or newer | Android 5.1 or newer |
| Build | `./build.sh` → `FreeMyTV.apk` (1 MB) | `./build.sh lite` → `FreeMyTVLite.apk` (0.1 MB) |
| Home screen | The same | The same, without animations |
| Live TV and HDMI inputs | Yes | No: sticks and boxes have none |
| Settings screen, screensaver, promo apps turned off | Yes | No |

Both share the same home screen ([`core/`](core)), so they look and work alike.

## What you get

- **No ads.** No sponsored rows, banners or autoplaying promos.
- **Your apps, in your order.** Hold OK on an app to move it, remove it from the home screen or uninstall it. In *All Apps*, hold OK to add one. *Restore Home Apps* brings the first list back.
- **Inputs at hand** (TVos). Every HDMI input with your own name for it, and a green dot when its device is on.
- **More free memory.** Apps left in the background are closed when you come back to the home screen.
- **Safe.** No root. Nothing is uninstalled unless you ask for it.
- In English, Spanish and Portuguese.

## Install

You need a computer on the same Wi-Fi, with a JDK (17+), the Android SDK command-line tools (build-tools 34, platform android-34) and adb. On a Mac:

```bash
brew install --cask temurin android-commandlinetools android-platform-tools
sdkmanager "build-tools;34.0.0" "platforms;android-34"
```

On Linux, get OpenJDK 17, Android's command-line tools and adb from your package manager, then run the same `sdkmanager` line. On Windows, use WSL. Then:

```bash
git clone https://github.com/adriantroyacosta/freetv && cd freetv
```

Or open the folder in [Claude Code](https://claude.com/claude-code) and say *"Install TVos on my TV at 192.168.1.50"*: [CLAUDE.md](CLAUDE.md) tells it how.

### TVos (Google TV, Android TV)

1. **On the TV**, turn on developer mode: Settings → System → About → press *Android TV OS build* 7 times. Then Settings → System → Developer options → turn on **USB debugging**.
2. **On the computer**, with your TV's IP address:
   ```bash
   ./build.sh
   adb connect 192.168.1.50:5555
   adb install -r FreeMyTV.apk
   ```
   On TCL TVs, also let it run in the background: `adb shell appops set io.freemytv AUTO_START allow`
3. **On the TV**, open *TVos* → *Home Screen* → *TVos*, and accept the debugging prompt (tick *Always allow*). Leave debugging on: TVos uses it to switch and to free memory.

### TVos Lite on a Fire TV stick

1. **On the Fire TV:** Settings → My Fire TV → Developer options → turn on **ADB debugging**.
2. **On the computer:**
   ```bash
   ./build.sh lite
   adb connect 192.168.1.50:5555
   adb install -r FreeMyTVLite.apk
   adb shell pm grant io.freemytv.lite android.permission.READ_LOGS
   ```
3. **On the Fire TV**, open *TVos* once. From then on the Home button opens it. Fire OS allows no other home screen, so TVos Lite covers Amazon's; this was written for Fire OS 5 and may not work on newer versions.

### TVos Lite on a TV box

1. Turn on debugging as on Google TV, then `./build.sh lite`, `adb connect` and `adb install -r FreeMyTVLite.apk`.
2. **On the box**, open *TVos* once, press Home and choose *TVos* → *Always*.

## Going back

- **TVos:** *TVos* → *Home Screen* → *Original*. Keep debugging enabled until the previous home screen, screensaver and apps are restored. After three crashes in five minutes or an interrupted switch, TVos attempts recovery automatically. If the connection fails, check debugging and select *Original* again before uninstalling. Older versions did not record custom screensavers or which apps were already disabled. For an existing installation, check those settings after the first restore.
- **TVos Lite:** uninstall it.

## Settings

In `config.properties`, created by the first build. All optional:

| Key | What it does | Default |
|---|---|---|
| `language` | `auto` (follows the TV), `en`, `es` or `pt` | `auto` |
| `shelf_apps` | The home screen's apps, in order | the streaming apps you have |
| `lite_shelf_apps` | The same, for TVos Lite | the streaming apps you have |
| `shelf_max` | How many apps fit on the home screen | `12` |
| `input_names` | TVos: your names for the HDMI inputs, like `1:Nintendo,3:PS5` | the TV's |
| `disable_assistant` | Also turn off Google Assistant (TVos only) | `false` |

Changed something? Build and install again. Keep `freemytv.keystore`: updates are signed with it.

## What TVos changes

- It becomes the home screen and the screensaver (a clock that moves every minute).
- It turns off, without uninstalling: the stock home screen and screensaver, Google TV's recovery home, Play Games, YouTube Music, and the promo, demo and store apps of Sony and TCL (`DEBLOAT` in [`HomeMode.java`](app/src/io/freemytv/HomeMode.java)).
- Picture, sound, inputs, remote pairing, Google services and the Play Store are on a protected list (`PROTECTED` in the same file), checked before every change.

TVos Lite turns nothing off.

## How it works

- **Plain Android apps, no Gradle, no libraries.** [`build.sh`](build.sh) runs aapt2 → javac → d8 → zipalign → apksigner.
- **[`core/`](core)** is the home screen, drawn by hand on one Canvas. **[`app/`](app)** adds the settings, the screensaver and the switch. **[`lite/`](lite)** adds the Home button on Fire TV.
- **TVos uses the TV's own ADB, from inside the TV:** it connects to `127.0.0.1:5555` with its own key and runs the same commands you would. Nothing listens to the network.

## Privacy

No accounts, no analytics, no tracking, and no internet: neither version talks to any server.

## Credits

- Built with [Claude Code](https://claude.com/claude-code), from [Free My TV](https://github.com/simbasjungles/free-my-tv).
- Icons: [Material Symbols](https://fonts.google.com/icons) (Apache 2.0). Font: [Inter](https://rsms.me/inter/) (SIL OFL 1.1).
- Not affiliated with Google, Amazon, Sony, TCL or any streaming service. App names belong to their owners.

## License

[MIT](LICENSE).
