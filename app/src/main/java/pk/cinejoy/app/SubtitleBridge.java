package pk.cinejoy.app;

import android.os.*;
import android.webkit.WebView;
import androidx.webkit.*;
import okhttp3.*;
import org.json.JSONObject;
import java.io.*;
import java.net.*;
import java.util.*;
import java.util.concurrent.*;

/** Fetch bounded subtitle text for the trusted player and return it to that same document. */
final class SubtitleBridge {
    private final WebView web;private final DebugLog log;private final String script;
    private final Handler ui=new Handler(Looper.getMainLooper());
    private final Set<Call> calls=Collections.synchronizedSet(new HashSet<>());
    private final ExecutorService workers=Executors.newFixedThreadPool(2);
    private final OkHttpClient client;private boolean supported;private volatile boolean closed;private int generation;
    SubtitleBridge(WebView web,DebugLog log,String script){
        this.web=web;this.log=log;this.script=script;
        client=new OkHttpClient.Builder().connectTimeout(8,TimeUnit.SECONDS).readTimeout(8,TimeUnit.SECONDS).callTimeout(20,TimeUnit.SECONDS)
            .followRedirects(false).followSslRedirects(false).retryOnConnectionFailure(false)
.dns(AppNetwork.get(web.getContext()).dns()).proxy(java.net.Proxy.NO_PROXY).build();
        if(!WebViewFeature.isFeatureSupported(WebViewFeature.WEB_MESSAGE_LISTENER))return;
        Set<String> origins=new HashSet<>(Arrays.asList("https://cinejoy.pk","https://www.cinejoy.pk"));
        WebViewCompat.addWebMessageListener(web,"CineJoySubtitles",origins,(view,message,origin,main,reply)->{
            if(closed||!main||!NavigationPolicy.trusted(origin.toString())||!NavigationPolicy.watch(NavigationPolicy.path(view.getUrl())))return;
            String raw=message.getData();if(raw==null||raw.length()>12000)return;
            try{
                JSONObject j=new JSONObject(raw);String id=j.optString("id"),url=j.optString("url");
                if(!id.matches("[a-zA-Z0-9-]{1,80}")||!SubtitlePolicy.allowed(url))return;
                if(calls.size()>=2){reply.postMessage(result(id,null,"Subtitle loader is busy"));return;}
                int document=generation;Call call=client.newCall(request(url));calls.add(call);
                log.record("INFO","subtitle","Loading subtitle · "+LogSanitizer.url(url));
                workers.execute(()->{
                    String text=null,error=null;
                    try{text=load(call);log.record("INFO","subtitle","Subtitle ready · "+text.length()+" characters · "+LogSanitizer.url(url));}
                    catch(Exception e){error=e instanceof IOException?e.getMessage():e.getClass().getSimpleName();log.record("WARN","subtitle","Subtitle unavailable · "+LogSanitizer.url(url)+" · "+error);}
                    finally{calls.remove(call);}
                    String value=result(id,text,error);
                    ui.post(()->{if(!closed&&generation==document)reply.postMessage(value);});
                });
            }catch(Exception e){log.record("WARN","subtitle","Ignored invalid subtitle request");}
        });supported=true;
        if(WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT))WebViewCompat.addDocumentStartJavaScript(web,script,origins);
    }
    private Request request(String url){return new Request.Builder().url(url).header("Accept","text/vtt, application/x-subrip, text/plain;q=0.9").get().build();}
    private String load(Call first)throws IOException{
        Call call=first;long deadline=SystemClock.elapsedRealtime()+20000;
        try{
            for(int redirects=0;redirects<4;redirects++){
                if(closed||first.isCanceled())throw new IOException("Subtitle request cancelled");
                long left=deadline-SystemClock.elapsedRealtime();if(left<=0)throw new IOException("Subtitle request timed out");call.timeout().timeout(left,TimeUnit.MILLISECONDS);
                try(Response response=call.execute()){
                    if(response.isRedirect()){
                        String target=response.header("Location");HttpUrl resolved=target==null?null:response.request().url().resolve(target);
                        if(resolved==null||!SubtitlePolicy.allowed(resolved.toString()))throw new IOException("Unsupported subtitle redirect");
                        if(call!=first)calls.remove(call);call=client.newCall(request(resolved.toString()));calls.add(call);continue;
                    }
                    if(!response.isSuccessful())throw new IOException("Provider HTTP "+response.code());
                    ResponseBody body=response.body();if(body==null)throw new IOException("Empty subtitle response");
                    if(body.contentLength()>SubtitlePolicy.MAX_BYTES)throw new IOException("Subtitle file is too large");
                    ByteArrayOutputStream out=new ByteArrayOutputStream();byte[] b=new byte[8192];
                    try(InputStream in=body.byteStream()){int n;while((n=in.read(b))!=-1){if(out.size()+n>SubtitlePolicy.MAX_BYTES)throw new IOException("Subtitle file is too large");out.write(b,0,n);}}
                    return SubtitlePolicy.vtt(out.toByteArray());
                }
            }throw new IOException("Too many subtitle redirects");
        }finally{if(call!=first)calls.remove(call);}
    }
    private static String result(String id,String vtt,String error){try{JSONObject j=new JSONObject().put("id",id);if(vtt!=null)j.put("vtt",vtt);else j.put("error",error==null?"Subtitle unavailable":error);return j.toString();}catch(Exception e){return "{}";}}
    void install(String url){if(supported&&NavigationPolicy.trusted(url))web.evaluateJavascript(script,null);}
    void reset(){generation++;synchronized(calls){for(Call c:calls)c.cancel();}calls.clear();}
    void networkChanged(){reset();client.connectionPool().evictAll();}
    void close(){closed=true;reset();workers.shutdownNow();ui.removeCallbacksAndMessages(null);client.connectionPool().evictAll();}
}
