# Integration — 2.3

The bundled entry runs under CineJoy’s HTTPS origin using `loadDataWithBaseURL`. Exact whitelisted
static resources come from the asset snapshot; APIs, account requests and providers stay online.
Upstream frontend files are unchanged. Our adapter is a separate `android-pip.js` asset.

`PipBridge` registers AndroidX WebKit’s WebMessageListener before the initial load. Allowed origins
are exactly `https://cinejoy.pk` and `https://www.cinejoy.pk`; each message is also checked for the
main frame, trusted current URL, bounded size and known command. PiP requires a known watch route.
Document-start injection patches the website’s browser PiP API before feature detection. Older
WebViews supporting the listener but not document-start scripts get a page-start/finish fallback.
Frames and external provider windows receive no native bridge. No `addJavascriptInterface` is used.

A PiP request keeps the same media element and Android window. Native entry acknowledgements map
to the browser promise and events. CSS hides control groups, retains subtitles and fits the existing
player. Failure restores controls. Android lifecycle pausing is suppressed while PiP is pending or
active; ordinary backgrounding still pauses accessible website media. The Activity handles screen
size/layout/orientation configuration changes and returning intents without navigation or recreation.
These changes address concrete issues but still need an Android 16 device test.

Downloads flow from DownloadListener, explicit website download anchors, download-labelled button
window.open calls and user-triggered popup/navigation responses after a download gesture. The native
side checks HTTPS without userinfo and probes the response using a one-byte range. Redirects are
bounded and must stay HTTPS. HTML/JSON pages are not saved as movie files. A file confirmation shows
name, provider and size. Provider webpages can instead be opened in a separate WebView with no bridge.

Download Manager owns persistent transfer, retries and progress notifications. Public destinations
are unique sanitized filenames under Downloads/CineJoy. No login cookies or Authorization headers
are copied to downloads. One-time/signed URLs, authentication-only links, blob exports and provider
rules can limit transfers. Progress uses long byte counters and handles unknown totals. Only the
app’s recorded Download Manager IDs appear in its list. Completed files open via Download Manager’s
read-granted content URI. No broad FileProvider filesystem mapping is necessary.

ConnectivityManager supplies validated network status. A local scrollable error/offline screen
requires no network and offers retry, network settings, downloads and app tools. A native 20-second
startup deadline runs independently of WebView’s JavaScript callbacks, preventing an endless spinner.
Losing connectivity does not replace a running player; errors on unrelated subresources do not
cover playback. Backend HTTP errors are distinct from device offline status.

The EMFLO footer concerns original app work only. CineJoy media and branding retain their respective
owners. The app adds no permanent toolbar or overlay on top of the movie.

References:
- https://developer.android.com/develop/ui/views/picture-in-picture
- https://developer.android.com/reference/androidx/webkit/WebViewCompat
- https://developer.android.com/reference/android/app/DownloadManager
- https://developer.android.com/reference/android/app/DownloadManager.Request

## Native glass presentation (2.3)

`GlassUi.java` owns offline/loading UI and the tools, About, diagnostics and Downloads sheets.
It uses native views with custom layered gradient drawables and stroke icons. Text is never
blurred. Dialog windows use a rounded outline and Android 12+ background blur when available,
with a readable frosted tint when system blur is disabled. No screenshot or website snapshot
is captured to render the effect. Sheets scroll at 84% of window height; ordinary actions
remain native callbacks to the pre-existing app behavior.

The opening screen explicitly says “App created by EMFLO” and “Not affiliated with CineJoy”.
The offline footer links to the complete copyright and media disclaimer in About.
This update uses the exact 2.2 development certificate and increments the version code to 5.
