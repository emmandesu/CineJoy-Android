package pk.cinejoy.app;

import android.app.Activity;
import android.content.*;
import android.content.pm.*;
import android.net.Uri;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowDialog;
import static org.junit.Assert.*;
import static org.robolectric.Shadows.shadowOf;

@RunWith(RobolectricTestRunner.class)
@Config(sdk=28)
public class BrowserLinksTest {
    private Activity a;private BrowserLinks links;
    @Before public void setup(){a=Robolectric.buildActivity(Activity.class).setup().get();a.setTheme(R.style.Theme_CineJoy);a.getSharedPreferences("browser-authorization",0).edit().clear().commit();links=new BrowserLinks(a,DebugLog.get(a),url->false);}
    @After public void done(){links.close();a.finish();}
    private Intent link(String url){return new Intent(Intent.ACTION_VIEW,Uri.parse(url)).addCategory(Intent.CATEGORY_BROWSABLE);}
    private void resolve(String url,String pkg){ResolveInfo r=new ResolveInfo();r.activityInfo=new ActivityInfo();r.activityInfo.packageName=pkg;r.activityInfo.name=pkg+".Browser";r.activityInfo.exported=true;shadowOf(a.getPackageManager()).addResolveInfoForIntent(link(url),r);}
    @Test public void unapprovedDomainCanSignInInsideApp(){resolve("https://cinejoy.pk/settings","fixture.browser");assertFalse(links.approved("cinejoy.pk"));assertTrue(links.authorize(AuthPolicyTest.START));assertTrue(ShadowDialog.getLatestDialog().isShowing());assertNull(shadowOf(a).getNextStartedActivity());}
    @Test public void browserApprovalReturnsToExistingWebOriginAndIsConsumedOnce(){
        resolve("https://cinejoy.pk/settings",a.getPackageName());resolve("https://example.com/","fixture.browser");
        assertTrue(links.approved("cinejoy.pk"));assertTrue(links.authorize(AuthPolicyTest.START));links.launchInBrowser();
        Intent launched=shadowOf(a).getNextStartedActivity();assertNotNull(launched);assertEquals("fixture.browser",launched.getPackage());
        String state=AuthPolicy.query(launched.getDataString()).get("state");assertEquals(64,state.length());
        String callback=AuthPolicyTest.RETURN+"?state="+state+"&code=synthetic";
        assertEquals(AuthPolicyTest.RETURN+"?code=synthetic",new BrowserLinks(a,DebugLog.get(a),url->false).consume(callback));assertNull(links.consume(callback));
    }
    @Test public void openingCinejoyInBrowserDoesNotResolveIntoTheApp(){resolve("https://example.com/","fixture.browser");resolve("https://cinejoy.pk/settings",a.getPackageName());assertTrue(links.openBrowser("https://cinejoy.pk/settings"));assertEquals("fixture.browser",shadowOf(a).getNextStartedActivity().getPackage());}
}
