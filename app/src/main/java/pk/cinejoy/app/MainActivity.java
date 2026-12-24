package pk.cinejoy.app;

import android.app.*;
import android.content.*;
import android.content.pm.*;
import android.content.res.Configuration;
import android.graphics.Color;
import android.graphics.Insets;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.provider.Settings;
import android.net.http.SslError;
import android.os.*;
import android.view.*;
import android.webkit.*;
import android.widget.*;
import java.util.*;

/** The website's real frontend is packaged locally; its data and playback remain online. */
public class MainActivity extends Activity implements SiteTheme.Source {
    private static final String CREDIT="© EMFLO. All rights reserved for this app’s original code and design. Media and third-party assets belong to their respective owners. This app does not host media; availability is provided by CineJoy and external providers.";
    private Downloads downloads;
    private BrowserLinks browserLinks;
    private boolean processingAuthReturn;
    private DebugLog logs;
    private DebugBridge debugBridge;
    private SubtitleBridge subtitleBridge;
    private DiagnosticsUi diagnosticUi;
    private AppToolsPage toolsPage;
    private SiteTheme siteTheme;
    private boolean closingToolsPage;
    private ReleaseAnnouncement announcement;
    private AppUpdateUi appUpdates;
    private boolean updatePromptShown;
    private boolean pageReady;
    private ConnectivityManager connectivity;
    private ConnectivityManager.NetworkCallback networkCallback;
    private long downloadIntentUntil;
    private String downloadPage;
    private DownloadMetadata downloadMovie;
    private long lastSignInFailure = -5_000;
    private static final String HOME="https://cinejoy.pk/";
    private final Handler handler=new Handler(Looper.getMainLooper());
    private final List<WebView> popups=new ArrayList<>();
    private FrameLayout root,body,siteContent,fullscreen;
    private StartupSplash loading;
    private ProgressBar navigationProgress;
    private final StartupGate startup=new StartupGate();
    private String readinessScript;
    private boolean readinessInFlight;
    private int pollingGeneration=-1;
    private Dialog appSheet;
    private WebView web;
    private SiteBundle bundle;
    private SiteBridge siteBridge;
    private PlayerScreenCast streamCast;
    private AppNetwork appNetwork;
    private PublicResources publicResources;
    private boolean networkReady;
    private boolean offlineFallback, offlineLaunchNotes;
    private final Runnable checkDisconnected = () -> {
        if (this.destroyed || online()) return;
        if (loading.getVisibility() == View.VISIBLE) {
            showError("You’re offline", "Your saved files are available in Downloads.");
        } else {
            downloads.connection(true, this::retryOnline);
        }
    };
    private View custom;
    private WebChromeClient.CustomViewCallback customCallback;
    private boolean destroyed,resumed;
    private String currentUrl=HOME,lastError="No connection errors reported.",lastJsError="None";
    private int loadGeneration;
    private long loadStarted;

    @Override public void onCreate(Bundle state){
        super.onCreate(state);
        boolean restoringLiveWebsite = state != null && state.getBoolean("live", false);
        logs=DebugLog.get(this);logs.record("INFO","app","Activity created");logs.record("INFO","native-core",RustCore.info());
        appNetwork=AppNetwork.get(this);publicResources=new PublicResources(appNetwork,logs);
        browserLinks=new BrowserLinks(this,logs,this::handleIncomingLink);
        bundle=SiteBundle.get(this,logs);
        if((state==null||restoringLiveWebsite)&&bundle.pending())bundle.apply();
        announcement=new ReleaseAnnouncement(this);
        try{readinessScript=bundle.read("android-ready.js");}catch(java.io.IOException e){throw new IllegalStateException("Missing readiness script",e);}
        siteTheme=SiteTheme.load(this);
        buildViews();downloads=new Downloads(this,logs,appNetwork,()->web.getSettings().getUserAgentString(),this::open,
                (movie,result)->withDownloadMovie(web.getUrl(),movie,result));
        downloads.useTheme(siteTheme);
        configureWebView();watchConnectivity();
        diagnosticUi=new DiagnosticsUi(this,logs,bundle,()->{if(debugBridge!=null)debugBridge.sync();},()->{web.stopLoading();web.clearCache(true);open(currentUrl);},this::networkSettings);
        appUpdates = new AppUpdateUi(this, this::scheduleAnnouncement);
        updatePromptShown = state != null && state.getBoolean("update-prompt-shown");
        appUpdates.start();
        try{debugBridge=new DebugBridge(web,logs,bundle.read("android-debug.js"));}catch(java.io.IOException e){logs.record("ERROR","debug","Missing diagnostic script");}
        try{subtitleBridge=new SubtitleBridge(web,logs,bundle.read("android-subtitles.js"));}catch(java.io.IOException e){logs.record("ERROR","subtitle","Missing subtitle adapter");}
        try{siteBridge=new SiteBridge(web,bundle.read("android-site.js"),new SiteBridge.Listener(){
            public void download(String url,String name,DownloadMetadata movie){
                DownloadMetadata pending=takeDownloadMetadata();
                offerSiteDownload(url,name,movie==null?pending:movie);
            }
            public void downloadIntent(boolean active,DownloadMetadata movie){
                downloadIntentUntil=active?SystemClock.elapsedRealtime()+2500:0;
                downloadPage=active?web.getUrl():null;
                downloadMovie=active?movie:null;
            }
            public void externalLink(String url){
                if(browserLinks.authorize(url))return;
                logs.record("INFO","links","Explicit website link · "+PopupPolicy.destination(url));askExternal(url);
            }
            public void popupAttempt(String url){logs.record("INFO","popup","Website window.open requested · "+PopupPolicy.destination(url));}
            public void theme(SiteTheme palette){
                if (palette.sameAs(siteTheme)) return;
                siteTheme=palette;
                palette.save(MainActivity.this);
                downloads.useTheme(palette);
            }
            public void tools(){toolsMenu();}
            public void streamingPlayer(boolean mounted) {
                if (!mounted) {
                    if (streamCast != null) streamCast.destroy();
                    streamCast = null;
                } else if (streamCast == null && !destroyed) {
                    streamCast = new PlayerScreenCast(MainActivity.this, siteBridge::castStatus);
                    streamCast.source(siteBridge);
                    if (resumed) streamCast.start();
                }
            }
            public void cast(boolean subtitles) { showStreamCast(subtitles); }
            public void downloads(DownloadMetadata movie){
                if(announcement!=null)announcement.dismissForPlayback();
                withDownloadMovie(web.getUrl(),movie,details->downloads.show(details,
                        ()->web.evaluateJavascript("window.dispatchEvent(new Event('cinejoy-downloads-closed'))",null)));
            }
        });}
        catch(java.io.IOException e){throw new IllegalStateException("Missing site adapter",e);}
        if(Build.VERSION.SDK_INT>=33)getOnBackInvokedDispatcher().registerOnBackInvokedCallback(0,this::back);
        if(state!=null)currentUrl=state.getString("url",HOME);
        appNetwork.apply(appNetwork.mode(),error->{
            if(destroyed)return;
            if(error!=null){showError("DNS setup could not finish",error);return;}
            networkReady=true;
            if(handleLinkIntent(getIntent())){ /* Valid return opened after DNS is ready. */ }
            else if(state==null||restoringLiveWebsite||web.restoreState(state)==null)open(currentUrl);
            else {beginLoading();checkReady(loadGeneration);}
            if (online()) bundle.autoCheck();
        });
    }
    private void buildViews(){
        if(Build.VERSION.SDK_INT>=30)getWindow().setDecorFitsSystemWindows(false);
        else getWindow().getDecorView().setSystemUiVisibility(1792);
        root=new FrameLayout(this);root.setBackgroundColor(Color.BLACK);
        body=new FrameLayout(this);root.addView(body,new FrameLayout.LayoutParams(-1,-1));
        body.setOnApplyWindowInsetsListener((v,in)->{
            if(Build.VERSION.SDK_INT>=30){Insets i=in.getInsets(WindowInsets.Type.systemBars()|WindowInsets.Type.displayCutout()|WindowInsets.Type.ime());v.setPadding(i.left,i.top,i.right,i.bottom);}
            else v.setPadding(in.getSystemWindowInsetLeft(),in.getSystemWindowInsetTop(),in.getSystemWindowInsetRight(),in.getSystemWindowInsetBottom());
            return in;
        });
        siteContent=new FrameLayout(this);body.addView(siteContent,new FrameLayout.LayoutParams(-1,-1));
        web=new WebView(this);web.setBackgroundColor(Color.BLACK);web.setOverScrollMode(View.OVER_SCROLL_NEVER);
        siteContent.addView(web,new FrameLayout.LayoutParams(-1,-1));
        navigationProgress=new ProgressBar(this,null,android.R.attr.progressBarStyleHorizontal);navigationProgress.setIndeterminate(true);navigationProgress.setIndeterminateTintList(android.content.res.ColorStateList.valueOf(GlassUi.GREEN));navigationProgress.setVisibility(View.GONE);
        siteContent.addView(navigationProgress,new FrameLayout.LayoutParams(-1,GlassUi.dp(this,2),Gravity.TOP));
        loading=new StartupSplash(this,()->open(currentUrl),this::toolsMenu);
        siteContent.addView(loading,new FrameLayout.LayoutParams(-1,-1));
        fullscreen=new FrameLayout(this);fullscreen.setBackgroundColor(Color.BLACK);fullscreen.setVisibility(View.GONE);root.addView(fullscreen,new FrameLayout.LayoutParams(-1,-1));
        setContentView(root);body.requestApplyInsets();
    }
    private void configureWebView(){
        WebSettings settings=web.getSettings();settings.setJavaScriptEnabled(true);settings.setDomStorageEnabled(true);
        settings.setAllowFileAccess(false);settings.setAllowContentAccess(false);settings.setMixedContentMode(WebSettings.MIXED_CONTENT_NEVER_ALLOW);
        settings.setUseWideViewPort(true);settings.setLoadWithOverviewMode(true);settings.setMediaPlaybackRequiresUserGesture(true);
        settings.setSupportMultipleWindows(true);settings.setJavaScriptCanOpenWindowsAutomatically(false);settings.setSafeBrowsingEnabled(true);
        CookieManager.getInstance().setAcceptCookie(true);CookieManager.getInstance().setAcceptThirdPartyCookies(web,getPreferences(MODE_PRIVATE).getBoolean("playerCookies",true));
        WebView.setWebContentsDebuggingEnabled((getApplicationInfo().flags&ApplicationInfo.FLAG_DEBUGGABLE)!=0);
        ServiceWorkerController.getInstance().setServiceWorkerClient(new ServiceWorkerClient(){
            @Override public WebResourceResponse shouldInterceptRequest(WebResourceRequest r){WebResourceResponse publicResponse=publicResources.intercept(r);return publicResponse!=null?publicResponse:!"GET".equals(r.getMethod())?null:bundle.intercept(r.getUrl().toString(),r.isForMainFrame());}
        });
        web.setOnTouchListener((v,event)->{
            if(event.getActionMasked()==MotionEvent.ACTION_UP && siteBridge!=null)siteBridge.afterTouch();
            return false;
        });
        web.setWebViewClient(new WebViewClient(){
            @Override public WebResourceResponse shouldInterceptRequest(WebView v,WebResourceRequest r){
                WebResourceResponse publicResponse=publicResources.intercept(r);if(publicResponse!=null)return publicResponse;
                if(!"GET".equals(r.getMethod()))return null;
                return bundle.intercept(r.getUrl().toString(),r.isForMainFrame());
            }
            @Override public boolean shouldOverrideUrlLoading(WebView v,WebResourceRequest r){
                if(!r.isForMainFrame())return false;
                String url=r.getUrl().toString();
                if(browserLinks.authorize(url))return true;
                if(AuthPolicy.callbackProvider(url)!=null){handleIncomingLink(url);return true;}
                if(NavigationPolicy.trusted(url))return false;
                if(NavigationPolicy.https(url)&&(SystemClock.elapsedRealtime()<downloadIntentUntil||(r.hasGesture()&&DownloadPolicy.fileResponse(null,null,Uri.parse(url).getPath())))){offerSiteDownload(url,"",takeDownloadMetadata());}
                else logs.record("WARN","navigation","Blocked unrequested external navigation · gesture="+r.hasGesture()+" · "+PopupPolicy.destination(url));
                return true;
            }
            @Override public void onPageStarted(WebView v,String url,android.graphics.Bitmap icon){
                if(downloadPage!=null&&!downloadPage.equals(url))takeDownloadMetadata();
                if(subtitleBridge!=null)subtitleBridge.reset();
                logs.record("INFO","page","Navigation started: "+LogSanitizer.url(url));
                if(debugBridge!=null)debugBridge.install(url);
                if(subtitleBridge!=null)subtitleBridge.install(url);
                if(siteBridge!=null){siteBridge.disconnect();siteBridge.install(url);}
                if(NavigationPolicy.trusted(url))currentUrl=AuthPolicy.displayUrl(url);
                beginLoading();checkReady(loadGeneration);
            }
            @Override public void onPageFinished(WebView v,String url){
                CookieManager.getInstance().flush();if(NavigationPolicy.trusted(url))currentUrl=AuthPolicy.displayUrl(url);
                logs.record("INFO","page","Navigation finished: "+LogSanitizer.url(url));
                if(debugBridge!=null)debugBridge.install(url);
                if(subtitleBridge!=null)subtitleBridge.install(url);
                if(siteBridge!=null)siteBridge.install(url);
                checkReady(loadGeneration);
            }
            @Override public void onLoadResource(WebView v,String url){if(logs.enabled())logs.record("INFO","resource-request",LogSanitizer.url(url));}
            @Override public void doUpdateVisitedHistory(WebView v,String url,boolean reload){if(NavigationPolicy.trusted(url)){currentUrl=AuthPolicy.displayUrl(url);if(AuthPolicy.callbackProvider(url)==null)processingAuthReturn=false;updateAppTools();}}
            @Override public void onReceivedError(WebView v,WebResourceRequest r,WebResourceError e){
                lastError=(r.isForMainFrame()?"Page: ":"Resource: ")+"WebView "+e.getErrorCode()+" · "+safeHost(r.getUrl().toString())+" · "+errorName(e.getErrorCode());
                logs.record("ERROR","webview",lastError+" · "+LogSanitizer.url(r.getUrl().toString()));
                if(r.isForMainFrame())showError("This page could not connect",lastError,true);
            }
            @Override public void onReceivedHttpError(WebView v,WebResourceRequest r,WebResourceResponse response){
                lastError=(r.isForMainFrame()?"Page: ":"Resource: ")+"HTTP "+response.getStatusCode()+" · "+safeHost(r.getUrl().toString());
                logs.record(response.getStatusCode()>=500?"ERROR":"WARN","http",lastError+" · "+LogSanitizer.url(r.getUrl().toString()));
                if (response.getStatusCode() >= 500 && isAccountSignInRequest(r)) {
                    long now = SystemClock.elapsedRealtime();
                    if (resumed && now - lastSignInFailure >= 5_000) {
                        lastSignInFailure = now;
                        Toast.makeText(MainActivity.this,
                                "CineJoy’s sign-in server is unavailable (HTTP " + response.getStatusCode()
                                        + "). Try again later.", Toast.LENGTH_LONG).show();
                    }
                }
                if(r.isForMainFrame())showError("Website returned an error",lastError,response.getStatusCode() >= 500);
            }
            @Override public void onReceivedSslError(WebView v,SslErrorHandler ssl,SslError error){
                ssl.cancel();lastError="TLS certificate error "+error.getPrimaryError()+" · "+safeHost(error.getUrl());
                logs.record("ERROR","tls",lastError);
                if(error.getUrl().equals(currentUrl))showError("Secure connection failed",lastError);
            }
            @Override public boolean onRenderProcessGone(WebView v,RenderProcessGoneDetail detail){
                logs.record("ERROR","renderer",detail.didCrash()?"WebView renderer crashed":"WebView renderer was terminated");bundle.rollbackTrial();
                handler.removeCallbacksAndMessages(null);siteContent.removeView(v);v.destroy();web=null;recreate();return true;
            }
        });
        web.setWebChromeClient(new WebChromeClient(){
            @Override public void onProgressChanged(WebView view,int percent){
                if(!destroyed && view==web && !startup.complete() && startup.current(loadGeneration))
                    loading.progress(percent);
            }
            @Override public void onShowCustomView(View view,CustomViewCallback callback){showFullscreen(view,callback);}
            @Override public void onHideCustomView(){hideFullscreen();}
            @Override public boolean onConsoleMessage(ConsoleMessage message){
                String level=message.messageLevel()==ConsoleMessage.MessageLevel.ERROR?"ERROR":message.messageLevel()==ConsoleMessage.MessageLevel.WARNING?"WARN":"INFO";
                if(logs.enabled())logs.record(level,"console",message.message()+" · "+LogSanitizer.url(message.sourceId())+":"+message.lineNumber());
                // The always-available connection summary stores no raw console text.
                if(message.messageLevel()==ConsoleMessage.MessageLevel.ERROR)lastJsError="JavaScript error at "+safeHost(message.sourceId())+":"+message.lineNumber();
                return false;
            }
            @Override public void onPermissionRequest(PermissionRequest request){request.deny();}
            @Override public boolean onCreateWindow(WebView view,boolean dialog,boolean userGesture,Message result){
                if(!userGesture){logs.record("WARN","popup","Blocked new window without a user gesture; frame unknown");return false;}
                if(popups.size()>=3){logs.record("WARN","popup","Blocked repeated new windows; frame unknown");return false;}
                logs.record("INFO","popup","Inspecting new window after a tap; originating frame unknown");
                WebView popup=new WebView(MainActivity.this);popups.add(popup);popup.getSettings().setAllowFileAccess(false);popup.getSettings().setAllowContentAccess(false);
                popup.setWebViewClient(new WebViewClient(){
                    boolean handled,waiting;
                    private boolean handle(String url){
                        if(handled)return true;
                        PopupPolicy.Action action=PopupPolicy.decide(url,SystemClock.elapsedRealtime()<downloadIntentUntil);
                        if(action==PopupPolicy.Action.WAIT){if(!waiting){waiting=true;logs.record("INFO","popup","Waiting for a blank window's destination");}return false;}
                        handled=true;
                        logs.record(action==PopupPolicy.Action.BLOCK?"WARN":"INFO","popup",action.name()+" · "+PopupPolicy.destination(url));
                        switch(action){
                            case AUTH:browserLinks.authorize(url);break;
                            case AUTH_RETURN:handleIncomingLink(url);break;
                            case DOWNLOAD:offerSiteDownload(url,"",takeDownloadMetadata());break;
                            case IN_APP:open(url);break;
                            default:break; // No toast, dialog, browser launch or change to playback.
                        }
                        handler.post(()->destroyPopup(popup));return true;
                    }
                    @Override public boolean shouldOverrideUrlLoading(WebView v,WebResourceRequest r){return !r.isForMainFrame()||handle(r.getUrl().toString());}
                    @Override public void onPageStarted(WebView v,String url,android.graphics.Bitmap icon){handle(url);}
                    @Override public WebResourceResponse shouldInterceptRequest(WebView v,WebResourceRequest r){
                        // This temporary window only routes URLs. Never load an ad/redirect document.
                        return new WebResourceResponse("text/plain","UTF-8",new java.io.ByteArrayInputStream(new byte[0]));
                    }
                });
                ((WebView.WebViewTransport)result.obj).setWebView(popup);result.sendToTarget();handler.postDelayed(()->{if(popups.contains(popup)){logs.record("INFO","popup","Closed empty or unresolved popup after 10 seconds");destroyPopup(popup);}},10000);return true;
            }
        });
        web.setDownloadListener((url,agent,disposition,mime,size)->{
            String page=web.getUrl();
            withDownloadMovie(page,takeDownloadMetadata(),
                    movie->downloads.fromWebView(url,agent,disposition,mime,size,page,movie));
        });
    }
    private void offerSiteDownload(String url,String name,DownloadMetadata metadata){
        String page=web.getUrl(),agent=web.getSettings().getUserAgentString();
        withDownloadMovie(page,metadata,movie->downloads.offer(url,name,agent,page,movie));
    }
    private void withDownloadMovie(String page,DownloadMetadata metadata,java.util.function.Consumer<DownloadMetadata> action){
        if(siteBridge!=null)siteBridge.movieForDownload(page,metadata,movie->{if(!destroyed)action.accept(movie);});
        else action.accept(metadata);
    }
    private static boolean isAccountSignInRequest(WebResourceRequest request) {
        Uri url = request.getUrl();
        String host = url.getHost();
        String method = request.getMethod();
        return "https".equals(url.getScheme()) && (url.getPort() == -1 || url.getPort() == 443)
                && ("server2.wing.st".equals(host) || "server.wing.st".equals(host))
                && "/api/auth/login".equals(url.getEncodedPath())
                && ("OPTIONS".equals(method) || "POST".equals(method));
    }
    private void beginLoading(){
        loadGeneration=startup.begin();loadStarted=SystemClock.elapsedRealtime();readinessInFlight=false;pollingGeneration=-1;pageReady=false;removeError();
        if(!startup.complete())loading.reset();
        else {loading.dispose();loading.setVisibility(View.GONE);navigationProgress.setVisibility(View.VISIBLE);}
        updateAppTools();watchLoad(loadGeneration);
    }
    private void checkReady(int generation){
        if(destroyed||web==null||!startup.current(generation)||startup.ready()||startup.waitingForFrame())return;
        if(!online()){showError("You’re offline","Connect to Wi-Fi or mobile data to browse CineJoy. Your downloaded files are still available.");return;}
        // Page-finished and the poll loop can arrive together: allow only one probe at a time.
        if(readinessInFlight)return;
        readinessInFlight=true;
        web.evaluateJavascript(readinessScript,result->{
            if(destroyed||!startup.current(generation))return;
            readinessInFlight=false;
            if(startup.sample(generation,"true".equals(result))){
                loading.rendering();
                web.postVisualStateCallback(generation,new WebView.VisualStateCallback(){
                    @Override public void onComplete(long request){
                        if(destroyed||!startup.rendered(generation))return;
                        if (offlineFallback) {
                            offlineFallback = false;
                            downloads.connection(false, MainActivity.this::retryOnline);
                        }
                        pageReady=true;navigationProgress.setVisibility(View.GONE);removeError();
                        bundle.confirm();logs.record("INFO","page","Frontend rendered · "+bundle.source());
                        if(loading.getVisibility()==View.VISIBLE)loading.finish(()->{if(!destroyed)updateAppTools();});else updateAppTools();
                    }
                });
                return;
            }
            if(pollingGeneration!=generation){pollingGeneration=generation;handler.postDelayed(()->{if(pollingGeneration==generation)pollingGeneration=-1;checkReady(generation);},400);}
        });
    }
    private void open(String url){
        if(!NavigationPolicy.trusted(url))return;
        closeToolsPage();
        if(!networkReady){networkSettings();return;}
        processingAuthReturn=AuthPolicy.callbackProvider(url)!=null;
        currentUrl=AuthPolicy.displayUrl(url);beginLoading();
        if(!online()){showError("You’re offline","Connect to Wi-Fi or mobile data to browse CineJoy. Your downloaded files are still available.");return;}
        if(NavigationPolicy.page(NavigationPolicy.path(url))) {
            // No request to the remote HTML endpoint is needed to start the app.
            web.loadDataWithBaseURL(url,bundle.html(),"text/html","UTF-8",url);
        } else web.loadUrl(url);
    }
    private void watchLoad(int generation){
        // A slow site keeps its initial cover. Time alone is never evidence that it is ready.
        handler.postDelayed(()->{
            if(destroyed||!startup.current(generation)||startup.ready())return;
            if(!online()){showError("You’re offline","Connect to Wi-Fi or mobile data. Your downloads are still available.");return;}
            NetworkCapabilities caps = connectivity.getNetworkCapabilities(connectivity.getActiveNetwork());
            if (caps == null || !caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)) {
                showError("This page could not connect", "Your network has no internet access.", true);
                return;
            }
            if(!startup.complete()) {
                loading.slow();
                // The local HTML can open even when the remote catalogue never responds.
                handler.postDelayed(() -> {
                    if (!destroyed && startup.current(generation) && !startup.complete()
                            && !startup.waitingForFrame() && !offlineFallback && resumed) {
                        offlineFallback = true;
                        downloads.connection(true, this::retryOnline);
                        openOfflineLibrary();
                    }
                }, 15000);
            }
            logs.record("WARN","page","Still waiting for usable content or its first rendered frame");
        },15000);
    }
    private boolean online(){
        if(connectivity==null)return true;
        NetworkCapabilities c=connectivity.getNetworkCapabilities(connectivity.getActiveNetwork());
        return c!=null&&c.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET);
    }
    private void retryOnline() {
        if (destroyed) return;
        if (!online()) {
            Toast.makeText(this, "No connection yet. Your saved files are available.", Toast.LENGTH_SHORT).show();
            return;
        }
        open(currentUrl);
    }

    private void watchConnectivity(){
        connectivity=(ConnectivityManager)getSystemService(CONNECTIVITY_SERVICE);
        networkCallback=new ConnectivityManager.NetworkCallback(){
            @Override public void onAvailable(Network network) {
                appNetwork.clearCache();
                logs.record("INFO","network","Network available; app DNS cache cleared");
            }
            @Override public void onCapabilitiesChanged(Network network, NetworkCapabilities capabilities) {
                if (!capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)) return;
                handler.post(() -> {
                    if (destroyed || !network.equals(connectivity.getActiveNetwork())) return;
                    handler.removeCallbacks(checkDisconnected);
                    if (offlineFallback && networkReady && siteContent.findViewWithTag("connection-error") != null) {
                        open(currentUrl);
                    } else if (!offlineFallback) downloads.connection(false, MainActivity.this::retryOnline);
                });
            }
            @Override public void onLost(Network network) {
                logs.record("WARN","network","Network lost");
                handler.removeCallbacks(checkDisconnected);
                handler.postDelayed(checkDisconnected, 1200);
            }
        };
        connectivity.registerDefaultNetworkCallback(networkCallback);
    }

    @Override public void onTrimMemory(int level) {
        super.onTrimMemory(level);
        if (downloads != null && level >= TRIM_MEMORY_RUNNING_LOW) downloads.trimArtwork();
    }

    private void showError(String title, String detail) { showError(title, detail, false); }

    private void showError(String title, String detail, boolean unavailable) {
        if(destroyed)return;
        logs.record("ERROR","page",title+" · "+detail);
        boolean connected = online();
        if(connected && bundle.rollbackTrial()){open(currentUrl);return;}
        boolean fallback = startup.useDownloads(connected, unavailable);
        startup.fail();readinessInFlight=false;pageReady=false;updateAppTools();loading.dispose();loading.setVisibility(View.GONE);navigationProgress.setVisibility(View.GONE);removeError();
        View screen=GlassUi.offline(this,title,detail,online(),()->open(currentUrl),downloads::show,()->{
            try{startActivity(new Intent(Build.VERSION.SDK_INT>=29?Settings.Panel.ACTION_INTERNET_CONNECTIVITY:Settings.ACTION_WIRELESS_SETTINGS));}catch(ActivityNotFoundException ignored){}
        },this::toolsMenu,this::about);
        siteContent.addView(screen,new FrameLayout.LayoutParams(-1,-1));
        if (fallback && !offlineFallback) {
            offlineFallback = true;
            downloads.connection(true, this::retryOnline);
            openOfflineLibrary();
        }
    }
    private final Runnable announceWhenReady = this::showStartupMessages;

    private void openOfflineLibrary() {
        downloads.show();
        // The library owns window focus at offline startup. Return there on dismissal.
        offlineLaunchNotes = true;
        showOfflineNotes();
    }

    private boolean busyForNotes() {
        return processingAuthReturn || toolsPage != null || custom != null
                || NavigationPolicy.watch(NavigationPolicy.path(currentUrl))
                || (appSheet != null && appSheet.isShowing());
    }

    private void showOfflineNotes() {
        if (!offlineLaunchNotes || destroyed || !resumed) return;
        offlineLaunchNotes = false;
        announcement.maybeShow(offlineFallback, busyForNotes());
    }

    private void showStartupMessages() {
        if (destroyed || !resumed || !hasWindowFocus() || loading.getVisibility() == View.VISIBLE
                || busyForNotes() || announcement.isShowing()) return;
        announcement.maybeShow(pageReady || offlineFallback || siteContent.findViewWithTag("connection-error") != null, false);
        if (announcement.isShowing()) return;
        if (!updatePromptShown && appUpdates.checking()) return;
        if (!updatePromptShown && appUpdates.showStartupPrompt()) {
            updatePromptShown = true;
            return;
        }
        long now = System.currentTimeMillis();
        if (!updatePromptShown && bundle.manualCheckDue(now)) {
            updatePromptShown = true;
            bundle.recordManualReminder(now);
            Dialog reminder = GlassUi.message(this, "Check website assets", "Website assets",
                    "It’s been at least a week since your last manual check. CineJoy’s website may have changed.",
                    "Open Website assets", diagnosticUi::assets);
            LinearLayout content = GlassUi.content(reminder);
            GlassUi.gap(content, 8);
            content.addView(GlassUi.action(this, "close", "Later", false, reminder::dismiss),
                    new LinearLayout.LayoutParams(-1, -2));
            showSheet(reminder);
            return;
        }
    }
    private void scheduleAnnouncement(){if(destroyed)return;handler.removeCallbacks(announceWhenReady);handler.postDelayed(announceWhenReady,400);}
    @Override public void onWindowFocusChanged(boolean focus){super.onWindowFocusChanged(focus);if(focus){if(toolsPage!=null)toolsPage.refresh();scheduleAnnouncement();}}
    private void updateAppTools(){
        if(toolsPage!=null)toolsPage.bringToFront();
        if(announcement!=null&&(custom!=null||NavigationPolicy.watch(NavigationPolicy.path(currentUrl))))announcement.dismissForPlayback();
        scheduleAnnouncement();
    }
    private void sharePage(){startActivity(Intent.createChooser(new Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT,currentUrl),"Share page"));}
    private void removeError(){View old=siteContent.findViewWithTag("connection-error");if(old!=null)siteContent.removeView(old);}
    private void showSheet(Dialog sheet){
        if(appSheet!=null&&appSheet.isShowing())appSheet.dismiss();appSheet=sheet;sheet.show();
    }
    private void about(){
        Dialog sheet=GlassUi.sheet(this,"About CineJoy","Version "+BuildConfig.VERSION_NAME+" · Rust core");
        LinearLayout content=GlassUi.content(sheet);
        TextView description=GlassUi.label(this,GlassUi.ATTRIBUTION+"\n\n"+CREDIT+"\n\n"+RustCore.info(),14,GlassUi.MUTED,false);
        description.setTextIsSelectable(true);content.addView(description,new LinearLayout.LayoutParams(-1,-2));
        GlassUi.gap(content,16);
        content.addView(GlassUi.pillAction(this,"info","Licenses & credits",true,
                ()->new LicenseCredits(this,this::showSheet,this::about).show()),new LinearLayout.LayoutParams(-1,-2));
        showSheet(sheet);
    }
    private void toolsMenu() {
        if (destroyed) return;
        if (toolsPage != null) {
            toolsPage.bringToFront();
            if (closingToolsPage) {
                closingToolsPage = false;
                toolsPage.animate().cancel();
                toolsPage.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_AUTO);
                revealToolsPage(toolsPage);
            }
            return;
        }
        if (announcement != null) announcement.dismissForPlayback();
        toolsPage = new AppToolsPage(siteTheme.wrap(this), () -> new AppToolsPage.State(
                getPreferences(MODE_PRIVATE).getBoolean("playerCookies", true),
                logs.enabled(), appNetwork.status()), this::toolsCommand, this::closeToolsPage);
        toolsPage.setBackground(GlassBackdrop.pageTint(toolsPage.getContext(),
                GlassBackdrop.blurView(siteContent, siteTheme.glass)));
        toolsPage.setAlpha(0f);
        body.addView(toolsPage, new FrameLayout.LayoutParams(-1, -1));
        siteContent.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
        revealToolsPage(toolsPage);
    }

    private void revealToolsPage(AppToolsPage page) {
        if (!android.animation.ValueAnimator.areAnimatorsEnabled()) {
            page.setAlpha(1f);
            return;
        }
        page.animate().alpha(1f).setDuration(180)
                .setInterpolator(android.view.animation.AnimationUtils.loadInterpolator(this,
                        android.R.interpolator.fast_out_slow_in)).withLayer().start();
    }

    @Override public SiteTheme toolsTheme() {
        return toolsPage != null && siteTheme != null ? siteTheme : SiteTheme.DEFAULT;
    }

    private void closeToolsPage() {
        AppToolsPage page = toolsPage;
        if (page == null || closingToolsPage) return;
        closingToolsPage = true;
        page.animate().cancel();
        page.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
        if (!android.animation.ValueAnimator.areAnimatorsEnabled() || !hasWindowFocus()) {
            removeToolsPage(page);
            return;
        }
        page.animate().alpha(0f).setDuration(140)
                .setInterpolator(android.view.animation.AnimationUtils.loadInterpolator(this,
                        android.R.interpolator.fast_out_linear_in)).withLayer()
                .withEndAction(() -> removeToolsPage(page)).start();
    }

    private void removeToolsPage(AppToolsPage page) {
        if (toolsPage != page || !closingToolsPage || destroyed) return;
        body.removeView(page);
        toolsPage = null;
        closingToolsPage = false;
        GlassBackdrop.blurView(siteContent, false);
        siteContent.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_AUTO);
        if (siteBridge != null && web != null) web.evaluateJavascript("window.dispatchEvent(new Event('cinejoy-tools-closed'))", null);
        scheduleAnnouncement();
    }
    private DownloadMetadata takeDownloadMetadata(){
        DownloadMetadata movie=SystemClock.elapsedRealtime()<downloadIntentUntil
                &&java.util.Objects.equals(web.getUrl(),downloadPage)?downloadMovie:null;
        downloadIntentUntil=0;downloadPage=null;downloadMovie=null;
        return movie;
    }
    private void toolsCommand(AppToolsPage.Action action) {
        if (closingToolsPage) return;
        switch (action) {
            case DNS: networkSettings(); break;
            case RELOAD: open(currentUrl); break;
            case HOME: open(HOME); break;
            case CONNECTION_DETAILS: diagnostics(); break;
            case CREDITS: about(); break;
            case PLAYER_COOKIES:
                boolean enabled = !getPreferences(MODE_PRIVATE).getBoolean("playerCookies", true);
                getPreferences(MODE_PRIVATE).edit().putBoolean("playerCookies", enabled).apply();
                CookieManager.getInstance().setAcceptThirdPartyCookies(web, enabled);
                Toast.makeText(this, "Player cookies " + (enabled ? "enabled" : "disabled")
                        + ". Reload to apply.", Toast.LENGTH_SHORT).show();
                break;
            case SHARE: sharePage(); break;
            case CLOSE: finish(); break;
            case DEBUG_LOGS: diagnosticUi.debug(); break;
            case WEBSITE_ASSETS: diagnosticUi.assets(); break;
            case RELEASE_NOTES: announcement.openNotes(); break;
            case OPENING_LINKS: browserLinks.show(); break;
            case APP_UPDATES: appUpdates.openSettings(true); break;
        }
        if (toolsPage != null) toolsPage.refresh();
    }
    private void networkSettings(){
        showSheet(NetworkUi.create(this,appNetwork,()->{
            networkReady=true;appNetwork.clearCache();publicResources.reset();
            web.stopLoading();if(subtitleBridge!=null)subtitleBridge.networkChanged();
            if(handleLinkIntent(getIntent()))return;open(currentUrl);
        }));
    }
    private void diagnostics(){
        PackageInfo provider=WebView.getCurrentWebViewPackage();
        String info="CineJoy Hybrid "+BuildConfig.VERSION_NAME+" ("+BuildConfig.VERSION_CODE+")\nWebsite assets: "+bundle.source()+"\nBundled assets: "+bundle.count()+"\nServed locally: "+bundle.served.get()+"\nAndroid: "+Build.VERSION.RELEASE+"\nWebView: "+(provider==null?"unavailable":provider.versionName)+"\nHost: "+safeHost(currentUrl)+"\nLast network issue: "+lastError+"\nLast script issue: "+lastJsError+"\nDNS: "+appNetwork.status()+"\nDownloads: "+downloads.lastIssue+"\nDebug recording: "+logs.enabled()+"\nAssets: "+bundle.status();
        showSheet(GlassUi.message(this,"Connection details","App & player status",info,"Copy details",()->{((android.content.ClipboardManager)getSystemService(CLIPBOARD_SERVICE)).setPrimaryClip(ClipData.newPlainText("CineJoy diagnostics",info));Toast.makeText(this,"Details copied",Toast.LENGTH_SHORT).show();}));
    }
    private boolean handleLinkIntent(Intent intent){
        if(intent==null)return false;
        String url=null;
        if(Intent.ACTION_VIEW.equals(intent.getAction())&&intent.getData()!=null)url=intent.getData().toString();
        else if(Intent.ACTION_SEND.equals(intent.getAction())&&"text/plain".equals(intent.getType()))url=AuthPolicy.sharedLink(intent.getCharSequenceExtra(Intent.EXTRA_TEXT));
        // Never retain an authorization code in the launch intent or saved UI state.
        intent.setData(null);intent.removeExtra(Intent.EXTRA_TEXT);intent.setClipData(null);
        return url!=null&&handleIncomingLink(url);
    }
    private boolean handleIncomingLink(String url){
        String destination;
        String path=NavigationPolicy.path(url);
        if(path!=null&&path.startsWith("/connect/")){
            destination=browserLinks.consume(url);
            if(destination==null){
                logs.record("WARN","auth","Rejected unmatched, expired or already used sign-in return");
                showSheet(GlassUi.message(this,"Sign-in link expired","Connect again from Account","This return link does not match a sign-in started in this app, or it has already been used. Open Account and start Connect Trakt or Connect Simkl again.","Open Account",()->open(HOME+"settings")));
                return false;
            }
            logs.record("INFO","auth","Accepted "+AuthPolicy.callbackProvider(url)+" return; completing in CineJoy");
        }else destination=AuthPolicy.pageLink(url);
        if(destination==null){logs.record("WARN","links","Unsupported incoming link rejected");return false;}
        if(custom!=null)hideFullscreen();
        if(announcement!=null)announcement.dismissForPlayback();
        if(appSheet!=null)appSheet.dismiss();
        web.onResume();open(destination);return true;
    }
    private void askExternal(String url){
        if(!NavigationPolicy.https(url)){logs.record("WARN","links","Blocked unsupported destination · "+PopupPolicy.destination(url));return;}
        new AlertDialog.Builder(this).setTitle("Open external website?").setMessage(safeHost(url)).setNegativeButton("Stay here",null).setPositiveButton("Open",(d,w)->external(url)).show();
    }
    private void external(String url){browserLinks.openBrowser(AuthPolicy.displayUrl(url));}
    private void destroyPopup(WebView popup){if(popups.remove(popup)){popup.stopLoading();popup.destroy();}}
    private void showStreamCast(boolean subtitles) {
        if (!resumed || destroyed || streamCast == null || toolsPage != null
                || (appSheet != null && appSheet.isShowing())) return;
        PlayerScreenCast casting = streamCast;
        Dialog sheet = GlassUi.sheet(this, "Cast video", "Choose subtitles before connecting.");
        appSheet = sheet;
        sheet.setOnDismissListener(ignored -> {
            casting.dismissed(sheet);
            if (appSheet == sheet) appSheet = null;
            if (!destroyed && custom != null) immersive(true);
        });
        casting.show(sheet, subtitles ? this::addStreamSubtitles : null);
    }

    private void addStreamSubtitles(Dialog sheet) {
        GlassUi.content(sheet).addView(GlassUi.menuItem(this, "subtitles", "Subtitles", false, () -> {
            sheet.dismiss();
            siteBridge.openStreamSubtitles(() -> {
                if (resumed && streamCast != null)
                    Toast.makeText(this, "Tap the video, then choose Subtitles.", Toast.LENGTH_SHORT).show();
            });
        }), new LinearLayout.LayoutParams(-1, -2));
    }

    private void showFullscreen(View view,WebChromeClient.CustomViewCallback callback){
        if(custom!=null){callback.onCustomViewHidden();return;}custom=view;updateAppTools();customCallback=callback;body.setVisibility(View.GONE);fullscreen.setVisibility(View.VISIBLE);fullscreen.addView(view,new FrameLayout.LayoutParams(-1,-1));
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);setRequestedOrientation(ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE);immersive(true);
    }
    private void hideFullscreen(){
        if(custom==null)return;fullscreen.removeAllViews();fullscreen.setVisibility(View.GONE);body.setVisibility(View.VISIBLE);custom=null;updateAppTools();WebChromeClient.CustomViewCallback callback=customCallback;customCallback=null;if(callback!=null)callback.onCustomViewHidden();
        getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);setRequestedOrientation(ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED);immersive(false);
    }
    @Override public void onConfigurationChanged(Configuration configuration){
        super.onConfigurationChanged(configuration);body.requestApplyInsets();
        // Keep the existing video and WebView across orientation changes.
    }
    private void immersive(boolean enabled){
        if(Build.VERSION.SDK_INT>=30){WindowInsetsController c=getWindow().getInsetsController();if(c!=null){c.setSystemBarsBehavior(WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE);if(enabled)c.hide(WindowInsets.Type.systemBars());else c.show(WindowInsets.Type.systemBars());}}
        else getWindow().getDecorView().setSystemUiVisibility(enabled?5894:1792);
    }
    private void back(){if(toolsPage!=null){closeToolsPage();return;}if(body.findViewWithTag("connection-error")!=null){toolsMenu();return;}if(custom!=null){hideFullscreen();return;}if(web!=null&&web.canGoBack())web.goBack();else toolsMenu();}
    @Override public void onBackPressed(){back();}
    @Override public boolean onCreateOptionsMenu(Menu menu){menu.add("App tools").setShowAsAction(MenuItem.SHOW_AS_ACTION_NEVER);return true;}
    @Override public boolean onOptionsItemSelected(MenuItem item){toolsMenu();return true;}
    @Override public boolean onKeyLongPress(int key,KeyEvent event){if(key==KeyEvent.KEYCODE_BACK){toolsMenu();return true;}return super.onKeyLongPress(key,event);}
    @Override protected void onSaveInstanceState(Bundle state){super.onSaveInstanceState(state);state.putString("url",currentUrl);state.putBoolean("update-prompt-shown",updatePromptShown);if(web!=null&&!processingAuthReturn)web.saveState(state);}
    @Override protected void onStart(){super.onStart();if(web!=null)web.onResume();}
    @Override protected void onResume(){super.onResume();resumed=true;if(streamCast!=null)streamCast.start();if(browserLinks!=null)browserLinks.resumed();if(web!=null)web.onResume();if(announcement!=null)announcement.foreground(true);
        DownloadService.refresh(this);
        if(downloads!=null){
            downloads.recordTransferBoundary("App foregrounded");
            downloads.refreshPlayback();
            if (openDownloadsFromNotification(getIntent())) offlineLaunchNotes = false;
            else showOfflineNotes();
        }
        scheduleAnnouncement();}
    @Override protected void onPause(){resumed=false;if(announcement!=null)announcement.foreground(false);super.onPause();}
    @Override protected void onStop(){
        if(streamCast!=null)streamCast.stop();
        if(downloads!=null)downloads.recordTransferBoundary("App backgrounded");
        if(web!=null){web.evaluateJavascript("document.querySelectorAll('video,audio').forEach(v=>v.pause())",null);web.onPause();}
        super.onStop();
    }
    private boolean openDownloadsFromNotification(Intent intent){
        if(intent==null||!DownloadService.OPEN_DOWNLOADS.equals(intent.getAction()))return false;
        intent.setAction(Intent.ACTION_MAIN);
        if(announcement!=null)announcement.dismissForPlayback();
        downloads.show();
        return true;
    }
    @Override protected void onNewIntent(Intent intent){
        super.onNewIntent(intent);setIntent(intent);
        if(!openDownloadsFromNotification(intent)&&networkReady)handleLinkIntent(intent);
    }
    @Override protected void onDestroy(){destroyed=true;if(toolsPage!=null)toolsPage.animate().cancel();if(loading!=null)loading.dispose();if(publicResources!=null)publicResources.close();if(subtitleBridge!=null)subtitleBridge.close();if(browserLinks!=null)browserLinks.close();if(announcement!=null)announcement.close();if(appUpdates!=null)appUpdates.close();if(diagnosticUi!=null)diagnosticUi.close();if(appSheet!=null)appSheet.dismiss();handler.removeCallbacksAndMessages(null);if(siteBridge!=null)siteBridge.disconnect();if(downloads!=null)downloads.close();if(connectivity!=null&&networkCallback!=null)connectivity.unregisterNetworkCallback(networkCallback);for(WebView p:new ArrayList<>(popups))destroyPopup(p);if(custom!=null)hideFullscreen();if(web!=null){siteContent.removeView(web);web.destroy();}ServiceWorkerController.getInstance().setServiceWorkerClient(null);super.onDestroy();}
    @Override protected void onActivityResult(int request,int result,Intent data){super.onActivityResult(request,result,data);if(downloads!=null)downloads.activityResult(request,result,data);if(diagnosticUi!=null)diagnosticUi.result(request,result,data);}
    @Override public void onRequestPermissionsResult(int code,String[] permissions,int[] results){super.onRequestPermissionsResult(code,permissions,results);downloads.permissionResult(code,results);}
    private int dp(int value){return Math.round(value*getResources().getDisplayMetrics().density);}
    private static String safeHost(String url){try{String host=Uri.parse(url).getHost();return host==null?"bundled page":host;}catch(Exception e){return "unknown host";}}
    private static String errorName(int code){switch(code){case -2:return "DNS lookup failed";case -6:return "Connection failed";case -7:return "Connection interrupted";case -8:return "Connection timed out";case -10:return "Unsupported URL";case -11:return "TLS handshake failed";case -12:return "Invalid URL";default:return "Page load failed";}}
}
