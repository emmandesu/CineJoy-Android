package pk.cinejoy.app;

import android.content.*;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.annotation.Config;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk=28)
public class AuthSessionTest {
    private SharedPreferences prefs;
    @Before public void clean(){prefs=RuntimeEnvironment.getApplication().getSharedPreferences("auth-fixture",0);prefs.edit().clear().commit();}
    @Test public void coldProcessReturnUsesSavedSessionAndCannotReplay(){
        AuthSession first=new AuthSession(prefs);String start=first.begin(AuthPolicyTest.START,1000);
        String state=AuthPolicy.query(start).get("state");assertEquals(64,state.length());
        AuthSession recreated=new AuthSession(prefs);String callback=AuthPolicyTest.RETURN+"?code=fixture&state="+state;
        assertEquals(AuthPolicyTest.RETURN+"?code=fixture",recreated.consume(callback,2000));
        assertNull(recreated.consume(callback,2001));assertTrue(prefs.getAll().isEmpty());
    }
    @Test public void wrongReturnDoesNotCancelLegitimatePendingAuthorization(){
        AuthSession session=new AuthSession(prefs);String state=AuthPolicy.query(session.begin(AuthPolicyTest.START,1000)).get("state");
        assertNull(session.consume(AuthPolicyTest.RETURN+"?code=fixture&state=wrong",2000));
        assertNotNull(session.consume(AuthPolicyTest.RETURN+"?code=fixture&state="+state,2001));
    }
    @Test public void newerRequestInvalidatesOldStateAndCancelClears(){
        AuthSession session=new AuthSession(prefs);String one=AuthPolicy.query(session.begin(AuthPolicyTest.START,1000)).get("state");String two=AuthPolicy.query(session.begin(AuthPolicyTest.START,2000)).get("state");assertNotEquals(one,two);
        assertNull(session.consume(AuthPolicyTest.RETURN+"?code=fixture&state="+one,3000));
        session.cancel();assertNull(session.consume(AuthPolicyTest.RETURN+"?code=fixture&state="+two,3000));
    }
    @Test public void expiredAuthorizationIsRemoved(){AuthSession session=new AuthSession(prefs);String state=AuthPolicy.query(session.begin(AuthPolicyTest.START,1000)).get("state");assertNull(session.consume(AuthPolicyTest.RETURN+"?code=fixture&state="+state,1001+AuthPolicy.TTL));assertTrue(prefs.getAll().isEmpty());}
}
