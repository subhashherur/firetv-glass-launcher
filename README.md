# Fire TV Glass

**Your Fire TV, minus the ads and the tracking.**

Glass is a small, fast home screen for the Fire TV Stick, plus scripts that switch off
Amazon's telemetry, ad and preloaded packages over Wi-Fi. No root, nothing to sideload by
hand, and no new apps beyond the launcher.

[![Stock Fire TV home on the left, Glass on the right](docs/before-after.jpg)](docs/before-after.jpg)

**Everything is reversible.** Packages are disabled with `pm disable-user`, never uninstalled.
`./restore.sh` turns everything back on and gives Home back to Amazon's launcher.

## Quick start

You need a Mac on the same Wi-Fi as your Fire TV. To build the launcher you also need
[Android Studio](https://developer.android.com/studio) (install it and open it once).

### 1. On the TV

1. Go to **Settings > My Fire TV > About** and click your device's name **7 times**.
   You'll see "You are now a developer".
2. Go back to **Settings > My Fire TV > Developer Options** and turn on **ADB debugging**.

### 2. On your Mac

1. [Download this project as a ZIP](https://github.com/ivantrj/firetv-glass-launcher/archive/refs/heads/main.zip)
   and double-click it to unzip.
2. Open the **Terminal** app, type `cd ` (with a space), drag the unzipped folder into the
   Terminal window, and press Enter.
3. Run the setup and follow what it says:

   ```bash
   ./setup.sh
   ```

   It asks for your TV's IP address and tells you where to find it on the TV. When the TV asks
   **Allow USB debugging?**, tick **Always allow** and choose **OK**.

### 3. Clean up the TV and install Glass

```bash
./debloat.sh
```

Switches off Amazon's ads, tracking and preinstalled extras.

```bash
./install.sh
```

Installs Glass and makes it your home screen. That's it.

If your TV later gets a new IP address, run `./setup.sh` again.

## What's in the repo

| Path | What it is |
|---|---|
| `setup.sh` | One-time setup: installs the TV helper, asks for your TV's IP, checks the connection |
| `debloat.sh` | Disables everything in `debloat/disable-list.txt` (safe to re-run) |
| `restore.sh` | Re-enables one package, or everything, and gives Home back to Amazon |
| `install.sh` | Builds Glass, installs it, makes it the home screen |
| `configure.sh` | Changes dock apps, hidden apps or the wallpaper without rebuilding |
| `debloat/disable-list.txt` | Every package that gets disabled, by category, with notes |
| `launcher/` | Glass source (Java, Android Studio / Gradle project) |
| `tools/tv` | The ADB client all scripts use (see [Why not `adb`](#why-not-adb)) |

## What gets disabled

Full list with comments in [`debloat/disable-list.txt`](debloat/disable-list.txt). Edit it
before running `./debloat.sh` if you want to keep something.

- **Telemetry:** Minerva metrics, device logger, telemetry emitter, wireless metrics,
  perf collection, ACR (content recognition).
- **Content and ads:** recommendations, the sponsored screensaver (`kso.blackbird`),
  ad-ID service, shopping, miniTV, Ambient Experience, sneak-peek previews.
- **Background:** sharing proxy, Kindle connect, phone sign-in companion,
  print and pro-tips stubs.
- **Preloaded:** tutorials, Amazon Kids, game hub, website launcher.
- **Personal picks** (remove the lines if you use them): HBO Max, Live TV, Amazon Music and
  Photos, phone casting (Fling/DIAL), Miracast, the forced updater.

Fire OS refuses to disable 8 "protected" packages (crash/log managers, `device.metrics`,
the usage-stats proxy, ad deeplinking, csapp and the core OTA service). They're marked in the
list. Updates can still arrive, and a Fire OS update may switch things back on. Run
`./debloat.sh` again if that happens.

## The launcher

[![Glass app grid](docs/grid.png)](docs/grid.png)

- **Status bar:** Inputs, Wi-Fi, Settings and the time, top right.
- **Dock:** up to five favourite apps on frosted glass. The name and the colours behind follow the selected app.
- **Background:** your apps' artwork, shown faintly. `./configure.sh wallpaper` replaces it with a photo.
- **Grid:** every other app, alphabetical, 5 columns. Press Down from the dock.
- **D-pad:** Up and Down always move exactly one row, and the ends of a row never jump elsewhere.
- **Back** returns to the dock. **Home** while already on Glass does the same.
- **Menu** (☰) on a tile opens that app's system page (force stop, clear cache, uninstall).
- Remembers the last focused tile when you come back from an app.
- Plain Java, no libraries: about a 0.5 MB APK. `launcher/build.sh` builds it in seconds without Gradle.

### Customise

All of these take effect immediately, no rebuild:

```bash
./configure.sh dock com.netflix.ninja com.stremio.one org.smarttube.beta com.spotify.tv.android
```

```bash
./configure.sh hide org.videolan.vlc com.nordvpn.android
```

```bash
./configure.sh wallpaper ~/Pictures/mountains.jpg   # scaled and dimmed; "none" for black
```

```bash
./configure.sh apps    # list installed package names
```

`dock reset` and `hide reset` go back to the defaults in
`launcher/app/src/main/res/values/config.xml`. Edit that file and run `./install.sh` to change
the built-in defaults.

## Undo

One package:

```bash
./restore.sh com.amazon.tv.livetv
```

Everything, plus Home back to Amazon's launcher and Glass's Home-button service switched off:

```bash
./restore.sh
```

## How it works, and gotchas

### Home on Fire OS 8

Fire OS protects its launcher: `pm disable-user` is refused, and `cmd package set-home-activity`
is accepted but ignored. So Glass includes a small accessibility service ("Glass Home button",
switched on by `install.sh`). Whenever the Amazon launcher comes to the front (Home button,
boot, an app exiting), it brings Glass straight back. It only listens to window events from
the Amazon launcher's package; there's no polling.

Side effects:

- The Amazon home screen flashes for about 0.4 s before Glass appears.
- Fire OS doesn't pass remote key presses to accessibility services, so Home can't be caught earlier.
- You can't reach the Amazon home screen while it's on. Turn it off with `./restore.sh`, or in
  **Settings > Accessibility**.

### Why not `adb`

On macOS the stock `adb` binary (and Xcode's Python) can get "No route to host" because of
Local Network privacy, even with port 5555 open. `tools/tv` uses the `adb-shell` Python package
instead, and pushes files as base64 chunks through the shell with an md5 check. If plain `adb`
works for you, the scripts' commands work the same way with `adb shell`.

```bash
tools/tv shell 'pm list packages -d'
```

```bash
tools/tv key DPAD_DOWN DPAD_CENTER
```

```bash
tools/tv screencap shot.png
```

### One `pm` command per call

Chaining `pm` commands in one shell call (`pm disable-user a; pm disable-user b`) can silently
stop after the first, so every script runs them one at a time.

## Tested on

| Device | Fire OS | Chipset |
|---|---|---|
| Fire TV Stick 4K (AFTKRT) | Fire OS 8 (Android 11, API 30) | MediaTek |
| Fire TV Stick 4K 2nd gen (AFTKM, `karat`) | Fire OS 8.1.8.5 (Android 11, API 30) | MediaTek |

Other Fire OS 8 sticks should work. If you try one, open an issue or PR with what happened.

## Changes in this fork

- **Settings and voice search fixed.** Fire OS hosts both its Settings UI
  (`com.amazon.tv.launcher/.ui.MainSettingsActivity`) and voice/search results
  (`SearchResultsDeepLinkActivityDI`, `TextSearchDeepLinkActivityDI`) inside the launcher
  package, so the original service treated them as Amazon's home and pulled Glass over them.
  `HomeButtonService` now redirects only for the launcher's `HomeActivity`, and cancels a
  pending redirect when any other launcher window appears.
- **Inter instead of Outfit**, with the optical-size axis used for display type, plus tighter
  tracking on the clock and the focused app's title. Inter is the closest open substitute for
  Apple's SF Pro, which cannot be redistributed with an Android app.
- **Softer focus**: the glass highlight is thinner and lighter, tiles are rounder, and the
  focused tile lifts a little further.

## Related

Built in the spirit of [CleanYourTV](https://github.com/Gathin23/cleanyourtv), which does the
same for Android TV and Google TV sets.

## License

MIT, see [LICENSE](LICENSE). The **Inter** font is © The Inter Project Authors, SIL Open
Font License 1.1 ([`OFL-Inter.txt`](launcher/app/src/main/assets/fonts/OFL-Inter.txt)).
