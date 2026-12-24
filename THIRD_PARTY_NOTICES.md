# Third-party notices

## CineJoy website assets

The locally generated frontend snapshot in `app/src/main/assets/site/` and the downloaded website
artwork in `app/src/main/res/drawable-nodpi/site_icon.png` originate from https://cinejoy.pk/.
The website icon source is https://cinejoy.pk/pwa-512.png.
The Android launcher and startup screen use the white CineJoy logomark and pixel-art
Santa hat from the website header. The startup lights and snow follow the homepage design.
Use `tools/sync_website.py` to prepare a fresh local copy.
Original entry HTML, service-worker inventory and file hashes are retained in the local snapshot. The generated website snapshot is excluded from Git.

These assets, trademarks and their embedded upstream components belong to their respective
owners. They are not covered by this project's MIT license. Existing notices in bundled
files remain intact. This project is an independent integration requested for the user's app;
it does not claim official endorsement or ownership of the site, branding or media.
No films, episode files, user accounts or credentials are included.

The snapshot contains HLS.js 1.6.15 and 1.6.16 (Apache-2.0), Shaka Player 4.16.34
(Apache-2.0 and its upstream notices), Svelte and SvelteKit (MIT), Lucide and Feather
icons (ISC and MIT), and Tailwind CSS utilities (MIT). The installed app shows the
identified website credits and license texts in **App tools → About → Licenses & credits**.
The website snapshot uses HLS.js in the WebView's browser runtime.

## Build tools

- Official Gradle wrapper 8.11.1: Apache License 2.0.
  https://github.com/gradle/gradle/tree/v8.11.1/gradle/wrapper
  A license copy is in `gradle/LICENSE-Gradle.txt`.
- Android Gradle Plugin 8.9.2: Apache License 2.0.
  https://android.googlesource.com/platform/tools/base/
- Android SDK command-line/build tools: supplied by Google's SDK Manager under their
  applicable SDK licenses; the tools themselves are not included in this source archive.

Original Android integration code, verification/build scripts and documentation are
covered by the MIT license in `LICENSE`. Website code and artwork are excluded.

## Test-only dependencies

jsdom 26.1.0 (MIT) and its dependency graph are pinned in `tests/package-lock.json`.
They are installed only to run DOM regression tests and are not included in the APK.
Source: https://github.com/jsdom/jsdom

## Android runtime libraries

AndroidX Media3 1.11.1 powers playback and subtitle rendering in the Internal Player.
Media3 is licensed under Apache License 2.0. Source and license: https://github.com/androidx/media

AndroidX WebKit 1.14.0 and its transitive AndroidX components use Apache License 2.0.
Source and notices: https://android.googlesource.com/platform/frameworks/support/
These provide the origin-bound WebView bridge and document-start script injection.

Google Play services for Cast (Cast Framework 22.3.1) provides the Google Cast sender.
The [Android SDK terms](https://developer.android.com/studio/terms.html) apply.
Bundled third-party notices are in `app/src/main/assets/licenses/GoogleCast.txt`.
AndroidX MediaRouter 1.8.0-beta01 handles receiver discovery under Apache License 2.0.

AndroidX Core 1.10.1 provides compatibility helpers for the Android interface and file access.
Source and license: https://android.googlesource.com/platform/frameworks/support/
Apache License 2.0 is included under `app/src/main/assets/licenses/`.

The displayed EMFLO copyright credit does not change existing third-party licenses or
the MIT permissions supplied with the original integration source.

## Android HTTP transport

OkHttp 4.12.0 by Square uses Apache License 2.0.
Source: https://github.com/square/okhttp/tree/parent-4.12.0
Okio 3.6.0 and Kotlin standard library 2.2.10, with Kotlin compatibility modules 1.9.10,
are transitive runtime dependencies under Apache License 2.0. The in-app list also
identifies the resolved AndroidX support libraries, JetBrains Annotations, and JSpecify.
https://github.com/square/okio and https://github.com/JetBrains/kotlin

The optional resolver is Cloudflare's public DNS-over-HTTPS service:
https://developers.cloudflare.com/1.1.1.1/encryption/dns-over-https/

Host updater tests use org.json:json:20250517 (public-domain JSON-java); this test JAR is not
included in the source archive or the APK. Android supplies its platform JSON implementation.
https://github.com/stleary/JSON-java

## Android UI test dependencies (2.6)

Robolectric 4.14.1 (Apache License 2.0) and JUnit 4.13.2 (Eclipse Public License 1.0)
are test-only dependencies and are not packaged in the APK.
https://github.com/robolectric/robolectric and https://github.com/junit-team/junit4

## Rust application core dependencies

CineJoy 3.0.0 links Rust crates including JNI (MIT/Apache-2.0), reqwest (MIT/Apache-2.0), rustls (Apache-2.0/ISC/MIT), ring (ISC-style licenses), Hickory Protocol (MIT/Apache-2.0), URL (MIT/Apache-2.0), regex (MIT/Apache-2.0), SHA-2 (MIT/Apache-2.0), subtle (BSD-3-Clause), percent-encoding (MIT/Apache-2.0) and base64 (MIT/Apache-2.0). Exact package versions and transitive dependencies are pinned in `native/Cargo.lock`. A generated inventory and supplied license texts are bundled under `app/src/main/assets/rust-licenses/` and retained in the source archive.

Official implementation references:
- Rust Android targets: https://doc.rust-lang.org/rustc/platform-support/android.html
- Android JNI guidance: https://developer.android.com/ndk/guides/jni-tips
- Android 16 KB pages: https://developer.android.com/guide/practices/page-sizes
- JNI crate: https://docs.rs/jni/0.21.1/jni/
