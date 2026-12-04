package pk.cinejoy.app;

import android.Manifest;
import android.app.*;
import android.content.*;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.net.Uri;
import android.os.*;
import android.webkit.*;
import android.provider.Settings;
import android.view.Gravity;
import android.view.View;
import android.widget.*;
import java.net.ProtocolException;
import java.net.UnknownHostException;
import java.util.*;
import java.util.concurrent.*;

/** Android owns durable transfers and progress notifications, including after the app closes. */
final class Downloads {
    private final Activity activity;
    private final DebugLog log;
    private final AppNetwork network;
    private final Map<Long,Integer> loggedStates=new HashMap<>();
    private final DownloadManager manager;
    private final DownloadLibrary library;
    private final Handler handler=new Handler(Looper.getMainLooper());
    private final ExecutorService worker=Executors.newSingleThreadExecutor();
    private final ExecutorService libraryWorker=Executors.newSingleThreadExecutor();
    private Dialog dialog;
    private Dialog playbackChoice;
    private AlertDialog linkDialog;
    private final List<AlertDialog> providers=new ArrayList<>();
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
    }

    void offer(String url, String suggested, String agent, String pageUrl) {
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
                        linkError(url, referer, DownloadProbe.serverMessage(result.code), result.code != 429);
                    } else if (fileResponse(result.url, result.disposition, result.mime)) {
                        confirm(result.url, suggested, agent, result.disposition, result.mime, result.size, referer);
                    } else {
                        providerPrompt(url, referer);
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
                    linkError(url, referer, message, true);
                });
            }
        });
    }

    void fromWebView(String url, String agent, String disposition, String mime, long bytes, String pageUrl) {
        if (closed) return;
        if (!NavigationPolicy.https(url) || !fileResponse(url, disposition, mime)) {
            unsupportedDownload();
            return;
        }
        // WebView has already reached the file through the app's DNS. Avoid another link probe.
        log.record("INFO", "download", "File offered by WebView · " + LogSanitizer.url(url));
        confirm(url, "", agent, disposition, mime, bytes, DownloadProbe.origin(pageUrl));
    }

    private void logResponse(int code, int hop, String url) {
        log.record(code >= 400 ? "WARN" : "INFO", "download-http",
                "HTTP " + code + " · hop " + hop + " · " + LogSanitizer.url(url));
    }

    private static boolean fileResponse(String url, String disposition, String mime) {
        return DownloadPolicy.fileResponse(mime, disposition, Uri.parse(url).getPath());
    }

    private void confirm(String url, String suggested, String agent, String disposition, String mime,
                         long bytes, String referer) {
        String name = DownloadPolicy.filename(suggested == null || suggested.isEmpty()
                ? URLUtil.guessFileName(url, disposition, mime) : suggested);
        lastIssue = "None";
        showLinkDialog(new AlertDialog.Builder(activity).setTitle("Download file?")
                .setMessage(name + "\n\n" + Uri.parse(url).getHost() + "\n"
                        + (bytes >= 0 ? size(bytes) : "Size provided when the transfer starts")
                        + "\n\nSave to Downloads/CineJoy. Android shows transfer progress in notifications.")
                .setNegativeButton("Cancel", null)
                .setPositiveButton("Download", (d, w) -> permission(() -> enqueue(url, name, agent, mime, referer))));
    }

    private void linkError(String url, String referer, String message, boolean allowProvider) {
        lastIssue = message;
        AlertDialog.Builder error = new AlertDialog.Builder(activity).setTitle("Download link could not be opened")
                .setMessage(message).setNegativeButton("Close", null);
        if (allowProvider) error.setPositiveButton("Open provider", (d, w) -> provider(url, referer));
        showLinkDialog(error);
    }

    private void showLinkDialog(AlertDialog.Builder builder) {
        if (!closed && (linkDialog == null || !linkDialog.isShowing())) linkDialog = builder.show();
    }

    private void unsupportedDownload() {
        Toast.makeText(activity, "Choose a downloadable HTTPS file from the provider.", Toast.LENGTH_LONG).show();
    }
    private void permission(Runnable action){
        if(Build.VERSION.SDK_INT<=28&&activity.checkSelfPermission(Manifest.permission.WRITE_EXTERNAL_STORAGE)!=PackageManager.PERMISSION_GRANTED){
            Runnable request=()->{permissionAction=action;activity.requestPermissions(new String[]{Manifest.permission.WRITE_EXTERNAL_STORAGE},71);};
            if(activity.shouldShowRequestPermissionRationale(Manifest.permission.WRITE_EXTERNAL_STORAGE))
                new AlertDialog.Builder(activity).setTitle("Allow saving downloads").setMessage("On this Android version, storage access is needed to save the file you selected in Downloads/CineJoy.").setPositiveButton("Continue",(d,w)->request.run()).setNegativeButton("Not now",null).show();
            else request.run();
        }else action.run();
    }
    void permissionResult(int code,int[] result){
        if(code!=71)return;Runnable action=permissionAction;permissionAction=null;
        if(result.length>0&&result[0]==PackageManager.PERMISSION_GRANTED&&action!=null){action.run();return;}
        if(result.length==0)return;
        new AlertDialog.Builder(activity).setTitle("Storage access is off").setMessage("The download was not started. Allow storage access in CineJoy’s app permissions, then choose the download again.")
            .setPositiveButton("App permissions",(d,w)->{try{activity.startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,Uri.parse("package:"+activity.getPackageName())));}catch(ActivityNotFoundException ignored){}}).setNegativeButton("Not now",null).show();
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
    private void enqueue(String url, String name, String agent, String mime, String referer) {
        try{
            DownloadManager.Request r=new DownloadManager.Request(Uri.parse(url));
            r.setTitle(name).setDescription("CineJoy · "+Uri.parse(url).getHost()).setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED);
            // Distinct destinations avoid overwriting an earlier download of the same title.
            r.setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS,"CineJoy/"+System.currentTimeMillis()+"-"+name);
            if(mime!=null)r.setMimeType(mime.split(";")[0]);
            if(agent!=null)r.addRequestHeader("User-Agent",agent);
            r.addRequestHeader("Referer",referer);
            // Never copy login cookies or authorization headers to a third-party redirect chain.
            long id=manager.enqueue(r);log.record("INFO","download","Download Manager transfer enqueued · id "+id);
            Toast.makeText(activity,"Download started. See notifications or App tools → Downloads.",Toast.LENGTH_LONG).show();
        }catch(Exception e){lastIssue="Download enqueue: "+e.getClass().getSimpleName();log.record("ERROR","download",lastIssue);new AlertDialog.Builder(activity).setTitle("Download could not start").setMessage("Check available storage and that Android Download Manager is enabled.").setPositiveButton("Close",null).show();}
    }
    private void providerPrompt(String url, String referer) {
        showLinkDialog(new AlertDialog.Builder(activity).setTitle("Open download provider")
                .setMessage("Open the provider page and choose its download button.")
                .setPositiveButton("Open provider", (d, w) -> provider(url, referer))
                .setNegativeButton("Cancel", null));
    }

    @SuppressWarnings("SetJavaScriptEnabled")
    private void provider(String url, String referer) {
        if (closed || !NavigationPolicy.https(url)) return;
        WebView web = new WebView(activity);
        web.setBackgroundColor(Color.BLACK);
        WebSettings settings = web.getSettings();
        settings.setJavaScriptEnabled(true);
        settings.setDomStorageEnabled(true);
        settings.setAllowFileAccess(false);
        settings.setAllowContentAccess(false);
        settings.setMixedContentMode(WebSettings.MIXED_CONTENT_NEVER_ALLOW);
        settings.setSafeBrowsingEnabled(true);

        LinearLayout content = GlassUi.column(activity);
        TextView status = GlassUi.label(activity, network.status(), 13, GlassUi.WHITE, false);
        int pad = GlassUi.dp(activity, 14);
        status.setPadding(pad, pad, pad, pad);
        content.addView(status, new LinearLayout.LayoutParams(-1, -2));
        content.addView(web, new LinearLayout.LayoutParams(-1, 0, 1));
        web.setWebViewClient(new WebViewClient() {
            @Override public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
                return !NavigationPolicy.https(request.getUrl().toString());
            }

            @Override public void onPageStarted(WebView view, String address, android.graphics.Bitmap icon) {
                status.setText(network.status());
            }

            @Override public void onReceivedHttpError(WebView view, WebResourceRequest request, WebResourceResponse response) {
                if (!request.isForMainFrame()) return;
                int code = response.getStatusCode();
                lastIssue = DownloadProbe.serverMessage(code);
                status.setText(lastIssue);
                log.record("WARN", "download-provider", "HTTP " + code + " · "
                        + LogSanitizer.url(request.getUrl().toString()));
            }

            @Override public void onReceivedError(WebView view, WebResourceRequest request, WebResourceError error) {
                if (!request.isForMainFrame()) return;
                lastIssue = "The provider page could not load.";
                status.setText(lastIssue + " " + network.status());
                log.record("WARN", "download-provider", "WebView error " + error.getErrorCode());
            }
        });
        AlertDialog page = new AlertDialog.Builder(activity)
                .setTitle("Download provider · " + Uri.parse(url).getHost()).setView(content)
                .setNegativeButton("Close", null)
                .setNeutralButton("Browser", (d, w) -> {
                    String current = web.getUrl();
                    try {
                        activity.startActivity(new Intent(Intent.ACTION_VIEW,
                                Uri.parse(NavigationPolicy.https(current) ? current : url)));
                    } catch (ActivityNotFoundException ignored) { }
                }).create();
        web.setDownloadListener((address, agent, disposition, mime, bytes) -> {
            if (closed || !page.isShowing()) return;
            String current = web.getUrl();
            if (!NavigationPolicy.https(address) || !fileResponse(address, disposition, mime)) {
                unsupportedDownload();
                return;
            }
            page.dismiss();
            fromWebView(address, agent, disposition, mime, bytes, current == null ? url : current);
        });
        providers.add(page);
        page.setOnDismissListener(d -> {
            providers.remove(page);
            web.stopLoading();
            web.destroy();
        });
        page.show();
        page.getWindow().setLayout(-1, -1);

        // The proxy override applies to every WebView in this process. Wait before reading the first page.
        network.apply(network.mode(), error -> {
            if (closed || !page.isShowing()) return;
            if (error != null) {
                status.setText(error);
                lastIssue = error;
                return;
            }
            status.setText(network.status());
            web.loadUrl(url, Collections.singletonMap("Referer", referer));
        });
    }
    void show() {
        if (closed || (dialog != null && dialog.isShowing())) return;
        Dialog sheet = GlassUi.sheet(activity, "Downloads", "Saved files and transfers");
        dialog = sheet;
        LinearLayout content = GlassUi.content(sheet);
        LinearLayout list = GlassUi.column(activity);
        list.addView(GlassUi.label(activity, "Loading downloads…", 14, GlassUi.MUTED, false));
        content.addView(list);
        GlassUi.gap(content, 14);
        content.addView(GlassUi.action(activity, "download", "Open downloaded file", false, this::browseFile),
                new LinearLayout.LayoutParams(-1, -2));
        GlassUi.gap(content, 10);
        content.addView(GlassUi.action(activity, "external", "Open system downloads", false, () -> {
            sheet.dismiss();
            try { activity.startActivity(new Intent(DownloadManager.ACTION_VIEW_DOWNLOADS)); }
            catch (ActivityNotFoundException ignored) { }
        }), new LinearLayout.LayoutParams(-1, -2));
        sheet.show();
        refresh(sheet, list, null);
    }

    private void refresh(Dialog sheet, LinearLayout list, List<DownloadLibrary.Entry> previous) {
        if (closed || dialog != sheet || !sheet.isShowing()) return;
        libraryWorker.execute(() -> {
            try {
                List<DownloadLibrary.Entry> entries = library.entries();
                handler.post(() -> {
                    if (closed || dialog != sheet || !sheet.isShowing()) return;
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
        list.addView(GlassUi.label(activity, name, 14, GlassUi.MUTED, true));
        GlassUi.gap(list, 8);
    }

    private LinearLayout card(LinearLayout list) {
        LinearLayout card = GlassUi.column(activity);
        card.setPadding(GlassUi.dp(activity, 16), GlassUi.dp(activity, 14),
                GlassUi.dp(activity, 16), GlassUi.dp(activity, 14));
        card.setBackground(GlassUi.surface(activity, 20, false));
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, -2);
        params.bottomMargin = GlassUi.dp(activity, 10);
        list.addView(card, params);
        return card;
    }

    private String fileDetails(DownloadLibrary.Entry entry) {
        return size(entry.size) + (entry.playable() ? " · " + DownloadLibrary.duration(entry.durationMs) : "");
    }

    private void savedRow(LinearLayout list, DownloadLibrary.Entry entry) {
        LinearLayout card = card(list);
        LinearLayout row = GlassUi.row(activity);
        row.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout words = GlassUi.column(activity);
        words.addView(GlassUi.label(activity, entry.title, 16, GlassUi.WHITE, true));
        GlassUi.gap(words, 5);
        String details = fileDetails(entry);
        words.addView(GlassUi.label(activity, details, 13, GlassUi.MUTED, false));
        row.addView(words, new LinearLayout.LayoutParams(0, -2, 1));
        row.addView(GlassUi.icon(activity, "chevron", GlassUi.MUTED),
                new LinearLayout.LayoutParams(GlassUi.dp(activity, 18), GlassUi.dp(activity, 18)));
        card.addView(row, new LinearLayout.LayoutParams(-1, -2));
        card.setMinimumHeight(GlassUi.dp(activity, 64));
        GlassUi.tappable(card, 20, false);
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
        card.addView(GlassUi.label(activity, entry.title, 16, GlassUi.WHITE, true));
        GlassUi.gap(card, 6);
        String state = entry.failed() ? "Failed · " + failure(entry.reason)
                : entry.status == DownloadManager.STATUS_PAUSED ? "Waiting for network or retry"
                : entry.status == DownloadManager.STATUS_PENDING ? "Queued" : "Downloading";
        int percent = DownloadPolicy.percent(entry.bytes, entry.size);
        String progress = size(entry.bytes) + (entry.size > 0 ? " / " + size(entry.size) : "");
        if (percent >= 0 && !entry.failed()) progress += " · " + percent + "%";
        card.addView(GlassUi.label(activity, state + " · " + progress, 13, GlassUi.MUTED, false));
        if (!entry.failed()) {
            ProgressBar bar = new ProgressBar(activity, null, android.R.attr.progressBarStyleHorizontal);
            bar.setIndeterminate(percent < 0);
            bar.setProgress(Math.max(0, percent));
            bar.setProgressTintList(android.content.res.ColorStateList.valueOf(GlassUi.GREEN));
            bar.setIndeterminateTintList(android.content.res.ColorStateList.valueOf(GlassUi.GREEN));
            card.addView(bar, new LinearLayout.LayoutParams(-1, GlassUi.dp(activity, 18)));
        }
        GlassUi.gap(card, 8);
        card.addView(GlassUi.action(activity, "close", entry.failed() ? "Remove from list" : "Cancel download",
                false, () -> {
                    if (entry.failed()) library.hideFailure(entry.id);
                    else new AlertDialog.Builder(activity).setTitle("Cancel this download?")
                            .setMessage(entry.title)
                            .setPositiveButton("Cancel download", (d, w) -> manager.remove(entry.id))
                            .setNegativeButton("Keep downloading", null).show();
                }), new LinearLayout.LayoutParams(-1, -2));
    }

    private void chooseFile(DownloadLibrary.Entry entry) {
        if (!entry.playable()) {
            DownloadedPlayerActivity.openExternal(activity, entry.uri, entry.title, entry.mime);
            return;
        }
        if (playbackChoice != null) playbackChoice.dismiss();
        Dialog choice = GlassUi.sheet(activity, entry.title, fileDetails(entry));
        playbackChoice = choice;
        LinearLayout content = GlassUi.content(choice);
        content.addView(GlassUi.action(activity, "play", "Play in CineJoy", true, () -> {
            choice.dismiss();
            DownloadedPlayerActivity.open(activity, entry.uri, entry.title, entry.mime);
        }), new LinearLayout.LayoutParams(-1, -2));
        GlassUi.gap(content, 10);
        content.addView(GlassUi.action(activity, "external", "Play in external player", false, () -> {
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
    void close(){closed=true;handler.removeCallbacksAndMessages(null);worker.shutdownNow();libraryWorker.shutdownNow();if(linkDialog!=null)linkDialog.dismiss();if(playbackChoice!=null)playbackChoice.dismiss();if(dialog!=null)dialog.dismiss();for(AlertDialog p:new ArrayList<>(providers))p.dismiss();}
}
