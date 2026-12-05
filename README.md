<p align="center">
  <img src="docs/branding/cinejoy-readme.svg" alt="CineJoy Android" width="320" />
</p>

An unofficial Android app for CineJoy, made by EMFLO. Requires Android 8.0 or newer.

[Download the latest APK](../../releases/latest)

## Features

- Fullscreen playback and downloads you can watch offline
- Custom DNS
- In-app updates

## Build from source

Install JDK 17, Python 3, Rust via rustup, and Android SDK 36 with Build Tools 35.0.0 and NDK 29.0.14206865. Set `ANDROID_HOME` to your SDK directory.

```sh
python3 tools/sync_website.py
./gradlew assembleDebug
```

[MIT license](LICENSE) · [Third-party notices](THIRD_PARTY_NOTICES.md)
