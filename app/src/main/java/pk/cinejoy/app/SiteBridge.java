package pk.cinejoy.app;

import android.webkit.WebView;
import androidx.webkit.WebViewCompat;
import androidx.webkit.WebViewFeature;
import java.util.Arrays;
import java.util.HashSet;
import java.util.function.Consumer;
import org.json.JSONObject;

/** Installed before navigation; never exposes a Java object to untrusted frames. */
final class SiteBridge implements DirectCast.Source {
    interface Listener {
        void download(String url,String name,DownloadMetadata movie);
        void downloadIntent(boolean active,DownloadMetadata movie);
        void externalLink(String url);
        void popupAttempt(String url);
        void theme(SiteTheme palette);
        void tools();
        void streamingPlayer(boolean mounted);
        void cast(boolean subtitles);
        void downloads(DownloadMetadata movie);
    }
    private final WebView web;
    private final String script;
    private final Listener listener;
    private boolean available;
    String status="WebView update required";
    SiteBridge(WebView web,String script,Listener listener){
        this.web=web;this.script=script;this.listener=listener;
        if(!WebViewFeature.isFeatureSupported(WebViewFeature.WEB_MESSAGE_LISTENER)){
            DebugLog.get(web.getContext()).menuState("adapter unavailable");
            return;
        }
        HashSet<String> origins=new HashSet<>(Arrays.asList("https://cinejoy.pk","https://www.cinejoy.pk"));
        WebViewCompat.addWebMessageListener(web,"CineJoyNative",origins,(view,message,origin,mainFrame,reply)->{
            if(!mainFrame||!NavigationPolicy.trusted(origin.toString())||!NavigationPolicy.trusted(view.getUrl()))return;
            String data=message.getData();if(data==null||data.length()>12288)return;
            try {
                JSONObject json=new JSONObject(data);String type=json.optString("type");
                switch(type){
                    case "ready":status="Connected · "+(early()?"document start":"page fallback");break;
                    case "menu-state":
                        String state=json.optString("state");
                        if("restored".equals(state)||"present".equals(state)||"unmatched".equals(state))
                            DebugLog.get(web.getContext()).menuState(state);
                        break;
                    case "theme":
                        SiteTheme palette = SiteTheme.fromWebsite(json);
                        if (palette != null) listener.theme(palette);
                        break;
                    // Android's committed URL can lag behind the SPA route. The listener above
                    // already verifies the real top-frame origin of this snapshot.
                    case "download":listener.download(json.optString("url"),json.optString("name"),DownloadMetadata.fromTrustedPage(json.optJSONObject("movie")));break;
                    case "download-intent":listener.downloadIntent(json.optBoolean("active",true),DownloadMetadata.fromTrustedPage(json.optJSONObject("movie")));break;
                    case "external-link":listener.externalLink(json.optString("url"));break;
                    case "popup-attempt":listener.popupAttempt(json.optString("url"));break;
                    case "tools":listener.tools();break;
                    case "stream-player":listener.streamingPlayer(json.optBoolean("mounted"));break;
                    case "stream-cast":listener.cast(json.optBoolean("subtitles"));break;
                    case "downloads":listener.downloads(DownloadMetadata.fromTrustedPage(json.optJSONObject("movie")));break;
                }
            }catch(Exception ignored){status="Ignored invalid website message";}
        });
        available=true;
        if(early())WebViewCompat.addDocumentStartJavaScript(web,script,origins);
    }
    // Only the state goes back to the page. Device names stay in Android's picker.
    void castStatus(String device, boolean connecting) {
        if (!NavigationPolicy.trusted(web.getUrl())) return;
        int state = device == null ? 0 : connecting ? 1 : 2;
        web.evaluateJavascript("window.__cinejoyCastStatus && window.__cinejoyCastStatus(" + state + ")", null);
    }
    @Override public void read(Consumer<CastItem> result) {
        String page = web.getUrl();
        if (page == null || !NavigationPolicy.trusted(page)) { result.accept(null); return; }
        web.evaluateJavascript("window.__cinejoyCastItem && window.__cinejoyCastItem()",
                json -> result.accept(page.equals(web.getUrl()) ? CastItem.stream(json) : null));
    }
    @Override public void pause() { streamCommand(-1); }
    @Override public void returnToPhone(long ms) { streamCommand(Math.max(0, ms)); }
    private void streamCommand(long position) {
        if (web.getUrl() != null && NavigationPolicy.trusted(web.getUrl()))
            web.evaluateJavascript("window.__cinejoyCastPosition && window.__cinejoyCastPosition(" + position + ")", null);
    }
    void openStreamSubtitles(Runnable unavailable) {
        if (!NavigationPolicy.trusted(web.getUrl())) return;
        web.evaluateJavascript("window.__cinejoyStreamSubtitles && window.__cinejoyStreamSubtitles()",
                result -> { if (!"true".equals(result)) unavailable.run(); });
    }
    void movieForDownload(String page, DownloadMetadata supplied, Consumer<DownloadMetadata> result) {
        if ((supplied != null && supplied.hasDetails()) || !NavigationPolicy.trusted(page)) {
            result.accept(supplied);
            return;
        }
        web.evaluateJavascript("(/^https:\\/\\/(?:www\\.)?cinejoy\\.pk$/.test(location.origin)"
                        + "&& typeof window.__cinejoyDownloadMovie==='function')?window.__cinejoyDownloadMovie():null",
                value -> {
                    DownloadMetadata movie = null;
                    if (page.equals(web.getUrl()) && value != null && value.startsWith("{") && value.length() <= 8192) {
                        try { movie = DownloadMetadata.fromTrustedPage(new JSONObject(value)); }
                        catch (org.json.JSONException ignored) { }
                    }
                    result.accept(DownloadMetadata.enrich(supplied,movie));
                });
    }
    // Check after WebView has delivered the tap and the account sheet has animated in.
    private final Runnable checkMenu=this::checkAfterTouch;
    void afterTouch(){web.removeCallbacks(checkMenu);web.postDelayed(checkMenu,450);}
    private void checkAfterTouch(){
        String url=web.getUrl();
        if(!available||url==null||!NavigationPolicy.trusted(url))return;
        web.evaluateJavascript("typeof window.__cinejoyCheckMenu==='function' ? (window.__cinejoyCheckMenu(),true) : false",value->{
            if(!"true".equals(value)&&url.equals(web.getUrl())){
                DebugLog.get(web.getContext()).menuState("adapter unavailable");
                install(url);
            }
        });
    }
    private boolean early(){return WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT);}
    void disconnect(){listener.streamingPlayer(false);web.removeCallbacks(checkMenu);status=available?"Waiting for website":"Update Android System WebView";}
    void install(String url){if(available&&NavigationPolicy.trusted(url))web.evaluateJavascript(script,null);}
}
