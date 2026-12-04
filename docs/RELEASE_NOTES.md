# CineJoy 3.0.6 — Account sign-in update

- Uses the current CineJoy frontend and account endpoint.
- On the first launch, replaces the old stored website snapshot with the updated package.
- Reports sign-in service errors when the endpoint returns an HTTP 5xx response.

# CineJoy 3.0.5 — Winking startup logo

- Extracts the original white CineJoy vector logo and its 1.9-second wink, clapper movement and pulse.
- Plays the native vector animation on a neutral black launch cover until the first website frame is ready.
- Keeps the splash off during later page navigation; preserves recovery controls and reduced-motion support.
- Stops animation when hidden or detached, including background window visibility changes.
- Keeps compile/target API 36 and the corrected resource-table packaging.

# CineJoy 3.0.4 — Android 16 and installation fix

- Compiles against and targets Android API 36.
- Fixes install error -124: resources.arsc is stored uncompressed and aligned to four bytes.
- Adds archive verification that rejects compressed or unaligned resource tables.
- Keeps the 3.0.3 App tools styling and existing app identity, certificate and data.

# CineJoy 3.0.3 — Consistent App tools

- Neutral black and charcoal surfaces across App tools and all shared dialogs.
- White primary buttons and radio selections replace green gradients.
- DNS, diagnostics, downloads, asset updates and link settings share typography,
  borders, icons and control styling.
- Toggles match the website’s green enabled track.
- Retains app identity, existing signing certificate, preferences and downloads.

# CineJoy 3.0.2 — Integrated app tools

26 October 2026 · App created by EMFLO · Not affiliated with CineJoy

- Moved App tools into the website’s profile/settings popup, directly below Settings.
- Removed the separate floating button and its show/hide preference.
- Replaced the quick-actions sheet with a full Settings-style page: dark cards, divider rows, rounded icons and underlined General, Connection, Diagnostics and About tabs.
- Retained downloads, sharing, reload, DNS, player cookies, links, logs, asset updates and credits.
- Back returns to the existing website page. No automatic page reload or reset when opening/closing App tools.
- Website menu insertion is idempotent, follows portal recreation and has no selected highlight by default. Footer/offline App tools access remains available.
- Initial-only splash, player, account data, signing identity and Rust core are unchanged.

---

# CineJoy 3.0.1 — A smoother start

24 October 2026 · App created by EMFLO · Not affiliated with CineJoy

- Redesigned initial loading screen with official branding, subtle green glow and EMFLO attribution.
- Keeps the splash until usable content and a rendered WebView frame are ready. It never returns for navigation or reload after the first successful load.
- Adds recovery actions during slow initial loading without automatically revealing unfinished content.
- Replaces the tall floating panel with a small draggable edge button and a compact glass action sheet.
- Adds short, cancelable transitions, swipe-down/outside-tap/Back dismissal, and system reduced-motion support.
- Preserves downloads, logs, asset updates, DNS settings, website playback and the Rust core. Uses the same package and signing certificate for an in-place update.

---

# CineJoy 3.0.0 — Rust core

- Rebuilt routing, OAuth validation, popup decisions, download rules, asset parsing/validation/hashing, resource allowlists and diagnostic redaction in Rust.
- Moved encrypted DNS transport and packet validation into Rust while retaining System, AdGuard, Control D P2, Quad9, Cloudflare and Google choices.
- Preserved the website interface/player, glass UI, floating controls, downloads, asset updates, debug export and removal of PiP.
- Added native-core information to About, Connection details and exported diagnostics.
- Added ARM64, 32-bit ARM and x86-64 native libraries with 16 KB ELF and APK alignment.
- Retained package, certificate, preferences and data locations for installation over 2.6.x.
- Updated the ten-second release announcement for 3.0.0 with EMFLO attribution.

This rebuild does not claim to change streaming bitrate, fix upstream outages or remove the Android System WebView dependency.

---

# 2.6.5 — Quiet popups and more DNS choices

14 October 2026 · App created by EMFLO · Not affiliated with CineJoy

- Added AdGuard DNS (ads/trackers), Control D P2 (Ads & Tracking) and Quad9 (threat protection). Existing System, Cloudflare and Google choices remain available.
- Resolver descriptions explain filtering and the effect of bypassing device DNS. Selection is saved only when Apply DNS & reload is pressed; the existing selection is retained on upgrade.
- Unrequested external popup windows are closed quietly. A Play tap is no longer treated as consent to open an arbitrary external destination.
- Removed the repeated “This link needs a browser or another app” toast. Unsupported links and blocked navigation are recorded instead when Debug logs is enabled.
- Explicit HTTPS anchors still offer browser confirmation; Trakt/Simkl authorization and validated returns keep their dedicated routes. Requested HTTPS downloads keep the download service.
- Blank popup windows with fragments wait for their destination. Empty windows time out, and temporary popup windows cannot load external documents.
- Reset download intent after another interaction and after dispatch, preventing stale Download taps from affecting later Play/settings taps.
- Popup diagnostics include the action, scheme and host only. No URL path, query, fragment, credentials, blob UUID or intent payload is written by the popup logger.
- Kept the package, signing identity, website assets, player, accounts, downloads, glass UI and release announcement behavior.

DNS filtering depends on each provider's lists and cannot remove every ad or repair an unavailable video server. Popup protection works independently of DNS filtering. Android-managed downloads and external browsers still use their own network settings.

# 2.6.4 — Connections and app DNS

- Added app-scoped System / Cloudflare / Google DNS selection, live host lookup tests and persisted settings.
- DNS applies to app HTTPS WebViews and native asset/resource requests; DownloadManager and external browsers remain outside its scope.
- Removed the Android validation flag as a hard page-loading gate; actual failures are still reported.
- Removed native PiP entry and its tools option; hide website PiP buttons, keep normal fullscreen playback.
- Added a restricted public-resource loader for FlagsAPI and documented IntroDB reads; no global CORS or TLS bypass.
- Exported diagnostics now include DNS mode/status.
- Kept download progress, accounts, bundled/stored assets, liquid-glass tools and EMFLO credit.

A missing trailer.wing.st DNS record and upstream server failures still require a provider-side repair. A successful DNS test alone does not prove a video will play.

## Historical releases

# 2.6.3 — Subtitle compatibility and clearer logs

- Keep CineJoy's existing video/player while adapting supported remote subtitle tracks to local WebVTT blobs.
- Load only selected tracks; limit concurrent requests, redirects, response size and request time. Ignore late responses after track/page changes.
- Convert supported UTF-8 SRT cue timings to WebVTT.
- Group repeated redacted diagnostic events without hiding their count or severity; reserve capacity for warnings/errors.
- Export the actual build version and code. Update the About and connection summaries.
- Keep the installed package, key, stored assets, account data and download handling.
- Provider outages, missing subtitles, optional resource CORS and expired authentication still require the relevant website/provider to recover.

# 2.6.2 — sign-in return fix

- Dedicated Trakt/Simkl sign-in window captures the callback before it loads as a separate website.
- Default sign-in no longer requires Android domain approval.
- Added browser Share → CineJoy and Finish browser sign-in paste recovery.
- Retains random, persisted, single-use state checks and code/query redaction.
- Google/Apple sign-in stays in the browser; no embedded identity-provider bypass.
- Existing website player, PiP, downloads and asset updates remain intact.

# 2.6.1 — Account linking update

- Added Trakt/Simkl browser return handling and bundled connect routes.
- Added supported CineJoy links and a glass Opening links setup screen.
- Added persisted, expiring, single-use OAuth state checks and callback redaction.
- Browser action opens a browser even when CineJoy links are enabled for the app.

See ../APP_LINKS.md for Android setup and website-owner verification requirements.

# CineJoy 2.6 — First release

29 September 2026 · App created by EMFLO · Not affiliated with CineJoy

## Included

- CineJoy's website interface and player, with locally bundled frontend assets and online content.
- Liquid-glass floating controls that move, minimise or hide.
- Native download progress and notifications; Android PiP integration with supported players.
- A themed offline interface, optional debug recording and exportable logs.
- Website asset updates with live file/byte progress, warnings, cancellation and safe staging.

## New in this release

- Corrected Share, Browser and Close app labels: centred text, safe padding and wrapping.
- A themed welcome announcement after loading, with features, fixes and EMFLO credit.
- Ten-second foreground countdown, immediate Close, Keep open and a remembered Don't show again.
- App tools → Release notes opens the announcement whenever you want to read it.
- Signed non-debuggable release APK; preserves the existing package and signing identity.

Install over 2.5.2 without uninstalling. This release does not yet include an APK self-updater;
website-asset updates remain separate. The existing shared development key is retained solely
for compatibility, not replaced with a new protected public-distribution identity.

© EMFLO. All rights reserved for this app's original code and design. This app does not host
media. Third-party content and assets belong to their respective owners.
