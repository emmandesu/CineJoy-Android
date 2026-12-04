package pk.cinejoy.app;
import android.content.Context;
/** Deterministic network preference for asset transaction fixtures only. */
final class AppNetwork {
 static String mode="system";
 static AppNetwork get(Context context){return new AppNetwork();}
 String mode(){return mode;}
 AppDnsResolver snapshot(){return new AppDnsResolver();}
 static boolean setMode(String value){mode=value;return true;}
}
final class AppDnsResolver {static final String SYSTEM="system";static String label(String mode){return mode;}}
