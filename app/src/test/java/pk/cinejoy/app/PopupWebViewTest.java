package pk.cinejoy.app;

import android.os.*;
import android.net.Uri;
import android.webkit.*;
import java.lang.reflect.*;
import java.util.*;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.annotation.*;
import org.robolectric.shadows.ShadowToast;
import static org.junit.Assert.*;
import static org.robolectric.Shadows.shadowOf;

/** Exercise the actual WebView callbacks with a popup, without loading a live provider. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk=28,shadows=PopupWebViewTest.TestServiceWorkers.class)
@LooperMode(LooperMode.Mode.PAUSED)
public class PopupWebViewTest {
    // Robolectric has no Chromium service-worker provider. Stub only that unrelated
    // setup; the production WebViewClient/WebChromeClient callbacks are exercised below.
    @Implements(ServiceWorkerController.class)
    public static class TestServiceWorkers {
        @Implementation protected static ServiceWorkerController getInstance(){
            return new ServiceWorkerController(){
                public ServiceWorkerWebSettings getServiceWorkerWebSettings(){return null;}
                public void setServiceWorkerClient(ServiceWorkerClient client){}
            };
        }
    }
    MainActivity activity;WebView web;
    @Before public void start()throws Exception{
        activity=Robolectric.buildActivity(MainActivity.class).get();
        web=new WebView(activity);set("web",web);set("logs",DebugLog.get(activity));
        set("browserLinks",new BrowserLinks(activity,DebugLog.get(activity),u->false));
        Method method=MainActivity.class.getDeclaredMethod("configureWebView");method.setAccessible(true);method.invoke(activity);
        ShadowToast.reset();
    }
    private void set(String field,Object value)throws Exception{Field f=MainActivity.class.getDeclaredField(field);f.setAccessible(true);f.set(activity,value);}
    private WebResourceRequest request(String url){return new WebResourceRequest(){public Uri getUrl(){return Uri.parse(url);}public boolean isForMainFrame(){return true;}public boolean isRedirect(){return false;}public boolean hasGesture(){return true;}public String getMethod(){return "GET";}public Map<String,String> getRequestHeaders(){return Collections.emptyMap();}};}
    private WebView popup(boolean gesture){
        WebView.WebViewTransport transport=web.new WebViewTransport();Message result=Message.obtain(new Handler(Looper.getMainLooper()));result.obj=transport;
        assertEquals(gesture,web.getWebChromeClient().onCreateWindow(web,false,gesture,result));return transport.getWebView();
    }
    @After public void stop(){web.destroy();}
    @Test public void unsupportedAndExternalPopupsAreSilentAndNeverLaunchActivities(){
        for(String url:new String[]{"intent://launch/#Intent;end","blob:https://cinejoy.pk/private-id","https://ads.example/click"}){
            WebView p=popup(true);assertTrue(p.getWebViewClient().shouldOverrideUrlLoading(p,request(url)));
            shadowOf(Looper.getMainLooper()).idle();assertNull(ShadowToast.getTextOfLatestToast());
            assertNull(shadowOf(activity).getNextStartedActivity());assertNull(shadowOf(web).getLastLoadedUrl());
        }
    }
    @Test public void blankFragmentDoesNotConsumeTheWindowBeforeTheRealDestination(){
        WebView p=popup(true);assertFalse(p.getWebViewClient().shouldOverrideUrlLoading(p,request("about:blank#placeholder")));
        assertTrue(p.getWebViewClient().shouldOverrideUrlLoading(p,request("https://ads.example/redirect")));
        shadowOf(Looper.getMainLooper()).idle();assertNull(ShadowToast.getTextOfLatestToast());
    }
    @Test public void nongestureWindowsAndScriptedMainFrameExitsAreBlocked(){
        assertNull(popup(false));
        for(String url:new String[]{"javascript:void(0)","intent://launch/#Intent;end","https://ads.example/click"})
            assertTrue(web.getWebViewClient().shouldOverrideUrlLoading(web,request(url)));
        assertNull(ShadowToast.getTextOfLatestToast());assertNull(shadowOf(activity).getNextStartedActivity());
    }
}
