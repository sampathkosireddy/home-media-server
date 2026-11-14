# Home Media Server

A small Windows app that shares folders from your PC with media players on your
TV. Players such as VLC, Nova Video Player and Kodi on Google TV / Android TV
find the PC on their own over DLNA (UPnP AV). You don't type an address on the
TV.

Files are sent as they are, with no transcoding. The player on the TV decodes
them, so the PC does very little work and the picture and sound are untouched.

## Features

- **Found automatically.** The server announces itself on the local network
  with SSDP, so it shows up in the TV player's network or UPnP list.
- **Seeking works.** Files are served with HTTP Range requests, so you can jump
  anywhere in a film and resume where you left off.
- **Desktop app.** A small window plus a tray icon: choose folders, rename the
  server, start or stop sharing, and see what's streaming right now.
- **Copes with unusual names.** Folders and files with spaces, symbols or
  non-Latin scripts work, including in players that mangle such names.
- **Rides out short Wi-Fi drops.** TV connections stay open for up to 2 minutes
  while the network recovers, instead of failing after about 20 seconds.
- **Keeps the PC awake while you watch** (optional), and can start with
  Windows.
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

- Windows 10 or 11.
- [Microsoft Edge WebView2](https://developer.microsoft.com/microsoft-edge/webview2/),
  which draws the app window. It's built into Windows 11.
- To build from source: [uv](https://docs.astral.sh/uv/), which downloads its
  own Python 3.13 and keeps all dependencies in the project's `.venv`. Building
  the installer also needs [Inno Setup 6](https://jrsoftware.org/isinfo.php)
  (`winget install JRSoftware.InnoSetup`).
- On the TV: a DLNA/UPnP player. VLC, Nova Video Player and Kodi are tested.

## Install

1. Download `HomeMediaServer-Setup-<version>.exe` from the
   [Releases](../../releases) page.
2. Run it. The installer isn't code-signed, so Windows may say *"Windows
   protected your PC"*. Click **More info → Run anyway**.
3. Click through Setup. It installs for your user account only, without admin
   rights, into `%LOCALAPPDATA%\Programs\HomeMediaServer`. It adds a Start menu
   shortcut and, unless you untick it, a Desktop shortcut.

To update, run the Setup for the newer version. It closes a running copy first
and keeps your settings.

To uninstall, go to *Settings → Apps → Installed apps → Home Media Server →
Uninstall*. This also turns off "Start with Windows". Your settings in
`%APPDATA%\HomeMediaServer` are kept.

### Build from source

Clone this repository, then run this from its folder:

```bash
uv run python packaging/build.py --installer
```

This builds the app with PyInstaller into `dist\HomeMediaServer`. Then Inno
Setup turns that into the installer, `dist\HomeMediaServer-Setup-<version>.exe`.

Other ways to run the build script:

- With no options, it only builds the app.
- `--install` builds the app and copies it straight into
  `%LOCALAPPDATA%\Programs\HomeMediaServer` with shortcuts, without an
  installer. This is handy while developing. `--uninstall` removes it again.

## Getting started

1. **Set your network to Private.** Go to *Settings → Network & internet →
   Wi-Fi (or Ethernet) → your network → Network profile type → Private*. On a
   Public network, Windows blocks the TV's discovery requests. The app shows a
   warning while the network is Public.
2. **Open Home Media Server** and allow the Windows Firewall prompt when
   sharing starts. Tick **Private networks**. If the prompt was dismissed, the
   app shows a banner with steps to allow it.
3. **Add folders** with **Add folder**.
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
sharing in the tray when the window is closed**.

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

## Development

```bash
uv run pytest                  # run the tests
uv run home-media-server       # run from source, without building
```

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
  web/            the window's page (HTML, CSS, JS)
packaging/        build.py (PyInstaller build, installer, local install), installer.iss
                  (Inno Setup script), launcher.py
tests/            pytest suite
```

## License

[MIT](LICENSE)
