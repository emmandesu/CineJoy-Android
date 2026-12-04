package pk.cinejoy.app;

import com.sun.net.httpserver.HttpServer;
import okhttp3.*;
import java.io.*;
import java.net.*;
import java.lang.reflect.Field;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;

/** Production reader against loopback HTTP fixtures; no external server or Android device. */
public final class UpdateProgressChecks {
    private static int checks;
    private static void expect(boolean ok,String label){checks++;if(!ok)throw new AssertionError(label);}
    private static AssetHttp fixture(int port,UpdateProgress progress)throws Exception{
        AssetHttp http=new AssetHttp(false,new DebugLog(),progress);
        Field f=AssetHttp.class.getDeclaredField("client");f.setAccessible(true);
        OkHttpClient client=(OkHttpClient)f.get(http);
        // Test-only transport substitution. Production continues to enforce HTTPS and CineJoy origin.
        f.set(http,client.newBuilder().dns(Dns.SYSTEM).addInterceptor(chain->chain.proceed(chain.request().newBuilder()
            .url("http://127.0.0.1:"+port+chain.request().url().encodedPath()).build())).build());
        return http;
    }
    public static void main(String[] args)throws Exception{
        AtomicLong time=new AtomicLong(1000);UpdateProgress p=new UpdateProgress(new DebugLog(),time::get);
        p.start("fixture DNS");p.select("/assets/style.css",153,185);p.network("/assets/style.css");p.bytes(1024,4096);
        expect(p.snapshot().percent()==25,"percentage uses actual bytes");
        expect(p.snapshot().detail().contains("153 / 185")&&p.snapshot().detail().contains("style.css"),"file and completed count remain visible");
        time.addAndGet(11000);p.heartbeat();
        expect(p.exportText().contains("WARN  Still waiting")&&p.snapshot().quiet==11,"stalled phase warns after ten seconds");
        int count=p.snapshot().events.size();p.heartbeat();expect(p.snapshot().events.size()==count,"warning is throttled");
        p.bytes(2048,-1);expect(p.snapshot().percent()==-1&&p.snapshot().quiet==0,"unknown size is indeterminate; new bytes reset waiting timer");
        p.ready("/assets/style.css",4096,false,154,185);p.ready("/cached.js",512,true,155,185);
        expect(p.snapshot().downloaded==1&&p.snapshot().reused==1,"download and reuse counts are separate");
        p.event("ERROR","https://cinejoy.pk/x?token=secretvalue");expect(!p.exportText().contains("secretvalue"),"live export sanitises secrets");
        for(int i=0;i<300;i++)p.event("INFO","row "+i);
        expect(p.snapshot().events.size()==240,"feed remains bounded");p.finish("INFO","Done");time.addAndGet(60000);count=p.snapshot().events.size();p.heartbeat();
        expect(!p.snapshot().running&&p.snapshot().events.size()==count,"finished job does not emit waiting warnings");
        p.start("new check");expect(p.snapshot().events.size()==1&&p.snapshot().downloaded==0,"new check resets feed and counters");

        long start=System.nanoTime();boolean timedOut=false;
        try{BoundedLookup.run(()->{Thread.sleep(5000);return 1;},()->false,100);}catch(SocketTimeoutException expected){timedOut=true;}
        expect(timedOut&&TimeUnit.NANOSECONDS.toMillis(System.nanoTime()-start)<1500,"DNS deadline releases updater promptly");
        boolean cancelled=false;try{BoundedLookup.run(()->1,()->true,1000);}catch(InterruptedIOException expected){cancelled=true;}
        expect(cancelled,"DNS cancellation is observed");expect(BoundedLookup.run(()->7,()->false,1000)==7,"DNS workers remain usable after cancellation");

        HttpServer server=HttpServer.create(new InetSocketAddress("127.0.0.1",0),0);
        ExecutorService serving=Executors.newCachedThreadPool();server.setExecutor(serving);
        CountDownLatch stalled=new CountDownLatch(1),release=new CountDownLatch(1);
        server.createContext("/large.css",x->{try{x.sendResponseHeaders(200,1024*1024);byte[] chunk=new byte[16384];for(int i=0;i<64;i++){x.getResponseBody().write(chunk);x.getResponseBody().flush();Thread.sleep(12);}}catch(Exception ignored){}finally{x.close();}});
        server.createContext("/unknown.css",x->{try{x.sendResponseHeaders(200,0);x.getResponseBody().write(new byte[32000]);}finally{x.close();}});
        server.createContext("/huge.css",x->{try{x.sendResponseHeaders(200,50000);}finally{x.close();}});
        server.createContext("/error.css",x->{try{x.sendResponseHeaders(503,-1);}finally{x.close();}});
        server.createContext("/stall.css",x->{try{stalled.countDown();release.await(10,TimeUnit.SECONDS);x.sendResponseHeaders(200,-1);}catch(Exception ignored){}finally{x.close();}});
        server.start();ExecutorService worker=Executors.newSingleThreadExecutor();int port=server.getAddress().getPort();
        try{
            UpdateProgress live=new UpdateProgress(new DebugLog());live.start("fixture");AssetHttp http=fixture(port,live);
            Future<AssetHttp.Reply> transfer=worker.submit(()->http.get("https://cinejoy.pk/large.css",2*1024*1024));
            long deadline=System.nanoTime()+TimeUnit.SECONDS.toNanos(3);while(live.snapshot().received==0&&!transfer.isDone()&&System.nanoTime()<deadline)Thread.sleep(10);
            expect(live.snapshot().received>0&&!transfer.isDone(),"actual reader publishes bytes before download completes");
            expect(transfer.get(5,TimeUnit.SECONDS).bytes.length==1024*1024&&live.snapshot().received==1024*1024,"all bytes received and counted");
            expect(live.exportText().contains("HTTP 200")&&live.exportText().contains("Received 1.00 MB"),"HTTP status and file completion reach feed");
            expect(http.get("https://cinejoy.pk/unknown.css",50000).bytes.length==32000&&live.snapshot().length==-1,"chunked unknown-length response supported");
            boolean capped=false;try{http.get("https://cinejoy.pk/huge.css",1000);}catch(IOException expected){capped=true;}expect(capped,"declared oversize body is rejected");
            expect(http.get("https://cinejoy.pk/error.css",1000).status==503&&live.exportText().contains("ERROR  HTTP 503"),"server error is displayed with severity");
            Future<AssetHttp.Reply> blocked=worker.submit(()->http.get("https://cinejoy.pk/stall.css",1000));expect(stalled.await(2,TimeUnit.SECONDS),"request reaches stalled server");
            http.cancel();boolean stopped=false;try{blocked.get(2,TimeUnit.SECONDS);}catch(ExecutionException expected){stopped=expected.getCause() instanceof IOException;}
            expect(stopped,"cancel interrupts actual blocked network request");
        }finally{release.countDown();worker.shutdownNow();server.stop(0);serving.shutdownNow();}
        System.out.println("PASS: "+checks+" live-progress, warning, export, DNS deadline, streamed-byte and network-cancellation checks");
    }
}
