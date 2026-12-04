package pk.cinejoy.app;

import android.webkit.WebView;
import androidx.webkit.WebViewCompat;
import androidx.webkit.WebViewFeature;
import java.util.Arrays;
import java.util.HashSet;
import java.util.function.Consumer;
import org.json.JSONObject;

/** Installed before navigation; never exposes a Java object to untrusted frames. */
final class SiteBridge {
    interface Listener {
        void download(String url,String name,DownloadMetadata movie);
        void downloadIntent(boolean active,DownloadMetadata movie);
        void externalLink(String url);
        void popupAttempt(String url);
        void tools();
        void downloads();
    }
    private final WebView web;
    private final String script;
    private final Listener listener;
    private boolean available;
    String status="WebView update required";
    SiteBridge(WebView web,String script,Listener listener){
        this.web=web;this.script=script;this.listener=listener;
        if(!WebViewFeature.isFeatureSupported(WebViewFeature.WEB_MESSAGE_LISTENER))return;
        HashSet<String> origins=new HashSet<>(Arrays.asList("https://cinejoy.pk","https://www.cinejoy.pk"));
        WebViewCompat.addWebMessageListener(web,"CineJoyNative",origins,(view,message,origin,mainFrame,reply)->{
            if(!mainFrame||!NavigationPolicy.trusted(origin.toString())||!NavigationPolicy.trusted(view.getUrl()))return;
            String data=message.getData();if(data==null||data.length()>12288)return;
            try {
                JSONObject json=new JSONObject(data);String type=json.optString("type");
                switch(type){
                    case "ready":status="Connected · "+(early()?"document start":"page fallback");break;
                    case "download":listener.download(json.optString("url"),json.optString("name"),DownloadMetadata.fromPage(json.optJSONObject("movie"),view.getUrl()));break;
                    case "download-intent":listener.downloadIntent(json.optBoolean("active",true),DownloadMetadata.fromPage(json.optJSONObject("movie"),view.getUrl()));break;
                    case "external-link":listener.externalLink(json.optString("url"));break;
                    case "popup-attempt":listener.popupAttempt(json.optString("url"));break;
                    case "tools":listener.tools();break;
                    case "downloads":listener.downloads();break;
                }
            }catch(Exception ignored){status="Ignored invalid website message";}
        });
        available=true;
        if(early())WebViewCompat.addDocumentStartJavaScript(web,script,origins);
    }
    void movieForDownload(String page, DownloadMetadata supplied, Consumer<DownloadMetadata> result) {
        if (supplied != null || !NavigationPolicy.trusted(page)) {
            result.accept(supplied);
            return;
        }
        web.evaluateJavascript("typeof window.__cinejoyDownloadMovie==='function'?window.__cinejoyDownloadMovie():null",
                value -> {
                    DownloadMetadata movie = null;
                    if (page.equals(web.getUrl()) && value != null && value.startsWith("{") && value.length() <= 8192) {
                        try { movie = DownloadMetadata.fromPage(new JSONObject(value), page); }
                        catch (org.json.JSONException ignored) { }
                    }
                    result.accept(movie);
                });
    }
    private boolean early(){return WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT);}
    void disconnect(){status=available?"Waiting for website":"Update Android System WebView";}
    void install(String url){if(available&&NavigationPolicy.trusted(url))web.evaluateJavascript(script,null);}
}
