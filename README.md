<p align="center">
  <img src="docs/branding/cinejoy-readme.svg" alt="CineJoy Android · Independent Android client with a Rust core" width="1040" />
</p>

CineJoy Android is an independent client by **EMFLO** for the CineJoy website. It combines Android System WebView with a Rust core for secure DNS, URL handling, and asset verification. The website provides the catalogue, accounts, and player.

[Download v3.0.6](../../releases/tag/v3.0.6) · [Report an issue](../../issues) · [Build guide](#build-from-source) · [MIT license](LICENSE)

### Downloads

Requires Android 8.0 or later. The app targets Android 16 (API 36). Install one APK for your device.

| APK | Device |
| --- | --- |
| [arm64-v8a](../../releases/download/v3.0.6/CineJoy-3.0.6-arm64-v8a.apk) | Most current Android phones, including Xiaomi 13 Ultra |
| [armeabi-v7a](../../releases/download/v3.0.6/CineJoy-3.0.6-armeabi-v7a.apk) | Android devices that require 32-bit ARM |
| [x86_64](../../releases/download/v3.0.6/CineJoy-3.0.6-x86_64.apk) | 64-bit Intel/AMD Android devices and emulators |

Each APK contains the corresponding Rust library. The release also includes the libraries as separate ZIP files and SHA-256 checksums. To check your device's ABI, run `adb shell getprop ro.product.cpu.abilist`.

### App features

| Feature | What it does |
| --- | --- |
| Winking launch screen | Shows the animated CineJoy logo while the first page loads. |
| App tools | Dark controls for downloads, reload, sharing, DNS, diagnostics, and website assets. |
| Fullscreen playback | Opens supported website video in fullscreen with landscape orientation. |
| Downloads | Tracks downloads and progress through Android Download Manager and opens completed files. |
| Account links | Handles supported CineJoy links and Trakt and Simkl authorization callbacks. |
| Secure DNS | Offers AdGuard, Cloudflare, Control D, Google, Quad9, and System DNS. |
| Website assets | Ships a local frontend snapshot and supports verified updates and rollback. |
| Diagnostics | Shows live logs and exports redacted diagnostics as a ZIP. |

The 3.0.6 build uses the current CineJoy account server. Sign-in still depends on that server. It returned HTTP 502 during verification.

### Build from source

Install JDK 17, Python 3, Rust via rustup, and Android SDK platform 36, build tools 35.0.0, and NDK 29.0.14206865. Set `ANDROID_HOME` or configure the SDK in Android Studio.

```sh
python3 tools/sync_website.py
./gradlew assembleDebug
```

The sync command retrieves the website's public frontend files into a local build directory. The Rust toolchain and three ABI targets are pinned in `rust-toolchain.toml`. The debug APK is at `app/build/outputs/apk/debug/app-debug.apk`.

For the release variant, see [Signing](debug-signing/README.md). For build internals, see [Rust architecture](docs/RUST_ARCHITECTURE.md) and [App Links](APP_LINKS.md).

### Ownership

The [MIT license](LICENSE) applies to the original app wrapper, Rust code, and documentation by Emmanuel Flores. CineJoy branding, website code, and media belong to their respective owners. See [Third-party notices](THIRD_PARTY_NOTICES.md). This project is unaffiliated with CineJoy and hosts no films or episodes.
