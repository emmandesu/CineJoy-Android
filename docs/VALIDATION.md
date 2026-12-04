# Current release: 3.0.5

See `validation/release305` for startup tests, package metadata, build output and checks.
The original vector and animation keyframes were inspected, startup tests and APK checks pass.
Device installation and native animation playback are not tested here.

## Prior release checks

# Current release: 3.0.4

Compile SDK and target SDK 36. Package `pk.cinejoy.hybrid.debug`, version code 20.
The resource-table compression and alignment check rejects the faulty 3.0.3 APK and passes 3.0.4.
Signed APK, asset integrity, native library identity and 16 KB alignment checks pass.
Device installation and UI playback have not been tested here. See `validation/release304`.

## Earlier validation history

# CineJoy 3.0.2 validation — 26 October 2026

- Package `pk.cinejoy.hybrid.debug`, version **3.0.2**, code **18**, signed non-debuggable release. Minimum API 26, target API 35.
- Existing signing certificate verified: SHA-256 `54af04947891c6240492f2246a17d30052bdbc5eb3aa40d6808547c6e14d5abd`.
- **67 Android/JNI tests passed**, covering current-tab styling, all retained tool commands, Back, cookies, refresh, small/landscape screens, large fonts and native rendering. Existing startup/auth/DNS/download coverage retained. Obsolete floating-menu tests replaced.
- **40 JavaScript tests passed**, including menu placement, neutral styling, one entry per menu, native dispatch, focus restoration, list wrappers, unrelated content and menu replacement.
- Browser integration passed against the actual bundled Svelte frontend: menu entry below Settings, no preselected background, bounds, native action, focus return and portal recreation. External browser requests were blocked; this does not establish live catalogue/playback availability.
- All four native tabs rendered. General and Connection visually inspected. Dark cards, underlined tabs and divider rows follow the user's Settings reference. Native previews included in `validation/release302/`.
- Release build and lint passed: **0 errors, 30 warnings**. Remaining warnings include localization/RTL guidance, programmatic views and guarded WebView/dependency guidance.
- APK ZIP integrity, 183 upstream asset hashes, adapter bytes, compiled AppToolsPage and absence of the old FloatingMenu class verified.
- Three unchanged Rust libraries verified for JNI exports and 16 KB ELF/APK alignment. Libraries are byte-identical to 3.0.1; host Rust built for actual JNI tests. Standard source builds compile Rust using the documented NDK configuration.
- Standalone navigation/download checks, 1,139 asset references, XML and the official icon verified.

## Limits

No physical Android phone was attached. Native UI validation uses Robolectric; the bundled website integration uses Chromium. These checks do not prove Android 16 OEM behavior, live account authorization or third-party media/DNS availability. No account was signed in during browser testing. Install in place without uninstalling; package, certificate and storage are unchanged.
