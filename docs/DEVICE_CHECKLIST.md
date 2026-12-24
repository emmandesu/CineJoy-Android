# Direct Google Cast

1. Stop system mirroring. Connect a phone with Play services and a Google Cast TV to the same Wi-Fi. Choose a compatible HTTPS movie, turn on text captions, then select the TV under **Google Cast**. Confirm the TV displays only the movie while the phone shows the remote. Check lip sync, buffering, captions and seeking in both directions.
2. Play a downloaded H.264/AAC MP4 in the Internal Player. Start partway through, cast, seek and pause. Close the panel. Check that the TV stops and the phone is paused at the TV position. Repeat with an episode.
3. Try a stream available only in the browser, cancel a pending connection and disconnect Wi-Fi during playback. Verify the phone remains usable and the app never switches to mirroring automatically.
4. Check a phone without Play services, an unsupported codec and a Miracast-only display. Confirm that mirroring is clearly labeled. Use **Mirror to** or **Screen mirroring settings** for the following checks.

---

# Streaming player screen mirroring

1. Stream a movie and a TV episode in CineJoy. Check for one Cast button opposite Back in portrait and fullscreen. The button should hide with the player controls and return after a tap, rotation or source change.
2. Open Cast, cancel, and check that the same video and playback position remain. Connect a display. Check the active icon, video, audio and subtitles. Use **Cast → Subtitles** to switch tracks or turn captions off, then seek and hide controls.
3. Open Android Cast settings on HyperOS. Return to the app and resume playback if paused. Disconnect from the picker or system controls. Check that the button resets. Leave the player, open another episode and verify the picker still works.
4. Check that Cast stays out of previews and third-party frames. Confirm the Internal Player still has its own track selector.

---

# Internal Player screen mirroring

1. Open a download with a long title. Check Cast at the upper right in portrait and landscape, including a phone with a cutout. Hide and lock the controls, then unlock and check that Cast returns.
2. Open Cast with a compatible TV available. Check that audio-only accessories are excluded. Select the TV and confirm that video, sound and enabled captions reach the display. Select a subtitle track in the Cast menu and switch languages during playback. Verify text and bitmap captions with the controls hidden, after seeking, and after visiting Cast settings. Turn subtitles off and verify both screens clear.
3. Tap Cast again to disconnect. Confirm the icon resets and playback remains on the phone. Repeat with the TV disconnecting during playback.
4. On HyperOS, test **Screen mirroring settings** and the Cast tile in Control Center. Return to CineJoy after connecting or cancelling and verify position, play or pause state, and fullscreen orientation.
5. Test with no receiver and with Wi-Fi off. The chooser must close cleanly. A system mirroring session can continue after leaving the app, so check the system Cast control before switching to private content.

---

# Changelog on Android 16

1. Install on a clean test profile. After the loading screen, confirm that Changelog opens once and remains readable after 20 seconds. Verify the date, build, and New, Improve, and Fix labels.
2. Close with the X. Navigate, return from the background and force-stop and reopen. Confirm the changelog stays closed. Open it manually from App tools → About → Changelog and dismiss with Back.
3. Install an update over the previous build, keeping app data. Repeat with a same-version test APK. Check that each installation shows the notes once, even if the old announcement was hidden.
4. Start offline after installation. Dismiss the changelog to reach Downloads. Launch into playback or a sign-in callback and confirm neither is interrupted.
5. Scroll to older entries with enlarged fonts and in landscape. Check the close control stays visible and comparison links open the expected GitHub versions. Compare the newest entry with `docs/NEXT_RELEASE.md`.

---

# 2.6.5 acceptance checks on Android 16

1. Install over 2.6.4 without uninstalling. Confirm accounts, stored website assets, DNS selection and download list remain.
2. With Cloudflare selected, tap Play, pause, seek, settings and website modal controls. Check that playback continues and the old browser toast does not appear. Repeat with an embedded player where available.
3. Turn on Debug logs and repeat. Blocked popup/navigation events should contain a scheme and host, not a full signed URL or account code. Export and inspect the ZIP.
4. In App tools → DNS, select AdGuard and apply. Reopen the screen to confirm persistence. Run Test selected DNS. Repeat for Control D, Quad9, Cloudflare, Google and System as needed; provider availability depends on the phone network. Changing DNS reloads the page by design.
5. With NextDNS configured in Android Private DNS, select System to restore that configuration. Secure selections intentionally bypass it. Do not assume changing app DNS changes an external browser or Android DownloadManager.
6. Confirm only one resolver radio option remains selected and the filtering description matches it. Test 320dp width, landscape and enlarged text; the sheet must scroll to Apply and Test.
7. Connect Trakt and Simkl from Account. Complete authorization and confirm the in-app return. Test the existing browser Share → CineJoy recovery only if needed.
8. Open an explicit external HTTPS anchor and confirm browser approval appears. Dismiss it and check playback remains. An unsolicited script popup should not prompt or launch another app.
9. Download one website-provided HTTPS file. Confirm filename, native progress and notification. Tap a player control after opening the download menu; it must not start another download.
10. Rotate a playing video and use normal fullscreen. Confirm PiP remains absent. No physical-device or live-provider playback certification is claimed by the automated tests.

---

# 2.6.4 device acceptance

1. Install version 2.6.4/code 14 over 2.6.3. Confirm accounts, stored assets and downloads remain. Do not uninstall first.
2. App tools → DNS: run the selected resolver test. All six host results should appear progressively. A missing domain should have a distinct failure result.
3. Select Cloudflare, Apply DNS & reload, navigate and play. Repeat with Google and System. Confirm that the selected mode is retained after a force-stop/relaunch and that the page opens only after proxy setup completes.
4. Test a network where system DNS returns a sinkhole address but outbound HTTPS to the chosen resolver is allowed. Confirm secure DNS can reach existing public hosts. Do not expect missing domains or HTTP 404/503 to be repaired.
5. Switch network while the app is open; retry. Disconnect fully and confirm the offline screen; reconnect and retry again.
6. Confirm no PiP entry in tools or site player. Play/pause, seek, rotate, enter/exit fullscreen, and use the same website player.
7. Check language flags and supported intro metadata. A missing segment remains unavailable; no fabricated skip times should appear.
8. Download from a site link, verify notification/progress and saved file. This path uses Android DownloadManager's DNS, not the app resolver.
9. Run a website asset check with the selected DNS; cancel, reopen and check again. No active asset generation is replaced by a failed check.
10. Enable debug, reproduce the failing connection and export. Confirm version 2.6.4, DNS mode/status and host-specific results. Disable recording and check that it stops.
11. Check browser/account sign-in and returned links, including switching back to System on networks that require a configured system proxy.
12. Verify normal and large-font DNS settings, tools, credits and release announcement; all content must scroll and buttons must remain reachable.

## Historical acceptance checklists (superseded where behavior changed)

# 2.6.3 subtitle/log acceptance checks

1. Install 2.6.3/code 13 over the existing app; confirm account, stored assets and settings remain. Do not uninstall first.
2. Enable Debug logs. Start a movie and a TV episode that previously failed. Select a subtitle language from CineJoy's own player. Confirm captions, timing and styling, then switch language/server and seek.
3. Confirm playback does not restart when subtitles load; test landscape and PiP, then return to the same position.
4. Check that turning subtitles off stops cue rendering. Change titles quickly while a subtitle request is pending; old captions must never attach to the new title.
5. Test a provider outage and network loss: errors should say `subtitle` plus failure class/status, with bounded retries. No infinite busy task and no media reload should occur.
6. Export logs; environment.json must say 2.6.3 and versionCode 13. Repeated failures should have a count, with URL queries and secrets redacted. Turn logging off and verify no new capture.
7. Repeat once with the stored frontend and once in live mode. Unsupported subtitle hosts keep the original site's behavior.

Pending: real Xiaomi Android 16/WebView 151 device and live provider validation. Chromium fixtures verify the origin failure and cue recovery, but cannot reproduce OEM behavior or unavailable signed provider URLs.

# 2.6.2 sign-in acceptance checks

1. With supported links disabled, start Connect Trakt and sign in using provider email/password. Approve; verify the window closes and Account becomes connected. Repeat for Simkl.
2. Retry when provider cookies are already present. Cancel/back out; confirm no stale callback links an account.
3. Try Google/Apple from the sign-in window: it must direct the user to Use browser instead, without embedded Google/Apple credentials or browser impersonation.
4. In browser mode, share the final CineJoy callback to CineJoy. Try the manual paste recovery too, including after Android reclaims the app process.
5. Codes already redeemed by the browser must fail naturally; start a fresh in-app attempt instead. Expired, foreign and replayed callbacks must not alter the account.
6. Verify captcha, MFA and provider login layout on the phone. These live provider checks require user interaction and are not covered by synthetic tests.

# 2.6.1 account/link checks

- Upgrade existing app without clearing its data.
- App tools → Opening links: enable cinejoy.pk and www.cinejoy.pk in Android settings. Confirm status changes to Enabled by you, or Verified by Android only if the OS actually verifies it.
- Connect Trakt; approve in browser; verify Account shows connected inside the app. Repeat with Simkl.
- Repeat a fresh authorization after Android has reclaimed the background app process.
- Deny consent and retry. Confirm an old or mismatched return is rejected without changing the connected account.
- Open a normal CineJoy movie/settings link from another app. Confirm cold and warm launch reach that page.
- Open Browser from App tools: it must open an external browser, not loop into CineJoy.
- Press Home then return using launcher while video plays: no link navigation/restart.
- Export debug logs after these steps; no codes, states or tokens should appear.

# CineJoy 2.6 first-release acceptance checks (historical)

1. Install the signed release over 2.5.2 without uninstalling. Verify account state, floating
   menu position, asset settings and downloads remain. The package remains pk.cinejoy.hybrid.debug.
2. Open App tools and scroll to the bottom. Share, Browser and Close app labels should be centred
   beneath their icons and fully inside the glass tiles. Repeat at large font size and landscape.
3. Cold launch online. The announcement should appear only after the loading screen disappears,
   with features, fixes, EMFLO credit and the independent-app/media notice in the CineJoy style.
4. Check that the countdown starts at 10 seconds and closes the dialog at zero. Close immediately
   using either close control. It should not reopen on refresh, navigation or background return.
5. Tap Keep open; wait past ten seconds. The announcement must remain available until dismissed.
   Send the app to the background mid-countdown, then return: only foreground time should count.
6. Select Don’t show again. Relaunch and verify it stays hidden. App tools → Release notes should
   still open it with no timer; uncheck the setting there, relaunch, and verify it returns.
7. Launch offline or into a watch page, fullscreen or PiP. No automatic popup should cover the
   player or offline/loading interface. The normal playback, download and log-export checks below
   still apply. The in-app debug toggle remains usable in this non-debuggable release build.

# CineJoy 2.5.2 live-update checks

These phone checks have not been performed in this environment.

1. Install over 2.5.1 without uninstalling. Open Floating menu → Website assets. Leave persistent
   debug recording off; check for updates and verify that the live feed still updates.
2. During `/assets/style.css`, verify received bytes increase before the completed-file count
   advances. On chunked responses, show received bytes with an unknown total instead of 0%.
3. On a slow or stalled connection, confirm the phase, path and waiting seconds remain visible;
   a WARN appears after ten seconds without progress and an eventual error includes the file.
4. Cancel during DNS/connection/body download. Confirm it stops, keeps the current site usable,
   re-enables Check for updates, and a subsequent check can finish. Apply only a complete update.
5. Disable Follow latest events, scroll/select earlier entries, then re-enable it. Close and
   reopen the sheet during a transfer; the job and feed should continue without reloading playback.
6. Export update log while running and after failure. Inspect `asset-update.log` in the ZIP saved
   using Android's Save dialog. Cancel/retry that dialog; no broad file permission is needed.
7. Verify ERROR/WARN colours, readable paths and scrolling in portrait, landscape and larger fonts.
   Check Android/secure-DNS modes and the existing apply, restore and automatic-check settings.

# CineJoy 2.5.1 DNS recovery checks

1. Install over 2.5 without uninstalling. Open Website assets; verify Secure DNS starts off
   on first use and your existing automatic-check setting is preserved.
2. Reproduce the DNS 0.0.0.0 failure. Verify a clear DNS explanation and Retry with secure DNS
   appear, with no long error toast covering the controls. Existing assets must remain active.
3. Select Retry with secure DNS. Verify the toggle is on, progress appears and a complete
   update is staged on a network that permits Cloudflare HTTPS DNS and CineJoy HTTPS.
4. Reopen the app and verify the choice persists. Turn it off; checks should return to Android
   DNS. Other website/player/download traffic and system Private DNS settings must not change.
5. Test unavailable secure DNS, a disconnected network and a certificate error. Failures must
   remain visible and current assets intact; certificates must never be ignored.
6. Enable Debug logs and export after reproducing the issue. Verify update-dns events identify
   the chosen resolver and failures without request headers/cookies.

# CineJoy 2.5 debug/update acceptance checks

1. Install over 2.4 without uninstalling. Verify sign-in, saved settings and downloads remain.
2. Floating menu → Debug logs: recording starts off for a new install. Turn it on, Refresh,
   reproduce a resource/server failure, and verify INFO/WARN/ERROR rows appear. Turn off;
   no new events should be recorded, and existing entries should remain after relaunch.
3. Export logs: save the ZIP to Downloads using Android's Save dialog, reopen it in Files,
   inspect JSONL/environment metadata, then Clear logs. Cancel export and retry. Test with
   recording off and no recorded events as well. No broad storage permission should appear.
4. Website assets → Check for updates: verify progress, then apply. Playback should not reload
   until Apply is selected or a fresh app launch uses the pending update. Test Restore original.
5. Interrupt a staging transfer, test a 503/HTML asset response, and force-stop during first
   load after Apply. Working assets must remain/revert. Capture debug logs if recovery fails.
6. Test the automatic-check switch on an unmetered network and a metered mobile connection.
   Checks are at most daily on opening the app, and manual Check is available anytime.
7. Verify live mode still works; a pending update should not automatically activate while live
   mode is selected. Logs and updater controls must also be accessible through offline App tools.

# CineJoy 2.4 floating-menu acceptance checks

These require a real phone or emulator and were not performed in this environment.

1. Install over 2.2, 2.3 or 2.4 without uninstalling. Verify sign-in and website settings remain.
2. Cold launch: loading credit stays visible; quick actions appear only once the website is ready.
3. Drag the quick-actions header up/down and to each edge. Minimise, drag the tab, then reopen.
   Rotate and open the keyboard: the menu should remain on screen and scroll on short windows.
4. Hide the menu, restart, and confirm it stays hidden. Restore it from the site footer's
   App tools → Floating menu. Back at the home/root screen also opens App tools.
5. Refresh should reload the current page; Share should contain its URL. Downloads and App tools
   should open the existing glass sheets. Website taps outside the menu must still work.
6. Enter a watch page: expect the collapsed tab. Enter fullscreen/PiP: expect no floating menu.
   Return and confirm playback has not reloaded and the tab becomes available again.
7. Downloads → Open downloaded file: choose a file, then a compatible viewer. It must receive
   read access. Cancelling the picker or having no viewer must not crash or change downloads.
8. Android 16: saving a download and selecting a file must not ask for broad storage or all-files
   access. Android 8/9: deny/allow the legacy storage request and verify recovery messaging.
9. Airplane mode: check glass offline screen, Retry, Downloads, Network, App tools and Copyright.
   Check sheets in landscape, split screen, larger text and with system blur disabled.

The checklist below retains playback/download checks needing physical-device verification.

# Android 16 device acceptance checks

These require a real phone or emulator and were not performed in this environment.

1. Install the 2.5 APK over 2.2, 2.3 or 2.4 as described in README. Verify the update preserves
   settings and sign-in.
2. Start a movie, note the timestamp, tap CineJoy’s existing PiP control. Expect the same video
   in Android PiP, no reload, duplicate overlay, restart, or lost subtitles. Let it play 30 seconds.
3. Expand PiP, rotate, enter/exit fullscreen, repeat PiP, then return using the launcher. Confirm
   timestamp and controls remain correct. Close PiP and ensure playback stops when actually hidden.
4. Deny PiP permission in Android settings. Retry: controls must restore with an actionable message.
   Copy App tools → Connection details if entry still fails; include Android/WebView versions.
5. Launch in airplane mode. Expect themed offline UI immediately, with no indefinite spinner.
   Restore connectivity and tap Retry. Test a server outage separately; it should not be called offline.
6. Select a small authorized downloadable file first. Confirm Android’s notification progress,
   background continuation and final file in Downloads/CineJoy. Open it from app Downloads.
7. Test a multi-GB download, unknown-length response, network interruption, resume/retry, Cancel,
   low storage and expired link. Byte counts must not overflow. Check phone Download Manager
   notifications are enabled if progress notifications are hidden.
8. Test a provider landing page and its final Download button. HTML must not be saved as a film.
   Cookie-only/DRM/blob sources may require the provider’s browser and are not guaranteed.
9. Check the EMFLO credit in About, offline UI and site footer. Video controls remain unobstructed.
