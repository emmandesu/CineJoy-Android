package pk.cinejoy.app;

import android.Manifest;
import android.animation.ValueAnimator;
import android.app.*;
import android.content.*;
import android.content.pm.PackageManager;
import android.content.res.ColorStateList;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.drawable.ClipDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.LayerDrawable;
import android.graphics.drawable.RippleDrawable;
import android.net.Uri;
import android.os.*;
import android.webkit.*;
import android.provider.Settings;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.widget.*;
import androidx.core.graphics.drawable.RoundedBitmapDrawable;
import androidx.core.graphics.drawable.RoundedBitmapDrawableFactory;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.net.ProtocolException;
import java.net.Proxy;
import java.net.UnknownHostException;
import java.util.*;
import java.util.concurrent.*;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import java.util.function.Supplier;
import okhttp3.OkHttpClient;

/** Android owns durable transfers and progress notifications, including after the app closes. */
final class Downloads {
    private final Activity activity;
    private Context themeContext;
    private final DebugLog log;
    private final AppNetwork network;
    private final Supplier<String> userAgent;
    private final Consumer<String> openPage;
    private final BiConsumer<DownloadMetadata,Consumer<DownloadMetadata>> resolveMovie;
    private final Map<Long,Integer> loggedStates=new HashMap<>();
    private final DownloadManager manager;
    private final DownloadLibrary library;
    private final PlaybackProgress progress;
    private final ManagedDownloads managed;
    private long relinkId;
    private final OkHttpClient artwork;
    private final DownloadArtwork images;
    private final DownloadCatalog catalog;
    private final Map<Long,String> requestedCovers = new HashMap<>();
    private final Handler handler=new Handler(Looper.getMainLooper());
    private final ExecutorService worker=Executors.newSingleThreadExecutor();
    private final ExecutorService coverWorker = Executors.newFixedThreadPool(2);
    private final ExecutorService libraryWorker=Executors.newSingleThreadExecutor();
    private Dialog dialog;
    private LibraryPage libraryPage;
    private Dialog filesMenu;
    private DownloadMetadata pageMovie;
    private Dialog playbackChoice;
    private Dialog episodeSheet, sortSheet;
    private boolean offline;
    private Runnable reconnect;

    void trimArtwork() { library.trimArtwork(); }

    void connection(boolean offline, Runnable reconnect) {
        if (this.offline == offline && this.reconnect != null) return;
        this.offline = offline;
        this.reconnect = reconnect;
        if (libraryPage != null) libraryPage.connectionChanged();
    }

    private Dialog linkDialog;
    private Dialog cancelDialog;
    private Dialog deleteDialog;
    private final List<Dialog> providers=new ArrayList<>();
    private Runnable permissionAction;
    private boolean closed, probing;
    private String previousUrl="";
    private long previousTime;
    String lastIssue="None";
    Downloads(Activity activity, DebugLog log, AppNetwork network, Supplier<String> userAgent,
              Consumer<String> openPage, BiConsumer<DownloadMetadata,Consumer<DownloadMetadata>> resolveMovie) {
        this.activity = activity;
        themeContext = activity;
        this.log = log;
        this.network = network;
        this.userAgent = userAgent;
        this.openPage = openPage;
        this.resolveMovie = resolveMovie;
        manager = (DownloadManager) activity.getSystemService(Context.DOWNLOAD_SERVICE);
        library = new DownloadLibrary(activity.getApplicationContext(), manager);
        progress = new PlaybackProgress(activity);
        managed = ManagedDownloads.get(activity);
        artwork = new OkHttpClient.Builder().dns(network.dns()).proxy(Proxy.NO_PROXY)
                .followRedirects(false).followSslRedirects(false).callTimeout(10, TimeUnit.SECONDS).build();
        images = new DownloadArtwork(artwork, library);
        catalog = new DownloadCatalog(activity, artwork);
    }

    void offer(String url, String suggested, String agent, String pageUrl, DownloadMetadata movie) {
        if (closed) return;
        if (!NavigationPolicy.https(url)) {
            unsupportedDownload();
            return;
        }
        if (showCooldown(managed.limits.until(url))) return;
        long now = SystemClock.elapsedRealtime();
        if (url.equals(previousUrl) && now - previousTime < 1800) return;
        if (probing || (linkDialog != null && linkDialog.isShowing())) return;
        previousUrl = url;
        previousTime = now;
        probing = true;
        Toast.makeText(activity, "Checking download…", Toast.LENGTH_SHORT).show();
        String referer = DownloadProbe.origin(pageUrl);
        AppDnsResolver resolver = network.snapshot();
        worker.execute(() -> {
            try (DownloadProbe probe = new DownloadProbe(resolver, managed.limits)) {
                log.record("INFO", "download", "Checking provider with app DNS · " + LogSanitizer.url(url));
                DownloadProbe.Result result = probe.resolve(url, agent, referer, this::logResponse);
                handler.post(() -> {
                    probing = false;
                    if (closed) return;
                    if (result.code < 200 || result.code >= 300) {
                        linkError(url, referer, DownloadProbe.serverMessage(result.code), result.code != 429, movie);
                    } else if (fileResponse(result.url, result.disposition, result.mime)) {
                        confirm(result.url, suggested, agent, result.disposition, result.mime, result.size, referer, movie);
                    } else {
                        providerPrompt(url, referer, movie);
                    }
                });
            } catch (DownloadRateLimit.Waiting wait) {
                handler.post(() -> {
                    probing = false;
                    showCooldown(wait.until);
                });
            } catch (Exception error) {
                log.record("WARN", "download", "Link check: " + error.getClass().getSimpleName());
                handler.post(() -> {
                    probing = false;
                    if (closed) return;
                    String message = error instanceof ProtocolException ? error.getMessage()
                            : error instanceof UnknownHostException ? "The provider could not be resolved using app DNS."
                            : "CineJoy couldn’t reach the download provider.";
                    linkError(url, referer, message, true, movie);
                });
            }
        });
    }

    void fromWebView(String url, String agent, String disposition, String mime, long bytes, String pageUrl, DownloadMetadata movie) {
        if (closed) return;
        if (!NavigationPolicy.https(url) || !fileResponse(url, disposition, mime)) {
            unsupportedDownload();
            return;
        }
        if (showCooldown(managed.limits.until(url))) return;
        // WebView has already reached the file through the app's DNS. Avoid another link probe.
        log.record("INFO", "download", "File offered by WebView · " + LogSanitizer.url(url));
        confirm(url, "", agent, disposition, mime, bytes, DownloadProbe.origin(pageUrl), movie);
    }

    private void logResponse(int code, int hop, String url) {
        log.record(code >= 400 ? "WARN" : "INFO", "download-http",
                "HTTP " + code + " · hop " + hop + " · " + LogSanitizer.url(url));
    }

    private static boolean fileResponse(String url, String disposition, String mime) {
        return DownloadPolicy.fileResponse(mime, disposition, Uri.parse(url).getPath());
    }

    private void confirm(String url, String suggested, String agent, String disposition, String mime,
                         long bytes, String referer, DownloadMetadata movie) {
        resolveMovie.accept(movie, details -> confirmWithDetails(url, suggested, agent, disposition, mime,
                bytes, referer, details));
    }

    private void confirmWithDetails(String url, String suggested, String agent, String disposition, String mime,
                                   long bytes, String referer, DownloadMetadata movie) {
        String name = movie != null ? movie.filename(url, suggested, disposition, mime)
                : DownloadPolicy.filename(suggested == null || suggested.isEmpty()
                ? URLUtil.guessFileName(url, disposition, mime) : suggested);
        lastIssue = "None";
        showPrompt("Download file?", name,
                Uri.parse(url).getHost() + " · " + (bytes >= 0 ? size(bytes) : "Size available when the transfer starts")
                        + "\n\nSaves to the CineJoy Downloads library.",
                "download", "Download", () -> permission(() -> enqueue(url, name, agent, mime, referer, movie)), "Cancel");
    }

    private void linkError(String url, String referer, String message, boolean allowProvider, DownloadMetadata movie) {
        lastIssue = message;
        showPrompt("Download link could not be opened", null, message, "external", "Open provider",
                allowProvider ? () -> provider(url, referer, movie) : null, "Close");
    }

    private boolean showCooldown(long deadline) {
        if (deadline <= System.currentTimeMillis()) return false;
        lastIssue = DownloadRateLimit.message(deadline);
        showPrompt("Provider rate limited", null, lastIssue, "", "", null, "Close");
        return true;
    }

    private void showPrompt(String title, String subtitle, String detail, String icon,
                            String action, Runnable run, String secondary) {
        if (closed || linkDialog != null && linkDialog.isShowing()) return;
        Dialog prompt = GlassUi.sheet(themeContext, title, subtitle);
        LinearLayout content = GlassUi.content(prompt);
        content.addView(GlassUi.label(themeContext, detail, 14, GlassUi.MUTED, false));
        GlassUi.gap(content, 18);
        if (run != null) {
            content.addView(GlassUi.pillAction(themeContext, icon, action, true, () -> {
                prompt.dismiss();
                run.run();
            }), new LinearLayout.LayoutParams(-1, -2));
            GlassUi.gap(content, 8);
        }
        content.addView(GlassUi.pillAction(themeContext, "close", secondary, run == null, prompt::dismiss),
                new LinearLayout.LayoutParams(-1, -2));
        linkDialog = prompt;
        prompt.show();
    }

    private void unsupportedDownload() {
        Toast.makeText(activity, "Choose a downloadable HTTPS file from the provider.", Toast.LENGTH_LONG).show();
    }
    private void permission(Runnable action){
        if(Build.VERSION.SDK_INT<=28&&activity.checkSelfPermission(Manifest.permission.WRITE_EXTERNAL_STORAGE)!=PackageManager.PERMISSION_GRANTED){
            Runnable request=()->{permissionAction=action;activity.requestPermissions(new String[]{Manifest.permission.WRITE_EXTERNAL_STORAGE},71);};
            if(activity.shouldShowRequestPermissionRationale(Manifest.permission.WRITE_EXTERNAL_STORAGE))
                showPrompt("Allow saving downloads", null, "Allow storage access to save this file in Downloads/CineJoy.",
                        "download", "Continue", request, "Not now");
            else request.run();
        }else action.run();
    }
    void permissionResult(int code,int[] result){
        if (code == 73) {
            DownloadService.refresh(activity);
            return;
        }
        if(code!=71)return;Runnable action=permissionAction;permissionAction=null;
        if(result.length>0&&result[0]==PackageManager.PERMISSION_GRANTED&&action!=null){action.run();return;}
        if(result.length==0)return;
        showPrompt("Storage access is off", null, "Allow storage access in CineJoy’s app permissions, then select the download again.",
                "sliders", "App permissions", () -> {
                    try { activity.startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + activity.getPackageName()))); }
                    catch (ActivityNotFoundException ignored) { }
                }, "Not now");
    }
    private void browseFile(){
        // Android's picker grants access to the selected document, not the whole storage.
        Intent pick=new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*")
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_WRITE_URI_PERMISSION);
        try{activity.startActivityForResult(pick,72);}catch(ActivityNotFoundException e){Toast.makeText(activity,"No system file picker is available. Open your Files app instead.",Toast.LENGTH_LONG).show();}
    }
    void activityResult(int request,int result,Intent data){
        if(request!=72||result!=Activity.RESULT_OK||data==null||data.getData()==null)return;
        Uri uri=data.getData();if(!"content".equals(uri.getScheme())){Toast.makeText(activity,"Choose a file from the Android file picker.",Toast.LENGTH_LONG).show();return;}
        boolean persisted;
        try{
            boolean canWrite = (data.getFlags() & Intent.FLAG_GRANT_WRITE_URI_PERMISSION) != 0;
            int flags = canWrite ? Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_WRITE_URI_PERMISSION
                    : Intent.FLAG_GRANT_READ_URI_PERMISSION;
            activity.getContentResolver().takePersistableUriPermission(uri, flags);
            persisted = true;
        } catch (SecurityException e) {
            persisted = false;
        }
        boolean keep = persisted;
        libraryWorker.execute(() -> {
            DownloadLibrary.Entry file = library.selectedFile(uri);
            if (file != null && keep) library.remember(uri);
            handler.post(() -> {
                if (closed) return;
                if (file != null) chooseFile(file);
                else Toast.makeText(activity, "CineJoy couldn’t open this file.", Toast.LENGTH_LONG).show();
            });
        });
    }
    private void enqueue(String url, String name, String agent, String mime, String referer, DownloadMetadata movie) {
        enqueue(url, name, agent, mime, referer, movie, 0);
    }

    private void enqueue(String url, String name, String agent, String mime, String referer,
                         DownloadMetadata movie, long replacedId) {
        if (showCooldown(managed.limits.until(url))) return;
        try {
            if (relinkId < 0 && managed.refreshLink(relinkId, url, agent, referer, movie)) {
                relinkId = 0;
                DownloadService.refresh(activity);
                Toast.makeText(activity, "Resuming download.", Toast.LENGTH_SHORT).show();
                return;
            }
            ManagedDownloads.Job job = managed.enqueue(url, name, agent, mime, referer, movie);
            if (movie != null) fetchCover(job.id, movie);
            if (replacedId > 0) library.hideFailure(replacedId);
            DownloadService.refresh(activity);
            requestDownloadNotifications();
            log.record("INFO", "download", "CineJoy transfer enqueued · id " + job.id);
            Toast.makeText(activity, "Download started. Open Downloads from the gear menu.", Toast.LENGTH_LONG).show();
        } catch (IOException | RuntimeException error) {
            lastIssue = "Download enqueue: " + error.getClass().getSimpleName();
            log.record("ERROR", "download", lastIssue);
            showPrompt("Download could not start", null, "Check your available storage.", "", "", null, "Close");
        }
    }

    private void requestDownloadNotifications() {
        if (Build.VERSION.SDK_INT >= 33 && activity.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)
                != PackageManager.PERMISSION_GRANTED) {
            SharedPreferences settings = activity.getPreferences(Context.MODE_PRIVATE);
            if (!settings.getBoolean("asked-download-notifications", false)) {
                settings.edit().putBoolean("asked-download-notifications", true).apply();
                activity.requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, 73);
            }
        }
    }

    void recordTransferBoundary(String state) {
        if (closed || !log.enabled()) return;
        libraryWorker.execute(() -> {
            long recent = System.currentTimeMillis() - TimeUnit.HOURS.toMillis(1);
            for (ManagedDownloads.Job job : managed.entries()) {
                if (job.state != DownloadManager.STATUS_SUCCESSFUL) log.record("INFO", "download-state",
                        state + " · id " + job.id + " · status " + job.state + " · reason " + job.reason
                                + " · bytes " + job.bytes + "/" + job.total);
            }
            try (android.database.Cursor rows = manager.query(new DownloadManager.Query().setFilterByStatus(
                    DownloadManager.STATUS_PENDING | DownloadManager.STATUS_RUNNING
                            | DownloadManager.STATUS_PAUSED | DownloadManager.STATUS_FAILED))) {
                if (rows == null) return;
                while (rows.moveToNext()) {
                    DownloadTransfer transfer = new DownloadTransfer(rows);
                    if (transfer.failed() && DownloadTransfer.number(rows,
                            DownloadManager.COLUMN_LAST_MODIFIED_TIMESTAMP) < recent) continue;
                    log.record("INFO", "download-state", state + " · id " + transfer.id + " · status "
                            + transfer.status + " · reason " + transfer.reason + " · bytes "
                            + transfer.bytes + "/" + transfer.total);
                }
            } catch (RuntimeException unavailable) {
                log.record("WARN", "download-state", "Transfer state unavailable · " + state);
            }
        });
    }

    private void fetchCover(long id, DownloadMetadata movie) {
        if (offline) return;
        if (movie.poster.isEmpty() && movie.backdrop.isEmpty() && movie.catalogPath().isEmpty()) return;
        String key = movie.poster + ":" + movie.backdrop + ":" + movie.catalogPath();
        if (key.equals(requestedCovers.put(id, key))) return;
        coverWorker.execute(() -> {
            boolean saved = false;
            try {
                saved = images.refresh(id, movie);
            } catch (IOException | RuntimeException error) {
                log.record("WARN", "download-cover", "Artwork unavailable · " + error.getClass().getSimpleName());
            }
            boolean retry = !saved;
            handler.post(() -> {
                if (closed) return;
                if (libraryPage != null && libraryPage.visible()) {
                    libraryPage.refreshArt(id);
                    libraryPage.schedule(150);
                }
                if (retry) handler.postDelayed(() -> requestedCovers.remove(id, key), 300_000);
            });
        });
    }

    private void providerPrompt(String url, String referer, DownloadMetadata movie) {
        showPrompt("Open download provider", movie == null ? null : movie.title,
                "Choose the download button on the provider’s page.", "external", "Open provider",
                () -> provider(url, referer, movie), "Cancel");
    }

    @SuppressWarnings("SetJavaScriptEnabled")
    private void provider(String url, String referer, DownloadMetadata movie) {
        if (closed || !NavigationPolicy.https(url) || !providers.isEmpty()) return;
        if (showCooldown(managed.limits.until(url))) return;
        WebView web = new WebView(activity);
        web.setBackgroundColor(SiteTheme.of(themeContext).surface(GlassUi.PAGE));
        WebSettings settings = web.getSettings();
        settings.setJavaScriptEnabled(true);
        settings.setDomStorageEnabled(true);
        settings.setAllowFileAccess(false);
        settings.setAllowContentAccess(false);
        settings.setMixedContentMode(WebSettings.MIXED_CONTENT_NEVER_ALLOW);
        settings.setSafeBrowsingEnabled(true);

        LinearLayout content = GlassUi.column(themeContext);
        content.setBackground(GlassUi.backdrop(themeContext));
        Dialog page = GlassUi.fullPage(themeContext, content);
        content.addView(GlassUi.pageHeader(themeContext, "Download provider", "external", page::dismiss));

        LinearLayout toolbar = GlassUi.row(themeContext);
        int pad = GlassUi.dp(themeContext, 20);
        toolbar.setPadding(pad, 0, pad, GlassUi.dp(themeContext, 14));
        LinearLayout addressInfo = GlassUi.column(themeContext);
        TextView host = GlassUi.label(themeContext, Uri.parse(url).getHost(), 14, GlassUi.WHITE, true);
        addressInfo.addView(host);
        GlassUi.gap(addressInfo, 5);
        TextView dns = GlassUi.label(themeContext, network.status(), 12, GlassUi.MUTED, false);
        addressInfo.addView(dns);
        toolbar.addView(addressInfo, new LinearLayout.LayoutParams(0, -2, 1));
        View browser = GlassUi.iconButton(themeContext, "external", "Open in browser", () -> {
            String current = web.getUrl();
            String address = NavigationPolicy.https(current) ? current : url;
            if (showCooldown(managed.limits.until(address))) return;
            try {
                activity.startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(address)));
            } catch (ActivityNotFoundException ignored) { }
        });
        toolbar.addView(browser, new LinearLayout.LayoutParams(GlassUi.dp(themeContext, 44), GlassUi.dp(themeContext, 44)));
        content.addView(toolbar);

        FrameLayout body = new FrameLayout(themeContext);
        content.addView(body, new LinearLayout.LayoutParams(-1, 0, 1));
        body.addView(web, new FrameLayout.LayoutParams(-1, -1));
        FrameLayout scrim = new FrameLayout(themeContext);
        scrim.setBackground(GlassUi.backdrop(themeContext));
        scrim.setClickable(true);
        body.addView(scrim, new FrameLayout.LayoutParams(-1, -1));
        LinearLayout loading = GlassUi.column(themeContext);
        loading.setGravity(Gravity.CENTER_HORIZONTAL);
        loading.setPadding(pad, pad, pad, pad);
        loading.setBackground(GlassUi.surface(themeContext, 24, false));
        FrameLayout.LayoutParams center = new FrameLayout.LayoutParams(-1, -2, Gravity.CENTER);
        center.setMargins(pad, 0, pad, 0);
        scrim.addView(loading, center);
        WinkingLogoView logo = new WinkingLogoView(themeContext);
        logo.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        loading.addView(logo, new LinearLayout.LayoutParams(GlassUi.dp(themeContext, 90), GlassUi.dp(themeContext, 95)));
        GlassUi.gap(loading, 13);
        TextView status = GlassUi.label(themeContext, "Opening provider…", 16, GlassUi.WHITE, true);
        status.setGravity(Gravity.CENTER);
        status.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        loading.addView(status);
        GlassUi.gap(loading, 14);
        View retry = GlassUi.pillAction(themeContext, "reload", "Try again", true,
                () -> {
                    page.dismiss();
                    provider(url, referer, movie);
                });
        loading.addView(retry, new LinearLayout.LayoutParams(-1, -2));
        retry.setVisibility(View.GONE);

        java.util.function.Consumer<String> failure = message -> {
            lastIssue = message;
            status.setText(message);
            logo.setVisibility(View.GONE);
            retry.setVisibility(View.VISIBLE);
            scrim.setVisibility(View.VISIBLE);
        };
        Runnable slow = () -> failure.accept("The provider is taking longer than expected.");
        class ProviderClient extends WebViewClient {
            private boolean failed;
            private long waitUntil;
            private String pageRetryAfter;
            private final Runnable refreshWait = this::updateWait;

            void limit(long deadline) {
                if (!page.isShowing() || deadline <= System.currentTimeMillis()) return;
                boolean wasWaiting = waitUntil > 0;
                waitUntil = Math.max(waitUntil, deadline);
                failed = true;
                handler.removeCallbacks(slow);
                if (!wasWaiting) {
                    failure.accept(DownloadRateLimit.message(waitUntil));
                    web.stopLoading();
                }
                updateWait();
            }

            private void updateWait() {
                handler.removeCallbacks(refreshWait);
                long remaining = waitUntil - System.currentTimeMillis();
                String message = DownloadRateLimit.message(waitUntil);
                if (!TextUtils.equals(status.getText(), message)) status.setText(message);
                retry.setEnabled(remaining <= 0);
                browser.setEnabled(remaining <= 0);
                if (remaining > 0) handler.postDelayed(refreshWait, Math.min(remaining, 5_000));
            }

            @Override public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
                String address = request.getUrl().toString();
                if (!NavigationPolicy.https(address)) return true;
                long deadline = managed.limits.until(address);
                if (deadline <= 0) return false;
                if (request.isForMainFrame()) limit(deadline);
                return true;
            }

            @Override public WebResourceResponse shouldInterceptRequest(WebView view, WebResourceRequest request) {
                long deadline = managed.limits.until(request.getUrl().toString());
                if (deadline <= 0) return null;
                if (request.isForMainFrame()) handler.post(() -> limit(deadline));
                return new WebResourceResponse("text/plain", "UTF-8", 204, "No Content",
                        Collections.emptyMap(), new ByteArrayInputStream(new byte[0]));
            }

            @Override public void onPageStarted(WebView view, String address, Bitmap icon) {
                long deadline = managed.limits.until(address);
                if (deadline > 0) {
                    limit(deadline);
                    return;
                }
                if (waitUntil != 0) return;
                failed = false;
                pageRetryAfter = null;
                dns.setText(network.status());
                host.setText(Uri.parse(address).getHost());
                status.setText("Opening provider…");
                retry.setVisibility(View.GONE);
                logo.setVisibility(View.VISIBLE);
                scrim.setVisibility(View.VISIBLE);
                handler.removeCallbacks(slow);
                handler.postDelayed(slow, 20000);
            }

            @Override public void onPageCommitVisible(WebView view, String address) {
                if (!failed) {
                    handler.removeCallbacks(slow);
                    scrim.setVisibility(View.GONE);
                }
            }

            @Override public void onPageFinished(WebView view, String address) {
                if (waitUntil != 0 || !NavigationPolicy.https(address) || !page.isShowing()) return;
                String retryAfter = pageRetryAfter;
                view.evaluateJavascript("(function(){var page=document.querySelector('#cf-error-details');"
                        + "var text=page ? page.innerText : '';return /\\b1015\\b/.test(text)"
                        + "&& /you are being rate limited/i.test(text);})()", found -> {
                    if ("true".equals(found) && page.isShowing() && address.equals(web.getUrl())) {
                        limit(managed.limits.remember(address, retryAfter));
                    }
                });
            }

            @Override public void onReceivedHttpError(WebView view, WebResourceRequest request, WebResourceResponse response) {
                int code = response.getStatusCode();
                String address = request.getUrl().toString();
                if (code == 429) {
                    long deadline = managed.limits.remember(address, responseHeader(response, "Retry-After"));
                    if (request.isForMainFrame() || TextUtils.equals(host.getText(), request.getUrl().getHost())) {
                        limit(deadline);
                    }
                } else if (request.isForMainFrame() && waitUntil == 0) {
                    failed = true;
                    pageRetryAfter = responseHeader(response, "Retry-After");
                    handler.removeCallbacks(slow);
                    failure.accept(DownloadProbe.serverMessage(code));
                }
                if (code == 429 || request.isForMainFrame()) {
                    log.record("WARN", "download-provider", "HTTP " + code + " · " + LogSanitizer.url(address));
                }
            }

            @Override public void onReceivedError(WebView view, WebResourceRequest request, WebResourceError error) {
                if (!request.isForMainFrame() || waitUntil != 0) return;
                failed = true;
                handler.removeCallbacks(slow);
                failure.accept("The provider page could not load.");
                log.record("WARN", "download-provider", "WebView error " + error.getErrorCode());
            }
        }
        ProviderClient client = new ProviderClient();
        web.setWebViewClient(client);
        web.setDownloadListener((address, agent, disposition, mime, bytes) -> {
            if (closed || !page.isShowing()) return;
            String current = web.getUrl();
            if (!NavigationPolicy.https(address) || !fileResponse(address, disposition, mime)) {
                unsupportedDownload();
                return;
            }
            long deadline = Math.max(managed.limits.until(address), managed.limits.until(current));
            if (deadline > 0) {
                client.limit(deadline);
                return;
            }
            page.dismiss();
            fromWebView(address, agent, disposition, mime, bytes, current == null ? url : current, movie);
        });
        providers.add(page);
        page.setOnDismissListener(d -> {
            providers.remove(page);
            handler.removeCallbacks(slow);
            handler.removeCallbacks(client.refreshWait);
            web.stopLoading();
            web.destroy();
        });
        page.show();
        network.apply(network.mode(), error -> {
            if (closed || !page.isShowing()) return;
            if (error != null) failure.accept(error);
            else {
                dns.setText(network.status());
                long deadline = managed.limits.until(url);
                if (deadline > 0) client.limit(deadline);
                else {
                    handler.postDelayed(slow, 20000);
                    web.loadUrl(url, Collections.singletonMap("Referer", referer));
                }
            }
        });
    }

    private static String responseHeader(WebResourceResponse response, String name) {
        Map<String, String> headers = response.getResponseHeaders();
        if (headers != null) {
            for (Map.Entry<String, String> header : headers.entrySet()) {
                if (name.equalsIgnoreCase(header.getKey())) return header.getValue();
            }
        }
        return null;
    }

    void useTheme(SiteTheme palette) { themeContext = palette.wrap(activity); }

    void show() { show(null, null); }

    void refreshPlayback() {
        if (libraryPage != null && libraryPage.visible()) libraryPage.updatePlayback();
    }

    void show(DownloadMetadata movie, Runnable onClose) {
        if (closed || (dialog != null && dialog.isShowing())) return;
        pageMovie = movie;
        LinearLayout page = GlassUi.column(themeContext);
        Dialog screen = GlassUi.translucentPage(themeContext, page);
        dialog = screen;
        View menuButton = GlassUi.iconButton(themeContext, "menu", "Files on this device", () -> {});
        menuButton.setOnClickListener(anchor -> showFilesMenu(anchor, screen));
        page.addView(GlassUi.pageHeader(themeContext, "Downloads", "download", screen::dismiss, menuButton));
        ScrollView scroll = new ScrollView(themeContext);
        scroll.setVerticalScrollBarEnabled(false);
        scroll.setClipToPadding(false);
        page.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1));
        LinearLayout content = GlassUi.column(themeContext);
        int pad = GlassUi.dp(themeContext, 16);
        content.setPadding(pad, GlassUi.dp(themeContext, 6), pad, pad);
        scroll.addView(content);
        LibraryPage downloads = new LibraryPage(screen, content, scroll);
        libraryPage = downloads;
        screen.setOnDismissListener(ignored -> {
            if (dialog == screen) {
                if (filesMenu != null) filesMenu.dismiss();
                dialog = null;
                pageMovie = null;
                libraryPage = null;
            }
            handler.removeCallbacks(downloads.refresh);
            handler.removeCallbacks(downloads.filter);
            scroll.removeCallbacks(downloads.viewport);
            for (SavedDownloadCard card : downloads.savedCards) card.request++;
            downloads.savedCards.clear();
            scroll.setOnScrollChangeListener(null);
            if (onClose != null && !closed) onClose.run();
        });
        screen.show();
        downloads.refresh.run();
    }

    private void showFilesMenu(View anchor, Dialog screen) {
        if (dialog != screen || !screen.isShowing()) return;
        if (filesMenu != null && filesMenu.isShowing()) {
            filesMenu.dismiss();
            return;
        }
        LinearLayout entries = GlassUi.column(themeContext);
        int pad = GlassUi.dp(themeContext, 10);
        entries.setPadding(pad, pad, pad, pad);
        menuAction(entries, "download", "Open downloaded file", this::browseFile);
        menuAction(entries, "external", "Open system downloads", () -> {
            screen.dismiss();
            try { activity.startActivity(new Intent(DownloadManager.ACTION_VIEW_DOWNLOADS)); }
            catch (ActivityNotFoundException ignored) { }
        });
        menuAction(entries, "sliders", "Download notifications", () -> {
            try {
                activity.startActivity(new Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                        .putExtra(Settings.EXTRA_APP_PACKAGE, activity.getPackageName()));
            } catch (ActivityNotFoundException ignored) { }
        });
        Dialog menu = GlassUi.dropdown(themeContext, anchor, entries, 290);
        filesMenu = menu;
        View.OnLayoutChangeListener repositioned = (view, left, top, right, bottom, oldLeft,
                oldTop, oldRight, oldBottom) -> {
            if (left != oldLeft || top != oldTop || right != oldRight || bottom != oldBottom) {
                menu.dismiss();
            }
        };
        View decor = screen.getWindow().getDecorView();
        decor.addOnLayoutChangeListener(repositioned);
        menu.setOnDismissListener(ignored -> {
            decor.removeOnLayoutChangeListener(repositioned);
            if (filesMenu == menu) filesMenu = null;
        });
        menu.show();
    }

    private void menuAction(LinearLayout entries, String icon, String title, Runnable action) {
        entries.addView(GlassUi.menuItem(themeContext, icon, title, false, () -> {
            if (filesMenu != null) filesMenu.dismiss();
            action.run();
        }), new LinearLayout.LayoutParams(-1, -2));
    }

    private final class LibraryPage {
        final Dialog screen;
        final DownloadStorageView storage = new DownloadStorageView(themeContext);
        final LinearLayout saved = GlassUi.column(themeContext);
        final LinearLayout transfers = GlassUi.column(themeContext);
        final Runnable refresh = this::load;
        List<DownloadLibrary.Entry> savedEntries;
        final List<TransferRow> transferRows = new ArrayList<>();
        final List<SavedDownloadCard> savedCards = new ArrayList<>();
        DownloadSwipeRow revealedRow;
        boolean grid = library.posterGrid();
        int gridColumns;
        final ScrollView scroll;
        final LinearLayout status = GlassUi.column(themeContext);
        final LinearLayout filters = GlassUi.row(themeContext);
        final EditText search = new EditText(themeContext);
        DownloadShelf.Sort order = library.sort();
        List<DownloadShelf.Group> groups;
        final Runnable viewport = this::loadVisible;
        final Runnable filter = () -> { if (visible() && savedEntries != null) showSaved(); };

        LibraryPage(Dialog screen, LinearLayout content, ScrollView scroll) {
            this.screen = screen;
            this.scroll = scroll;
            scroll.setOnScrollChangeListener((view,x,y,oldX,oldY) -> scheduleViewport());
            saved.addOnLayoutChangeListener((v,l,t,r,b,ol,ot,or,ob) -> scheduleViewport());
            scroll.addOnLayoutChangeListener((v,l,t,r,b,ol,ot,or,ob) -> scheduleViewport());
            content.addView(status);
            connectionChanged();
            content.addView(storage, new LinearLayout.LayoutParams(-1, -2));
            GlassUi.gap(content, 14);
            content.addView(transfers, new LinearLayout.LayoutParams(-1, -2));
            addFilters(content);
            saved.addView(GlassUi.label(themeContext, "Loading downloads…", 14, GlassUi.MUTED, false));
            content.addView(saved, new LinearLayout.LayoutParams(-1, -2));
        }

        void connectionChanged() {
            status.removeAllViews();
            if (offline && reconnect != null) {
                status.addView(GlassUi.pillAction(themeContext, "wifi-off", "Offline  ·  Try connecting", false,
                        () -> reconnect.run()), itemSpacing());
            }
            if (!offline && visible()) {
                for (SavedDownloadCard card : savedCards) card.retryArtwork();
                schedule(0);
            }
        }

        void addFilters(LinearLayout content) {
            filters.setVisibility(View.GONE);
            int edge = GlassUi.dp(themeContext, 14);
            int size = GlassUi.dp(themeContext, 48);
            LinearLayout field = GlassUi.row(themeContext);
            field.setBackground(GlassBackdrop.card(themeContext, 16));
            field.setPaddingRelative(edge, 0, 0, 0);
            int icon = GlassUi.dp(themeContext, 18);
            field.addView(GlassUi.icon(themeContext, "search", GlassUi.MUTED), new LinearLayout.LayoutParams(icon, icon));
            search.setBackground(null);
            search.setSingleLine();
            search.setHint("Search downloads");
            search.setTextSize(14);
            search.setPaddingRelative(edge / 2, 0, 0, 0);
            search.setHintTextColor(GlassUi.MUTED);
            search.setTextColor(GlassUi.WHITE);
            search.setImeOptions(android.view.inputmethod.EditorInfo.IME_ACTION_DONE);
            field.addView(search, new LinearLayout.LayoutParams(0, size, 1));
            View clear = GlassUi.iconButton(themeContext, "close", "Clear search", () -> search.setText(""));
            clear.setBackground(null);
            clear.setVisibility(View.GONE);
            field.addView(clear, new LinearLayout.LayoutParams(size, size));
            search.addTextChangedListener(new android.text.TextWatcher() {
                public void beforeTextChanged(CharSequence value, int start, int count, int after) {}
                public void onTextChanged(CharSequence value, int start, int before, int count) {}
                public void afterTextChanged(android.text.Editable text) {
                    clear.setVisibility(text.length() == 0 ? View.GONE : View.VISIBLE);
                    handler.removeCallbacks(filter);
                    handler.postDelayed(filter, 120);
                }
            });
            filters.addView(field, new LinearLayout.LayoutParams(0, -2, 1));
            View sort = GlassUi.iconButton(themeContext, "sort", "Sort by " + order.label, () -> {});
            sort.setOnClickListener(v -> {
                Dialog choice = GlassUi.sheet(themeContext, "Sort downloads", null);
                sortSheet = choice;
                choice.setOnDismissListener(d -> sortSheet = null);
                for (DownloadShelf.Sort value : DownloadShelf.Sort.values()) {
                    GlassUi.content(choice).addView(GlassUi.menuItem(themeContext, value == order ? "check" : "sort",
                            value.label, value == order, () -> {
                                order = value;
                                library.sort(value);
                                sort.setContentDescription("Sort by " + order.label);
                                choice.dismiss();
                                showSaved();
                            }));
                }
                choice.show();
            });
            LinearLayout.LayoutParams sizeSort = new LinearLayout.LayoutParams(size, size);
            sizeSort.setMarginStart(GlassUi.dp(themeContext, 8));
            filters.addView(sort, sizeSort);
            content.addView(filters, itemSpacing());
        }

        void scheduleViewport() {
            scroll.removeCallbacks(viewport);
            scroll.postOnAnimation(viewport);
        }

        void loadVisible() {
            if (!visible()) return;
            int[] location = new int[2];
            scroll.getLocationInWindow(location);
            int top = location[1], pad = GlassUi.dp(themeContext, 110);
            for (SavedDownloadCard card : savedCards) {
                if (card.entry.movie == null || card.view.getHeight() == 0) continue;
                card.view.getLocationInWindow(location);
                int y = location[1] - top;
                card.inRange(y + card.view.getHeight() >= -pad && y <= scroll.getHeight() + pad);
            }
        }

        void refreshArt(long id) {
            for (SavedDownloadCard card : savedCards) {
                if (card.entry.id == id) card.retryArtwork();
            }
        }

        boolean visible() { return !closed && libraryPage == this && screen.isShowing(); }

        void load() {
            if (!visible()) return;
            handler.removeCallbacks(refresh);
            libraryWorker.execute(() -> {
                try {
                    List<DownloadLibrary.Entry> entries = library.entries();
                    DownloadLibrary.Storage volume = library.storage(entries);
                    handler.post(() -> update(entries, volume));
                } catch (RuntimeException e) {
                    handler.post(() -> {
                        if (!visible()) return;
                        lastIssue = "Download status: " + e.getClass().getSimpleName();
                        log.record("WARN", "download", lastIssue);
                        if (savedEntries == null) {
                            saved.removeAllViews();
                            saved.addView(GlassUi.label(themeContext, "Couldn’t load downloads.",
                                    14, GlassUi.MUTED, false));
                        }
                        schedule(4000);
                    });
                }
            });
        }

        void update(List<DownloadLibrary.Entry> entries, DownloadLibrary.Storage volume) {
            if (!visible()) return;
            storage.update(volume);
            List<DownloadLibrary.Entry> completed = new ArrayList<>();
            List<DownloadLibrary.Entry> pending = new ArrayList<>();
            boolean transferring = false;
            for (DownloadLibrary.Entry entry : entries) {
                if (!entry.complete() && entry.movie != null && !entry.failed() && DownloadArtwork.needsRefresh(entry, true)) fetchCover(entry.id, entry.movie);
                if (entry.complete()) completed.add(entry);
                else {
                    pending.add(entry);
                    transferring |= !entry.failed();
                }
            }
            if (!completed.equals(savedEntries) || grid && gridColumns != posterColumns()) {
                savedEntries = completed;
                showSaved();
            }
            updatePlayback();
            showTransfers(pending);
            schedule(transferring ? 1500 : 4000);
        }

        private void showTransfers(List<DownloadLibrary.Entry> pending) {
            if (pending.size() == transferRows.size()) {
                boolean sameRows = true;
                for (int i = 0; i < pending.size(); i++) {
                    if (!transferRows.get(i).entry.sameDetails(pending.get(i))) {
                        sameRows = false;
                        break;
                    }
                }
                if (sameRows) {
                    for (int i = 0; i < pending.size(); i++) {
                        transferRows.get(i).updateProgress(pending.get(i));
                    }
                    return;
                }
            }

            transfers.removeAllViews();
            transferRows.clear();
            if (!pending.isEmpty()) {
                section(transfers, "Transfers");
                for (DownloadLibrary.Entry entry : pending) transferRows.add(new TransferRow(transfers, entry));
            }
        }

        private void schedule(long delay) {
            handler.removeCallbacks(refresh);
            handler.postDelayed(refresh, delay);
        }

        void updatePlayback() {
            for (SavedDownloadCard savedCard : savedCards) savedCard.updatePlayback();
        }

        private void showSaved() {
            revealedRow = null;
            gridColumns = posterColumns();
            for (SavedDownloadCard old : savedCards) old.request++;
            saved.removeAllViews();
            savedCards.clear();
            filters.setVisibility(savedEntries.isEmpty() ? View.GONE : View.VISIBLE);
            if (savedEntries.isEmpty()) {
                LinearLayout empty = card(saved);
                empty.addView(GlassUi.label(themeContext, "No saved files", 16, GlassUi.WHITE, true));
                GlassUi.gap(empty, 10);
                empty.addView(GlassUi.action(themeContext, "download", "Open downloaded file", false,
                        Downloads.this::browseFile), new LinearLayout.LayoutParams(-1, -2));
                return;
            }

            groups = DownloadShelf.build(savedEntries, search.getText().toString(), order);
            if (groups.isEmpty()) {
                card(saved).addView(GlassUi.label(themeContext, "No matching downloads", 15, GlassUi.MUTED, false));
                return;
            }
            LinearLayout heading = GlassUi.row(themeContext);
            TextView title = GlassUi.label(themeContext, "Saved files", 18, GlassUi.WHITE, true);
            if (Build.VERSION.SDK_INT >= 28) title.setAccessibilityHeading(true);
            heading.addView(title, new LinearLayout.LayoutParams(0, -2, 1));
            LinearLayout layouts = GlassUi.row(themeContext);
            int inset = GlassUi.dp(themeContext, 3);
            layouts.setPadding(inset, inset, inset, inset);
            layouts.setBackground(GlassBackdrop.card(themeContext, 16));
            int dimension = GlassUi.dp(themeContext, 48);
            layouts.addView(layoutButton(false), new LinearLayout.LayoutParams(dimension, dimension));
            layouts.addView(layoutButton(true), new LinearLayout.LayoutParams(dimension, dimension));
            heading.addView(layouts, new LinearLayout.LayoutParams(-2, -2));
            saved.addView(heading, new LinearLayout.LayoutParams(-1, -2));
            GlassUi.gap(saved, 10);
            saved.post(this::scheduleViewport);
            if (grid) {
                saved.addView(posterGrid(), new LinearLayout.LayoutParams(-1, -2));
            } else {
                for (DownloadShelf.Group entry : groups) {
                    saved.addView(savedCard(entry), itemSpacing());
                }
            }
        }

        private View posterGrid() {
            LinearLayout shelf = GlassUi.column(themeContext);
            for (int start = 0; start < groups.size(); start += gridColumns) {
                LinearLayout row = GlassUi.row(themeContext);
                row.setGravity(Gravity.TOP);
                for (int column = 0; column < gridColumns; column++) {
                    int index = start + column;
                    View tile = index < groups.size() ? savedCard(groups.get(index)) : new View(themeContext);
                    LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(0, -2, 1);
                    if (column > 0) params.setMarginStart(GlassUi.dp(themeContext, 12));
                    row.addView(tile, params);
                }
                shelf.addView(row, itemSpacing());
            }
            return shelf;
        }

        private View savedCard(DownloadShelf.Group entry) {
            SavedDownloadCard card = new SavedDownloadCard(entry, grid, this::reveal);
            savedCards.add(card);
            card.updatePlayback();
            return card.view;
        }

        private View layoutButton(boolean forGrid) {
            String label = forGrid ? "Grid view" : "List view";
            FrameLayout button = new FrameLayout(themeContext);
            boolean current = grid == forGrid;
            if (current) {
                GlassUi.tappable(button, 12, true);
            } else {
                button.setBackground(new RippleDrawable(ColorStateList.valueOf(0x26FFFFFF), null,
                        roundedShape(themeContext, Color.WHITE, 12)));
            }
            button.setSelected(current);
            button.setFocusable(true);
            button.setContentDescription(label);
            int iconSize = GlassUi.dp(themeContext, 19);
            button.addView(GlassUi.icon(themeContext, forGrid ? "grid" : "list", current ? SiteTheme.of(themeContext).primaryInk() : GlassUi.WHITE),
                    new FrameLayout.LayoutParams(iconSize, iconSize, Gravity.CENTER));
            button.setOnClickListener(view -> {
                if (grid == forGrid) return;
                grid = forGrid;
                library.setPosterGrid(grid);
                showSaved();
            });
            return button;
        }

        private void reveal(DownloadSwipeRow row) {
            if (revealedRow != null && revealedRow != row) revealedRow.closeIfRevealed();
            revealedRow = row;
        }
    }

    private void section(LinearLayout list, String name) {
        TextView label = GlassUi.label(themeContext, name, 17, GlassUi.WHITE, true);
        if (Build.VERSION.SDK_INT >= 28) label.setAccessibilityHeading(true);
        list.addView(label);
        GlassUi.gap(list, 11);
    }

    private LinearLayout card(LinearLayout list) {
        LinearLayout card = card();
        list.addView(card, itemSpacing());
        return card;
    }

    private LinearLayout card() {
        LinearLayout card = GlassUi.column(themeContext);
        card.setPadding(GlassUi.dp(themeContext, 12), GlassUi.dp(themeContext, 10),
                GlassUi.dp(themeContext, 12), GlassUi.dp(themeContext, 10));
        card.setBackground(GlassBackdrop.card(themeContext, 16));
        return card;
    }

    private LinearLayout.LayoutParams itemSpacing() {
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, -2);
        params.bottomMargin = GlassUi.dp(themeContext, 10);
        return params;
    }

    private String fileDetails(DownloadLibrary.Entry entry) {
        String format = entry.media == null ? "" : " · " + entry.media.extension.toUpperCase(Locale.ROOT);
        return size(entry.size) + format + (entry.playable() || entry.durationMs >= 0
                ? " · " + runtime(entry) : "");
    }

    private String runtime(DownloadLibrary.Entry entry) {
        if (entry.movie == null || entry.movie.durationMs <= 0) return DownloadLibrary.duration(entry.durationMs);
        long minutes = entry.movie.durationMs / 60000;
        return (minutes >= 60 ? minutes / 60 + "h " : "") + minutes % 60 + "m";
    }

    private LinearLayout mediaHeader(DownloadLibrary.Entry entry, TextView detail, int lines) {
        LinearLayout row = GlassUi.row(themeContext);
        if (entry.cover != null) {
            ImageView cover = new ImageView(themeContext);
            cover.setImageBitmap(entry.cover);
            cover.setScaleType(ImageView.ScaleType.CENTER_CROP);
            cover.setBackground(GlassUi.surface(themeContext, 9, false));
            cover.setClipToOutline(true);
            cover.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
            LinearLayout.LayoutParams poster = new LinearLayout.LayoutParams(GlassUi.dp(themeContext, 54), GlassUi.dp(themeContext, 81));
            poster.setMarginEnd(GlassUi.dp(themeContext, 10));
            row.addView(cover, poster);
        }
        LinearLayout words = GlassUi.column(themeContext);
        words.addView(GlassUi.label(themeContext, entry.title, 16, GlassUi.WHITE, true));
        GlassUi.gap(words, 5);
        LinearLayout facts = GlassUi.row(themeContext);
        facts.addView(detail, new LinearLayout.LayoutParams(0, -2, 1));
        if (!entry.quality().isEmpty()) {
            LinearLayout.LayoutParams quality = new LinearLayout.LayoutParams(-2, -2);
            quality.leftMargin = GlassUi.dp(themeContext, 7);
            facts.addView(qualityBadge(entry), quality);
        }
        words.addView(facts);
        addSynopsis(words, entry, lines);
        row.addView(words, new LinearLayout.LayoutParams(0, -2, 1));
        return row;
    }

    private void addSynopsis(LinearLayout words, DownloadLibrary.Entry entry, int lines) {
        if (entry.movie == null || entry.movie.summary.isEmpty()) return;
        GlassUi.gap(words, 5);
        TextView synopsis = GlassUi.label(themeContext, entry.movie.summary, 13, GlassUi.MUTED, false);
        synopsis.setLineSpacing(GlassUi.dp(themeContext, 2), 1);
        if (lines > 0) {
            synopsis.setMaxLines(lines);
            synopsis.setEllipsize(TextUtils.TruncateAt.END);
        }
        words.addView(synopsis);
    }

    private TextView qualityBadge(DownloadLibrary.Entry entry) {
        TextView badge = GlassUi.label(themeContext, entry.quality(), 10, GlassUi.WHITE, true);
        badge.setBackground(GlassUi.surface(themeContext, 5, false));
        badge.setPadding(GlassUi.dp(themeContext, 5), GlassUi.dp(themeContext, 3),
                GlassUi.dp(themeContext, 5), GlassUi.dp(themeContext, 3));
        badge.setContentDescription(entry.quality() + ", " + entry.width + " by " + entry.height);
        return badge;
    }

    private int posterColumns() {
        int width = activity.getResources().getConfiguration().screenWidthDp;
        return Math.max(2, Math.min(5, (width - 32) / 135));
    }

    private final class SavedDownloadCard {
        final DownloadLibrary.Entry entry;
        final View view;
        final LinearLayout card;
        final TextView left = GlassUi.label(themeContext, "", 13, GlassUi.WHITE, false);
        final ProgressBar watched = downloadProgress(themeContext, 0xA0000000);
        long lastPosition = Long.MIN_VALUE;
        long lastDuration = Long.MIN_VALUE;

        final DownloadShelf.Group group;
        final boolean grid;
        final FrameLayout art;
        final ImageView imageView = new ImageView(themeContext);
        boolean near, loaded;
        volatile int request;

        SavedDownloadCard(DownloadShelf.Group group, boolean grid, Consumer<DownloadSwipeRow> reveal) {
            this.group = group;
            this.grid = grid;
            entry = group.representative();
            card = grid ? GlassUi.column(themeContext) : GlassUi.row(themeContext);
            art = artwork(grid);
            LinearLayout words = GlassUi.column(themeContext);
            TextView title = GlassUi.label(themeContext, group.title(), grid ? 15 : 16, GlassUi.WHITE, true);
            title.setMaxLines(2);
            title.setEllipsize(TextUtils.TruncateAt.END);
            words.addView(title);
            GlassUi.gap(words, 4);
            words.addView(GlassUi.label(themeContext, group.series() ? group.summary() : fileDetails(entry), 12, GlassUi.MUTED, false));
            left.setPadding(0, GlassUi.dp(themeContext, 5), 0, 0);
            words.addView(left);

            if (grid) {
                card.setClipChildren(false);
                art.setElevation(GlassUi.dp(themeContext, 8));
                card.addView(art, new LinearLayout.LayoutParams(-1, -2));
                View shadow = new View(themeContext);
                shadow.setBackground(new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                        new int[]{0x54000000, Color.TRANSPARENT}));
                LinearLayout.LayoutParams shadowSize = new LinearLayout.LayoutParams(-1, GlassUi.dp(themeContext, 10));
                shadowSize.setMarginStart(GlassUi.dp(themeContext, 10));
                shadowSize.setMarginEnd(GlassUi.dp(themeContext, 10));
                card.addView(shadow, shadowSize);
                card.addView(words, new LinearLayout.LayoutParams(-1, -2));
                card.setForeground(new RippleDrawable(ColorStateList.valueOf(0x28FFFFFF), null,
                        roundedShape(themeContext, Color.WHITE, 14)));
                view = card;
                card.setOnClickListener(clicked -> openCard());
            } else {
                int inset = GlassUi.dp(themeContext, 10);
                card.setPaddingRelative(0, inset, inset, inset);
                card.addView(art, new LinearLayout.LayoutParams(GlassUi.dp(themeContext, 86), GlassUi.dp(themeContext, 106)));
                LinearLayout.LayoutParams textSize = new LinearLayout.LayoutParams(0, -2, 1);
                textSize.setMarginStart(GlassUi.dp(themeContext, 12));
                textSize.setMarginEnd(GlassUi.dp(themeContext, 6));
                addSynopsis(words, entry, 2);
                card.addView(words, textSize);
                card.addView(GlassUi.icon(themeContext, "chevron", GlassUi.MUTED),
                        new LinearLayout.LayoutParams(GlassUi.dp(themeContext, 16), GlassUi.dp(themeContext, 16)));
                if (group.series()) {
                    view = card;
                    card.setOnClickListener(v -> openCard());
                } else {
                    DownloadSwipeRow swipe = new DownloadSwipeRow(themeContext, card, () -> requestRemoval(entry), reveal);
                    view = swipe;
                    card.setOnClickListener(v -> { if (!swipe.closeIfRevealed()) openCard(); });
                }
            }
            display(entry);
            card.setFocusable(true);
            if (group.series()) return;
            card.setOnLongClickListener(clicked -> {
                requestRemoval(entry);
                return true;
            });
        }

        private FrameLayout artwork(boolean grid) {
            FrameLayout art = new FrameLayout(themeContext) {
                @Override protected void onMeasure(int width, int height) {
                    if (grid) height = MeasureSpec.makeMeasureSpec(MeasureSpec.getSize(width) * 3 / 2,
                            MeasureSpec.EXACTLY);
                    super.onMeasure(width, height);
                }
            };
            if (grid) {
                art.setBackground(GlassUi.surface(themeContext, 15, false));
                art.setClipToOutline(true);
            }
            imageView.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
            art.addView(imageView, new FrameLayout.LayoutParams(-1, -1, Gravity.CENTER));
            if (!group.series() && !entry.quality().isEmpty()) {
                FrameLayout.LayoutParams badge = new FrameLayout.LayoutParams(-2, -2, Gravity.TOP | Gravity.END);
                if (!grid) {
                    badge.gravity = Gravity.TOP | Gravity.START;
                    badge.setMarginStart(GlassUi.dp(themeContext, 12));
                }
                badge.topMargin = GlassUi.dp(themeContext, 6);
                badge.setMarginEnd(GlassUi.dp(themeContext, 6));
                art.addView(qualityBadge(entry), badge);
            }
            watched.setMax(1000);
            watched.setVisibility(View.GONE);
            FrameLayout.LayoutParams progressSize = new FrameLayout.LayoutParams(-1,
                    GlassUi.dp(themeContext, 4), Gravity.BOTTOM);
            int edge = GlassUi.dp(themeContext, 6);
            progressSize.setMargins(edge, 0, edge, edge);
            if (!grid) progressSize.setMarginStart(GlassUi.dp(themeContext, 12));
            art.addView(watched, progressSize);
            return art;
        }

        void openCard() {
            if (group.series()) showEpisodes(group);
            else if (entry.movie == null) chooseFile(entry);
            else openDetails(entry);
        }

        void inRange(boolean visible) {
            if (near == visible) return;
            near = visible;
            if (visible) retryArtwork();
            else {
                request++;
                if (loaded) display(entry);
                loaded = false;
            }
        }

        void retryArtwork() {
            if (!near || entry.movie == null) return;
            int ticket = ++request;
            libraryWorker.execute(() -> {
                if (ticket != request) return;
                DownloadLibrary.Entry result = library.cardArtwork(entry, grid);
                handler.post(() -> {
                    if (closed || ticket != request || !view.isAttachedToWindow()) return;
                    display(result);
                    loaded = true;
                    if (DownloadArtwork.needsRefresh(result, grid)) fetchCover(entry.id, entry.movie);
                });
            });
        }

        void display(DownloadLibrary.Entry value) {
            Bitmap image = value.cover;
            if (value.backdrop != null && (!grid || image == null || image.getWidth() >= image.getHeight())) {
                image = value.backdrop;
            }
            if (!grid) GlassUi.tappable(card, 18, image == null ? GlassBackdrop.card(themeContext, 18)
                    : new DownloadCardBackground(themeContext, image));
            if (image == null) {
                imageView.setImageResource(R.drawable.winking_logo);
                imageView.setAlpha(.45f);
                int mark = GlassUi.dp(themeContext, grid ? 42 : 28);
                imageView.setLayoutParams(new FrameLayout.LayoutParams(mark, mark, Gravity.CENTER));
            } else if (grid) {
                RoundedBitmapDrawable poster = RoundedBitmapDrawableFactory.create(themeContext.getResources(), image);
                poster.setCornerRadius(GlassUi.dp(themeContext, 15));
                poster.setFilterBitmap(true);
                imageView.setAlpha(1f);
                imageView.setImageDrawable(poster);
                imageView.setScaleType(ImageView.ScaleType.FIT_CENTER);
                imageView.setLayoutParams(new FrameLayout.LayoutParams(-1, -1));
            } else imageView.setImageDrawable(null);
        }

        void updatePlayback() {
            if (group.series()) {
                if (lastPosition == 0) return;
                lastPosition = 0;
                left.setText(size(group.bytes));
                card.setContentDescription(group.title() + ", " + group.summary() + ", " + size(group.bytes));
                return;
            }
            long position = entry.uri == null ? 0 : progress.position(entry.id, entry.uri);
            long fallback = entry.fileDurationMs > 0 ? entry.fileDurationMs : entry.durationMs;
            long duration = position > 0 ? progress.duration(entry.id, entry.uri, fallback) : 0;
            if (lastPosition == position && lastDuration == duration) return;
            lastPosition = position;
            lastDuration = duration;
            String status = playbackStatus(position, duration);
            left.setText(status);
            left.setVisibility(status.isEmpty() ? View.GONE : View.VISIBLE);
            int value = position > 0 && duration > position
                    ? Math.max(1, Math.min(999, (int) Math.round(1000.0 * position / duration))) : 0;
            watched.setProgress(value);
            watched.setVisibility(value > 0 ? View.VISIBLE : View.GONE);
            String quality = entry.quality().isEmpty() ? "" : ", " + entry.quality();
            card.setContentDescription(group.title() + ", " + fileDetails(entry) + quality
                    + (status.isEmpty() ? "" : ", " + status));
        }
    }

    static String playbackStatus(long position, long duration) {
        if (position <= 0) return "";
        if (duration <= position) return "Resume from " + DownloadLibrary.duration(position);
        long remaining = duration - position;
        if (remaining < 60000) return "Less than 1m left";
        long minutes = remaining / 60000;
        long hours = minutes / 60;
        return (hours > 0 ? hours + "h " : "") + minutes % 60 + "m left";
    }

    static ProgressBar downloadProgress(Context context, int track) {
        ProgressBar bar = new ProgressBar(context, null, android.R.attr.progressBarStyleHorizontal);
        int accent = SiteTheme.of(context).highlight(GlassUi.WHITE);
        LayerDrawable layers = new LayerDrawable(new Drawable[]{
                roundedShape(context, track, 4),
                new ClipDrawable(roundedShape(context, accent, 4), Gravity.START, ClipDrawable.HORIZONTAL)
        });
        layers.setId(0, android.R.id.background);
        layers.setId(1, android.R.id.progress);
        bar.setProgressBackgroundTintList(null);
        bar.setProgressDrawable(layers);
        bar.setProgressTintList(ColorStateList.valueOf(accent));
        bar.setIndeterminateTintList(ColorStateList.valueOf(accent));
        bar.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        return bar;
    }

    private static GradientDrawable roundedShape(Context context, int color, int radius) {
        GradientDrawable shape = new GradientDrawable();
        shape.setColor(color);
        shape.setCornerRadius(GlassUi.dp(context, radius));
        return shape;
    }

    private final class TransferRow {
        final DownloadLibrary.Entry entry;
        final TextView details = GlassUi.label(themeContext, "", 13, GlassUi.MUTED, false);
        final ProgressBar bar;
        long bytes = Long.MIN_VALUE;
        long total = Long.MIN_VALUE;

        TransferRow(LinearLayout list, DownloadLibrary.Entry entry) {
            this.entry = entry;
            if (log.enabled() && !Objects.equals(loggedStates.put(entry.id, entry.status), entry.status)) {
                log.record(entry.failed() ? "ERROR" : "INFO", "download-state",
                        "id " + entry.id + " · status " + entry.status + " · reason " + entry.reason);
            }
            LinearLayout card = card(list);
            card.addView(mediaHeader(entry, details, 3), new LinearLayout.LayoutParams(-1, -2));
            bar = entry.failed() ? null : downloadProgress(themeContext, 0x36FFFFFF);
            if (bar != null) {
                GlassUi.gap(card, 8);
                card.addView(bar, new LinearLayout.LayoutParams(-1, GlassUi.dp(themeContext, 5)));
            }
            updateProgress(entry);
            GlassUi.gap(card, 8);
            if (entry.id < 0 && entry.reason == ManagedDownloads.CANCELLING) return;
            String page = entry.movie == null ? null : entry.movie.pageUrl();
            if (entry.id < 0 && (entry.status == DownloadManager.STATUS_RUNNING || entry.status == DownloadManager.STATUS_PENDING)) {
                transferAction(card, "pause", "Pause download", () -> managed.pause(entry.id));
            } else if (entry.id < 0 && entry.status == DownloadManager.STATUS_PAUSED) {
                transferAction(card, "play", "Resume download", () -> resume(entry.id, false));
            } else if (entry.failed() && DownloadTransfer.expiredLink(entry.reason) && page != null) {
                transferAction(card, "external", "Get a fresh link", () -> {
                    relinkId = entry.id;
                    openDownloadPage(page);
                });
            } else if (entry.failed() && entry.reason != DownloadManager.ERROR_INSUFFICIENT_SPACE) {
                transferAction(card, "reload", "Restart download", () -> retry(entry, page));
            }
            card.addView(GlassUi.pillAction(themeContext, "close", entry.failed() && entry.id > 0 ? "Remove from list" : "Cancel download",
                    false, () -> {
                        if (entry.failed() && entry.id > 0) library.hideFailure(entry.id);
                        else confirmCancel(entry);
                    }), new LinearLayout.LayoutParams(-1, -2));
        }

        void updateProgress(DownloadLibrary.Entry snapshot) {
            if (bytes == snapshot.bytes && total == snapshot.size) return;
            boolean animate = bytes != Long.MIN_VALUE && ValueAnimator.areAnimatorsEnabled();
            bytes = snapshot.bytes;
            total = snapshot.size;
            int percent = DownloadPolicy.percent(bytes, total);
            String progress = size(bytes) + (total > 0 ? " / " + size(total) : "");
            if (percent >= 0 && !entry.failed()) progress += " · " + percent + "%";
            String duration = entry.durationMs > 0 ? runtime(entry) + "\n" : "";
            String state = DownloadTransfer.status(entry.status, entry.reason);
            String description = duration + state + " · " + progress;
            if (!TextUtils.equals(details.getText(), description)) details.setText(description);
            if (bar != null) {
                bar.setIndeterminate(percent < 0);
                bar.setProgress(Math.max(0, percent), animate);
            }
        }
    }

    private void transferAction(LinearLayout card, String icon, String label, Runnable action) {
        card.addView(GlassUi.pillAction(themeContext, icon, label, true, action), new LinearLayout.LayoutParams(-1, -2));
        GlassUi.gap(card, 8);
    }

    private void resume(long id, boolean restart) {
        if (showCooldown(managed.cooldown(id))) return;
        if (managed.resume(id, restart)) DownloadService.refresh(activity);
        else Toast.makeText(activity, "The transfer is still stopping. Try again in a moment.", Toast.LENGTH_SHORT).show();
    }

    private void retry(DownloadLibrary.Entry entry, String page) {
        if (entry.id < 0) {
            showPrompt("Restart download?", entry.title, "This transfer will start from the beginning.",
                    "reload", "Restart download", () -> resume(entry.id, true), "Keep partial");
            return;
        }
        String url = library.failedAddress(entry.id);
        if (url == null) {
            if (page != null) openDownloadPage(page);
            return;
        }
        showPrompt("Restart download?", entry.title, "This transfer will start from the beginning.",
                "reload", "Restart download", () -> permission(() -> {
                    if (library.failedAddress(entry.id) == null) return;
                    enqueue(url, DownloadPolicy.filename(entry.filename), userAgent.get(), entry.mime,
                            DownloadProbe.CINEJOY_ORIGIN, entry.movie, entry.id);
                }), "Keep in list");
    }

    private void openDownloadPage(String page) {
        if (dialog != null) dialog.dismiss();
        openPage.accept(page);
    }

    private void confirmCancel(DownloadLibrary.Entry entry) {
        if (cancelDialog != null && cancelDialog.isShowing()) return;
        Dialog prompt = GlassUi.sheet(themeContext, "Cancel this download?", entry.title);
        cancelDialog = prompt;
        LinearLayout content = GlassUi.content(prompt);
        content.addView(GlassUi.pillAction(themeContext, "download", "Keep downloading", true, prompt::dismiss),
                new LinearLayout.LayoutParams(-1, -2));
        GlassUi.gap(content, 10);
        content.addView(GlassUi.pillAction(themeContext, "close", "Cancel download", false, () -> {
            prompt.dismiss();
            if (entry.id < 0) {
                managed.cancel(entry.id);
                library.removeMovie(entry.id);
                return;
            }
            try (android.database.Cursor transfer = manager.query(new DownloadManager.Query().setFilterById(entry.id))) {
                if (transfer == null || !transfer.moveToFirst()) return;
                int status = transfer.getInt(transfer.getColumnIndexOrThrow(DownloadManager.COLUMN_STATUS));
                if (status != DownloadManager.STATUS_SUCCESSFUL && manager.remove(entry.id) > 0) library.removeMovie(entry.id);
            }
        }), new LinearLayout.LayoutParams(-1, -2));
        prompt.show();
    }

    private void requestRemoval(DownloadLibrary.Entry entry) {
        if (closed || deleteDialog != null && deleteDialog.isShowing()) return;
        Dialog origin = dialog;
        libraryWorker.execute(() -> {
            boolean canDelete = library.canDelete(entry);
            handler.post(() -> {
                if (dialog == origin) confirmRemoval(entry, canDelete);
            });
        });
    }

    private void confirmRemoval(DownloadLibrary.Entry entry, boolean deleteFile) {
        if (closed || deleteDialog != null && deleteDialog.isShowing()) return;
        String title = deleteFile ? "Delete this download?" : "Remove from Downloads?";
        String warning = deleteFile
                ? "This permanently deletes the file from your device."
                : "CineJoy has read-only access. This removes the entry from Downloads and keeps the file.";
        Dialog prompt = GlassUi.sheet(themeContext, title, entry.title);
        deleteDialog = prompt;
        LinearLayout content = GlassUi.content(prompt);
        content.addView(GlassUi.label(themeContext, warning, 14, GlassUi.MUTED, false));
        GlassUi.gap(content, 18);
        content.addView(GlassUi.pillAction(themeContext, "close", "Keep file", true, prompt::dismiss),
                new LinearLayout.LayoutParams(-1, -2));
        GlassUi.gap(content, 10);
        content.addView(GlassUi.pillAction(themeContext, "trash", deleteFile ? "Delete file" : "Remove entry", false, () -> {
            prompt.dismiss();
            libraryWorker.execute(() -> {
                boolean removed = library.removeSaved(entry, deleteFile);
                handler.post(() -> {
                    if (closed) return;
                    if (removed) requestedCovers.remove(entry.id);
                    if (libraryPage != null) libraryPage.refresh.run();
                    String message = removed
                            ? (deleteFile ? "Download deleted." : "Entry removed.")
                            : "CineJoy couldn’t remove this file.";
                    Toast.makeText(activity, message, Toast.LENGTH_SHORT).show();
                });
            });
        }), new LinearLayout.LayoutParams(-1, -2));
        prompt.show();
    }

    private void showEpisodes(DownloadShelf.Group group) {
        Dialog sheet = GlassUi.sheet(themeContext, group.title(), group.summary() + " · " + size(group.bytes));
        episodeSheet = sheet;
        sheet.setOnDismissListener(d -> episodeSheet = null);
        LinearLayout content = GlassUi.content(sheet);
        int season = -1;
        for (DownloadShelf.Part part : group.parts) {
            if (part.season != season) {
                season = part.season;
                section(content, season == 0 ? "Specials" : "Season " + season);
            }
            DownloadLibrary.Entry file = part.file;
            long position = progress.position(file.id, file.uri);
            LinearLayout row = card(content);
            GlassUi.tappable(row, 16, GlassBackdrop.card(themeContext, 16));
            row.addView(GlassUi.label(themeContext, "Episode " + part.episode + "   ·   " + part.code,
                    15, GlassUi.WHITE, true));
            GlassUi.gap(row, 5);
            row.addView(GlassUi.label(themeContext, fileDetails(file), 13, GlassUi.MUTED, false));
            if (position > 0) {
                GlassUi.gap(row, 5);
                row.addView(GlassUi.label(themeContext, playbackStatus(position, file.fileDurationMs),
                        13, GlassUi.WHITE, false));
            }
            row.setOnClickListener(v -> { sheet.dismiss(); openDetails(file); });
        }
        sheet.show();
    }

    private void openDetails(DownloadLibrary.Entry file) {
        Dialog owner = dialog;
        libraryWorker.execute(() -> {
            DownloadLibrary.Entry result = library.withArtwork(file);
            handler.post(() -> {
                if (!closed && owner != null && owner == dialog && owner.isShowing()) chooseFile(result);
            });
        });
    }

    private void chooseFile(DownloadLibrary.Entry entry) {
        boolean hasDetails = entry.movie != null && (entry.cover != null || entry.backdrop != null || !entry.movie.summary.isEmpty());
        boolean generic = entry.filename.toLowerCase(Locale.ROOT).matches(".*\\.(bin|dat|download)$");
        boolean canTryPlayback = entry.playable() || generic || hasDetails;
        if (!canTryPlayback) {
            InternalPlayerActivity.openExternal(activity, entry.uri, entry.title, entry.mime);
            return;
        }
        if (playbackChoice != null) playbackChoice.dismiss();
        long position = progress.position(entry.id, entry.uri);
        DownloadDetails details = new DownloadDetails(themeContext, entry, position,
                () -> playSaved(entry, false), () -> playSaved(entry, true), () -> {
                    playbackChoice.dismiss();
                    InternalPlayerActivity.openExternal(activity, entry.uri, entry.title, entry.mime);
                }, () -> fileOptions(entry));
        Dialog choice = details.dialog;
        playbackChoice = choice;
        choice.setOnDismissListener(d -> { if (playbackChoice == choice) playbackChoice = null; });
        DownloadMetadata local = catalog.cached(entry.movie);
        if (local != null && pageMovie != null) local = DownloadMetadata.enrich(local, pageMovie);
        DownloadMetadata current = local;
        details.update(current);
        choice.show();
        if (!offline && DownloadCatalog.missing(current)) {
            coverWorker.execute(() -> {
                try {
                    DownloadMetadata updated = catalog.refresh(current);
                    if (updated == current) return;
                    handler.post(() -> {
                        if (!closed && playbackChoice == choice && choice.isShowing()) details.update(updated);
                    });
                } catch (IOException | RuntimeException unavailable) {
                    log.record("WARN", "download-details", "Using saved details · " + unavailable.getClass().getSimpleName());
                }
            });
        }
    }

    private void playSaved(DownloadLibrary.Entry entry, boolean restart) {
        playbackChoice.dismiss();
        InternalPlayerActivity.open(activity, entry, restart);
    }

    private void fileOptions(DownloadLibrary.Entry entry) {
        playbackChoice.dismiss();
        Dialog choice = GlassUi.sheet(themeContext, "File options", entry.title);
        playbackChoice = choice;
        choice.setOnDismissListener(d -> { if (playbackChoice == choice) playbackChoice = null; });
        LinearLayout content = GlassUi.content(choice);
        GlassUi.gap(content, 10);
        content.addView(GlassUi.pillAction(themeContext, "sliders", "Rename download", false, () -> {
            choice.dismiss();
            rename(entry);
        }), new LinearLayout.LayoutParams(-1, -2));
        if (!offline && entry.id != 0 && (entry.movie == null || !entry.movie.hasDetails())) {
            DownloadMetadata pageDetails = pageMovie;
            GlassUi.gap(content, 10);
            content.addView(GlassUi.pillAction(themeContext, "info", "Use CineJoy details", false, () -> {
                choice.dismiss();
                attachMovie(entry, pageDetails);
            }), new LinearLayout.LayoutParams(-1, -2));
        }
        GlassUi.gap(content, 10);
        content.addView(GlassUi.pillAction(themeContext, "trash", "Delete or remove download", false, () -> {
            choice.dismiss();
            requestRemoval(entry);
        }), new LinearLayout.LayoutParams(-1, -2));
        choice.show();
    }

    private void attachMovie(DownloadLibrary.Entry entry, DownloadMetadata movie) {
        if (movie == null) {
            showPrompt("Use CineJoy details", entry.title,
                    "Open the movie’s page in CineJoy. Open Downloads from its gear menu, select this file and choose Use CineJoy details.",
                    "", "", null, "Close");
            return;
        }
        showPrompt("Use CineJoy details?", movie.title,
                "Apply this movie’s title and details to " + entry.title + ".",
                "check", "Use CineJoy details", () -> libraryWorker.execute(() -> {
                    boolean attached = library.attachMovie(entry, movie);
                    handler.post(() -> {
                        if (closed) return;
                        if (attached) fetchCover(entry.id, movie);
                        Toast.makeText(activity, attached ? "CineJoy details saved." : "This download is no longer available.",
                                Toast.LENGTH_SHORT).show();
                    });
                }), "Cancel");
    }

    private void rename(DownloadLibrary.Entry entry) {
        Dialog form = GlassUi.sheet(themeContext, "Rename download", null);
        playbackChoice = form;
        LinearLayout content = GlassUi.content(form);
        EditText title = new EditText(themeContext);
        title.setSingleLine();
        title.setTextColor(GlassUi.WHITE);
        title.setHintTextColor(GlassUi.MUTED);
        title.setHint("Movie or episode title");
        title.setContentDescription("New download title");
        title.setFilters(new android.text.InputFilter[]{new android.text.InputFilter.LengthFilter(180)});
        title.setText(entry.movie == null ? DownloadMedia.stem(entry.title) : entry.title);
        int pad = GlassUi.dp(themeContext, 14);
        title.setPadding(pad, pad, pad, pad);
        title.setBackground(GlassUi.surface(themeContext, 16, false));
        content.addView(title, new LinearLayout.LayoutParams(-1, -2));
        GlassUi.gap(content, 12);
        content.addView(GlassUi.pillAction(themeContext, "check", "Save title", true, () -> {
            String value = title.getText().toString().trim();
            if (value.isEmpty()) {
                title.setError("Enter a title");
                return;
            }
            form.dismiss();
            libraryWorker.execute(() -> library.rename(entry, value));
        }), new LinearLayout.LayoutParams(-1, -2));
        form.show();
        title.requestFocus();
        form.getWindow().setSoftInputMode(android.view.WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE
                | android.view.WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_VISIBLE);
        title.selectAll();
    }

    static String size(long bytes) {
        if (bytes < 0) return "Unknown size";
        if (bytes < 1024) return bytes + " B";
        if (bytes < 1048576) return String.format(Locale.US, "%.1f KB", bytes / 1024.0);
        if (bytes < 1073741824L) return String.format(Locale.US, "%.1f MB", bytes / 1048576.0);
        return String.format(Locale.US, "%.2f GB", bytes / 1073741824.0);
    }
    void close(){closed=true;handler.removeCallbacksAndMessages(null);worker.shutdownNow();libraryWorker.shutdownNow();coverWorker.shutdownNow();artwork.dispatcher().cancelAll();artwork.connectionPool().evictAll();if(cancelDialog!=null)cancelDialog.dismiss();if(deleteDialog!=null)deleteDialog.dismiss();if(linkDialog!=null)linkDialog.dismiss();if(filesMenu!=null)filesMenu.dismiss();if(episodeSheet!=null)episodeSheet.dismiss();if(sortSheet!=null)sortSheet.dismiss();if(playbackChoice!=null)playbackChoice.dismiss();library.trimArtwork();if(dialog!=null)dialog.dismiss();for(Dialog p:new ArrayList<>(providers))p.dismiss();}
}
