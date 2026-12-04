package pk.cinejoy.app;

import android.content.SharedPreferences;
import java.security.SecureRandom;
import java.util.Map;

/** One pending browser authorization, persisted before launch and consumed once before navigation. */
final class AuthSession {
    private final SharedPreferences prefs;
    AuthSession(SharedPreferences prefs){this.prefs=prefs;}
    synchronized String begin(String authorization,long now) {
        if(AuthPolicy.provider(authorization)==null)return null;
        Map<String,String> q=AuthPolicy.query(authorization);
        byte[] bytes=new byte[32];new SecureRandom().nextBytes(bytes);StringBuilder nonce=new StringBuilder();
        for(byte b:bytes)nonce.append(String.format(java.util.Locale.ROOT,"%02x",b&255));
        if(!prefs.edit().clear().putString("redirect",q.get("redirect_uri")).putString("state",nonce.toString())
            .putString("original-state",q.get("state")).putLong("created",now).commit())return null;
        return AuthPolicy.setState(authorization,nonce.toString());
    }
    synchronized String consume(String callback,long now) {
        String value=AuthPolicy.callback(callback,prefs.getString("redirect",null),prefs.getString("state",null),prefs.getLong("created",0),now,prefs.getString("original-state",null));
        if(value!=null&&!prefs.edit().clear().commit())return null;
        if(now-prefs.getLong("created",0)>AuthPolicy.TTL)prefs.edit().clear().apply();
        return value;
    }
    void cancel(){prefs.edit().clear().commit();}
    void external(boolean value){prefs.edit().putBoolean("external",value).commit();}
    boolean pendingExternal(long now){long created=prefs.getLong("created",0);return created>0&&now>=created&&now-created<=AuthPolicy.TTL&&prefs.getBoolean("external",true);}
}
