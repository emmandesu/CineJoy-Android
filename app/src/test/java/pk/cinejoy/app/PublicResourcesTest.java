package pk.cinejoy.app;

import android.app.Activity;
import android.net.Uri;
import android.webkit.*;
import okhttp3.*;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.annotation.Config;
import java.util.*;
import java.util.concurrent.atomic.AtomicReference;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class) @Config(sdk=28)
public class PublicResourcesTest {
    private Activity activity;private DebugLog log;
    @Before public void setup(){activity=Robolectric.buildActivity(Activity.class).setup().get();log=DebugLog.get(activity);}
    @After public void teardown(){activity.finish();}
    private WebResourceRequest request(String url,String origin,String method){return new WebResourceRequest(){
        public Uri getUrl(){return Uri.parse(url);}public boolean isForMainFrame(){return false;}public boolean isRedirect(){return false;}public boolean hasGesture(){return false;}
        public String getMethod(){return method;}public Map<String,String> getRequestHeaders(){Map<String,String> h=new HashMap<>();h.put("Origin",origin);h.put("Cookie","must-not-forward");h.put("Authorization","must-not-forward");return h;}
    };}
    @Test public void preserves404AndAllowsOnlyCineJoyToReadPublicResponse()throws Exception{
        AtomicReference<Request> received=new AtomicReference<>();OkHttpClient client=new OkHttpClient.Builder().addInterceptor(chain->{received.set(chain.request());return new Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).code(404).message("Not found").header("Access-Control-Allow-Origin","https://introdb.app").header("Set-Cookie","private=1").body(ResponseBody.create("{\"error\":\"No intro found\"}",MediaType.get("application/json"))).build();}).build();
        PublicResources adapter=new PublicResources(null,log,client);
        WebResourceResponse response=adapter.intercept(request("https://api.introdb.app/intro?imdb_id=tt0903747&season=1&episode=1","https://cinejoy.pk","GET"));
        assertNotNull(response);assertEquals(404,response.getStatusCode());assertEquals("https://cinejoy.pk",response.getResponseHeaders().get("Access-Control-Allow-Origin"));assertNull(response.getResponseHeaders().get("Set-Cookie"));assertNull(received.get().header("Authorization"));assertNull(received.get().header("Cookie"));adapter.close();
    }
    @Test public void unrelatedOriginsAndPostRequestsNeverUseAdapter(){
        OkHttpClient client=new OkHttpClient.Builder().addInterceptor(chain->{throw new AssertionError("Must not request");}).build();PublicResources adapter=new PublicResources(null,log,client);
        assertNull(adapter.intercept(request("https://flagsapi.com/US/flat/64.png","https://evil.example","GET")));
        assertNull(adapter.intercept(request("https://api.introdb.app/submit","https://cinejoy.pk","POST")));adapter.close();
    }
    @Test public void rejectsInvalidFlagBodies(){
        OkHttpClient client=new OkHttpClient.Builder().addInterceptor(chain->new Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).code(200).message("OK").body(ResponseBody.create("<html>Error</html>",MediaType.get("text/html"))).build()).build();PublicResources adapter=new PublicResources(null,log,client);
        assertEquals(502,adapter.intercept(request("https://flagsapi.com/PH/flat/64.png","https://cinejoy.pk","GET")).getStatusCode());adapter.close();
    }
}
