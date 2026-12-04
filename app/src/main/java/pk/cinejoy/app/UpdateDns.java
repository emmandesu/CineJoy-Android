package pk.cinejoy.app;

import okhttp3.Dns;
import java.net.*;
import java.util.*;

/** A resolver scoped to CineJoy's public asset origin; never changes device DNS. */
final class UpdateDns implements Dns {
    static final class Failure extends UnknownHostException {
        Failure(String message){super(message);}
        Failure(String message,Throwable cause){super(message);initCause(cause);}
    }
    private final Dns resolver;private final boolean secure;private final DebugLog log;
    private final java.util.function.BooleanSupplier cancelled;
    UpdateDns(Dns resolver,boolean secure,DebugLog log){this(resolver,secure,log,()->false);}
    UpdateDns(Dns resolver,boolean secure,DebugLog log,java.util.function.BooleanSupplier cancelled){this.resolver=resolver;this.secure=secure;this.log=log;this.cancelled=cancelled;}
    @Override public List<InetAddress> lookup(String host)throws UnknownHostException{
        if(!"cinejoy.pk".equalsIgnoreCase(host))throw new Failure("The updater only resolves cinejoy.pk");
        String source=secure?"Selected app HTTPS DNS":"System DNS";List<InetAddress> answers;
        try{answers=resolver instanceof AppDnsResolver?resolver.lookup(host):BoundedLookup.run(()->resolver.lookup(host),cancelled,12000);}catch(Exception e){log.record("WARN","update-dns",source+" lookup failed · "+e.getClass().getSimpleName());throw new Failure(source+" could not resolve CineJoy",e);}
        List<InetAddress> usable=new ArrayList<>();int rejected=0;
        for(InetAddress address:answers){if(publicAddress(address))usable.add(address);else rejected++;}
        if(rejected>0)log.record("WARN","update-dns",source+" returned "+rejected+" unusable or local address(es)");
        if(usable.isEmpty())throw new Failure(source+" returned no usable public address for CineJoy");
        log.record("INFO","update-dns",source+" resolved CineJoy · "+usable.size()+" usable address(es)");return Collections.unmodifiableList(usable);
    }
    static boolean publicAddress(InetAddress a){return a!=null&&"true".equals(RustCore.bytes("dns.public",null,null,a.getAddress()));}
}
