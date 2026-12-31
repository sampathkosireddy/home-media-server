# HomeStream

<img src="design/homestream.svg" width="96" alt="The HomeStream icon: an armchair with a play button">

Small apps for **Windows** and **Android** that share folders from your PC or
phone with media players on your TV. Players such as VLC, Nova Video Player and
Kodi on Google TV / Android TV find the PC or phone on their own over DLNA
(UPnP AV). You don't type an address on the TV.

Files are sent as they are, with no transcoding. The player on the TV decodes
them, so the PC or phone does very little work and the picture and sound are
untouched.

Until version 0.3.0 the apps were called Home Media Server. Some folder and file
names on your PC still use that name, so that updates keep your settings.

## Features

- **Found automatically.** The server announces itself on the local network
  with SSDP, so it shows up in the TV player's network or UPnP list.
- **Seeking works.** Files are served with HTTP Range requests, so you can jump
  anywhere in a film and resume where you left off.
- **Windows app.** A window in the Windows 11 style, in your accent colour and in
  light or dark mode, plus a tray icon: choose folders, rename the server, turn
  sharing on or off, and see what's streaming right now.
- **Android app.** Share folders from your phone the same way. It keeps sharing
  with the screen off, so you can lock the phone during a movie.
  Its home-screen icon follows the phone's light or dark theme where the home
  screen allows; **Settings → App icon** fixes it to white or black.
- **Copes with unusual names.** Folders and files with spaces, symbols or
  non-Latin scripts work, including in players that mangle such names.
- **Rides out short Wi-Fi drops.** TV connections stay open for up to 2 minutes
  while the network recovers, instead of failing after about 20 seconds.
- **Keeps the PC awake while you watch** (optional), and can start with
  Windows.
- **Turns itself off when idle.** Sharing stops after a while with nothing
  played (2 hours on Windows, 1 hour on Android by default; change it or turn
  it off under **Settings → Turn off when idle**).
- **Tells you about new versions.** Both apps check this page's releases once a
  day and offer the download.
- **Self-contained build.** The installed app bundles its own Python. Nothing
  is installed system-wide.

### Supported files

| Kind   | Extensions |
|--------|------------|
| Video  | mkv, mp4, m4v, mov, avi, divx, wmv, asf, webm, flv, ts, m2ts, mts, mpg, mpeg, vob, 3gp, ogv |
| Audio  | mp3, flac, m4a, aac, ogg, opus, wav, wma |
| Images | jpg, jpeg, png, gif, webp, bmp, heic |

Whether a file plays depends on the player's codec support. VLC, Nova and Kodi
handle almost everything.

## Requirements

- **Windows app:** Windows 10 or 11, and
  [Microsoft Edge WebView2](https://developer.microsoft.com/microsoft-edge/webview2/),
  which draws the app window. WebView2 is built into Windows 11.
- **Android app:** Android 10 or newer.
- **On the TV:** a DLNA/UPnP player. VLC, Nova Video Player and Kodi are tested.
- **To build from source:**
  - Windows app: [uv](https://docs.astral.sh/uv/), which downloads its own
    Python 3.13 and keeps all dependencies in the project's `.venv`. The
    installer also needs [Inno Setup 6](https://jrsoftware.org/isinfo.php)
    (`winget install JRSoftware.InnoSetup`).
  - Android app: a JDK 21 and the Android SDK (see
    [Build the Android app](#build-the-android-app)).

## Install on Windows

1. Download `HomeStream-Setup-<version>.exe` from the
   [Releases](../../releases) page.
2. Run it. The installer isn't code-signed, so Windows may say *"Windows
   protected your PC"*. Click **More info → Run anyway**.
3. Click through Setup. It installs for your user account only, without admin
   rights, into `%LOCALAPPDATA%\Programs\HomeMediaServer`. It adds a Start menu
   shortcut and, unless you untick it, a Desktop shortcut.

To update, run the Setup for the newer version. It closes a running copy first
and keeps your settings. From 0.2.1 the app checks GitHub's releases once a day
and shows a **Download** button (and a tray notification) when a newer version
is out. The check sends nothing but the request itself; turn it off under
**Settings → Check automatically**.

To uninstall, go to *Settings → Apps → Installed apps → HomeStream →
Uninstall*. This also turns off "Start with Windows". Your settings in
`%APPDATA%\HomeMediaServer` are kept.

### Build the Windows app

Clone this repository, then run this from its folder:

```bash
uv run python packaging/build.py --installer
```

This builds the app with PyInstaller into `dist\HomeMediaServer`. Then Inno
Setup turns that into the installer, `dist\HomeStream-Setup-<version>.exe`.

Other ways to run the build script:

- With no options, it only builds the app.
- `--install` builds the app and copies it straight into
  `%LOCALAPPDATA%\Programs\HomeMediaServer` with shortcuts, without an
  installer. This is handy while developing. `--uninstall` removes it again.

## Install on Android

1. On the phone, download `HomeStream-<version>.apk` from the
   [Releases](../../releases) page. Look for the releases named "Android".
2. Open the file. The first time, Android asks you to allow your browser or file
   manager to install apps: allow it, go back, and tap **Install**.
3. Open **HomeStream**:
   1. In **Folders**, tap the round **+**. Choose **Download folder** to share
      the videos you've downloaded; the app asks for access to your videos,
      because Android's folder picker won't choose Download itself. Or choose
      **Another folder** and pick any other folder with your videos.
   2. On the **Share** tab, tap the big button. Allow notifications when asked,
      so the "Sharing to your TV" notification can show.
4. On the TV, open the server from your player, as in the table under
   [Getting started](#getting-started-on-windows). The phone shows up under its
   own name, which you can change in **Settings**.

Keep the phone on the same Wi-Fi as the TV. Some phones stop background apps to
save battery; Xiaomi, Samsung and OnePlus are the usual ones. If sharing stops
when the screen is off, open **Settings** in the app, tap **Open** next to
**Battery saver**, and set it to **No restrictions**. The app shows a green tick
once it's set.

To update, install the newer APK over the old one. Your folders and settings are
kept. From 0.2.0 the app checks GitHub's releases once a day and shows a
**Download** button when a newer version is out. The check sends nothing but the
request itself; turn it off under **Settings → Check automatically**.

### Build the Android app

The app is in `android/`. It needs a JDK 21 (`JAVA_HOME`) and the Android SDK
with platform 37 (`ANDROID_HOME`). Gradle downloads everything else.

```bash
cd android
./gradlew testDebugUnitTest      # unit tests (DLNA, IDs, ranges, the HTTP server)
./gradlew assembleDebug          # app/build/outputs/apk/debug/app-debug.apk
./gradlew assembleRelease        # unsigned, shrunk release APK
```

Sign a release APK with `apksigner` from the SDK's build-tools, using your own
key.

## Getting started on Windows

1. **Set your network to Private.** Go to *Settings → Network & internet →
   Wi-Fi (or Ethernet) → your network → Network profile type → Private*. On a
   Public network, Windows blocks the TV's discovery requests. The app shows a
   warning while the network is Public.
2. **Open HomeStream** and allow the Windows Firewall prompt when
   sharing starts. Tick **Private networks**. If the prompt was dismissed, the
   app shows a banner with steps to allow it.
3. **Add folders:** under **Shared folders**, click **Browse** next to "Add a
   folder".
4. **On the TV**, open the server from your player:

   | Player | Where to find it |
   |--------|------------------|
   | VLC    | Browse → Local network → *server name* |
   | Nova Video Player | Network shares → UPnP → *server name* |
   | Kodi   | Videos → Files → Add videos → Browse → UPnP devices |

The server name defaults to *&lt;your Windows user name&gt;'s laptop*. You can
change it under **Settings** in the app.

The PC and the TV must be on the same network. Guest Wi-Fi networks, and the
router setting called "AP isolation" or "client isolation", stop devices from
seeing each other.

### Closing the window

While sharing is on, closing the window keeps the app in the tray so the TV can
keep playing. Use **Quit** in the tray menu to exit. If sharing is stopped,
closing the window quits the app. To always quit on close, turn off **Keep
sharing after closing** in **Settings**.

## Command-line options

| Option        | Effect |
|---------------|--------|
| `--minimized` | Start hidden in the tray. "Start with Windows" uses this. |
| `--verbose`   | Debug logging, including each discovery request from the TV. |
| `--headless`  | No window or tray. Run it from a terminal (`uv run home-media-server --headless`). It prints a local address where you can change settings in a browser. |

Only one copy runs at a time. Starting it again brings the existing window to
the front.

## Settings and logs

Settings and logs are kept in `%APPDATA%\HomeMediaServer`:

- `config.json` holds the shared folders, the server name and the switches.
  The TV port is `media_port` (default 8200), which can only be changed here.
- `server.log` is the log.

Set the `HOME_MEDIA_SERVER_DATA` environment variable to use a different folder.

## Troubleshooting

### The TV doesn't list the server

- Check the app for a warning banner, such as a Public network, a port that's
  already in use, or no network.
- From a phone on the same Wi-Fi, open `http://<PC address>:8200/` in a browser.
  The app shows the address. If the page doesn't load, the firewall or the
  router is blocking the connection.
- A VPN can route traffic away from the local network. Try with the VPN off.
- Check the log, `%APPDATA%\HomeMediaServer\server.log`. It records each file
  the TV requests and each folder it couldn't open. Start the app with
  `--verbose` to also log the TV's discovery requests.

### Playback stops partway through

- If Nova Video Player stops loading anything, even other files, force-stop it
  in the TV's *Settings → Apps* and play the file again. Nova can get stuck
  after a network drop.
- Each stream that ends gets a line in the log, marked either *finished* or
  *stopped early*. A stopped-early line also says how long the stream went
  without data, and a long gap points at the network.

## Security

- Media is served on TCP port 8200 to anyone on your local network, with no
  login, because that's how DLNA works. Share only folders you're happy for
  everyone on the network to see.
- Only media files inside the shared folders are served. Requests that try to
  reach paths outside them are refused.
- The settings window talks to the app over `127.0.0.1` only, on a random port.
  Each run uses a random token, and the app checks the Host header. Other
  devices and websites can't change settings.

## Limitations

- No subtitle support.
- IPv4 only.
- The progress shown under "Streaming now" is an estimate, based on how much of
  the file has been read.
- The installer and app aren't code-signed, so Windows SmartScreen warns the
  first time you run Setup.
- Android: the phone must be on Wi-Fi. Sharing while the phone is itself the
  hotspot isn't supported yet.

## Development

```bash
uv run pytest                  # run the Windows app's tests
uv run home-media-server       # run the Windows app from source, without building
```

The Android app's commands are under [Build the Android app](#build-the-android-app).
It follows the same DLNA design as the Windows app, written in Kotlin.

### How it works

- **Discovery:** the app announces itself on UDP 1900 (SSDP) and answers
  players' searches.
- **Browsing:** players read the device and service descriptions and call the
  ContentDirectory `Browse` action over SOAP. Results come back as DIDL-Lite.
- **Streaming:** files are served from `/media/...` on port 8200, with Range
  support.
- **Object IDs** contain only `A-Z a-z 0-9 . _ -`, and other characters are
  written as `~XX` per UTF-8 byte. Some players re-encode IDs and turn spaces
  and `+` into something else. IDs that have already been mangled are still
  matched.

### Project layout

```
src/mediaserver/
  app.py          entry point: window (pywebview), tray icon (pystray), single instance
  controller.py   starts and stops sharing; keep-awake, network and file-count jobs
  lan_app.py      what the TV talks to: DLNA documents, Browse, /media files
  httpserver.py   web server setup (cheroot): logging, surviving Wi-Fi drops
  dlna/           SSDP discovery, device and service XML, SOAP Browse, DIDL-Lite
  library.py      shared folders, object IDs, safe path resolution
  media.py        Range requests and streaming
  streams.py      "Streaming now" tracking
  ui_api.py       localhost-only API for the window (Host check and per-run token)
  netinfo.py      LAN address and the Windows network profile
  power.py        keeping the PC awake while streaming
  autostart.py    "Start with Windows"
  updates.py      once-a-day check for a newer version on GitHub
  idle.py         turning sharing off after a while with nothing played
  theme.py        Windows accent colour and dark title bar
  screens.py      keeping the window on a screen that exists (after a monitor goes away)
  icon.py         the app icon, drawn in code from the same paths as design/*.svg
  web/            the window's page (HTML, CSS, JS)
packaging/        build.py (PyInstaller build, installer, local install), installer.iss
                  (Inno Setup script), launcher.py, make_icons.py (writes the Android
                  icon files and design/*.svg from icon.py)
design/           the icon as SVG: on its own (as on Windows), simplified for 16 to 32
                  pixels, on white and on black (as on Android), and in one colour
tests/            pytest suite
android/          the Android app (Kotlin, Jetpack Compose)
  app/src/main/kotlin/.../
    dlna/         SSDP, descriptions, SOAP Browse, DIDL-Lite, object IDs, folder library
    server/       HTTP server, TV-facing routes with Range streaming, "Streaming now"
    ShareService.kt   foreground service: keeps sharing with the screen off
    SafStorage.kt     folders picked with Android's folder picker
    DownloadsStorage.kt  the Download folder's videos, read from Android's media index
    ui/           the app's screens (Share, Folders, Settings); Theme.kt and Components.kt
                  hold the look: colours, sizes and the shared parts (cards, buttons, sheets)
  app/src/test/   unit tests, run on the PC
```

## License

[MIT](LICENSE)
