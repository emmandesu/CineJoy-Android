package pk.cinejoy.app;

import android.Manifest;
import android.app.*;
import android.content.*;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.net.Uri;
import android.os.*;
import android.webkit.*;
import android.provider.Settings;
import android.view.Gravity;
import android.view.View;
import android.widget.*;
import java.io.File;
import java.io.IOException;
import java.net.ProtocolException;
import java.net.Proxy;
import java.net.UnknownHostException;
import java.util.*;
import java.util.concurrent.*;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.Response;
import okhttp3.ResponseBody;

/** Android owns durable transfers and progress notifications, including after the app closes. */
final class Downloads {
    private final Activity activity;
    private final DebugLog log;
    private final AppNetwork network;
    private final Map<Long,Integer> loggedStates=new HashMap<>();
    private final DownloadManager manager;
    private final DownloadLibrary library;
    private final OkHttpClient artwork;
    private final Set<Long> requestedCovers = new HashSet<>();
    private final Handler handler=new Handler(Looper.getMainLooper());
    private final ExecutorService worker=Executors.newSingleThreadExecutor();
    private final ExecutorService libraryWorker=Executors.newSingleThreadExecutor();
    private Dialog dialog;
    private Dialog playbackChoice;
    private Dialog linkDialog;
    private Dialog cancelDialog;
    private final List<Dialog> providers=new ArrayList<>();
    private Runnable permissionAction;
    private boolean closed, probing;
    private String previousUrl="";
    private long previousTime;
    String lastIssue="None";
    Downloads(Activity activity, DebugLog log, AppNetwork network) {
        this.activity = activity;
        this.log = log;
        this.network = network;
        manager = (DownloadManager) activity.getSystemService(Context.DOWNLOAD_SERVICE);
        library = new DownloadLibrary(activity.getApplicationContext(), manager);
        artwork = new OkHttpClient.Builder().dns(network.dns()).proxy(Proxy.NO_PROXY)
                .followRedirects(false).followSslRedirects(false).callTimeout(10, TimeUnit.SECONDS).build();
    }

    void offer(String url, String suggested, String agent, String pageUrl, DownloadMetadata movie) {
        if (closed) return;
        if (!NavigationPolicy.https(url)) {
            unsupportedDownload();
            return;
        }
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
            try (DownloadProbe probe = new DownloadProbe(resolver)) {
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
        String name = movie != null ? movie.filename(url, suggested, disposition, mime)
                : DownloadPolicy.filename(suggested == null || suggested.isEmpty()
                ? URLUtil.guessFileName(url, disposition, mime) : suggested);
        lastIssue = "None";
        showPrompt("Download file?", name,
                Uri.parse(url).getHost() + " · " + (bytes >= 0 ? size(bytes) : "Size available when the transfer starts")
                        + "\n\nSaves to Downloads/CineJoy.",
                "download", "Download", () -> permission(() -> enqueue(url, name, agent, mime, referer, movie)), "Cancel");
    }

    private void linkError(String url, String referer, String message, boolean allowProvider, DownloadMetadata movie) {
        lastIssue = message;
        showPrompt("Download link could not be opened", null, message, "external", "Open provider",
                allowProvider ? () -> provider(url, referer, movie) : null, "Close");
    }

    private void showPrompt(String title, String subtitle, String detail, String icon,
                            String action, Runnable run, String secondary) {
        if (closed || linkDialog != null && linkDialog.isShowing()) return;
        Dialog prompt = GlassUi.sheet(activity, title, subtitle);
        LinearLayout content = GlassUi.content(prompt);
        content.addView(GlassUi.label(activity, detail, 14, GlassUi.MUTED, false));
        GlassUi.gap(content, 18);
        if (run != null) {
            content.addView(GlassUi.pillAction(activity, icon, action, true, () -> {
                prompt.dismiss();
                run.run();
            }), new LinearLayout.LayoutParams(-1, -2));
            GlassUi.gap(content, 8);
        }
        content.addView(GlassUi.pillAction(activity, "close", secondary, run == null, prompt::dismiss),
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
        Intent pick=new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*").addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        try{activity.startActivityForResult(pick,72);}catch(ActivityNotFoundException e){Toast.makeText(activity,"No system file picker is available. Open your Files app instead.",Toast.LENGTH_LONG).show();}
    }
    void activityResult(int request,int result,Intent data){
        if(request!=72||result!=Activity.RESULT_OK||data==null||data.getData()==null)return;
        Uri uri=data.getData();if(!"content".equals(uri.getScheme())){Toast.makeText(activity,"Choose a file from the Android file picker.",Toast.LENGTH_LONG).show();return;}
        boolean persisted;
        try{
            activity.getContentResolver().takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION);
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
        try{
            DownloadManager.Request r=new DownloadManager.Request(Uri.parse(url));
            r.setTitle(name).setDescription("CineJoy · "+Uri.parse(url).getHost()).setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED);
            String folder = "CineJoy/";
            // Keep the catalog title as the basename. Disambiguate repeated downloads.
            r.setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS,
                    folder + (movie != null && !destinationTaken(folder + name) ? "" : System.currentTimeMillis() + "-") + name);
            if(mime!=null)r.setMimeType(mime.split(";")[0]);
            if(agent!=null)r.addRequestHeader("User-Agent",agent);
            r.addRequestHeader("Referer",referer);
            // Never copy login cookies or authorization headers to a third-party redirect chain.
            long id = manager.enqueue(r);
            if (movie != null) {
                library.rememberMovie(id, movie);
                fetchCover(id, movie);
            }
            log.record("INFO","download","Download Manager transfer enqueued · id "+id);
            Toast.makeText(activity,"Download started. See notifications or the gear menu → Downloads.",Toast.LENGTH_LONG).show();
        } catch (RuntimeException e) {
            lastIssue = "Download enqueue: " + e.getClass().getSimpleName();
            log.record("ERROR", "download", lastIssue);
            showPrompt("Download could not start", null, "Check your available storage and Android Download Manager.",
                    "", "", null, "Close");
        }
    }

    private boolean destinationTaken(String name) {
        File target = new File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), name);
        if (target.exists()) return true;
        String uri = Uri.fromFile(target).toString();
        try (android.database.Cursor records = manager.query(new DownloadManager.Query())) {
            if (records == null) return false;
            int localUri = records.getColumnIndex(DownloadManager.COLUMN_LOCAL_URI);
            while (localUri >= 0 && records.moveToNext()) {
                if (uri.equals(records.getString(localUri))) return true;
            }
            return false;
        }
    }

    private void fetchCover(long id, DownloadMetadata movie) {
        if (movie.poster.isEmpty() || !requestedCovers.add(id)) return;
        worker.execute(() -> {
            Request request = new Request.Builder().url("https://image.tmdb.org/t/p/w342" + movie.poster).build();
            try (Response response = artwork.newCall(request).execute()) {
                ResponseBody body = response.body();
                int limit = 512 * 1024;
                if (!response.isSuccessful() || body == null || body.contentLength() > limit
                        || body.contentType() == null || !"image".equals(body.contentType().type())
                        || body.source().request(limit + 1L)) return;
                byte[] data = body.source().readByteArray();
                BitmapFactory.Options options = new BitmapFactory.Options();
                options.inJustDecodeBounds = true;
                BitmapFactory.decodeByteArray(data, 0, data.length, options);
                if (options.outWidth < 1 || options.outHeight < 1
                        || options.outWidth > 8192 || options.outHeight > 8192) return;
                options.inSampleSize = 1;
                while (Math.max(options.outWidth, options.outHeight) / options.inSampleSize > 420) options.inSampleSize *= 2;
                options.inJustDecodeBounds = false;
                Bitmap cover = BitmapFactory.decodeByteArray(data, 0, data.length, options);
                if (cover != null) library.saveCover(id, cover);
            } catch (IOException | RuntimeException error) {
                log.record("WARN", "download-cover", "Poster unavailable · " + error.getClass().getSimpleName());
            }
        });
    }
    private void providerPrompt(String url, String referer, DownloadMetadata movie) {
        showPrompt("Open download provider", movie == null ? null : movie.title,
                "Choose the download button on the provider’s page.", "external", "Open provider",
                () -> provider(url, referer, movie), "Cancel");
    }

    @SuppressWarnings("SetJavaScriptEnabled")
    private void provider(String url, String referer, DownloadMetadata movie) {
        if (closed || !NavigationPolicy.https(url)) return;
        WebView web = new WebView(activity);
        web.setBackgroundColor(GlassUi.PAGE);
        WebSettings settings = web.getSettings();
        settings.setJavaScriptEnabled(true);
        settings.setDomStorageEnabled(true);
        settings.setAllowFileAccess(false);
        settings.setAllowContentAccess(false);
        settings.setMixedContentMode(WebSettings.MIXED_CONTENT_NEVER_ALLOW);
        settings.setSafeBrowsingEnabled(true);

        LinearLayout content = GlassUi.column(activity);
        content.setBackground(GlassUi.backdrop());
        Dialog page = GlassUi.fullPage(activity, content);
        content.addView(GlassUi.pageHeader(activity, "Download provider", "external", page::dismiss));

        LinearLayout toolbar = GlassUi.row(activity);
        int pad = GlassUi.dp(activity, 20);
        toolbar.setPadding(pad, 0, pad, GlassUi.dp(activity, 14));
        LinearLayout addressInfo = GlassUi.column(activity);
        TextView host = GlassUi.label(activity, Uri.parse(url).getHost(), 14, GlassUi.WHITE, true);
        addressInfo.addView(host);
        GlassUi.gap(addressInfo, 5);
        TextView dns = GlassUi.label(activity, network.status(), 12, GlassUi.MUTED, false);
        addressInfo.addView(dns);
        toolbar.addView(addressInfo, new LinearLayout.LayoutParams(0, -2, 1));
        toolbar.addView(GlassUi.iconButton(activity, "external", "Open in browser", () -> {
            String current = web.getUrl();
            try {
                activity.startActivity(new Intent(Intent.ACTION_VIEW,
                        Uri.parse(NavigationPolicy.https(current) ? current : url)));
            } catch (ActivityNotFoundException ignored) { }
        }), new LinearLayout.LayoutParams(GlassUi.dp(activity, 44), GlassUi.dp(activity, 44)));
        content.addView(toolbar);

        FrameLayout body = new FrameLayout(activity);
        content.addView(body, new LinearLayout.LayoutParams(-1, 0, 1));
        body.addView(web, new FrameLayout.LayoutParams(-1, -1));
        FrameLayout scrim = new FrameLayout(activity);
        scrim.setBackground(GlassUi.backdrop());
        scrim.setClickable(true);
        body.addView(scrim, new FrameLayout.LayoutParams(-1, -1));
        LinearLayout loading = GlassUi.column(activity);
        loading.setGravity(Gravity.CENTER_HORIZONTAL);
        loading.setPadding(pad, pad, pad, pad);
        loading.setBackground(GlassUi.surface(activity, 24, false));
        FrameLayout.LayoutParams center = new FrameLayout.LayoutParams(-1, -2, Gravity.CENTER);
        center.setMargins(pad, 0, pad, 0);
        scrim.addView(loading, center);
        WinkingLogoView logo = new WinkingLogoView(activity);
        logo.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        loading.addView(logo, new LinearLayout.LayoutParams(GlassUi.dp(activity, 90), GlassUi.dp(activity, 95)));
        GlassUi.gap(loading, 13);
        TextView status = GlassUi.label(activity, "Opening provider…", 16, GlassUi.WHITE, true);
        status.setGravity(Gravity.CENTER);
        status.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        loading.addView(status);
        GlassUi.gap(loading, 14);
        View retry = GlassUi.pillAction(activity, "reload", "Try again", true,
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
        web.setWebViewClient(new WebViewClient() {
            private boolean failed;

            @Override public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
                return !NavigationPolicy.https(request.getUrl().toString());
            }

            @Override public void onPageStarted(WebView view, String address, Bitmap icon) {
                failed = false;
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

            @Override public void onReceivedHttpError(WebView view, WebResourceRequest request, WebResourceResponse response) {
                if (!request.isForMainFrame()) return;
                failed = true;
                handler.removeCallbacks(slow);
                int code = response.getStatusCode();
                failure.accept(DownloadProbe.serverMessage(code));
                log.record("WARN", "download-provider", "HTTP " + code + " · "
                        + LogSanitizer.url(request.getUrl().toString()));
            }

            @Override public void onReceivedError(WebView view, WebResourceRequest request, WebResourceError error) {
                if (!request.isForMainFrame()) return;
                failed = true;
                handler.removeCallbacks(slow);
                failure.accept("The provider page could not load.");
                log.record("WARN", "download-provider", "WebView error " + error.getErrorCode());
            }
        });
        web.setDownloadListener((address, agent, disposition, mime, bytes) -> {
            if (closed || !page.isShowing()) return;
            String current = web.getUrl();
            if (!NavigationPolicy.https(address) || !fileResponse(address, disposition, mime)) {
                unsupportedDownload();
                return;
            }
            page.dismiss();
            fromWebView(address, agent, disposition, mime, bytes, current == null ? url : current, movie);
        });
        providers.add(page);
        page.setOnDismissListener(d -> {
            providers.remove(page);
            handler.removeCallbacks(slow);
            web.stopLoading();
            web.destroy();
        });
        page.show();
        network.apply(network.mode(), error -> {
            if (closed || !page.isShowing()) return;
            if (error != null) failure.accept(error);
            else {
                dns.setText(network.status());
                handler.postDelayed(slow, 20000);
                web.loadUrl(url, Collections.singletonMap("Referer", referer));
            }
        });
    }

    void show() { show(null); }

    void show(Runnable onClose) {
        if (closed || (dialog != null && dialog.isShowing())) return;
        LinearLayout page = GlassUi.column(activity);
        page.setBackground(GlassUi.backdrop());
        Dialog screen = GlassUi.fullPage(activity, page);
        dialog = screen;
        page.addView(GlassUi.pageHeader(activity, "Downloads", "download", screen::dismiss));
        ScrollView scroll = new ScrollView(activity);
        scroll.setVerticalScrollBarEnabled(false);
        scroll.setClipToPadding(false);
        page.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1));
        LinearLayout content = GlassUi.column(activity);
        int pad = GlassUi.dp(activity, 20);
        content.setPadding(pad, 0, pad, pad);
        scroll.addView(content);
        LinearLayout list = GlassUi.column(activity);
        list.addView(GlassUi.label(activity, "Loading downloads…", 14, GlassUi.MUTED, false));
        content.addView(list);
        GlassUi.gap(content, 12);
        LinearLayout files = card(content);
        section(files, "Files on this device");
        files.addView(GlassUi.pillAction(activity, "download", "Open downloaded file", false, this::browseFile),
                new LinearLayout.LayoutParams(-1, -2));
        GlassUi.gap(files, 10);
        files.addView(GlassUi.pillAction(activity, "external", "Open system downloads", false, () -> {
            screen.dismiss();
            try { activity.startActivity(new Intent(DownloadManager.ACTION_VIEW_DOWNLOADS)); }
            catch (ActivityNotFoundException ignored) { }
        }), new LinearLayout.LayoutParams(-1, -2));
        screen.setOnDismissListener(ignored -> {
            if (dialog == screen) dialog = null;
            if (onClose != null && !closed) onClose.run();
        });
        screen.show();
        refresh(screen, list, null);
    }

    private void refresh(Dialog sheet, LinearLayout list, List<DownloadLibrary.Entry> previous) {
        if (closed || dialog != sheet || !sheet.isShowing()) return;
        libraryWorker.execute(() -> {
            try {
                List<DownloadLibrary.Entry> entries = library.entries();
                handler.post(() -> {
                    if (closed || dialog != sheet || !sheet.isShowing()) return;
                    for (DownloadLibrary.Entry entry : entries) {
                        if (entry.movie != null && entry.cover == null && !entry.failed()) fetchCover(entry.id, entry.movie);
                    }
                    if (!entries.equals(previous)) render(list, entries);
                    boolean transferring = entries.stream().anyMatch(entry -> !entry.complete() && !entry.failed());
                    handler.postDelayed(() -> refresh(sheet, list, entries), transferring ? 1500 : 4000);
                });
            } catch (RuntimeException e) {
                handler.post(() -> {
                    if (closed || dialog != sheet || !sheet.isShowing()) return;
                    lastIssue = "Download status: " + e.getClass().getSimpleName();
                    log.record("WARN", "download", lastIssue);
                    list.removeAllViews();
                    list.addView(GlassUi.label(activity, "Couldn’t load downloads. Try opening a file below.",
                            14, GlassUi.MUTED, false));
                    handler.postDelayed(() -> refresh(sheet, list, null), 4000);
                });
            }
        });
    }

    private void render(LinearLayout list, List<DownloadLibrary.Entry> entries) {
        list.removeAllViews();
        if (entries.isEmpty()) {
            list.addView(GlassUi.label(activity, "No saved downloads yet.", 14, GlassUi.MUTED, false));
            return;
        }
        boolean completed = false;
        for (DownloadLibrary.Entry entry : entries) {
            if (!entry.complete()) continue;
            if (!completed) {
                section(list, "Saved files");
                completed = true;
            }
            savedRow(list, entry);
        }
        boolean transfers = false;
        for (DownloadLibrary.Entry entry : entries) {
            if (entry.complete()) continue;
            if (!transfers) {
                section(list, "Transfers");
                transfers = true;
            }
            transferRow(list, entry);
        }
    }

    private void section(LinearLayout list, String name) {
        TextView label = GlassUi.label(activity, name, 17, GlassUi.WHITE, true);
        if (Build.VERSION.SDK_INT >= 28) label.setAccessibilityHeading(true);
        list.addView(label);
        GlassUi.gap(list, 11);
    }

    private LinearLayout card(LinearLayout list) {
        LinearLayout card = GlassUi.column(activity);
        card.setPadding(GlassUi.dp(activity, 16), GlassUi.dp(activity, 14),
                GlassUi.dp(activity, 16), GlassUi.dp(activity, 14));
        card.setBackground(GlassUi.surface(activity, 23, false));
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, -2);
        params.bottomMargin = GlassUi.dp(activity, 10);
        list.addView(card, params);
        return card;
    }

    private String fileDetails(DownloadLibrary.Entry entry) {
        return size(entry.size) + (entry.playable() || entry.durationMs >= 0
                ? " · " + runtime(entry) : "");
    }

    private String runtime(DownloadLibrary.Entry entry) {
        if (entry.movie == null || entry.movie.durationMs <= 0) return DownloadLibrary.duration(entry.durationMs);
        long minutes = entry.movie.durationMs / 60000;
        return (minutes >= 60 ? minutes / 60 + "h " : "") + minutes % 60 + "m";
    }

    private LinearLayout mediaHeader(DownloadLibrary.Entry entry, String detail, int lines) {
        LinearLayout row = GlassUi.row(activity);
        if (entry.cover != null) {
            ImageView cover = new ImageView(activity);
            cover.setImageBitmap(entry.cover);
            cover.setScaleType(ImageView.ScaleType.CENTER_CROP);
            cover.setBackground(GlassUi.surface(activity, 9, false));
            cover.setClipToOutline(true);
            cover.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
            LinearLayout.LayoutParams poster = new LinearLayout.LayoutParams(GlassUi.dp(activity, 66), GlassUi.dp(activity, 99));
            poster.rightMargin = GlassUi.dp(activity, 13);
            row.addView(cover, poster);
        }
        LinearLayout words = GlassUi.column(activity);
        words.addView(GlassUi.label(activity, entry.title, 16, GlassUi.WHITE, true));
        GlassUi.gap(words, 5);
        words.addView(GlassUi.label(activity, detail, 13, GlassUi.MUTED, false));
        if (entry.movie != null && !entry.movie.summary.isEmpty()) {
            GlassUi.gap(words, 8);
            TextView synopsis = GlassUi.label(activity, entry.movie.summary, 13, GlassUi.MUTED, false);
            synopsis.setLineSpacing(GlassUi.dp(activity, 3), 1);
            if (lines > 0) {
                synopsis.setMaxLines(lines);
                synopsis.setEllipsize(android.text.TextUtils.TruncateAt.END);
            }
            words.addView(synopsis);
        }
        row.addView(words, new LinearLayout.LayoutParams(0, -2, 1));
        return row;
    }

    private void savedRow(LinearLayout list, DownloadLibrary.Entry entry) {
        LinearLayout card = card(list);
        String details = fileDetails(entry);
        LinearLayout row = mediaHeader(entry, details, 3);
        row.addView(GlassUi.icon(activity, "chevron", GlassUi.MUTED),
                new LinearLayout.LayoutParams(GlassUi.dp(activity, 18), GlassUi.dp(activity, 18)));
        card.addView(row, new LinearLayout.LayoutParams(-1, -2));
        card.setMinimumHeight(GlassUi.dp(activity, 64));
        GlassUi.tappable(card, 23, false);
        card.setFocusable(true);
        card.setContentDescription(entry.title + ", " + details);
        card.setOnClickListener(view -> chooseFile(entry));
    }

    private void transferRow(LinearLayout list, DownloadLibrary.Entry entry) {
        if (log.enabled() && !Objects.equals(loggedStates.put(entry.id, entry.status), entry.status)) {
            log.record(entry.failed() ? "ERROR" : "INFO", "download-state",
                    "id " + entry.id + " · status " + entry.status + " · reason " + entry.reason);
        }
        LinearLayout card = card(list);
        String state = entry.failed() ? "Failed · " + failure(entry.reason)
                : entry.status == DownloadManager.STATUS_PAUSED ? "Waiting for network or retry"
                : entry.status == DownloadManager.STATUS_PENDING ? "Queued" : "Downloading";
        int percent = DownloadPolicy.percent(entry.bytes, entry.size);
        String progress = size(entry.bytes) + (entry.size > 0 ? " / " + size(entry.size) : "");
        if (percent >= 0 && !entry.failed()) progress += " · " + percent + "%";
        String duration = entry.durationMs > 0 ? runtime(entry) + "\n" : "";
        card.addView(mediaHeader(entry, duration + state + " · " + progress, 3),
                new LinearLayout.LayoutParams(-1, -2));
        if (!entry.failed()) {
            ProgressBar bar = new ProgressBar(activity, null, android.R.attr.progressBarStyleHorizontal);
            bar.setIndeterminate(percent < 0);
            bar.setProgress(Math.max(0, percent));
            bar.setProgressTintList(android.content.res.ColorStateList.valueOf(GlassUi.GREEN));
            bar.setIndeterminateTintList(android.content.res.ColorStateList.valueOf(GlassUi.GREEN));
            card.addView(bar, new LinearLayout.LayoutParams(-1, GlassUi.dp(activity, 18)));
        }
        GlassUi.gap(card, 8);
        card.addView(GlassUi.pillAction(activity, "close", entry.failed() ? "Remove from list" : "Cancel download",
                false, () -> {
                    if (entry.failed()) library.hideFailure(entry.id);
                    else confirmCancel(entry);
                }), new LinearLayout.LayoutParams(-1, -2));
    }

    private void confirmCancel(DownloadLibrary.Entry entry) {
        if (cancelDialog != null && cancelDialog.isShowing()) return;
        Dialog prompt = GlassUi.sheet(activity, "Cancel this download?", entry.title);
        cancelDialog = prompt;
        LinearLayout content = GlassUi.content(prompt);
        content.addView(GlassUi.pillAction(activity, "download", "Keep downloading", true, prompt::dismiss),
                new LinearLayout.LayoutParams(-1, -2));
        GlassUi.gap(content, 10);
        content.addView(GlassUi.pillAction(activity, "close", "Cancel download", false, () -> {
            prompt.dismiss();
            try (android.database.Cursor transfer = manager.query(new DownloadManager.Query().setFilterById(entry.id))) {
                if (transfer == null || !transfer.moveToFirst()) return;
                int status = transfer.getInt(transfer.getColumnIndexOrThrow(DownloadManager.COLUMN_STATUS));
                if (status != DownloadManager.STATUS_SUCCESSFUL && manager.remove(entry.id) > 0) library.removeMovie(entry.id);
            }
        }), new LinearLayout.LayoutParams(-1, -2));
        prompt.show();
    }

    private void chooseFile(DownloadLibrary.Entry entry) {
        boolean hasDetails = entry.movie != null && (entry.cover != null || !entry.movie.summary.isEmpty());
        if (!entry.playable() && !hasDetails) {
            DownloadedPlayerActivity.openExternal(activity, entry.uri, entry.title, entry.mime);
            return;
        }
        if (playbackChoice != null) playbackChoice.dismiss();
        Dialog choice = GlassUi.sheet(activity, hasDetails ? "Download details" : entry.title,
                hasDetails ? null : fileDetails(entry));
        playbackChoice = choice;
        LinearLayout content = GlassUi.content(choice);
        if (hasDetails) {
            content.addView(mediaHeader(entry, fileDetails(entry), 0));
            GlassUi.gap(content, 16);
        }
        if (entry.playable()) {
            content.addView(GlassUi.pillAction(activity, "play", "Play in CineJoy", true, () -> {
                choice.dismiss();
                DownloadedPlayerActivity.open(activity, entry.uri, entry.title, entry.mime);
            }), new LinearLayout.LayoutParams(-1, -2));
            GlassUi.gap(content, 10);
        }
        content.addView(GlassUi.pillAction(activity, "external", entry.playable() ? "Play in external player" : "Open file",
                !entry.playable(), () -> {
            choice.dismiss();
            DownloadedPlayerActivity.openExternal(activity, entry.uri, entry.title, entry.mime);
        }), new LinearLayout.LayoutParams(-1, -2));
        choice.show();
    }

    static String size(long bytes) {
        if (bytes < 0) return "Unknown size";
        if (bytes < 1024) return bytes + " B";
        if (bytes < 1048576) return String.format(Locale.US, "%.1f KB", bytes / 1024.0);
        if (bytes < 1073741824L) return String.format(Locale.US, "%.1f MB", bytes / 1048576.0);
        return String.format(Locale.US, "%.2f GB", bytes / 1073741824.0);
    }
    private String failure(int reason){switch(reason){case 401:case 403:case 429:return DownloadProbe.serverMessage(reason);case DownloadManager.ERROR_INSUFFICIENT_SPACE:return "Not enough storage";case DownloadManager.ERROR_FILE_ALREADY_EXISTS:return "File already exists";case DownloadManager.ERROR_HTTP_DATA_ERROR:return "Connection interrupted";case DownloadManager.ERROR_UNHANDLED_HTTP_CODE:return "Provider rejected the link";default:return "Android error "+reason;}}
    void close(){closed=true;handler.removeCallbacksAndMessages(null);worker.shutdownNow();libraryWorker.shutdownNow();artwork.dispatcher().cancelAll();artwork.connectionPool().evictAll();if(cancelDialog!=null)cancelDialog.dismiss();if(linkDialog!=null)linkDialog.dismiss();if(playbackChoice!=null)playbackChoice.dismiss();if(dialog!=null)dialog.dismiss();for(Dialog p:new ArrayList<>(providers))p.dismiss();}
}
