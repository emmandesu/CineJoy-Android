package pk.cinejoy.app;

import org.junit.Test;
import static org.junit.Assert.*;

public class AuthPolicyTest {
    static final String START="https://api.trakt.tv/oauth/authorize?response_type=code&client_id=fixture&redirect_uri=https%3A%2F%2Fcinejoy.pk%2Fconnect%2Ftrakt";
    static final String RETURN="https://cinejoy.pk/connect/trakt";
    @Test public void recognizesOnlySupportedAuthorizationEndpoints(){
        assertEquals("trakt",AuthPolicy.provider(START));
        assertEquals("simkl",AuthPolicy.provider(START.replace("api.trakt.tv","simkl.com").replace("%2Ftrakt","%2Fsimkl")));
        for(String value:new String[]{START.replace("https:","http:"),START.replace("api.trakt.tv","api.trakt.tv.evil.test"),START.replace("/oauth/authorize","/oauth/token"),START+"&redirect_uri=https://evil.test",START.replace("cinejoy.pk","evil.test"),START.replace("response_type=code","response_type=token"),START.replace("%2Ftrakt","%2Fsimkl"),START+"#redirect",START.replace("api.trakt.tv","name@api.trakt.tv")})assertNull(value,AuthPolicy.provider(value));
    }
    @Test public void bindsStateProviderHostAndLifetime(){
        String callback=RETURN+"?code=fixture-code&state=nonce";
        assertEquals(RETURN+"?code=fixture-code",AuthPolicy.callback(callback,RETURN,"nonce",1000,2000,null));
        for(String bad:new String[]{callback.replace("nonce","wrong"),callback.replace("/trakt","/simkl"),callback.replace("cinejoy.pk","www.cinejoy.pk"),callback+"&state=nonce",callback+"&code=duplicate",callback+"#anything",callback.replace("/connect/trakt","/connect%2Ftrakt"),callback.replace("?code=fixture-code&","?code=&")})assertNull(bad,AuthPolicy.callback(bad,RETURN,"nonce",1000,2000,null));
        assertNull(AuthPolicy.callback(callback,RETURN,"nonce",1000,1000+AuthPolicy.TTL+1,null));
        assertNull(AuthPolicy.callback(callback,RETURN,"nonce",1000,999,null));
        assertNull(AuthPolicy.callback(callback,RETURN,null,1000,2000,null));
        assertNull(AuthPolicy.callback(callback,null,"nonce",1000,2000,null));
    }
    @Test public void cancellationAndOriginalWebsiteStateSurviveButExtraParametersDoNot(){
        assertEquals(RETURN+"?error=access_denied&state=site-state",AuthPolicy.callback(RETURN+"?error=access_denied&state=nonce&redirect=https://evil.test",RETURN,"nonce",1000,2000,"site-state"));
        assertNull(AuthPolicy.callback(RETURN+"?error=no&code=yes&state=nonce",RETURN,"nonce",1000,2000,null));
        String url=AuthPolicy.setState(START+"&state=site", "fresh");assertEquals("fresh",AuthPolicy.query(url).get("state"));assertEquals(RETURN,AuthPolicy.query(url).get("redirect_uri"));
    }
    @Test public void linkRoutingRejectsCallbackBypassesAndForeignTargets(){
        assertEquals("https://cinejoy.pk/movie/123",AuthPolicy.pageLink("http://cinejoy.pk/movie/123"));
        assertEquals("https://www.cinejoy.pk/settings",AuthPolicy.pageLink("https://www.cinejoy.pk/settings"));
        for(String url:new String[]{RETURN,RETURN+"?code=x","https://cinejoy.pk/connect%2Ftrakt?code=x","https://cinejoy.pk/connect/%74rakt?code=x","https://evil.test/movie/1","https://cinejoy.pk:444/movie/1","https://cinejoy.pk/a/../settings","javascript:alert(1)","file:///etc/passwd","intent://cinejoy.pk/settings"})assertNull(url,AuthPolicy.pageLink(url));
        assertTrue(NavigationPolicy.page("/connect/trakt"));assertTrue(NavigationPolicy.page("/connect/simkl"));
        assertEquals("https://cinejoy.pk/settings",AuthPolicy.displayUrl(RETURN+"?code=secret"));
    }
    @Test public void diagnosticsRedactAuthorizationFields(){
        String s=LogSanitizer.clean("code=secret123 state=my-state token=bearer-value https://cinejoy.pk/connect/trakt?code=secret456&state=another");
        for(String value:new String[]{"secret123","my-state","bearer-value","secret456","another"})assertFalse(s,s.contains(value));
    }
}
