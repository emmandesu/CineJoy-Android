package pk.cinejoy.app;
import org.junit.Test;
import java.util.*;
import static org.junit.Assert.*;
public class LogCoalescerTest {
 @Test public void repeatedErrorsKeepFirstAndAccurateSummary(){LogCoalescer c=new LogCoalescer();assertEquals(1,c.accept("ERROR","resource","TRACK failed",0).size());for(int i=0;i<100;i++)assertTrue(c.accept("ERROR","resource","TRACK failed",i).isEmpty());List<LogCoalescer.Event> out=c.flush(10000,false);assertEquals(1,out.size());assertEquals("ERROR",out.get(0).level);assertEquals("Repeated 100 additional time(s): TRACK failed",out.get(0).message);assertTrue(c.flush(11000,true).isEmpty());}
 @Test public void differentFailuresAndSeverityRemainSeparate(){LogCoalescer c=new LogCoalescer();assertEquals(1,c.accept("INFO","fetch","Failed",0).size());assertEquals(1,c.accept("ERROR","fetch","Failed",1).size());assertEquals(1,c.accept("ERROR","subtitle","Failed",2).size());assertEquals(1,c.accept("ERROR","fetch","HTTP 503",3).size());}
 @Test public void exportFlushesRecentDuplicatesAndClearDropsHistory(){LogCoalescer c=new LogCoalescer();c.accept("WARN","http","HTTP 404",0);c.accept("WARN","http","HTTP 404",1);assertEquals(1,c.flush(2,true).size());c.accept("WARN","http","HTTP 404",3);c.accept("WARN","http","HTTP 404",4);c.clear();assertTrue(c.flush(5,true).isEmpty());}
 @Test public void memoryIsBoundedAndEvictionReportsDuplicates(){LogCoalescer c=new LogCoalescer();c.accept("ERROR","resource","old",0);c.accept("ERROR","resource","old",1);for(int i=0;i<127;i++)c.accept("INFO","resource","url-"+i,2);List<LogCoalescer.Event> out=c.accept("ERROR","new","new",3);assertEquals(2,out.size());assertTrue(out.get(0).message.startsWith("Repeated 1"));assertEquals("new",out.get(1).message);}
}
