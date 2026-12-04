package pk.cinejoy.app;
import java.net.URLDecoder;
import java.util.LinkedHashMap;
import java.util.Map;
/** Platform adapter only: Rust validates providers, callbacks, state, expiry and shared links. */
final class AuthPolicy {
 static final long TTL=15*60*1000L;
 static Map<String,String> query(String url){
  String encoded=RustCore.call("auth.query",url);Map<String,String> result=new LinkedHashMap<>();
  if(encoded.isEmpty())return result;
  try{for(String pair:encoded.split("&")){String[] p=pair.split("=",2);result.put(URLDecoder.decode(p[0],"UTF-8"),URLDecoder.decode(p.length==2?p[1]:"","UTF-8"));}}
  catch(Exception e){throw new IllegalArgumentException("Invalid parameters");}return result;
 }
 static String provider(String s){return RustCore.call("auth.provider",s);}
 static String callbackProvider(String s){return RustCore.call("auth.return",s);}
 static String setState(String url,String state){return RustCore.call("auth.state",url,state);}
 static String callback(String url,String redirect,String expected,long created,long now,String original){return RustCore.call("auth.callback",url,redirect,expected,Long.toString(created),Long.toString(now),original);}
 static String pageLink(String s){return RustCore.call("nav.link",s);}
 static String displayUrl(String s){String p=NavigationPolicy.path(s);return p!=null&&p.startsWith("/connect/")?"https://cinejoy.pk/settings":s;}
 static boolean providerPage(String p,String s){return RustCore.bool("auth.page",p,s);}
 static boolean browserIdentity(String s){return RustCore.bool("auth.identity",s);}
 static String sharedLink(CharSequence s){return RustCore.call("auth.shared",s==null?null:s.toString());}
}
