package pk.cinejoy.app;

import android.content.*;
import android.os.*;
import androidx.webkit.*;
import okhttp3.Dns;
import java.util.function.Consumer;

/** One process-wide DNS preference for WebViews and native public requests. */
final class AppNetwork {
    private static AppNetwork instance;
    static synchronized AppNetwork get(Context context){if(instance==null)instance=new AppNetwork(context.getApplicationContext());return instance;}
    private final SharedPreferences prefs;private final DebugLog log;private final Handler main=new Handler(Looper.getMainLooper());
    private volatile AppDnsResolver resolver;private LocalDnsProxy tunnel;
    private volatile String active="",status="Not configured";private boolean changing;
    private AppNetwork(Context c){prefs=c.getSharedPreferences("app-network",0);log=DebugLog.get(c);if(!prefs.contains("mode")&&c.getSharedPreferences("asset-updates",0).getBoolean("secure-dns",false))prefs.edit().putString("mode",AppDnsResolver.CLOUDFLARE).apply();resolver=new AppDnsResolver(AppDnsResolver.SYSTEM,this::event);}
    private void event(String level,String message){log.record(level,"app-dns",message);}
    String mode(){return AppDnsResolver.valid(prefs.getString("mode",AppDnsResolver.SYSTEM));}
    String status(){return status;}
    Dns dns(){return host->resolver.lookup(host);}
    AppDnsResolver snapshot(){return resolver;}
    boolean supported(){return WebViewFeature.isFeatureSupported(WebViewFeature.PROXY_OVERRIDE);}
    void apply(String requested,Consumer<String> done){
        String mode=AppDnsResolver.valid(requested);
        if(changing){done.accept("DNS setup is still finishing. Please retry in a moment.");return;}
        if(mode.equals(active)){done.accept(null);return;}
        if(!WebViewFeature.isFeatureSupported(WebViewFeature.PROXY_OVERRIDE)){if(!AppDnsResolver.SYSTEM.equals(mode)){done.accept("Update Android System WebView to enable app DNS.");return;}active=mode;status="System DNS · WebView proxy override unavailable";prefs.edit().putString("mode",mode).apply();done.accept(null);return;}
        changing=true;status="Applying "+AppDnsResolver.label(mode)+"…";
        AppDnsResolver next=new AppDnsResolver(mode,this::event);LocalDnsProxy replacement;
        try{replacement=AppDnsResolver.SYSTEM.equals(mode)?null:new LocalDnsProxy(next,this::event);}catch(Exception e){changing=false;status="Unable to start app DNS";done.accept(status);return;}
        boolean[] delivered={false};Runnable timeout=()->{if(!delivered[0]){delivered[0]=true;status="WebView DNS setup is taking too long. Restart the app if this persists.";event("ERROR",status);done.accept(status);}};
        main.postDelayed(timeout,15000);
        Runnable complete=()->{
            main.removeCallbacks(timeout);LocalDnsProxy old=tunnel;tunnel=replacement;resolver=next;active=mode;prefs.edit().putString("mode",mode).apply();changing=false;
            status=AppDnsResolver.label(mode)+" · Active";if(old!=null)old.close();event("INFO",status);
            if(!delivered[0]){delivered[0]=true;done.accept(null);}
        };
        try{
            if(replacement==null)ProxyController.getInstance().clearProxyOverride(main::post,complete);
            else ProxyController.getInstance().setProxyOverride(new ProxyConfig.Builder().addProxyRule("http://127.0.0.1:"+replacement.port()).removeImplicitRules().build(),main::post,complete);
        }catch(RuntimeException e){main.removeCallbacks(timeout);changing=false;if(replacement!=null)replacement.close();status="Could not apply DNS · "+e.getClass().getSimpleName();event("ERROR",status);if(!delivered[0]){delivered[0]=true;done.accept(status);}}
    }
    void clearCache(){resolver.clear();}
    void test(String selected,Consumer<String> result){
        new Thread(()->{
            AppDnsResolver test=new AppDnsResolver(selected,this::event);StringBuilder text=new StringBuilder(AppDnsResolver.label(selected)+"\nDNS lookup test (not a stream playback test)\n");
            for(String host:new String[]{"cinejoy.pk","trailer.wing.st","nebula.bright67.online","subs.wing.st","flagsapi.com","api.introdb.app"}){
                long start=System.nanoTime();try{text.append("\n✓ ").append(host).append(" · ").append(test.lookup(host).size()).append(" address(es) · ").append((System.nanoTime()-start)/1000000).append(" ms");}
                catch(Exception e){text.append("\n! ").append(host).append("\n").append(e.getMessage());}
                String current=text.toString();main.post(()->result.accept(current));
            }
            main.post(()->result.accept(text+"\n\nTest complete. A successful DNS answer does not prove that a server or video is available."));
        },"CineJoy-DNS-Test").start();
    }
}
