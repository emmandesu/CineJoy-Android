# CineJoy Android source index

Use this map to find the code for the feature being changed. Paths in the Android column are relative to `app/src/main/java/pk/cinejoy/app/`.

| Feature | Android | Other entry points and checks |
| --- | --- | --- |
| You menu and native shortcuts | `SiteBridge.java`, `MainActivity.java` | `app/src/main/assets/android-site.js` builds the shortcuts. `tests/site.test.cjs` covers menu lifecycle events. `tests/menu.browser.cjs` opens the bundled site in Chromium. |
| App tools and theme | `AppToolsPage.java`, `SiteTheme.java`, `GlassUi.java` | The theme message originates in `android-site.js`. |
| Download list and transfers | `Downloads.java`, `DownloadLibrary.java`, `DownloadService.java`, `DownloadTransfer.java` | `native/src/downloads.rs` handles Rust download logic. |
| Saved library and offline mode | `DownloadShelf.java`, `Downloads.LibraryPage`, `DownloadDetails.java` | `MainActivity.java` and `StartupGate.java` handle fallback and reconnect. Episode numbers originate in `android-site.js`, `DownloadMetadata.java` or the filename. |
| Download details sheet | `DownloadDetails.java`, `Downloads.chooseFile`, `DownloadCatalog.java` | The artwork height follows the available window. `DownloadMetadata.java` stores genres and year. `DownloadDetailsTest.java` covers old downloads and oversized bitmaps. |
| Saved movie artwork | `DownloadArtwork.java`, `DownloadCardBackground.java`, `Downloads.SavedDownloadCard` | `android-site.js` collects the poster and backdrop. `DownloadLibrary.java` caches them separately. `LibraryPage.loadVisible` requests decoded images for nearby cards. |
| Internal Player and controls | `InternalPlayerActivity.java`, `Media3InternalPlayer.java`, `InternalPlayerControls.java` | `PlaybackProgress.java` stores playback position. `SeekPreview.java` reads local keyframes on a worker while scrubbing. |
| Direct Google Cast | `DirectCast.java`, `CineJoyCastOptions.java`, `CastItem.java`, `CastFileServer.java` | `InternalPlayerTest` checks load requests. `CastFileServerTest` exercises HTTP ranges and subtitle delivery. `android-site.js` supplies player URLs and selected WebVTT cues. |
| Streaming Cast | `SiteBridge.java`, `MainActivity.java`, `PlayerScreenCast.java` | `android-site.js` mounts Cast beside the streaming title. `tests/site.test.cjs` covers trusted taps, subtitles, toolbar replacement and teardown. |
| Internal Player mirroring | `PlayerScreenCast.java`, `InternalPlayerControls.java`, `InternalPlayerActivity.java` | The player monitors Android live video routes and scans while its picker is open. `GlassUi.LineIcon` draws both Cast states. `InternalPlayerTest` checks placement, the system settings intent, and route changes. |
| Startup and artwork | `StartupGate.java`, `StartupSplash.java`, `HolidayBackdrop.java`, `HolidayLights.java` | Launcher and splash drawables live in `app/src/main/res/drawable/`. |
| Release version and updates | `ReleaseAnnouncement.java`, `GitHubUpdates.java` | `app/build.gradle` defines the Android version. `tools/verify_apk.py` checks the package. `tools/package_abi_release.py` creates and checks the per-architecture APKs. |

## Changelog and GitHub release notes

Edit `app/src/main/assets/changelog.json` newest first. The first entry may use `"preview": true` while test APKs retain the latest public version. Keep unpublished builds out of the historical entries. Run `python3 tools/changelog.py` to update [the GitHub release body](docs/NEXT_RELEASE.md) and `python3 tools/changelog.py --check` to verify it. `ReleaseUiTest` covers startup, manual reopening and links.

When preparing an approved release, replace the preview flag with `version` and `build` matching `app/build.gradle`, set the release date, then regenerate the Markdown. Use that file as the GitHub release body. The generator never creates a tag or publishes a release.

## Find changes since a release

Run `git tag --list 'v*' --sort=-version:refname` to find a comparison point. Use `git diff --name-status <tag>..HEAD` to list committed changes and `git status --short` for work in progress. To trace one feature, use `git log --oneline -- <path>` with a path from the table.

## 1.1.2 menu fix

In `android-site.js`, start at `watchMenus` for sheet mounting and page restoration, `mobileMenus` for repairing shortcut order and click handlers, and `menuButton` for the native action. The regression tests cover late sheet labels, cloned controls, body replacement and returning from native screens. The browser check reopens the menu five times at each viewport and activates both actions.

## 1.1.3 signed-in account toolbar

Start at `mobileMenus` in the site adapter for structural matching and `SiteBridge.afterTouch` for the delayed WebView check. `DebugLog.menuState` feeds the recent-events view and the exported `environment.json`. The browser check seeds a local account fixture and verifies the Manage account sheet. The DOM test also covers wrapped links and an account sheet with different classes and labels.
