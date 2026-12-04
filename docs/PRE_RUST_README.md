# CineJoy 2.6.5 — popup fix and DNS choices

Version code 15, package `pk.cinejoy.hybrid.debug`. Install over 2.6.4 without uninstalling; the package and signing certificate are unchanged. App created by EMFLO, not affiliated with CineJoy.

## Choose DNS

Open **App tools → DNS**. Choose a resolver, optionally use **Test selected DNS**, then press **Apply DNS & reload**. Applying interrupts current playback and saves the choice. Upgrading does not change your current resolver.

| Choice | Filtering |
| --- | --- |
| System DNS | Uses the device configuration, including NextDNS if configured |
| AdGuard DNS | Ads and trackers |
| Control D P2 | Ads & Tracking preset |
| Quad9 | Threat protection; not an ad-blocking preset |
| Cloudflare 1.1.1.1 | Standard, unfiltered resolver |
| Google Public DNS | General-purpose resolver; not an ad-blocking preset |

Secure modes bypass the device DNS configuration for app HTTPS WebViews and native requests, including any device-level NextDNS DNS filters. They do not change the phone settings. Android DownloadManager and external browsers retain their own networking. All secure modes use fixed, published resolver bootstrap IPs and normal certificate checks; there is no silent system-DNS fallback. Filtering may also block a player host, and it cannot remove every advertisement.

## Popup handling

Unrequested external popup windows and unrequested top-level exits are blocked quietly. Tapping Play can trigger an ad's script in the same gesture; Android's gesture flag alone is not proof that the user intended to open its URL. Explicit external HTTPS anchors use a separate native bridge with browser confirmation. CineJoy windows, recognized Trakt/Simkl sign-in, validated OAuth returns and requested HTTPS downloads retain their routes. Arbitrary script-opened external pages are blocked, including custom app schemes; this is not a general-purpose browser.

Blank windows (including `about:blank#...`) wait for their final destination, expire after ten seconds and never load external documents. The pending Download gesture is short-lived and cleared by the next interaction. The website's DOM modals, player controls and playback remain website-owned.

Enable **App tools → Debug logs**, reproduce an issue, then export the ZIP. New `popup`, `navigation` and `links` events record the routing decision and destination scheme/host. The popup logger omits paths, queries, fragments, credentials and intent/blob payloads; existing diagnostics remain opt-in with bounded storage.

## Evidence from the latest export

`CineJoy-logs-1791903296341.zip` contains 68 events from 2026-10-13 14:52:11–14:54:59 UTC (22:52–22:54 in the Philippines), app 2.6.4, Android 16, WebView 151. Cloudflare was active. `googleads.g.doubleclick.net` and `static.doubleclick.net` resolved; this does not prove that either caused the popup. That build did not record popup destinations, and recording began after the screenshot's 22:51 clock, so the exact triggering URL is not recoverable.

`trailer.wing.st` returned NXDOMAIN. A later WebView -11 error occurred after that failed lookup; it is not evidence on its own of a bad origin certificate. Embedded YouTube sensor-policy warnings and stored assets marked Ready are separate from the link-handler toast. No asset re-download is needed for this APK's adapter changes.

## Resolver references

- AdGuard: https://adguard-dns.io/en/public-dns.html
- Control D preset: https://docs.controld.com/docs/free-dns
- Control D bootstrap addresses: https://docs.controld.com/docs/control-d-ip-ranges
- Quad9: https://docs.quad9.net/services/
- Cloudflare: https://developers.cloudflare.com/1.1.1.1/privacy/public-dns-resolver/

See `docs/RELEASE_NOTES.md`, `docs/VALIDATION.md` and `docs/DEVICE_CHECKLIST.md`. Historical sections below describe earlier releases and do not override this release's behavior.

---

# CineJoy 2.6.4 — connection fixes and app DNS

Version code 14, package `pk.cinejoy.hybrid.debug`. Install over 2.6.3; the package and existing signing certificate are unchanged.

## What the supplied log actually says

The ZIP contains 47 JSONL entries spanning 2026-10-13 04:02:11–04:02:34 UTC (12:02 in the Philippines), Android 16, WebView 151. `time` is the event-recording timestamp. It is not a subtitle timestamp.

- `trailer.wing.st`: WebView -2, DNS lookup failed. Both Cloudflare and Google returned NXDOMAIN when checked. The app cannot restore a missing provider DNS record. The website's subsequent YouTube fallback is retained.
- `nebula.bright67.online`: WebView -6, connection failed. The hostname resolves on both tested resolvers; this does not prove the media URL is reachable. The exported provider path is redacted, so its exact response cannot be reproduced.
- `flagsapi.com`: fetch blocked by a missing CORS response header.
- `api.introdb.app`: fetch blocked because its allowed origin is introdb.app instead of cinejoy.pk. This is intro/skip metadata, not the JSONL recording timestamp.
- `api.theintrodb.org`: HTTP 404; DNS selection cannot supply missing data.
- Separate TRACK loading failures are also logged. No new subtitle-specific fix is claimed in this release.
- Assets show “Stored website update · 185 files / Ready”; asset-update.log says “No update running.” The log does not show an asset-update failure.

## Changes

Open **App tools → DNS → DNS & connection**. Choose **System**, **Cloudflare DNS over HTTPS**, or **Google DNS over HTTPS**. **Test selected DNS** reports each host separately without changing settings. **Apply DNS & reload** saves the selection and reloads the page; it interrupts playback deliberately.

Secure modes route this app's HTTPS WebViews through a loopback-only CONNECT transport. The transport chooses public DNS answers and tunnels encrypted bytes; it does not decrypt TLS, change video quality, replace CineJoy's player, rewrite stream URLs, or bypass authentication. AndroidX confirms the setting before the initial page opens. Native asset and public-resource requests use the same resolver. Resolver endpoints are bootstrapped with published IPs and retain normal certificate verification. Secure modes do not silently fall back to system DNS. No root, VPN permission or system setting change is required. An existing enabled updater-only Cloudflare setting migrates to the new Cloudflare selection; otherwise System remains the default.

**Scope:** Android DownloadManager and an external browser keep their own network settings. HTTPS public hosts on port 443 are supported by the app tunnel. HTTP, LAN hosts and IP-literal destinations are not supported through it. Switching back to System restores Android's WebView proxy settings. An in-progress asset update retains the resolver it started with.

Android's network-validation flag no longer prevents opening a page when an Internet-capable network exists. Actual request failures remain visible. Network changes clear cached DNS answers. Exports include the selected DNS mode/status, and DNS events distinguish missing records, timeouts, unusable addresses and successful lookups.

The unreliable **PiP option is removed** from the app tools and Android manifest. The site adapter hides the player's PiP button while keeping normal fullscreen, downloads, footer tools, and existing playback.

A bounded native loader supports public `flagsapi.com/CC/{flat|shiny}/SIZE.png` images and documented read-only IntroDB `/intro`, `/outro`, and `/segments` endpoints. It accepts GET requests originating from CineJoy only, sends no website cookies or authorization, and preserves HTTP error statuses. It does not enable global CORS bypass. Other URLs retain the website's behavior.

Intro data provided by IntroDB (introdb.app). Flag images from FlagsAPI (flagsapi.com).

## Validation and remaining device checks

See `docs/VALIDATION.md` and `docs/DEVICE_CHECKLIST.md`. Automated checks are not a Xiaomi/Android 16 playback certification. Provider outages, blocked transports, expired URLs and missing DNS records can still fail; the DNS test separates name resolution from server availability.

The sections below document previous releases. Their PiP and updater-only DNS instructions are superseded by 2.6.4.

# CineJoy 2.6.3 — subtitle compatibility and diagnostic fixes

Version code 13; package and signing certificate unchanged. Install over the existing app.

This update responds to the October 13 diagnostic export. The dominant failure was Chromium rejecting external subtitle tracks because the video did not enable cross-origin track loading. The app now loads selected subtitle text from the three observed providers over native HTTPS and supplies a document-owned WebVTT blob to CineJoy's existing player. It does not replace the player, change the stream, or reload the video.

The loader accepts only `subs.wing.st`, `nebula.bright67.online`, and `vidapi.cloud`; validates redirects and public DNS addresses; sends no cookies, Authorization header or browser storage; keeps normal TLS verification; and bounds concurrency, file size and timeouts. VTT and UTF-8 SRT are supported. Only text lives in memory, never media files. Other providers and existing blob/local tracks retain website behavior.

Repeated diagnostic entries are summarized in ten-second windows. Warnings/errors have capacity reserved separately from informational events. Exports report the build's actual version name/code rather than the old hard-coded `2.6` string. The debug recording toggle remains opt-in.

The asset updater completed **185/185** in the supplied log; it was not stuck. No asset replacement is needed for this adapter to work with either bundled or updated frontend assets.

Upstream HTTP 500/502, DNS failures, an authentication error, and CORS failures in optional flag/intro/IMDb requests also appear in the log. This APK does not claim to repair those services, bypass sign-in, or disable WebView security. The export redacts full provider paths/queries, so exact live subtitle URLs could not be replayed. Device acceptance steps are in `docs/DEVICE_CHECKLIST.md`.

# CineJoy 2.6.2 — direct sign-in return

Account connection now opens the provider's login in a dedicated in-app window and catches its return directly. Optional external-browser recovery supports Share → CineJoy or a manually pasted callback. See [APP_LINKS.md](APP_LINKS.md) for behavior, social-login limits and validation. Install over the existing app; package and signing key remain unchanged.

# CineJoy 2.6.1 — browser sign-in and supported links

See [APP_LINKS.md](APP_LINKS.md) for the one-time Android setup, callback handling, website verification requirements and device checks. Install the release APK over your existing app; package and signing key are unchanged.

# CineJoy 2.6 — First release

CineJoy’s own website interface and player inside an Android app, with its official downloaded
clapperboard icon. The public frontend is bundled locally; catalogue, artwork, account services
and media providers remain online. This is an independent companion, not an official CineJoy release.

## Install

Package: `pk.cinejoy.hybrid.debug`. Version: `2.6.5` (code 15). Android 8.0+.

**Install this APK over CineJoy 2.2, 2.3, 2.4, 2.5, 2.5.1 or 2.5.2 as an update. Do not uninstall.** The package and
signing certificate match these versions, preserving app data. Versions 2.1 and older used a different
signing key, so they cannot be updated with this key.

This is a signed **release build** with Android debugging disabled. The historical `.debug`
package suffix remains to support in-place upgrades; it does not mean the release is debuggable.
The in-app debug-log toggle and export still work. ADB `run-as` no longer opens its private data.

The existing development signing key is retained for compatibility and included in
`debug-signing/`. This is an already-shared development identity, not a protected production
key. Keep it out of a public release repository. A separate production signing identity would
need a planned migration; do not replace this key casually for installed users.

## First-release announcement and layout fix

After the website finishes opening, a native liquid-glass announcement introduces CineJoy 2.6,
its features, layout fix and EMFLO authorship. It never appears on the loading/offline screen
and is deferred while a movie watch page, fullscreen playback, PiP or another window is active.

- It closes automatically after **10 seconds of foreground time**. The top Close icon and
  **Close announcement** button work immediately; there is no forced wait.
- **Keep open** stops the countdown so the user can read the whole announcement.
- **Don’t show this announcement again** persists for this release. Otherwise it appears once
  per fresh launch, not on every navigation or return from the background.
- The countdown pauses while the Activity is in the background. Entering playback dismisses it.
- **App tools → Release notes** reopens it without a countdown, even when it has been hidden.
  Uncheck its preference there to enable it on future launches.
- The Share, Browser and Close app tiles now have explicitly centred labels with safe horizontal
  padding and wrapping, including narrow screens and larger system text sizes.

## Live asset activity in 2.5.2

Open **Floating menu → Website assets** while an update is running. The current-transfer
card shows the file path, transfer phase, bytes received, expected size (when available),
time on the request, and seconds without progress. Completed, reused and downloaded file
counts are separate. The progress bar follows the current file, not the entire update.

The live feed shows timestamped **INFO**, **WARN** and **ERROR** messages for DNS resolution,
connection attempts, HTTPS validation, HTTP status, received files, reuse, staging and failure.
A warning appears after ten seconds without progress; it does not by itself mean failure.
Turn off **Follow latest events** to read earlier entries. Closing/reopening the sheet keeps
this activity available. **Cancel update** stops the current network request safely, then
**Check for updates** becomes available again. Verified current assets remain intact.

This live feed works even when persistent debug recording is off. It keeps the latest 240
messages in memory until the next check or process exit. **Export update log** opens Android's
Save dialog and saves a ZIP containing `asset-update.log`, environment details and any recorded
debug files. No broad storage permission is required. Enable **Record debug logs** before
reproducing an issue if you also want the existing rotating persistent history.

Large assets no longer look frozen behind an unchanged file count: the inspected manifest's
154th file, `/assets/style.css`, was about 5.1 MB. This build allows up to 180 seconds for a
file transfer, while retaining a 20-second idle-read and 12-second connection timeout. DNS
lookups have a 12-second deadline and observe cancellation. A 15-minute overall deadline
stops an update safely. All timeouts and errors remain visible in the live feed.

## DNS recovery in 2.5.1

If Website assets reports that CineJoy cannot be reached by DNS:

1. Open **Website assets** in the floating menu.
2. Turn on **Secure DNS for updates**, then **Check for updates**. After an Android DNS failure,
   **Retry with secure DNS** does both in one tap.
3. Apply the staged update when ready to reload.

The default remains Android DNS. The optional setting is remembered and uses Cloudflare DNS
over HTTPS for CineJoy asset-update requests only. It does not change system DNS, browser,
player or Download Manager networking. Cloudflare receives the CineJoy hostname lookup.
Unspecified, loopback and local DNS answers (including the reported `0.0.0.0`) are rejected.
The website URL, SNI, certificate trust and hostname verification remain intact; no website
IP is hard-coded and no TLS errors are ignored. Resolver bootstrap addresses are Cloudflare's
published addresses. If a VPN/firewall blocks HTTPS itself or blocks the resolver, another
network or a filter allow-list change may still be required.

Errors remain in the sheet with an actionable hint, instead of a long toast obscuring its
buttons. Debug logging includes DNS source, unusable answers and lookup failures. Check the
update status in the sheet; DNS recovery does not claim a successful transfer until staging
has completed and validation passes.

## Debug logs and website updates in 2.5

Open **Debug logs** directly in the floating menu, or through App tools (including the offline
screen). Turn **Record debug logs** on, reproduce the issue, then choose **Export logs** and
save the ZIP through Android's Save dialog. Turn recording off when finished. Recording is
not retroactive; switching off retains existing logs until you clear them.

The viewer shows ERROR, WARN and INFO events: native page/resource/TLS/HTTP failures; failed
CSS, JavaScript and image loads; console output, uncaught errors and unhandled promise
rejections; failed fetch requests; local asset loads, network/PiP state and download/update
errors. Cross-origin iframe internals may not be visible; their WebView-level failures can
still appear. A resource-request event is not proof of a successful load. Download status
changes are logged while the Downloads sheet is open.

Logs are private app data in `files/debug-logs/`, limited to three approximately 512 KiB
rotating JSONL files. The export includes those logs and Android/WebView/app/update metadata.
No all-files permission is needed. Common secrets, URL queries and external URL paths are
redacted before storage; no request bodies or authentication headers are captured. Console
text may still contain personal information, so review an export before sharing. Logging is
rate limited and queued with bounds so a noisy website cannot fill storage indefinitely.

Open **Website assets** from the floating menu or App tools:

- **Check for updates** downloads CineJoy's public HTML and static frontend asset graph.
- **Automatic update checks** is enabled by default: at app opening, at most once per day on
  a validated unmetered connection. Turn it off to use only manual checks. This is an in-app
  check, not an Android background scheduler; a killed process does not resume its staging job.
- Updates are stored in private app data, separate from the immutable APK fallback. A complete
  staged update waits for **Apply update & reload**, or the next fresh app launch in bundled
  mode. Returning to an already open app does not reload the current video.
- A failed transfer, unexpected redirect, error page, missing asset or hash mismatch leaves
  active assets intact. First-load failure or a process restart before confirmation reverts
  the attempted update. **Restore original app assets** is also available at any time.
- HTML, JavaScript, CSS, fonts, icons/images and web WASM assets from the supported public
  frontend manifest are eligible. Account data, API responses, streams and downloaded films
  are not included. The updater does not update native Android code or the launcher icon.
- The parser supports the inspected CineJoy/Svelte asset format. If its bootstrap changes,
  the update is rejected with a visible status; use live-website mode until the adapter is
  updated. Limits: 450 files, 12 MiB per file, 80 MiB per snapshot. Content-addressed immutable
  assets are reused; mutable static assets are fetched again. The retained APK is always the
  final fallback, with current/previous/pending generations preserved.

## Floating glass menu

- Quick actions appear after the website loads: Refresh page, Share page, Downloads and App tools.
- Drag the header to move the menu; it snaps to the nearest side. Tap the minus to minimise it
  into an edge tab. Tap the tab to expand, or drag it to reposition.
- Hide menu removes it completely. Restore it through **App tools → Floating menu** from the
  website footer, or press Back at the home/root screen to open App tools.
- Position, side, minimised state and hidden state persist across launches.
- The menu minimises when entering a watch page and hides during fullscreen/PiP, loading and
  connection errors. It stays inside CineJoy and needs no draw-over-other-apps permission.
- **Downloads → Open downloaded file** opens Android's file picker for per-file access. It
  hands the selected content to a compatible installed viewer with a temporary read grant.
  Android 16 does not require broad storage access for this flow. On Android 8/9, saving to
  public Downloads requests the legacy storage permission with denial/recovery handling.

## Glass interface

- Liquid-glass offline screen: translucent layered panels, soft green/teal light, rounded
  edges, stroke icons, and compact actions. Full copyright details remain accessible through
  the footer’s Copyright & media disclaimer link.
- App tools uses a rounded, scrollable bottom sheet with four quick actions, grouped preferences,
  connection/About rows, and compact Share/Browser/Close controls.
- Downloads, About and diagnostics use the same glass components. Android 12+ window blur is
  requested for sheets; the frosted tint and edge highlights remain if Android disables blur.
- Opening screen: official CineJoy icon in a glass tile, loading indicator and the exact credit
  **App created by EMFLO / Not affiliated with CineJoy**.
- PiP/player and download-transfer logic are unchanged from 2.2.

## Changes

- Website PiP button and `video.requestPictureInPicture()` connect to Android PiP. The adapter
  starts before website scripts on supported WebViews. Android acknowledgements resolve the
  website’s PiP promise and events.
- PiP retains the same Activity, WebView, video, source and playback position. `onStop` no longer
  pauses the WebView during PiP or its pending transition. Insets and controls adapt to PiP.
- The website continues to own playback. Native quick actions disappear in fullscreen/PiP.
- A fully bundled CineJoy-themed offline/error screen replaces the indefinite startup spinner.
  It includes Retry, Downloads, network settings, connection details and EMFLO credit.
- Website file downloads use Android Download Manager with progress/completion notifications.
  They continue independently of the Activity. Files are saved to **Downloads/CineJoy**.
- **App tools → Downloads** shows byte counts, percentages, pending/failed/completed states,
  Cancel and Open. Multi-GB totals use 64-bit integers.
- An EMFLO credit and app-tools link appear after the site footer; About and offline screens
  show the same wording. It reserves rights only for original app work, not third-party media.

## How to use

Start a video and tap the **website’s PiP button**. Expand the floating window to return.
Allow Picture-in-picture for CineJoy in Android app settings if Android refuses entry.
Use an up-to-date Android System WebView; the modern bridge requires WebMessageListener support.
Cross-origin iframe-only players cannot use the top-frame bridge.

Tap a website download link, then confirm the file. Provider landing pages open in an isolated
provider window; their final downloadable response is passed to Download Manager. Links that
require session cookies, DRM, `blob:` export or non-HTTPS transfers may still need the provider’s
browser. The app does not copy authentication cookies into a redirecting download request or
convert streaming playlists into offline films. Signed links can expire or be rejected by providers.

Android supplies download progress notifications. Their visibility follows the phone’s Download
Manager notification settings. Downloads can also be checked in the app and Android’s Files app.
No all-files access or Android 13+ media-library permission is requested. Android 8/9 alone needs
legacy storage permission to write to public Downloads.

Open **App tools** from the floating menu, site footer, Back on the home/root screen, or the offline screen.
It includes downloads, PiP, reload/home, live/bundled mode, diagnostics, About, sharing and browser.
A failed catalogue connection is not proof that every provider is down. Connection details include
only host/error information and PiP bridge/transition state, not cookies or signed URL queries.

## Build

Open this folder in Android Studio with **JDK 17**, **SDK 35**, **Build Tools 35.0.0**.
AGP 8.9.2 and Gradle 8.11.1 are pinned. AndroidX WebKit 1.14.0 provides the origin-bound bridge.

```sh
python3 tools/verify_project.py
npm --prefix tests ci --ignore-scripts
npm --prefix tests test
# Optional host updater checks: provide org.json:json:20250517 as a local JAR
python3 tools/check_updates.py --json-jar /path/to/json-20250517.jar
# After Gradle has resolved dependencies:
python3 tools/check_update_dns.py
./gradlew testReleaseUnitTest lintRelease assembleRelease
python3 tools/verify_apk.py app/build/outputs/apk/release/app-release.apk
```

Output: `app/build/outputs/apk/release/app-release.apk`. Use `gradlew.bat` on Windows.
`tools/build_sdk.py` now delegates to Gradle because AndroidX dependencies require resolution.

The debug key password and alias use standard development values (`android`, `androiddebugkey`).
Use your own protected release key and a release application ID for public distribution.

## Asset and playback boundary

The hash-checked 27 September website snapshot contains public HTML, JS, styles and icons only.
Dynamic API requests, account state, posters and media remain online. Native code never extracts,
replaces, decrypts or replays the video. No account secrets or media files are included.

Refresh public frontend assets with `python3 tools/sync_website.py`, then run verification and
review the changes. Live mode is available if the bundled snapshot becomes incompatible.
See `THIRD_PARTY_NOTICES.md`, `docs/VALIDATION.md` and `docs/DEVICE_CHECKLIST.md`.

© EMFLO. All rights reserved for this app’s original code and design. Media and third-party
assets belong to their respective owners. This app does not host media; availability is
provided by CineJoy and external providers.
