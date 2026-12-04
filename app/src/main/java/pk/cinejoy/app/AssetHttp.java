package pk.cinejoy.app;

import okhttp3.*;
import java.io.*;
import java.net.*;
import java.util.List;
import java.util.concurrent.TimeUnit;

/** Observable, cancellable public-asset requests with normal HTTPS verification. */
final class AssetHttp {
    static final class Reply {
        final int status;final String location,mime;final byte[] bytes;
        Reply(int status,String location,String mime,byte[] bytes){this.status=status;this.location=location;this.mime=mime;this.bytes=bytes;}
    }
    private final OkHttpClient client;private final UpdateProgress progress;
    private volatile Call activeCall;private volatile boolean cancelled;
    AssetHttp(boolean secure,DebugLog log){this(secure,log,new UpdateProgress(log));}
    AssetHttp(boolean secure,DebugLog log,UpdateProgress progress){this(secure,log,progress,null);}
    AssetHttp(boolean secure,DebugLog log,UpdateProgress progress,Dns appDns){this.progress=progress;
        OkHttpClient.Builder base=new OkHttpClient.Builder().connectTimeout(12,TimeUnit.SECONDS).readTimeout(20,TimeUnit.SECONDS).callTimeout(180,TimeUnit.SECONDS)
            .followRedirects(false).followSslRedirects(false).cookieJar(CookieJar.NO_COOKIES);
        Dns resolver=appDns!=null?appDns:secure?new AppDnsResolver(AppDnsResolver.CLOUDFLARE,(level,message)->log.record(level,"update-dns",message)):Dns.SYSTEM;
        if(secure||appDns!=null)base.proxy(Proxy.NO_PROXY);
        client=base.callTimeout(180,TimeUnit.SECONDS).dns(new UpdateDns(resolver,secure,log,()->cancelled)).eventListener(new okhttp3.EventListener(){
            @Override public void dnsStart(Call call,String host){progress.phase("Resolving DNS");progress.event("INFO","Resolving "+host);}
            @Override public void dnsEnd(Call call,String host,List<InetAddress> addresses){progress.event("INFO","DNS ready · "+addresses.size()+" address(es)");}
            @Override public void connectStart(Call call,InetSocketAddress address,Proxy proxy){progress.phase("Connecting to server");progress.event("INFO","Connecting · "+(address.getAddress() instanceof Inet6Address?"IPv6":"IPv4"));}
            @Override public void secureConnectStart(Call call){progress.phase("Checking HTTPS connection");}
            @Override public void secureConnectEnd(Call call,Handshake handshake){progress.event("INFO","HTTPS connection verified");}
            @Override public void requestHeadersEnd(Call call,Request request){progress.phase("Waiting for server response");}
            @Override public void responseHeadersEnd(Call call,Response response){progress.event(response.code()>=500?"ERROR":response.code()>=400?"WARN":"INFO","HTTP "+response.code()+" · "+response.request().url().encodedPath());progress.phase("Opening response body");}
            @Override public void connectFailed(Call call,InetSocketAddress address,Proxy proxy,Protocol protocol,IOException error){if(!cancelled)progress.event("WARN","Connection attempt failed · "+error.getClass().getSimpleName());}
            @Override public void callFailed(Call call,IOException error){if(!cancelled)progress.event("ERROR","Request failed · "+call.request().url().encodedPath()+" · "+error.getClass().getSimpleName());}
        }).build();
    }
    void cancel(){cancelled=true;Call c=activeCall;if(c!=null)c.cancel();client.dispatcher().cancelAll();}
    Reply get(String url,int max)throws IOException{
        requireOrigin(url);checkCancelled();progress.network(URI.create(url).getPath());
        Request request=new Request.Builder().url(url).header("Cache-Control","no-cache").header("User-Agent","CineJoyHybrid/3.0.0 Rust-core Android asset updater").get().build();
        Call call=client.newCall(request);activeCall=call;
        try{checkCancelled();try(Response response=call.execute()){
            int code=response.code();byte[] data=new byte[0];
            if(code==200){ResponseBody body=response.body();if(body==null)throw new IOException("Missing response body");long expected=body.contentLength();if(expected>max)throw new IOException("Asset size limit exceeded");
                progress.bytes(0,expected);
                try(InputStream in=body.byteStream();ByteArrayOutputStream out=new ByteArrayOutputStream()){
                    byte[] buffer=new byte[16384];int n;while((n=in.read(buffer))!=-1){checkCancelled();if(out.size()+n>max)throw new IOException("Asset size limit exceeded");out.write(buffer,0,n);progress.bytes(out.size(),expected);}data=out.toByteArray();
                }
                progress.event("INFO","Received "+UpdateProgress.bytes(data.length)+" · "+request.url().encodedPath());
            }
            return new Reply(code,response.header("Location"),response.header("Content-Type"),data);
        }}finally{activeCall=null;}
    }
    private void checkCancelled()throws InterruptedIOException{if(cancelled||Thread.currentThread().isInterrupted())throw new InterruptedIOException("Update cancelled");}
    static void requireOrigin(String url)throws IOException{
        try{URI uri=new URI(url);if(!"https".equalsIgnoreCase(uri.getScheme())||!"cinejoy.pk".equalsIgnoreCase(uri.getHost())||uri.getRawUserInfo()!=null||(uri.getPort()!=-1&&uri.getPort()!=443))throw new IOException("Update redirected outside CineJoy");}
        catch(URISyntaxException e){throw new IOException("Invalid update URL",e);}
    }
}
