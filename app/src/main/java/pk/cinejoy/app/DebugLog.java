package pk.cinejoy.app;

import android.content.*;
import android.os.Build;
import android.webkit.WebView;
import org.json.JSONObject;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.*;
import java.util.concurrent.*;
import java.util.zip.*;

/** Process-wide, opt-in, bounded and serialized file log in private app data. */
final class DebugLog {
    private static DebugLog instance;
    static synchronized DebugLog get(Context c){if(instance==null)instance=new DebugLog(c.getApplicationContext());return instance;}
    private final Context context;
    private final SharedPreferences prefs;
    private final File folder;
    private final Object lock=new Object();
    private final ExecutorService writer=Executors.newSingleThreadExecutor();
    private final java.util.concurrent.atomic.AtomicInteger queued=new java.util.concurrent.atomic.AtomicInteger();
    private volatile boolean enabled;
    private volatile String storageIssue="";
    private final ArrayDeque<String> recent=new ArrayDeque<>();
    private final LogCoalescer coalescer=new LogCoalescer();
    private long window;private int infoCount,importantCount,dropped;
    private DebugLog(Context c){
        context=c;prefs=c.getSharedPreferences("debug",0);enabled=prefs.getBoolean("enabled",false);folder=new File(c.getFilesDir(),"debug-logs");
        writer.execute(()->{synchronized(lock){try{File f=file(0);if(f.exists()){List<String> lines=java.nio.file.Files.readAllLines(f.toPath(),StandardCharsets.UTF_8);for(String line:lines.subList(Math.max(0,lines.size()-80),lines.size())){
            String safe = redactStoredLine(line);
            if (safe != null) addRecent(safe);
        }}}catch(Exception e){storageIssue="Previous log could not be read";}}});
        Thread.UncaughtExceptionHandler previous=Thread.getDefaultUncaughtExceptionHandler();
        Thread.setDefaultUncaughtExceptionHandler((thread,error)->{if(enabled){StringWriter s=new StringWriter();error.printStackTrace(new PrintWriter(s));synchronized(lock){write("ERROR","crash",thread.getName()+" · "+s);}}if(previous!=null)previous.uncaughtException(thread,error);else android.os.Process.killProcess(android.os.Process.myPid());});
    }
    boolean enabled(){return enabled;}
    synchronized void setEnabled(boolean value){
        if(enabled==value)return;
        if(!value){flushDuplicates();record("INFO","debug","Recording switched off");}
        enabled=value;prefs.edit().putBoolean("enabled",value).apply();
        if(value){window=0;infoCount=importantCount=0;coalescer.clear();record("INFO","debug","Recording switched on · CineJoy "+BuildConfig.VERSION_NAME+" ("+BuildConfig.VERSION_CODE+") · Android "+Build.VERSION.RELEASE);}
    }
    void record(String level,String tag,String message){
        if(!enabled)return;
        String l="ERROR".equals(level)?"ERROR":"WARN".equals(level)?"WARN":"INFO";
        String safe=LogSanitizer.clean(message),category=LogSanitizer.clean(tag);
        for(LogCoalescer.Event e:coalescer.accept(l,category,safe,android.os.SystemClock.elapsedRealtime()))enqueue(e);
    }
    private synchronized void enqueue(LogCoalescer.Event event){
        long now=android.os.SystemClock.elapsedRealtime();
        if(now-window>60000){window=now;infoCount=importantCount=0;if(dropped>0){int n=dropped;writer.execute(()->{synchronized(lock){write("WARN","log","Rate limit: "+n+" events omitted");}});dropped=0;}}
        boolean info="INFO".equals(event.level);
        if((info?++infoCount>400:++importantCount>200)||queued.get()>=(info?300:400)){dropped++;return;}
        queued.incrementAndGet();writer.execute(()->{try{synchronized(lock){write(event.level,event.source,event.message);}}finally{queued.decrementAndGet();}});
    }
    private void flushDuplicates(){for(LogCoalescer.Event e:coalescer.flush(android.os.SystemClock.elapsedRealtime(),true))enqueue(e);}
    private File file(int n){return new File(folder,"cinejoy-"+n+".jsonl");}
    private void addRecent(String line){recent.addLast(line);while(recent.size()>80)recent.removeFirst();}
    private static String redactStoredLine(String line) {
        try {
            JSONObject event = new JSONObject(line);
            event.put("message", LogSanitizer.clean(event.optString("message")));
            event.put("source", LogSanitizer.clean(event.optString("source")));
            return event.toString();
        } catch (org.json.JSONException invalidLine) {
            return null;
        }
    }
    private void write(String level,String tag,String message){
        try{
            if(!folder.isDirectory()&&!folder.mkdirs())throw new IOException("Cannot create log folder");
            if(file(0).length()>512*1024){java.nio.file.Files.deleteIfExists(file(2).toPath());for(int i=1;i>=0;i--)if(file(i).exists())java.nio.file.Files.move(file(i).toPath(),file(i+1).toPath(),java.nio.file.StandardCopyOption.REPLACE_EXISTING);}
            SimpleDateFormat format=new SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'",Locale.US);format.setTimeZone(TimeZone.getTimeZone("UTC"));
            String line=new JSONObject().put("time",format.format(new Date())).put("level",level).put("source",LogSanitizer.clean(tag)).put("message",LogSanitizer.clean(message)).toString();
            try(FileOutputStream out=new FileOutputStream(file(0),true)){out.write((line+"\n").getBytes(StandardCharsets.UTF_8));}
            addRecent(line);storageIssue="";
        }catch(Exception e){storageIssue="Log storage unavailable: "+e.getClass().getSimpleName();}
    }
    private volatile String menuStatus="No account toolbar observed yet";
    void menuState(String state){
        switch(state){
            case "restored": menuStatus="Restored App tools and Downloads";break;
            case "present": menuStatus="Both shortcuts present";break;
            case "unmatched": menuStatus="Account sheet detected, shortcut row missing";break;
            default: menuStatus="Menu adapter unavailable";break;
        }
        record("unmatched".equals(state)||"adapter unavailable".equals(state)?"WARN":"INFO","account-menu",menuStatus);
    }
    String recent(){synchronized(lock){StringBuilder out=new StringBuilder("Account menu: ").append(menuStatus).append("\n\n");if(!storageIssue.isEmpty())out.append(storageIssue).append('\n');for(String s:recent)try{JSONObject j=new JSONObject(s);out.append(j.optString("time")).append("  ").append(j.optString("level")).append(" / ").append(j.optString("source")).append('\n').append(j.optString("message")).append("\n\n");}catch(Exception ignored){}if(recent.isEmpty())out.append("No recorded events. Turn on recording, then reproduce the issue.");return out.toString();}}
    void clear(){coalescer.clear();writer.execute(()->{synchronized(lock){for(int i=0;i<3;i++)if(file(i).exists()&&!file(i).delete())storageIssue="A log file could not be deleted";recent.clear();}});}
    void export(android.net.Uri uri,String assetStatus,String updateLog,java.util.function.Consumer<String> result){
        flushDuplicates();
        writer.execute(()->{try{
            // Snapshot locally, then release the viewer lock before a potentially slow document provider.
            Map<String,byte[]> copies=new LinkedHashMap<>();
            synchronized(lock){for(int i=2;i>=0;i--)if(file(i).exists())copies.put(file(i).getName(),java.nio.file.Files.readAllBytes(file(i).toPath()));}
            OutputStream raw=context.getContentResolver().openOutputStream(uri,"wt");if(raw==null)throw new IOException("No output stream");
            try(ZipOutputStream zip=new ZipOutputStream(raw)){
                JSONObject info=new JSONObject().put("app","CineJoy "+BuildConfig.VERSION_NAME).put("rustCore",RustCore.info()).put("versionName",BuildConfig.VERSION_NAME).put("versionCode",BuildConfig.VERSION_CODE).put("package",context.getPackageName()).put("android",Build.VERSION.RELEASE).put("sdk",Build.VERSION.SDK_INT).put("manufacturer",Build.MANUFACTURER).put("model",Build.MODEL).put("accountMenu",menuStatus).put("recording",enabled).put("assets",assetStatus).put("storageIssue",storageIssue).put("dnsMode",AppNetwork.get(context).mode()).put("dnsStatus",AppNetwork.get(context).status());
                android.content.pm.PackageInfo w=WebView.getCurrentWebViewPackage();info.put("webview",w==null?"unknown":w.versionName);
                zip.putNextEntry(new ZipEntry("environment.json"));zip.write(info.toString(2).getBytes(StandardCharsets.UTF_8));zip.closeEntry();
                zip.putNextEntry(new ZipEntry("asset-update.log"));zip.write(updateLog.getBytes(StandardCharsets.UTF_8));zip.closeEntry();
                for (Map.Entry<String, byte[]> item : copies.entrySet()) {
                    zip.putNextEntry(new ZipEntry(item.getKey()));
                    // Older files may contain values that an earlier redactor missed.
                    for (String line : new String(item.getValue(), StandardCharsets.UTF_8).split("\n")) {
                        String safe = redactStoredLine(line);
                        if (safe != null) zip.write((safe + "\n").getBytes(StandardCharsets.UTF_8));
                    }
                    zip.closeEntry();
                }
                zip.putNextEntry(new ZipEntry("README.txt"));zip.write("Opt-in CineJoy diagnostics. UTC timestamps. URL queries, credentials and common secrets are redacted before storage. No request bodies, cookies or media are collected. Website console text may still contain personal information; review before sharing. Up to three rotating logs, about 1.5 MiB total.\n".getBytes(StandardCharsets.UTF_8));zip.closeEntry();
            }result.accept(null);
        }catch(Exception e){result.accept("Export failed: "+e.getClass().getSimpleName());}});
    }
}
