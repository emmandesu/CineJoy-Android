# CineJoy 3.0.0 architecture

`native/` builds `libcinejoy_core.so`. `RustCore.java` is the only JNI boundary; the remaining policy classes adapt their existing Java call sites to Rust. The old implementations have been removed, so production and JVM regression tests execute the same decisions. A native load failure is surfaced rather than silently reverting to different rules.

## Ownership

| Component | Rust | Android / website |
| --- | --- | --- |
| Navigation | HTTPS, origin, raw-path, page and watch route rules | WebView navigation callbacks and supported-link intents |
| Popups | Decision and private destination formatting | Temporary WebView lifetime, gestures and browser confirmation |
| Sign-in | Provider/redirect validation, duplicate parameters, constant-time state comparison, expiry, callback field filtering | Saved flow state, random nonce, dedicated login window and intent delivery |
| Downloads | Response classification, Unicode-safe filenames, 128-bit progress arithmetic | DownloadManager, notification/progress view, opening files and permissions |
| Website assets | Dependency discovery, worker bootstrap checks, content/path bounds, SHA-256 | Download progress/cancellation, transactional directories and staged activation |
| Diagnostics | Secret/URL redaction before storage | Opt-in preference, bounded JSONL files, live viewer and ZIP export |
| DNS | Provider catalogue, literal bootstrap configuration, HTTPS client, DNS wire encoding/decoding, answer-chain and public-address validation | System DNS, bounded cache/executor, AndroidX proxy configuration and raw CONNECT tunnel |
| UI / playback | No separate player | Website UI/player, Android fullscreen and glass controls |

The three existing JavaScript adapters remain local APK assets. A website asset update cannot replace native code, bridge policy or these adapters. No new generic native JavaScript bridge is exposed to arbitrary page origins.

## JNI contract

`nativeCall(operation, String[])` handles bounded text operations. `nativeBytes(operation, path, mime, byte[])` handles content hashes/validation and address bytes without base64 encoding. Optional strings retain null results. Invalid input reports a Java exception with a controlled message. Rust panics are caught at both exported entry points, with release unwinding enabled; no Rust panic is allowed to unwind across JNI. There are no raw pointer handles, Java callbacks from Rust or retained JNI local references.

Text is checked before conversion; binary inputs are limited to the existing 12 MiB per-asset limit. UTF-16 filenames and log limits avoid truncating an emoji into an invalid surrogate. URL validation examines the original spelling before browser-style normalization, so encoded traversal and credential-bearing origins remain rejected.

Gradle's `buildRustHost` builds the real native code for the test JVM. Robolectric isolates application classloaders; each test classloader loads its own temporary copy of that host library. Android loads its packaged ABI library through `System.loadLibrary`. No mock answers are used for Rust policy calls.

## Secure DNS

Rust uses reqwest with rustls certificate verification and its packaged public trust roots. The HTTPS host is pinned to the selected resolver's published bootstrap IPs, while TLS retains the real server name. Redirects, system proxies and implicit resolver switching are disabled. System DNS remains an explicit separate mode.

Queries use DNS wire format over HTTPS GET. Responses must have a successful HTTP status, DNS content type, bounded size, the expected DNS question/type/ID and an untruncated response. Only the requested name and its CNAME answer chain can supply addresses. NXDOMAIN and local/sinkhole answers fail closed; a filtering result does not trigger a second provider. IPv4 and IPv6 are supported. Connection and overall-request deadlines keep a lookup bounded, with the existing Android cache/executor providing an outer deadline.

The existing CONNECT proxy relays encrypted bytes, not decrypted HTTP. The app does not accept invalid origin certificates or install a CA. Android DownloadManager and an external browser do not use this in-app DNS route.

## Compatibility and release

Version **3.0.0**, version code **16**. The release package remains `pk.cinejoy.hybrid.debug` for upgrade compatibility, and is not debuggable. The existing keystore is retained. All preference names, private-data locations and WebView storage are unchanged.

The APK includes ARM64, armeabi-v7a and x86-64 libraries, built with Rust 1.90.0 and Android NDK r29 at minimum API 26. The linker's maximum page-size flag is 16,384; the APK stores libraries uncompressed with 16 KiB alignment. `verify_native.py` checks each ELF and the actual ZIP data offsets.

Build instructions and test commands are in the project README. `native/Cargo.lock` locks transitive dependencies. The compiler toolchain is pinned in `rust-toolchain.toml`; toolchains and build caches are not part of the source archive.

## Runtime checks still required on a phone

Host/JNI tests do not establish device-level WebView playback or OEM notification behavior. Check an in-place upgrade, saved sign-in, movie fullscreen rotation, each desired DNS mode, a requested download and log export on the target device. Also test network switching between Wi-Fi and mobile data. A site outage, removed upstream resource or resolver block remains observable as a network error rather than being hidden.
