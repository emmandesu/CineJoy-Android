<p align="center">
  <img src="docs/branding/cinejoy-readme.svg" alt="CineJoy Android" width="320" />
</p>

An unofficial Android app for CineJoy, made by EMFLO. Requires Android 8.0 or newer.

[Download the latest APK](../../releases/latest)

Version 1.0.0 uses `pk.cinejoy.emflo` and installs separately from earlier CineJoy builds. It starts with its own settings and download library.

## Features

- Landscape fullscreen for supported videos
- Background downloads with progress, notifications, and pause and resume where supported. Browse saved videos in a list or poster grid.
- Play saved MP4 and MKV files in CineJoy or an external player. The built-in player remembers your position and lets you change the audio track, speed, video fit, and brightness. You can also lock the controls.
- Embedded MKV subtitles in SRT, ASS/SSA, WebVTT, and Blu-ray PGS
- Custom DNS with AdGuard, Cloudflare, Control D, Google, Quad9, or your system DNS
- Open supported CineJoy links in the app, including sign-in returns from Trakt and Simkl
- Bundled website assets with updates and rollback
- In-app APK updates from GitHub
- App tools for sharing or reloading pages, checking connection details, and exporting logs
- A winking CineJoy logo at startup

## Build from source

Install JDK 17, Python 3, Rust via rustup, and Android SDK 36 with Build Tools 35.0.0 and NDK 29.0.14206865. Set `ANDROID_HOME` to your SDK directory.

```sh
python3 tools/sync_website.py
./gradlew assembleDebug
```

[MIT license](LICENSE) · [Third-party notices](THIRD_PARTY_NOTICES.md)
