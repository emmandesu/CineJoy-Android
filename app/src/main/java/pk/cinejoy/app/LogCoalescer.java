package pk.cinejoy.app;

import java.util.*;

/** Small, bounded duplicate window. Inputs must already be redacted. */
final class LogCoalescer {
    static final long WINDOW_MS=10000;
    static final class Event {
        final String level,source,message;
        Event(String l,String s,String m){level=l;source=s;message=m;}
    }
    private static final class Seen {
        final Event event;final long since;int duplicates;
        Seen(Event e,long now){event=e;since=now;}
    }
    private final LinkedHashMap<String,Seen> entries=new LinkedHashMap<>();
    synchronized List<Event> accept(String level,String source,String message,long now){
        List<Event> out=flush(now,false);String key=level+'\0'+source+'\0'+message;Seen old=entries.get(key);
        if(old!=null){old.duplicates++;return out;}
        if(entries.size()>=128){Iterator<Seen> i=entries.values().iterator();Seen e=i.next();summary(e,out);i.remove();}
        Event event=new Event(level,source,message);entries.put(key,new Seen(event,now));out.add(event);return out;
    }
    synchronized List<Event> flush(long now,boolean all){
        List<Event> out=new ArrayList<>();Iterator<Seen> i=entries.values().iterator();
        while(i.hasNext()){Seen e=i.next();if(all||now-e.since>=WINDOW_MS){summary(e,out);i.remove();}}
        return out;
    }
    synchronized void clear(){entries.clear();}
    private void summary(Seen e,List<Event> out){if(e.duplicates>0)out.add(new Event(e.event.level,e.event.source,"Repeated "+e.duplicates+" additional time(s): "+e.event.message));}
}
