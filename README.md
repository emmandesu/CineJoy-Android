<p align="center">
  <img src="docs/branding/cinejoy-readme.svg" alt="CineJoy Android" width="320" />
</p>

An unofficial Android app for CineJoy, made by EMFLO. Requires Android 8.0 or newer.

[Download the latest APK](../../releases/latest)

Install the APK for your device over your existing CineJoy 1.x app to keep your downloads and settings. Most recent Android phones use `arm64-v8a`.

## What’s new in [1.2.1](../../releases/tag/v1.2.1)

- Tap **Cast** in the upper-right corner of the Internal Player to mirror your screen on a compatible display. If your TV isn’t listed, tap **Open Cast settings**.
- Choose **Cast → Subtitles** to show supported embedded captions on both screens.
- Keep the player open while watching. To disconnect, tap **Cast → Stop casting** or use your phone’s Cast controls. Mirroring may show notifications and other apps on the TV.

## Downloads and offline playback

- Downloads opens automatically when CineJoy starts offline. Saved videos, artwork, descriptions, and playback progress remain available.
- Tap a saved movie to slide up its details. Resume playback, read the synopsis, or check genres, year, and runtime when available. Older downloads can fill in missing details when opened online.
- Search by title, filename, or episode. Sort by date added, title, size, or duration. Episodes with recognizable season and episode numbers appear together under their series.
- Drag the Internal Player timeline to preview nearby frames on supported devices. When a preview is unavailable, the player still shows the time.
- The library loads artwork near the visible area and limits the memory used by cached images.

## Features

- Landscape fullscreen for supported videos
- Background downloads with progress, notifications, and pause and resume where supported. Browse saved videos in a list or poster grid.
- Play saved MP4 and MKV files in the Internal Player or an external app. The Internal Player follows your CineJoy theme, remembers your position and video fit, and lets you change audio tracks, speed, and brightness or lock the controls.
- Embedded MKV subtitles in SRT, ASS/SSA, WebVTT, and Blu-ray PGS
- Custom DNS with AdGuard, Cloudflare, Control D, Google, Quad9, or your system DNS
- Open supported CineJoy links in the app, including sign-in returns from Trakt and Simkl
- Bundled website assets with updates and rollback
- In-app APK updates from GitHub
- App tools for sharing or reloading pages, checking connection details, and exporting logs
- Read the changelog offline under **App tools → About → Changelog**. It also opens once after installation or an update.

## In testing

Both players now offer **Google Cast** in the upper-right Cast menu. On the same Wi-Fi network, stop any existing screen mirroring, choose subtitles for a stream if available, then tap **Cast** and select your TV under **Google Cast**. The TV plays the media. Your phone controls playback and serves the selected download or text track while connected. Close the Cast panel to stop and return to the same position on your phone.

Direct playback requires Google Play services and a Google Cast receiver. The TV needs to support the file format or be able to open the stream without browser credentials. Some sources only work inside the web player. For those, embedded subtitles, or a Miracast-only display, **Mirror to** and **Screen mirroring settings** remain available. Mirroring can lag and show notifications.

## Build from source

Install JDK 17, Python 3, Rust via rustup, and Android SDK 36 with Build Tools 35.0.0 and NDK 29.0.14206865. Set `ANDROID_HOME` to your SDK directory.

```sh
python3 tools/sync_website.py
./gradlew assembleDebug
```

[MIT license](LICENSE) · [Third-party notices](THIRD_PARTY_NOTICES.md)
