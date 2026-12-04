# CineJoy 2.6.2 — sign-in returns

## Recommended flow

Install the 2.6.2 APK over the existing app, open Account, and start Connect Trakt or Connect Simkl again. A dedicated window now displays the provider's actual login and consent pages. Use the provider's email/password login. The app intercepts the HTTPS CineJoy callback before navigating to the website in that window, validates the saved state, and finishes through CineJoy's existing integration in the main WebView.

The authorization code changes on every attempt. Nothing is hard-coded to a particular code or user. The app retains the random, single-use state validation and 15-minute expiry.

This flow does not depend on Android's supported-link setting. It avoids the browser-to-app redirect dispatch which failed on the reported phone.

## Browser / social-login fallback

Google/Apple login is not embedded in this window. Use **Use browser instead**. Browser-only identity endpoints are blocked in the embedded window; the app does not spoof a browser or bypass provider restrictions.

If approval stays in the browser:

1. Use the browser's **Share** menu and choose **CineJoy**. This explicitly delivers the current link, independent of domain verification.
2. Alternatively, copy the full return URL and paste it under **App tools → Opening links → Finish browser sign-in**.
3. If the browser's copy of the website has already exchanged the code, it cannot be reused. Start a fresh Connect attempt and use the in-app provider email/password flow, or resolve the browser's external-link settings first.

Share/paste is a recovery path, not a guarantee that an already-spent browser code can be recovered. The app never weakens state validation to accept an unrelated callback.

## Privacy and window behavior

- The login window has no native JavaScript bridge and captures no form values, console messages, passwords or login bodies.
- Its visible host bar shows the HTTPS provider host. Only the selected provider's explicit host allowlist is used for main-frame navigation. Other destinations require the browser.
- File/content access and mixed content are disabled; TLS errors are cancelled. Normal HTTPS captcha frames are allowed, while callback and browser-only identity frames are blocked.
- Return interception only accepts main-frame navigation. Only a callback matching the app's pending provider, redirect URI, nonce and expiry reaches the main website.
- Closing the sign-in window cancels its pending authorization. Activity disposal does not save login form data.
- Shared text and callback URLs are cleared from the Activity intent. The paste field is not saved or autofilled and is cleared on dismissal; clipboard access only happens when the user pastes.
- Live provider login and OEM behavior still need real-phone testing; automated tests use synthetic codes only.

---

## Previous browser-only approach and optional ordinary web links

The following 2.6.1 notes describe Android domain setup. This remains useful for ordinary CineJoy links, but is no longer a prerequisite for the default account-linking flow.

# CineJoy links and account linking — 2.6.1

## On the phone

1. Install the 2.6.1 APK over the existing CineJoy app. Keep your app data.
2. Open the floating menu → App tools → Opening links → Open link settings.
3. Enable **Open supported links**. Under **Add link**, **Supported web addresses**, or **Links to open in this app**, enable `cinejoy.pk` and `www.cinejoy.pk`. Xiaomi/HyperOS labels may differ.
4. Return to CineJoy. Open the website's Settings → Account and start **Connect Trakt** or **Connect Simkl** again. Old sign-in attempts cannot be resumed.
5. Approve in your browser. The CineJoy callback should reopen this installed app and finish linking using the website's own integration and this app's existing WebView storage.

The connection button checks Android's actual domain approval before opening the browser. If setup is needed it opens the same glass sheet. Returning from Android settings continues the queued sign-in once the callback host is enabled. A browser-only approval from an older APK may have connected the browser's website session, not the app; start a new connection inside the updated app.

If the browser keeps the callback on the web, confirm its settings allow opening external apps/links and repeat Connect from the app. Browser behavior and OEM settings still require a real-device check. A denied/expired authorization can be retried from Account. No account credentials, authorization codes, or OAuth tokens should be pasted into messages or diagnostic reports.

## What changed

- Separate HTTP/HTTPS Android intent filters for the two exact CineJoy hosts, with DEFAULT, BROWSABLE and autoVerify. Ordinary HTTP page links are upgraded to HTTPS. Authentication returns require HTTPS.
- Warm `onNewIntent` and cold `onCreate` routing; launcher-only resumes keep the current WebView/player.
- Local frontend routing now includes the already bundled `/connect/trakt` and `/connect/simkl` pages. These pages perform CineJoy's existing token exchange and synchronization.
- Recognized provider authorization navigations (including popup windows) use a real external browser. A random, persisted, 15-minute OAuth state binds the exact callback origin/path and provider. Only one matching return is accepted. Duplicate, foreign, expired and replayed callbacks are rejected before reaching website code.
- The original website state is preserved for the website; no native client secret or native token exchange was added.
- Return URLs are removed from launch intents, share URLs and saved UI state; diagnostics redact code/state fields and URL queries. Callback handling is logged without codes/tokens.
- Explicit browser opening resolves general browsers rather than looping into CineJoy's own link handler.

## Supported versus verified

The manifest makes both hosts appear as supported links. The app cannot grant itself ownership of CineJoy's domain.

On 2026-09-29 UTC, `https://cinejoy.pk/.well-known/assetlinks.json` returned the same HTML homepage as `/` (HTTP 200, `text/html`), rather than a Digital Asset Links JSON document. Therefore automatic domain verification could not be established from that response. Manual selection in Android settings is needed unless the website owner adds the association.

For the **website owner**, `deployment/assetlinks.json` contains the existing APK package name and SHA-256 signing certificate fingerprint. Publish it unmodified at both:

- `https://cinejoy.pk/.well-known/assetlinks.json`
- `https://www.cinejoy.pk/.well-known/assetlinks.json`

Each endpoint must return its own HTTP 200 JSON response (`application/json`) over valid HTTPS, without authentication or a redirect. This file alone cannot be deployed from the Android app. No website deployment has been performed.

The package stays `pk.cinejoy.hybrid.debug` to upgrade existing installs. This is a non-debuggable release APK signed with the existing project key. Changing package or signing key requires a corresponding association update.

## Device validation

```sh
adb shell pm verify-app-links --re-verify pk.cinejoy.hybrid.debug
adb shell pm get-app-links --user cur pk.cinejoy.hybrid.debug
adb shell am start -W -a android.intent.action.VIEW -c android.intent.category.BROWSABLE -d 'https://cinejoy.pk/settings'
```

After manual selection, Android should report the hosts under the user's Enabled selection; that is different from the domain's `verified` state. Test actual Trakt and Simkl approvals separately with the app warm and after Android has killed its background process. Do not use `force-stop` mid-authorization: it deliberately changes app launch behavior. Check cancellation, denied consent and browser Back as well. Replay a callback only with synthetic test data; no real credentials are needed for unit tests.

References: https://developer.android.com/training/app-links/verify-applinks and https://developer.android.com/training/app-links/configure-assetlinks
