package pk.cinejoy.app;

import android.content.*;
import android.net.*;
import android.webkit.WebResourceResponse;
import org.json.JSONObject;
import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;

/** APK fallback plus complete, hash-verified, transactionally staged frontend snapshots. */
final class SiteBundle {
    private static SiteBundle instance;
    static synchronized SiteBundle get(Context c,DebugLog log){if(instance==null)instance=new SiteBundle(c.getApplicationContext(),log);return instance;}
    private final Context context;private final DebugLog log;private final SharedPreferences prefs;private final File storage;
    private final ExecutorService worker=Executors.newSingleThreadExecutor();
    private final AtomicBoolean busy=new AtomicBoolean();
    private final Snapshot packaged;
    private volatile Snapshot active;
    private volatile String status="Ready";
    private volatile boolean dnsIssue;
    private volatile AssetHttp transport;
    private volatile Thread updateThread;
    private volatile boolean cancelled, acceptingCancel;
    private final UpdateProgress progress;
    private final ScheduledExecutorService watchdog=Executors.newSingleThreadScheduledExecutor(r->{Thread t=new Thread(r,"CineJoy-update-watch");t.setDaemon(true);return t;});
    final AtomicInteger served=new AtomicInteger();
    private static final class Snapshot{final File dir;final String html,id;final Set<String> paths;Snapshot(File dir,String html,String id,Set<String> paths){this.dir=dir;this.html=html;this.id=id;this.paths=Collections.unmodifiableSet(paths);}}
    private SiteBundle(Context c,DebugLog l){context=c;log=l;progress=new UpdateProgress(log);prefs=c.getSharedPreferences("asset-updates",0);storage=new File(c.getFilesDir(),"website-assets");
        long deployedAt;
        try {
            JSONObject manifest = new JSONObject(read("site/snapshot.json"));
            deployedAt = manifest.optLong("deployed_at_ms");
            Set<String> paths = new TreeSet<>();
            Iterator<String> keys = manifest.getJSONObject("assets").keys();
            while (keys.hasNext()) paths.add(keys.next());
            packaged = new Snapshot(null, read("site/index.html"), "apk", paths);
        } catch (Exception e) {
            throw new IllegalStateException("The bundled website is incomplete", e);
        }
        adoptAccountFrontend();
        if(prefs.getBoolean("trial",false)){String previous=prefs.getString("previous","apk");prefs.edit().putString("active",previous).putBoolean("trial",false).commit();status="Previous update did not finish opening; restored working assets";log.record("WARN","assets",status);}
        adoptNewerBundle(deployedAt);
        active=loadOrPackaged(prefs.getString("active","apk"));
        // Never delete the APK fallback or the active/previous/pending generations.
        worker.execute(this::cleanup);
    }
    // Saved snapshots use their local download time. Leave later downloads and user
    // choices alone, and only check once per new packaged frontend.
    private void adoptNewerBundle(long deployedAt) {
        if (deployedAt <= prefs.getLong("packaged-deployment", 0)) return;
        SharedPreferences.Editor edit = prefs.edit().putLong("packaged-deployment", deployedAt);
        if (predates("active", deployedAt)) {
            edit.putString("active", "apk").remove("previous");
            status = "Updated the bundled interface";
        }
        if (predates("pending", deployedAt)) edit.remove("pending");
        edit.apply();
    }

    private boolean predates(String key, long deployedAt) {
        String id = prefs.getString(key, "");
        if (!id.matches("bundle-[0-9]{13}")) return false;
        return Long.parseLong(id.substring(7)) < deployedAt;
    }

    private void adoptAccountFrontend() {
        // Older saved shells can still point at the retired account host even after an APK update.
        // Apply this migration once, before a pending snapshot can supersede the new APK bundle.
        String migration = "account-frontend-2026-12";
        if (prefs.getBoolean(migration, false)) return;
        boolean storedAssets = !"apk".equals(prefs.getString("active", "apk")) || pending();
        prefs.edit().putBoolean(migration, true).putString("active", "apk")
                .remove("previous").remove("pending").remove("rejected").remove("checked")
                .putBoolean("trial", false).apply();
        if (storedAssets) {
            status = "Switched to the current account frontend";
            log.record("INFO", "assets", status);
        }
    }
    int count(){return active.paths.size();}
    String html(){return active.html;}
    String source(){return active.dir==null?"APK bundle":"Stored website update";}
    String status(){return source()+" · "+count()+" files\n"+status+(pending()?"\nAn update is ready to apply.":"");}
    boolean busy(){return busy.get();}
    boolean cancelling(){return cancelled&&busy();}
    UpdateProgress.State live(){return progress.snapshot();}
    String liveLog(){return progress.exportText();}
    synchronized void cancel(){if(!busy()||!acceptingCancel||cancelled)return;cancelled=true;status="Cancelling update…";progress.event("WARN","Cancellation requested; keeping current assets");AssetHttp t=transport;if(t!=null)t.cancel();Thread thread=updateThread;if(thread!=null)thread.interrupt();}
    private void checkCancelled()throws InterruptedIOException{if(cancelled||Thread.currentThread().isInterrupted())throw new InterruptedIOException("Update cancelled");}
    boolean pending(){return !prefs.getString("pending","").isEmpty();}
    boolean dnsIssue(){return dnsIssue;}
    boolean auto(){return prefs.getBoolean("auto",true);}
    void auto(boolean value){prefs.edit().putBoolean("auto",value).apply();log.record("INFO","assets","Automatic update checks "+(value?"enabled":"disabled"));}

    boolean manualCheckDue(long now) {
        long firstUse = prefs.getLong("manual-check-start", 0);
        if (firstUse == 0 || firstUse > now) {
            firstUse = now;
            prefs.edit().putLong("manual-check-start", now).apply();
        }
        long checked = prefs.getLong("manual-check-success", firstUse);
        long reminded = prefs.getLong("manual-check-reminder", 0);
        return now - Math.min(now, checked) >= TimeUnit.DAYS.toMillis(7)
                && (reminded > now || now - reminded >= TimeUnit.DAYS.toMillis(1));
    }

    void recordManualReminder(long now) {
        prefs.edit().putLong("manual-check-reminder", now).apply();
    }
    String read(String path)throws IOException{try(InputStream in=context.getAssets().open(path)){return new String(AssetRules.read(in,AssetRules.MAX_FILE),StandardCharsets.UTF_8);}}
    private Snapshot loadOrPackaged(String id){if("apk".equals(id))return packaged;try{return load(id);}catch(Exception e){status="Stored update was invalid; using APK assets";log.record("ERROR","assets",status+" · "+e.getMessage());prefs.edit().putString("active","apk").putBoolean("trial",false).commit();return packaged;}}
    private File directory(String id)throws IOException{if(!id.matches("bundle-[0-9]+"))throw new IOException("Invalid snapshot identity");return new File(storage,id);}
    private Snapshot load(String id)throws IOException{
        File dir=directory(id);Properties hashes=new Properties();try(InputStream in=new FileInputStream(new File(dir,"hashes.properties"))){hashes.load(in);}
        if(hashes.size()<3||hashes.size()>AssetRules.MAX_FILES+1)throw new IOException("Invalid asset manifest");
        Set<String> paths=new TreeSet<>();long total=0;String html=null;
        for(String p:hashes.stringPropertyNames()){
            if(!p.equals("/index.html")&&!AssetRules.allowed(p))throw new IOException("Invalid asset path");
            byte[] data;try(InputStream in=new FileInputStream(new File(dir,p.substring(1)))){data=AssetRules.read(in,AssetRules.MAX_FILE);}
            total+=data.length;if(total>AssetRules.MAX_TOTAL||!AssetRules.hash(data).equals(hashes.getProperty(p)))throw new IOException("Asset integrity check failed");
            if(p.equals("/index.html"))html=new String(data,StandardCharsets.UTF_8);else paths.add(p);
        }
        if(html==null)throw new IOException("Missing entry document");return new Snapshot(dir,html,id,paths);
    }
    synchronized boolean apply(){
        String id=prefs.getString("pending","");if(id.isEmpty()||busy())return false;
        try{Snapshot next=load(id);if(!prefs.edit().putString("previous",active.id).putString("active",id).putBoolean("trial",true).remove("pending").commit())throw new IOException("Cannot save update state");active=next;status="Update applied; checking first page load";log.record("INFO","assets",status);return true;}
        catch(Exception e){status="Update could not be applied; working assets retained";prefs.edit().remove("pending").apply();log.record("ERROR","assets",status+" · "+e.getMessage());return false;}
    }
    synchronized void confirm(){if(prefs.getBoolean("trial",false)){prefs.edit().putBoolean("trial",false).apply();status="Updated frontend opened successfully";log.record("INFO","assets",status);}}
    synchronized boolean rollbackTrial(){if(!prefs.getBoolean("trial",false))return false;String bad=active.id;active=loadOrPackaged(prefs.getString("previous","apk"));prefs.edit().putString("active",active.id).putBoolean("trial",false).putString("rejected",bad).commit();status="Update failed to open; restored previous assets";log.record("WARN","assets",status);return true;}
    synchronized void restorePackaged(){active=packaged;prefs.edit().putString("active","apk").putBoolean("trial",false).remove("pending").commit();status="Restored APK assets";log.record("INFO","assets",status);}
    void autoCheck(){ConnectivityManager cm=(ConnectivityManager)context.getSystemService(Context.CONNECTIVITY_SERVICE);NetworkCapabilities n=cm.getNetworkCapabilities(cm.getActiveNetwork());if(auto()&&n!=null&&n.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)&&!cm.isActiveNetworkMetered()&&System.currentTimeMillis()-prefs.getLong("checked",0)>24L*60*60*1000)check(false,null);}
    void checkManually(java.util.function.Consumer<String> done) {
        check(true, done);
    }
    private synchronized void check(boolean manual,java.util.function.Consumer<String> done){
        if(!busy.compareAndSet(false,true)){if(done!=null)done.accept("An update check is already running");return;}
        cancelled=false;acceptingCancel=true;dnsIssue=false;final AppNetwork network=AppNetwork.get(context);final boolean useSecureDns=!AppDnsResolver.SYSTEM.equals(network.mode());
        final AppDnsResolver updateResolver=network.snapshot();
        progress.start(AppDnsResolver.label(network.mode()));
        status="Checking CineJoy for updates…";prefs.edit().putLong("checked",System.currentTimeMillis()).apply();
        worker.execute(()->{
            File stage=null;updateThread=Thread.currentThread();
            final long deadline=System.nanoTime()+TimeUnit.MINUTES.toNanos(15);
            final AtomicBoolean monitoring=new AtomicBoolean(true);
            ScheduledFuture<?> pulse=watchdog.scheduleWithFixedDelay(()->{
                synchronized(this){
                    if(!monitoring.get())return;
                    progress.heartbeat();
                    if(acceptingCancel&&System.nanoTime()>deadline&&!cancelled){progress.event("ERROR","Update exceeded 15 minutes; cancelling safely");cancel();}
                }
            },1,1,TimeUnit.SECONDS);
            try{
                checkCancelled();transport=new AssetHttp(useSecureDns,log,progress,updateResolver);checkCancelled();
                progress.select("/",0,0);byte[] original=fetch("/",2*1024*1024,false);String html=AssetRules.prepareHtml(new String(original,StandardCharsets.UTF_8));
                progress.select("/service-worker.js",0,0);String sw=new String(fetch("/service-worker.js",2*1024*1024,false),StandardCharsets.UTF_8);
                TreeSet<String> queue=new TreeSet<>(AssetRules.references(sw,"/service-worker.js",false));queue.addAll(AssetRules.references(html,"/index.html",false));
                if(queue.stream().filter(p->p.startsWith("/_app/")).count()<3)throw new IOException("Website asset manifest changed");
                progress.event("INFO","Discovered "+queue.size()+" static assets. Unchanged immutable files can be reused.");
                storage.mkdirs();String id="bundle-"+System.currentTimeMillis();stage=directory(id);if(!stage.mkdir())throw new IOException("Cannot create update directory");
                Properties hashes=new Properties();byte[] htmlBytes=html.getBytes(StandardCharsets.UTF_8);store(stage,"/index.html",htmlBytes);hashes.setProperty("/index.html",AssetRules.hash(htmlBytes));long total=htmlBytes.length;Set<String> donePaths=new HashSet<>();
                while(!queue.isEmpty()){
                    checkCancelled();String p=queue.pollFirst();if(!donePaths.add(p))continue;if(donePaths.size()>AssetRules.MAX_FILES)throw new IOException("Too many frontend assets");
                    status="Preparing website assets · "+(donePaths.size()-1)+" / "+(donePaths.size()+queue.size())+" ready";
                    progress.select(p,donePaths.size()-1,donePaths.size()+queue.size());
                    byte[] data=null;if(p.startsWith("/_app/immutable/"))data=cached(p);boolean reused=data!=null;
                    if(data==null)data=fetch(p,AssetRules.MAX_FILE,true);else progress.phase("Reading bundled copy");
                    checkCancelled();progress.phase("Validating file");AssetRules.validate(p,data,null);total+=data.length;if(total>AssetRules.MAX_TOTAL)throw new IOException("Frontend update exceeds size limit");
                    progress.phase("Saving verified file");store(stage,p,data);hashes.setProperty(p,AssetRules.hash(data));
                    if(p.endsWith(".js")||p.endsWith(".css"))for(String child:AssetRules.references(new String(data,StandardCharsets.UTF_8),p,p.endsWith(".css")))if(!donePaths.contains(child))queue.add(child);
                    progress.ready(p,data.length,reused,donePaths.size(),donePaths.size()+queue.size());
                    status="Preparing website assets · "+donePaths.size()+" / "+(donePaths.size()+queue.size())+" ready";
                }
                checkCancelled();status="Checking website version again…";progress.event("INFO","Checking that the website did not change during this update");
                if(!Arrays.equals(original,fetch("/",2*1024*1024,false))||!sw.equals(new String(fetch("/service-worker.js",2*1024*1024,false),StandardCharsets.UTF_8)))throw new IOException("Website changed during download; check again");
                checkCancelled();progress.phase("Verifying complete snapshot");status="Verifying the downloaded snapshot…";
                try(FileOutputStream out=new FileOutputStream(new File(stage,"hashes.properties"))){hashes.store(out,"CineJoy verified frontend");out.getFD().sync();}
                Snapshot verified=load(id);boolean unchanged=same(verified,active)||pendingSame(verified);
                synchronized(this){
                    checkCancelled();
                    if(unchanged){delete(stage);stage=null;status=pending()?"The latest update is already ready":"Your stored assets are up to date";}
                    else{if(!prefs.edit().putString("pending",id).commit())throw new IOException("Cannot save staged update");stage=null;status="Update ready · "+verified.paths.size()+" files. Apply when you are ready to reload.";}
                    acceptingCancel=false;
                }
                if (manual) prefs.edit().putLong("manual-check-success", System.currentTimeMillis()).apply();
                progress.finish("INFO",status);
            }catch(Exception e){
                if(cancelled||e instanceof InterruptedIOException&&Thread.currentThread().isInterrupted()){status="Update cancelled. Your current assets are unchanged.";progress.finish("WARN",status);}
                else{dnsIssue=UpdateFailure.dns(e);status=UpdateFailure.message(e,useSecureDns);progress.finish("ERROR",status+" · "+progress.snapshot().file+" · "+e.getClass().getSimpleName()+" · "+LogSanitizer.clean(e.getMessage()));}
            }finally{
                synchronized(this){monitoring.set(false);}
                pulse.cancel(false);Thread.interrupted();if(stage!=null)delete(stage);
                synchronized(this){acceptingCancel=false;transport=null;updateThread=null;busy.set(false);}
                if(done!=null)done.accept(status);
            }
        });
    }
    private boolean pendingSame(Snapshot candidate){try{String id=prefs.getString("pending","");return !id.isEmpty()&&same(candidate,load(id));}catch(Exception e){return false;}}
    private boolean same(Snapshot a,Snapshot b)throws IOException{if(!a.html.equals(b.html)||!a.paths.equals(b.paths))return false;for(String p:a.paths)try(InputStream x=open(a,p);InputStream y=open(b,p)){if(!AssetRules.hash(AssetRules.read(x,AssetRules.MAX_FILE)).equals(AssetRules.hash(AssetRules.read(y,AssetRules.MAX_FILE))))return false;}return true;}
    private byte[] cached(String path){for(Snapshot s:new Snapshot[]{active,packaged})if(s.paths.contains(path))try(InputStream in=open(s,path)){return AssetRules.read(in,AssetRules.MAX_FILE);}catch(IOException ignored){}return null;}
    private InputStream open(Snapshot s,String path)throws IOException{return s.dir==null?context.getAssets().open("site"+path):new FileInputStream(new File(s.dir,path.substring(1)));}
    private byte[] fetch(String path,int max,boolean asset)throws IOException{
        String url=AssetRules.BASE+path;
        for(int attempt=0;attempt<4;attempt++){
            checkCancelled();
            // Updates are only public same-origin static assets: no cookies, user data or auth headers.
            URL target=new URL(url);if(!"https".equals(target.getProtocol())||!"cinejoy.pk".equals(target.getHost())||target.getUserInfo()!=null||(target.getPort()!=-1&&target.getPort()!=443))throw new IOException("Update redirected outside CineJoy");
            AssetHttp.Reply response=transport.get(url,max);int code=response.status;
            if(code>=300&&code<400){if(response.location==null)throw new IOException("Missing redirect location");progress.event("WARN","HTTP "+code+" redirect · "+path);url=new URL(target,response.location).toString();continue;}
            if(code!=200)throw new IOException("HTTP "+code+" for "+path);
            if(asset)AssetRules.validate(path,response.bytes,response.mime);return response.bytes;
        }throw new IOException("Too many update redirects");
    }
    private void store(File dir,String path,byte[] data)throws IOException{File f=new File(dir,path.substring(1));File parent=f.getParentFile();if(!parent.isDirectory()&&!parent.mkdirs())throw new IOException("Cannot create asset directory");try(FileOutputStream out=new FileOutputStream(f)){out.write(data);out.getFD().sync();}}
    private void cleanup(){Set<String> keep=new HashSet<>(Arrays.asList(active.id,prefs.getString("previous",""),prefs.getString("pending","")));File[] files=storage.listFiles();if(files!=null)for(File f:files)if(f.getName().matches("bundle-[0-9]+")&&!keep.contains(f.getName()))delete(f);}
    private void delete(File file){File[] children=file.listFiles();if(children!=null)for(File child:children)delete(child);if(file.exists()&&!file.delete())log.record("WARN","assets","Could not remove unused update file");}
    WebResourceResponse intercept(String url,boolean mainFrame){String path=NavigationPolicy.path(url);if(path==null)return null;Snapshot s=active;
        try{InputStream in;String type;if(mainFrame&&NavigationPolicy.page(path)){in=new ByteArrayInputStream(s.html.getBytes(StandardCharsets.UTF_8));type="text/html";}else{if(!s.paths.contains(path))return null;in=open(s,path);type=mime(path);}
            served.incrementAndGet();log.record("INFO","asset-local",path);Map<String,String> headers=new HashMap<>();headers.put("Cache-Control","no-store");return new WebResourceResponse(type,type.startsWith("text/")||path.endsWith(".js")?"UTF-8":null,200,"OK",headers,in);
        }catch(IOException e){log.record("ERROR","asset-local","Failed to load "+path+" · "+e.getClass().getSimpleName());return null;}
    }
    static String mime(String p){if(p.endsWith(".js"))return "application/javascript";if(p.endsWith(".css"))return "text/css";if(p.endsWith(".svg"))return "image/svg+xml";if(p.endsWith(".png"))return "image/png";if(p.endsWith(".gif"))return "image/gif";if(p.endsWith(".webp"))return "image/webp";if(p.endsWith(".ico"))return "image/x-icon";if(p.endsWith(".woff2"))return "font/woff2";if(p.endsWith(".woff"))return "font/woff";if(p.endsWith(".ttf"))return "font/ttf";if(p.endsWith(".otf"))return "font/otf";if(p.endsWith(".json"))return "application/json";if(p.endsWith(".wasm"))return "application/wasm";return "application/octet-stream";}
}
