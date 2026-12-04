package pk.cinejoy.app;

import android.webkit.*;
import okhttp3.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.TimeUnit;

/** Fetches credential-free public flags/intro metadata with bounded, verified HTTPS. */
final class PublicResources {
    private final AppNetwork network;private final DebugLog log;private volatile OkHttpClient client;
    private final Map<String,byte[]> flags=new LinkedHashMap<String,byte[]>(64,.75f,true){protected boolean removeEldestEntry(Map.Entry<String,byte[]> e){return size()>64;}};
    PublicResources(AppNetwork network,DebugLog log){this.network=network;this.log=log;reset();}
    PublicResources(AppNetwork network,DebugLog log,OkHttpClient client){this.network=network;this.log=log;this.client=client;}
    void reset(){OkHttpClient old=client;if(old!=null){old.dispatcher().cancelAll();old.connectionPool().evictAll();}client=new OkHttpClient.Builder().dns(network.dns()).proxy(java.net.Proxy.NO_PROXY).cookieJar(CookieJar.NO_COOKIES).followRedirects(false).followSslRedirects(false).connectTimeout(6,TimeUnit.SECONDS).readTimeout(8,TimeUnit.SECONDS).callTimeout(12,TimeUnit.SECONDS).build();}
    WebResourceResponse intercept(WebResourceRequest request){
        if(request.isForMainFrame()||!"GET".equals(request.getMethod()))return null;
        String url=request.getUrl().toString(),mime=PublicResourcePolicy.mime(url),origin=PublicResourcePolicy.origin(request.getRequestHeaders());
        if(mime==null||origin==null)return null;
        try{
            if("image/png".equals(mime))synchronized(flags){byte[] cached=flags.get(url);if(cached!=null)return response(200,"OK",mime,origin,cached);}
            try(Response r=client.newCall(new Request.Builder().url(url).header("Accept",mime).get().build()).execute()){
                int code=r.code();log.record(code>=500?"ERROR":code>=400?"WARN":"INFO","public-resource",request.getUrl().getHost()+" · HTTP "+code);
                if(code>=300&&code<400)return response(502,"Redirect not permitted",mime,origin,new byte[0]);
                byte[] data=read(r.body(),512*1024);
                if(code==200){
                    if("image/png".equals(mime)){byte[] sig={(byte)137,80,78,71,13,10,26,10};if(data.length<8||!Arrays.equals(Arrays.copyOf(data,8),sig))throw new IOException("Invalid flag image");synchronized(flags){flags.put(url,data);}}
                    else new org.json.JSONObject(new String(data,StandardCharsets.UTF_8));
                }
                // Preserve 404/403/503: an absent skip segment is not a DNS error.
                return response(code,"Upstream response",mime,origin,data);
            }
        }catch(Exception e){log.record("WARN","public-resource",request.getUrl().getHost()+" · "+e.getClass().getSimpleName());return response(502,"Resource unavailable",mime,origin,new byte[0]);}
    }
    private static byte[] read(ResponseBody body,int max)throws IOException {
        if(body==null)return new byte[0];if(body.contentLength()>max)throw new IOException("Resource too large");
        try(InputStream in=body.byteStream();ByteArrayOutputStream out=new ByteArrayOutputStream()){byte[] b=new byte[8192];int n;while((n=in.read(b))!=-1){if(out.size()+n>max)throw new IOException("Resource too large");out.write(b,0,n);}return out.toByteArray();}
    }
    private static WebResourceResponse response(int code,String reason,String mime,String origin,byte[] data){
        Map<String,String> headers=new HashMap<>();headers.put("Access-Control-Allow-Origin",origin);headers.put("Vary","Origin");headers.put("Cache-Control","no-store");headers.put("X-Content-Type-Options","nosniff");
        return new WebResourceResponse(mime,"application/json".equals(mime)?"UTF-8":null,code,reason,headers,new ByteArrayInputStream(data));
    }
    void close(){client.dispatcher().cancelAll();client.connectionPool().evictAll();}
}
