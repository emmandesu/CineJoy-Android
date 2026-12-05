<p align="center">
  <img src="docs/branding/cinejoy-readme.svg" alt="CineJoy Android" width="320" />
</p>

CineJoy Android is an independent client by **EMFLO** for the CineJoy website. It combines Android System WebView with a Rust core for secure DNS, URL handling, and asset verification. The website provides the catalogue, accounts, and player.

[Download v3.0.21](../../releases/tag/v3.0.21) · [Source ZIP v3.0.21](../../archive/refs/tags/v3.0.21.zip) · [Report an issue](../../issues) · [Build guide](#build-from-source) · [MIT license](LICENSE)

### Downloads

Requires Android 8.0 or later. The app targets Android 16 (API 36). Install one APK for your device.

| APK | Device |
| --- | --- |
| [arm64-v8a](../../releases/download/v3.0.21/CineJoy-3.0.21-arm64-v8a.apk) | Most current Android phones, including Xiaomi 13 Ultra |
| [armeabi-v7a](../../releases/download/v3.0.21/CineJoy-3.0.21-armeabi-v7a.apk) | Android devices that require 32-bit ARM |
| [x86_64](../../releases/download/v3.0.21/CineJoy-3.0.21-x86_64.apk) | 64-bit Intel/AMD Android devices and emulators |

Each APK contains the corresponding Rust library. The release also includes the libraries as separate ZIP files and SHA-256 checksums. To check your device's ABI, run `adb shell getprop ro.product.cpu.abilist`.

### App features

| Feature | What it does |
| --- | --- |
| Winking launch screen | Shows the animated CineJoy logo while the first page loads. |
| App tools | Dark controls for downloads, reload, sharing, DNS, diagnostics, and website assets. |
| Fullscreen playback | Opens supported website video in fullscreen with landscape orientation. |
| Downloads | Lists saved files with title, size and length and tracks active transfers. Play supported local media through Android’s built-in player or choose an external player. |
| Account links | Handles supported CineJoy links and Trakt and Simkl authorization callbacks. |
| Secure DNS | Offers AdGuard, Cloudflare, Control D, Google, Quad9, and System DNS. |
| App updates | Checks GitHub for a new signed APK on startup and from App tools. |
| Website assets | Supports verified updates and rollback for the bundled website, with a reminder after seven days without a successful manual check. |
| Diagnostics | Shows live logs and exports redacted diagnostics as a ZIP. |

CineJoy uses the current website account server. The server returned HTTP 502 during sign-in verification of 3.0.6.

### App and website updates

The signed release checks GitHub for a new APK on startup. To check manually, open **App tools → General → App updates**. You can read the GitHub changelog and download the APK in CineJoy. The app selects and verifies the APK for your device, then opens the Android installer for your approval.

To refresh the bundled website manually, open **App tools → Diagnostics → Website assets → Check for updates**. The reminder appears after seven days without a successful manual check in bundled mode. The panel’s daily automatic checks and **Apply update & reload** still work.

### Downloaded files

Open the **gear menu → Downloads** to see saved files and active transfers. The storage bar shows free space and the space used by CineJoy downloads. Choose the list or poster grid beside **Saved files**. Resolution badges use the actual video dimensions. To delete a saved file, swipe left on a list item or long-press it in either view, then confirm. For read-only files added through Android’s picker, you can remove the entry and keep the original file. New movie downloads save the title, synopsis, runtime and cover from the CineJoy page. To add these details to an older download, open the correct movie page, choose **gear menu → Downloads**, tap the saved file and select **Use CineJoy details**. CineJoy checks the completed file’s bytes for its container type, corrects filenames for transfers it manages and offers local playback for recognized formats. Use **Rename download** to correct the library title of an older file. Tap a saved file to play it in CineJoy or an external player. The offline player offers landscape fullscreen, 10-second skip, playback speed, and embedded subtitle and audio track selection. During playback, use the **Video fit** icon in the bottom toolbar to fit, crop, stretch, or display the video without upscaling. Drag the brightness slider on the left to adjust the player window. Use the lock button on the right to disable the playback controls. The unlock icon fades after three seconds. Tap the video to bring it back. The **Subtitles** menu reads SRT, ASS/SSA, WebVTT, and Blu-ray PGS directly from local MKV files. ASS/SSA subtitles display as plain text. VobSub requires a compatible external player. When a position is saved, choose **Resume from** or **Start from beginning**. The menu at the top of Downloads contains **Open downloaded file**, **Open system downloads**, and **Download notifications**. The offline player uses Android’s built-in codecs to play supported local MP4 and MKV files. Website streaming uses the site's own player. Allow CineJoy notifications for background progress and results. New transfers run in CineJoy’s foreground download service. Pause and resume them from Downloads. Resuming saved bytes requires a provider that supports byte ranges and a matching file validator. If a link expires, use **Get a fresh link** to reopen the movie page and select the same download.

The provider popup and the initial link check use **App tools → Connection → DNS & connection**. When WebView reaches a downloadable file, CineJoy passes its URL to Android Download Manager without another probe. Android Download Manager owns the background transfer and uses Android's network settings.

### Licenses and credits

Open **App tools → About → Licenses & credits** for the app license, website credits, Android libraries, and Rust crate notices. The notices are available offline. See [Third-party notices](THIRD_PARTY_NOTICES.md) for source details.

### Build from source

Use the [v3.0.21 source archive](../../archive/refs/tags/v3.0.21.zip) for the code in the released APKs, or open [the main branch](../../tree/main) for the latest changes.

Install JDK 17, Python 3, Rust via rustup, and Android SDK platform 36, build tools 35.0.0, and NDK 29.0.14206865. Set `ANDROID_HOME` or configure the SDK in Android Studio.

```sh
python3 tools/sync_website.py
./gradlew assembleDebug
```

The sync command retrieves the website's public frontend files into a local build directory. The Rust toolchain and three ABI targets are pinned in `rust-toolchain.toml`. The debug APK is at `app/build/outputs/apk/debug/app-debug.apk`.

For the release variant, see [Signing](debug-signing/README.md). For build internals, see [Rust architecture](docs/RUST_ARCHITECTURE.md) and [App Links](APP_LINKS.md).

### Ownership

The [MIT license](LICENSE) applies to the original app wrapper, Rust code, and documentation by Emmanuel Flores. CineJoy branding, website code, and media belong to their respective owners. See [Third-party notices](THIRD_PARTY_NOTICES.md). This project is unaffiliated with CineJoy and hosts no films or episodes.
