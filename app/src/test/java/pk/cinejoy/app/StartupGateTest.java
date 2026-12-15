package pk.cinejoy.app;
import org.junit.Test;
import static org.junit.Assert.*;
public class StartupGateTest {
    @Test public void contentAndRenderedFrameAreBothRequired(){StartupGate g=new StartupGate();int n=g.begin();assertFalse(g.sample(n,true));assertFalse(g.complete());assertTrue(g.sample(n,true));assertFalse(g.complete());assertTrue(g.rendered(n));assertTrue(g.complete());assertTrue(g.ready());}
    @Test public void laterNavigationsNeverResetInitialCompletion(){StartupGate g=new StartupGate();int n=g.begin();g.sample(n,true);g.sample(n,true);g.rendered(n);int next=g.begin();assertTrue(g.complete());assertFalse(g.ready());assertFalse(g.sample(next,false));g.fail();assertTrue(g.complete());g.begin();assertTrue(g.complete());}
    @Test public void staleJavascriptAndFramesCannotDismissNewLaunch(){StartupGate g=new StartupGate();int old=g.begin();g.sample(old,true);g.sample(old,true);int next=g.begin();assertFalse(g.rendered(old));assertFalse(g.sample(old,true));assertFalse(g.complete());assertFalse(g.sample(next,true));assertTrue(g.sample(next,true));assertTrue(g.rendered(next));}
    @Test public void placeholdersBetweenSamplesResetReadiness(){StartupGate g=new StartupGate();int n=g.begin();g.sample(n,true);g.sample(n,false);assertFalse(g.sample(n,true));assertTrue(g.sample(n,true));}
    @Test public void errorInvalidatesPendingFrameAndRetryKeepsInitialCover(){StartupGate g=new StartupGate();int n=g.begin();g.sample(n,true);g.sample(n,true);g.fail();assertFalse(g.rendered(n));assertFalse(g.sample(n,true));assertFalse(g.complete());int retry=g.begin();g.sample(retry,true);assertTrue(g.sample(retry,true));assertTrue(g.rendered(retry));}
    @Test public void offlineLaunchAndFailedCatalogueUseDownloads() {
        StartupGate gate = new StartupGate();
        int page = gate.begin();
        assertTrue(gate.useDownloads(false, false));
        assertTrue(gate.useDownloads(true, true));
        assertFalse(gate.useDownloads(true, false));
        gate.sample(page, true);
        gate.sample(page, true);
        gate.rendered(page);
        assertFalse(gate.useDownloads(true, true));
        assertTrue(gate.useDownloads(false, false));
    }
}
