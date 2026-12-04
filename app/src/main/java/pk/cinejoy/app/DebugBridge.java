package pk.cinejoy.app;

import android.webkit.WebView;
import androidx.webkit.*;
import java.util.*;
import org.json.JSONObject;

final class DebugBridge {
    private final WebView web;private final DebugLog log;private final String script;private boolean supported;
    DebugBridge(WebView web,DebugLog log,String script){this.web=web;this.log=log;this.script=script;
        if(!WebViewFeature.isFeatureSupported(WebViewFeature.WEB_MESSAGE_LISTENER)){log.record("WARN","debug","Update Android System WebView for detailed resource logging");return;}
        Set<String> origins=new HashSet<>(Arrays.asList("https://cinejoy.pk","https://www.cinejoy.pk"));
        WebViewCompat.addWebMessageListener(web,"CineJoyDebug",origins,(view,message,origin,main,reply)->{
            if(!main||!NavigationPolicy.trusted(origin.toString())||!NavigationPolicy.trusted(view.getUrl()))return;
            String value=message.getData();if(value==null||value.length()>8192)return;
            try{JSONObject j=new JSONObject(value);if("ready".equals(j.optString("type"))){sync();return;}if(log.enabled())log.record(j.optString("level"),j.optString("source"),j.optString("message"));}catch(Exception ignored){}
        });supported=true;
        if(WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT))WebViewCompat.addDocumentStartJavaScript(web,script,origins);
    }
    void install(String url){if(supported&&NavigationPolicy.trusted(url)){web.evaluateJavascript(script,null);sync();}}
    void sync(){if(supported)web.evaluateJavascript("window.__cinejoySetDebug && window.__cinejoySetDebug("+log.enabled()+")",null);}
}
