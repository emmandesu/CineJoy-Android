package pk.cinejoy.app;

import java.text.SimpleDateFormat;
import java.util.*;
import java.util.function.LongSupplier;

/** Bounded live diagnostics for the current update; independent of persistent debug recording. */
final class UpdateProgress {
    static final class Event {
        final String time,level,text;
        Event(String time,String level,String text){this.time=time;this.level=level;this.text=text;}
    }
    static final class State {
        final String file,phase;final int completed,total,reused,downloaded;final long received,length,elapsed,quiet;final boolean running;final long revision;final List<Event> events;
        State(String file,String phase,int completed,int total,int reused,int downloaded,long received,long length,long elapsed,long quiet,boolean running,long revision,List<Event> events){this.file=file;this.phase=phase;this.completed=completed;this.total=total;this.reused=reused;this.downloaded=downloaded;this.received=received;this.length=length;this.elapsed=elapsed;this.quiet=quiet;this.running=running;this.revision=revision;this.events=events;}
        String detail(){
            if(file.isEmpty())return phase;
            String count=total>0?completed+" / "+total+" ready · "+reused+" reused · "+downloaded+" downloaded\n":"";
            return count+file+"\n"+phase+" · "+elapsed+"s"+(running&&quiet>=10?" · no progress for "+quiet+"s":"")+"\n"+bytes(received)+(length>=0?" / "+bytes(length):" received · size unknown");
        }
        int percent(){return length>0?(int)Math.min(100,received*100/length):-1;}
    }
    private final ArrayDeque<Event> events=new ArrayDeque<>();
    private final LongSupplier clock;private final DebugLog log;
    private String file="",phase="No update running";private int completed,total,reused,downloaded;private long received,length=-1,started,lastProgress,lastWarning,revision;private boolean running;
    UpdateProgress(DebugLog log){this(log,()->System.nanoTime()/1_000_000);}
    UpdateProgress(DebugLog log,LongSupplier clock){this.log=log;this.clock=clock;}
    synchronized void start(String resolver){events.clear();file="";phase="Starting update";completed=total=reused=downloaded=0;received=0;length=-1;started=lastProgress=clock.getAsLong();lastWarning=0;running=true;revision++;event("INFO","Update started · "+resolver);}
    synchronized void select(String path,int completed,int total){file=path;this.completed=completed;this.total=total;received=0;length=-1;started=lastProgress=clock.getAsLong();lastWarning=0;phase="Preparing file";}
    synchronized void phase(String value){if(!value.equals(phase)){phase=value;lastProgress=clock.getAsLong();}}
    synchronized void event(String level,String value){
        String safe=LogSanitizer.clean(value);String stamp=new SimpleDateFormat("HH:mm:ss",Locale.US).format(new Date());
        events.addLast(new Event(stamp,level,safe));while(events.size()>240)events.removeFirst();revision++;log.record(level,"asset-update",safe);
    }
    synchronized void network(String path){file=path;received=0;length=-1;started=lastProgress=clock.getAsLong();lastWarning=0;phase="Starting request";event("INFO","GET "+path);}
    synchronized void bytes(long count,long expected){if(count!=received)lastProgress=clock.getAsLong();received=count;length=expected;phase="Receiving file";}
    synchronized void ready(String path,long size,boolean cached,int done,int all){completed=done;total=all;received=size;length=size;if(cached)reused++;else downloaded++;phase=cached?"Reused bundled file":"File verified";lastProgress=clock.getAsLong();event("INFO",(cached?"REUSED ":"READY ")+path+" · "+bytes(size));}
    synchronized void heartbeat(){long now=clock.getAsLong();if(running&&!file.isEmpty()&&now-lastProgress>=10000&&(lastWarning==0||now-lastWarning>=15000)){lastWarning=now;event("WARN","Still waiting: "+phase+" · "+file+" · "+((now-lastProgress)/1000)+"s without progress");}}
    synchronized void finish(String level,String text){running=false;phase=text;event(level,text);}
    synchronized State snapshot(){long now=clock.getAsLong();return new State(file,phase,completed,total,reused,downloaded,received,length,running?(now-started)/1000:0,running?(now-lastProgress)/1000:0,running,revision,new ArrayList<>(events));}
    synchronized String exportText(){StringBuilder out=new StringBuilder("CineJoy asset-update log\nTimestamps use device local time. Recent events only; this feed is kept in memory until the next update or process exit.\n\n");out.append(snapshot().detail()).append("\n\n");for(Event e:events)out.append(e.time).append(' ').append(e.level).append("  ").append(e.text).append('\n');return out.toString();}
    static String bytes(long value){if(value>=1024*1024)return String.format(Locale.US,"%.2f MB",value/1048576.0);if(value>=1024)return String.format(Locale.US,"%.1f KB",value/1024.0);return value+" B";}
}
