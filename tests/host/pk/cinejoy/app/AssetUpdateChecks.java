package pk.cinejoy.app;
import android.content.Context;
import java.io.*;import java.net.*;import java.nio.file.*;import java.nio.charset.StandardCharsets;import java.util.*;import java.util.concurrent.*;
public class AssetUpdateChecks {
 static final Map<String,byte[]> server=new ConcurrentHashMap<>();static volatile String failure,redirect;static volatile boolean dnsBlocked;static int checks;
 static void expect(boolean ok,String label){checks++;if(!ok)throw new AssertionError(label);}
 static String html(String version){return "<!DOCTYPE html><html><head></head><body><script>Promise.all([import('/_app/immutable/entry/start."+version+".js'),import('/_app/immutable/entry/app."+version+".js')]);if ('serviceWorker' in navigator) { navigator.serviceWorker.register('/service-worker.js'); }</script></body></html>";}
 static byte[] bytes(String s){return s.getBytes(StandardCharsets.UTF_8);}
 static void deploy(String v){server.clear();server.put("/",bytes(html(v)));server.put("/service-worker.js",bytes("const assets=['/_app/immutable/entry/start."+v+".js','/_app/immutable/entry/app."+v+".js','/_app/immutable/chunks/child."+v+".js','/assets/theme.css'];"));server.put("/_app/immutable/entry/start."+v+".js",bytes("import '../chunks/child."+v+".js';"));server.put("/_app/immutable/entry/app."+v+".js",bytes("export const version='"+v+"';"));server.put("/_app/immutable/chunks/child."+v+".js",bytes("export const ok=true;"));server.put("/assets/theme.css",bytes("body{color:white}"));}
 static SiteBundle newProcess(Context c)throws Exception{java.lang.reflect.Field f=SiteBundle.class.getDeclaredField("instance");f.setAccessible(true);f.set(null,null);return SiteBundle.get(c,new DebugLog());}
 static void check(SiteBundle b)throws Exception{CountDownLatch latch=new CountDownLatch(1);b.checkManually(s->latch.countDown());expect(latch.await(10,TimeUnit.SECONDS),"update completes");}
 public static void main(String[] args)throws Exception{
  URL.setURLStreamHandlerFactory(protocol->protocol.equals("https")?new URLStreamHandler(){protected URLConnection openConnection(URL url){return new HttpURLConnection(url){
   public void disconnect(){}public boolean usingProxy(){return false;}public void connect(){}
   public int getResponseCode()throws IOException{if(dnsBlocked)throw new ConnectException("Failed to connect to cinejoy.pk/0.0.0.0:443");return url.getPath().equals(redirect)?302:url.getPath().equals(failure)?503:server.containsKey(url.getPath())?200:404;}
   public String getHeaderField(String name){return name.equals("Location")?"https://evil.invalid/steal.js":null;}
   public String getContentType(){return url.getPath().endsWith(".css")?"text/css":url.getPath().endsWith(".js")?"application/javascript":"text/html";}
   public InputStream getInputStream(){return new ByteArrayInputStream(server.getOrDefault(url.getPath(),new byte[0]));}
  };}}:null);
  Path root=Files.createTempDirectory("cinejoy-update-tests"),assets=root.resolve("assets/site");Files.createDirectories(assets);
  Files.writeString(assets.resolve("index.html"),AssetRules.prepareHtml(html("old")));Files.writeString(assets.resolve("snapshot.json"),"{\"assets\":{}}");
  Context context=new Context(root.resolve("data").toFile(),root.resolve("assets").toFile());SiteBundle b=SiteBundle.get(context,new DebugLog());String old=b.html();
  deploy("one");AssetHttp.blockNext=true;CountDownLatch stopped=new CountDownLatch(1);b.checkManually(x->stopped.countDown());long until=System.nanoTime()+TimeUnit.SECONDS.toNanos(2);while(!AssetHttp.waiting&&System.nanoTime()<until)Thread.sleep(5);expect(AssetHttp.waiting,"transfer started before cancel");b.cancel();expect(stopped.await(2,TimeUnit.SECONDS),"cancel promptly finishes worker");expect(!b.busy()&&!b.pending()&&b.html().equals(old),"cancel keeps active snapshot");expect(b.liveLog().contains("WARN")&&b.liveLog().contains("cancelled"),"cancel is visible and exportable without debug enabled");
  dnsBlocked=true;check(b);expect(b.dnsIssue(),"zero DNS address detected");expect(b.status().contains("DNS & connection")&&!b.status().contains("0.0.0.0:443"),"actionable status without raw connection exception");expect(!b.pending()&&b.html().equals(old),"DNS failure retains bundle");expect(AppNetwork.mode.equals("system"),"alternate DNS starts opt-in");expect(AppNetwork.setMode("cloudflare"),"alternate DNS setting retained");check(b);expect(b.status().contains("Try another network"),"secure DNS failure has different recovery hint");AppNetwork.setMode("system");dnsBlocked=false;
  check(b);expect(b.pending(),"complete update staged");expect(b.live().completed==b.live().total&&b.live().downloaded>0,"completed counters reflect verified assets");expect(b.liveLog().contains("/assets/theme.css"),"current asset names are exportable");expect(b.html().equals(old),"staging leaves current page assets alone");expect(b.apply(),"verified update applies");expect(b.html().contains("app.one.js"),"new document active");expect(b.rollbackTrial(),"failed first load rolls back");expect(b.html().equals(old),"rollback restores exact old document");
  check(b);expect(b.apply(),"second apply");b.confirm();expect(!b.rollbackTrial(),"successful load confirms update");
  String good=b.html();failure="/assets/theme.css";deploy("two");check(b);expect(!b.pending()&&b.html().equals(good),"503 stylesheet retains working snapshot");failure=null;
  server.put("/assets/theme.css",bytes("<!doctype html><html>unavailable</html>"));check(b);expect(!b.pending()&&b.html().equals(good),"HTML stylesheet retains working snapshot");
  deploy("two");redirect="/assets/theme.css";check(b);expect(!b.pending(),"cross-origin asset redirect rejected");redirect=null;
  check(b);String staged=context.getSharedPreferences("asset-updates",0).getString("pending","");Files.writeString(root.resolve("data/website-assets").resolve(staged).resolve("assets/theme.css"),"corrupted");expect(!b.apply()&&b.html().equals(good),"corrupted pending snapshot never activated");
  check(b);expect(b.apply(),"clean update applied after corruption");b=newProcess(context);expect(b.html().equals(good),"unconfirmed update rolls back after process restart");
  check(b);expect(b.apply(),"apply then confirm");b.confirm();String next=b.html();b=newProcess(context);expect(b.html().equals(next),"confirmed snapshot survives restart");
  check(b);expect(!b.pending(),"unchanged assets do not stage duplicates");b.restorePackaged();expect(b.html().equals(old),"manual restore returns APK fallback");
  check(b);expect(b.apply(),"newer saved UI applied");b.confirm();
  Files.writeString(assets.resolve("snapshot.json"),"{\"assets\":{},\"deployed_at_ms\":1700000000000}");
  b=newProcess(context);expect(b.html().equals(next),"keep a newer saved UI");
  context.getSharedPreferences("asset-updates",0).edit().putString("pending","bundle-1600000000000").commit();
  Files.writeString(assets.resolve("snapshot.json"),"{\"assets\":{},\"deployed_at_ms\":"+(System.currentTimeMillis()+1000)+"}");
  b=newProcess(context);expect(b.html().equals(old)&&!b.pending(),"newer APK replaces older active and pending UIs");
  System.out.println("PASS: "+checks+" real updater transaction checks: staged apply, rollback, 503/HTML, redirect, corruption, restart, unchanged and restore");System.exit(0);
 }
}
