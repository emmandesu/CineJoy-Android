package pk.cinejoy.app;

import org.junit.Test;
import static org.junit.Assert.*;

public class PopupPolicyTest {
    @Test public void playTapDoesNotAuthorizeExternalAdOrFilePopups() {
        for (String url : new String[]{"https://ads.example/click?token=private", "http://ads.example/", "intent://launch/#Intent;end", "javascript:alert(1)", "blob:https://cinejoy.pk/private-id", "https://files.example/unsolicited.mp4"})
            assertEquals(url, PopupPolicy.Action.BLOCK, PopupPolicy.decide(url, false));
    }
    @Test public void blankWindowsWaitForTheirRealDestination() {
        for (String url : new String[]{null, "", "about:blank", "about:blank#tracking", "about:blank?token=secret"})
            assertEquals(PopupPolicy.Action.WAIT, PopupPolicy.decide(url, false));
        assertEquals(PopupPolicy.Action.BLOCK, PopupPolicy.decide("about:config", false));
    }
    @Test public void intentionalDownloadsAndCinejoyPagesKeepTheirRoutes() {
        assertEquals(PopupPolicy.Action.DOWNLOAD, PopupPolicy.decide("https://files.example/get?signature=secret", true));
        assertEquals(PopupPolicy.Action.BLOCK, PopupPolicy.decide("https://user:secret@files.example/file", true));
        assertEquals(PopupPolicy.Action.BLOCK, PopupPolicy.decide("intent://download/#Intent;end", true));
        assertEquals(PopupPolicy.Action.IN_APP, PopupPolicy.decide("https://cinejoy.pk/watch/movie/123", false));
        assertEquals(PopupPolicy.Action.BLOCK, PopupPolicy.decide("https://cinejoy.pk.evil.example/watch/movie/123", false));
    }
    @Test public void bothProvidersAndTheirReturnsPrecedeDownloadIntent() {
        for(String provider:new String[]{"trakt","simkl"}) {
            String start=provider.equals("trakt")?AuthPolicyTest.START:AuthPolicyTest.START.replace("api.trakt.tv","simkl.com").replace("%2Ftrakt","%2Fsimkl");
            assertEquals(PopupPolicy.Action.AUTH,PopupPolicy.decide(start,true));
            assertEquals(PopupPolicy.Action.AUTH_RETURN,PopupPolicy.decide("https://cinejoy.pk/connect/"+provider+"?code=private&state=private",true));
        }
    }
    @Test public void diagnosticDestinationNeverIncludesPayloadsOrSecrets() {
        assertEquals("scheme=https; host=files.example",PopupPolicy.destination("https://user:password@files.example/private/movie?code=secret#token"));
        assertEquals("scheme=blob; host=cinejoy.pk",PopupPolicy.destination("blob:https://cinejoy.pk/private-uuid"));
        assertEquals("scheme=about; host=none",PopupPolicy.destination("about:blank#secret"));
        assertEquals("scheme=intent; host=launch",PopupPolicy.destination("intent://launch/#Intent;S.browser_fallback_url=https%3A%2F%2Fads.example%2Fsecret;end"));
        assertEquals("scheme=invalid; host=none",PopupPolicy.destination("malformed secret\n"));
    }
}
