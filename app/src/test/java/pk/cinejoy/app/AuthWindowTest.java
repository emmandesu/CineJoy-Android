package pk.cinejoy.app;

import android.app.*;
import android.net.Uri;
import android.os.Looper;
import android.view.*;
import android.webkit.*;
import java.util.*;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.annotation.*;
import org.robolectric.shadows.ShadowDialog;
import static org.junit.Assert.*;
import static org.robolectric.Shadows.shadowOf;

@RunWith(RobolectricTestRunner.class)
@Config(sdk=28)
@LooperMode(LooperMode.Mode.PAUSED)
public class AuthWindowTest {
    Activity a;BrowserLinks links;AtomicReference<String> received;
    @Before public void start(){a=Robolectric.buildActivity(Activity.class).setup().get();a.setTheme(R.style.Theme_CineJoy);a.getSharedPreferences("browser-authorization",0).edit().clear().commit();received=new AtomicReference<>();links=new BrowserLinks(a,DebugLog.get(a),url->{received.set(url);return links.consume(url)!=null;});}
    @After public void end(){links.close();a.finish();}
    private WebView web(View v){if(v instanceof WebView)return (WebView)v;if(v instanceof ViewGroup){ViewGroup g=(ViewGroup)v;for(int i=0;i<g.getChildCount();i++){WebView w=web(g.getChildAt(i));if(w!=null)return w;}}return null;}
    private WebView open(String url){assertTrue(links.authorize(url));WebView w=web(ShadowDialog.getLatestDialog().getWindow().getDecorView());assertNotNull(w);return w;}
    private WebResourceRequest request(String url,boolean main){return new WebResourceRequest(){public Uri getUrl(){return Uri.parse(url);}public boolean isForMainFrame(){return main;}public boolean isRedirect(){return true;}public boolean hasGesture(){return false;}public String getMethod(){return "GET";}public Map<String,String> getRequestHeaders(){return Collections.emptyMap();}};}
    @Test public void bothProvidersCaptureCallbackWithoutBrowserOrDomainApproval(){
        for(String provider:new String[]{"trakt","simkl"}){
            String start=provider.equals("trakt")?AuthPolicyTest.START:AuthPolicyTest.START.replace("api.trakt.tv","simkl.com").replace("%2Ftrakt","%2Fsimkl");
            WebView w=open(start);Dialog d=ShadowDialog.getLatestDialog();String loaded=shadowOf(w).getLastLoadedUrl();String state=AuthPolicy.query(loaded).get("state");
            String callback="https://cinejoy.pk/connect/"+provider+"?code=synthetic&state="+state;
            assertTrue(w.getWebViewClient().shouldOverrideUrlLoading(w,request(callback,true)));
            shadowOf(Looper.getMainLooper()).idle();assertEquals(callback,received.get());assertFalse(d.isShowing());assertNull(shadowOf(a).getNextStartedActivity());assertNull(links.consume(callback));
        }
    }
    @Test public void foreignNavigationAndSubframeReturnDoNotComplete(){
        WebView w=open(AuthPolicyTest.START);String state=AuthPolicy.query(shadowOf(w).getLastLoadedUrl()).get("state");
        assertTrue(w.getWebViewClient().shouldOverrideUrlLoading(w,request("https://evil.test/login",true)));
        assertTrue(w.getWebViewClient().shouldOverrideUrlLoading(w,request(AuthPolicyTest.RETURN+"?code=synthetic&state="+state,false)));
        assertTrue(w.getWebViewClient().shouldOverrideUrlLoading(w,request("https://accounts.google.com/o/oauth2/auth",true)));
        assertNotNull(w.getWebViewClient().shouldInterceptRequest(w,request("https://accounts.google.com/o/oauth2/auth",false)));
        shadowOf(Looper.getMainLooper()).idle();assertNull(received.get());assertTrue(ShadowDialog.getLatestDialog().isShowing());
    }
    @Test public void cancellingWindowInvalidatesPendingReturn(){WebView w=open(AuthPolicyTest.START);String state=AuthPolicy.query(shadowOf(w).getLastLoadedUrl()).get("state");ShadowDialog.getLatestDialog().dismiss();shadowOf(Looper.getMainLooper()).idle();assertNull(links.consume(AuthPolicyTest.RETURN+"?code=synthetic&state="+state));}
    @Test public void sharedLinkParsingIsRestrictedAndUnambiguous(){
        String callback=AuthPolicyTest.RETURN+"?code=synthetic&state=random";
        assertEquals(callback,AuthPolicy.sharedLink("CineJoy\n"+callback));assertNull(AuthPolicy.sharedLink("https://evil.test/connect/trakt?code=x"));
        assertNull(AuthPolicy.sharedLink(callback+"\nhttps://cinejoy.pk/settings"));assertNull(AuthPolicy.sharedLink("javascript:alert(1)"));
        assertFalse(AuthPolicy.providerPage("trakt","https://trakt.tv.evil.test"));assertFalse(AuthPolicy.providerPage("trakt","http://trakt.tv"));assertTrue(AuthPolicy.providerPage("simkl","https://passport.simkl.com/login/"));
    }
}
