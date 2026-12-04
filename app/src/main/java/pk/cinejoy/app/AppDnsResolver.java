package pk.cinejoy.app;

import okhttp3.*;

import java.net.*;
import java.util.*;
import java.util.concurrent.TimeUnit;

/** Public Internet DNS. Secure modes never fall back to the device resolver. */
final class AppDnsResolver implements Dns {
    static final String SYSTEM="system", CLOUDFLARE="cloudflare", GOOGLE="google", ADGUARD="adguard", CONTROLD="controld", QUAD9="quad9";
    interface Events { void event(String level,String message); }
    private final String mode;private final Dns delegate;private final Events events;
    private final Map<String,Entry> cache=new LinkedHashMap<String,Entry>(128,.75f,true){protected boolean removeEldestEntry(Map.Entry<String,AppDnsResolver.Entry> e){return size()>128;}};
    private static final class Entry {final long until;final List<InetAddress> addresses;Entry(List<InetAddress> a){addresses=a;until=System.nanoTime()+TimeUnit.SECONDS.toNanos(60);}}
    AppDnsResolver(String mode,Events events){this(mode,create(mode),events);}
    AppDnsResolver(String mode,Dns delegate,Events events){this.mode=valid(mode);this.delegate=delegate;this.events=events;}
    static String[] options(){return RustCore.lines("dns.options");}
    static String valid(String m){return RustCore.call("dns.mode",m);}
    static String label(String m){return RustCore.call("dns.label",m);}
    static String description(String m){return RustCore.call("dns.description",m);}
    static String endpoint(String m){return RustCore.call("dns.endpoint",m);}
    static List<InetAddress> bootstrap(String mode)throws UnknownHostException{
        List<InetAddress> out=new ArrayList<>();
        for(String literal:RustCore.lines("dns.bootstrap",mode))out.add(InetAddress.getByName(literal));
        return out;
    }
    private static Dns create(String mode){
        if(SYSTEM.equals(valid(mode)))return Dns.SYSTEM;
        final String selected=valid(mode);
        return host->{
            try{List<InetAddress> out=new ArrayList<>();
                for(String ip:RustCore.lines("dns.lookup",selected,host))out.add(InetAddress.getByName(ip));
                return out;
            }catch(IllegalArgumentException e){UnknownHostException failure=new UnknownHostException(e.getMessage());failure.initCause(e);throw failure;}
        };
    }
    @Override public List<InetAddress> lookup(String hostname)throws UnknownHostException {
        String host=hostname.toLowerCase(Locale.ROOT);
        synchronized(cache){Entry e=cache.get(host);if(e!=null&&e.until>System.nanoTime())return e.addresses;}
        try{
            List<InetAddress> raw=BoundedLookup.run(()->delegate.lookup(host),()->false,10000),usable=new ArrayList<>();
            for(InetAddress a:raw)if(UpdateDns.publicAddress(a))usable.add(a);
            if(usable.isEmpty())throw new UnknownHostException("No public DNS address (may be blocked by the resolver)");
            usable.sort(Comparator.comparingInt(a->a instanceof Inet4Address?0:1));
            List<InetAddress> result=Collections.unmodifiableList(usable);
            synchronized(cache){cache.put(host,new Entry(result));}
            events.event("INFO",label(mode)+" · "+host+" · "+result.size()+" address(es)");return result;
        }catch(Exception e){String reason=reason(e);events.event("ERROR",label(mode)+" · "+host+" · "+reason);UnknownHostException failure=new UnknownHostException(reason);failure.initCause(e);throw failure;}
    }
    static String reason(Throwable e){
        for(Throwable t=e;t!=null;t=t.getCause()){
            String message=String.valueOf(t.getMessage()).toUpperCase(Locale.ROOT);
            if(message.contains("NXDOMAIN"))return "NXDOMAIN — hostname missing or filtered by this resolver";
            if(t instanceof SocketTimeoutException||message.contains("TIMEOUT")||message.contains("TIMED OUT"))return "DNS lookup timed out";
            if(message.contains("HTTPS STATUS")||message.contains("WRONG DNS RESPONSE")||message.contains("DNS HTTPS CONNECTION"))return t.getMessage();
            if(message.contains("NO PUBLIC"))return "DNS returned no public address; check filtering or blocking";
        }
        return "DNS lookup failed ("+e.getClass().getSimpleName()+")";
    }
    void clear(){synchronized(cache){cache.clear();}}
}
