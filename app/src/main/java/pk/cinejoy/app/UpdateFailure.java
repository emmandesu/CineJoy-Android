package pk.cinejoy.app;

import java.net.*;
import java.io.IOException;
import javax.net.ssl.SSLException;

/** User-facing status is actionable; raw exception details stay in opt-in diagnostics. */
final class UpdateFailure {
    static boolean dns(Throwable error){for(Throwable e=error;e!=null;e=e.getCause()){
        if(e instanceof UnknownHostException)return true;
        String m=e.getMessage();if(m!=null&&(m.contains("/0.0.0.0:")||m.contains("/[::]:")||m.contains("/127.0.0.1:")))return true;
    }return false;}
    static String message(Throwable error,boolean secure){
        if(dns(error))return secure?"Secure DNS could not reach CineJoy. Try another network or check your VPN/firewall. Your current assets are safe.":"Your DNS could not reach CineJoy. Open App tools → DNS & connection to test Cloudflare or Google, or check your DNS/VPN filter. Your current assets are safe.";
        for(Throwable e=error;e!=null;e=e.getCause()){
            if(e instanceof SSLException)return "The secure connection could not be verified. Check your network and phone date. Your current assets are safe.";
            if(e instanceof SocketTimeoutException)return "The update connection timed out. Try again or use another network. Your current assets are safe.";
            if(e instanceof ConnectException||e instanceof NoRouteToHostException)return "CineJoy could not be reached. Check your connection or VPN, then retry. Your current assets are safe.";
        }
        return "Update failed; current assets kept. "+LogSanitizer.clean(error.getMessage());
    }
}
