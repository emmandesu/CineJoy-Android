package pk.cinejoy.app;
import java.io.*;import java.net.*;
/** Fixture-only transport for updater transaction tests. Production transport has separate tests. */
final class AssetHttp {
 static final class Reply {final int status;final String location,mime;final byte[] bytes;Reply(int s,String l,String m,byte[] b){status=s;location=l;mime=m;bytes=b;}}
 static volatile boolean blockNext;static volatile boolean waiting;private volatile boolean cancelled;private final UpdateProgress progress;
 AssetHttp(boolean secure,DebugLog log,UpdateProgress progress,AppDnsResolver resolver){this.progress=progress;}
 void cancel(){cancelled=true;}
 Reply get(String url,int max)throws IOException {
  if(cancelled)throw new InterruptedIOException("cancelled");
  if(blockNext){waiting=true;try{while(!cancelled){try{Thread.sleep(20);}catch(InterruptedException e){throw new InterruptedIOException("cancelled");}}throw new InterruptedIOException("cancelled");}finally{waiting=false;blockNext=false;}}
  progress.network(new URL(url).getPath());
  HttpURLConnection c=(HttpURLConnection)new URL(url).openConnection();try{int code=c.getResponseCode();byte[] bytes=new byte[0];if(code==200)try(InputStream in=c.getInputStream()){bytes=AssetRules.read(in,max);progress.bytes(bytes.length,bytes.length);}progress.event(code>=400?"ERROR":"INFO","HTTP "+code);return new Reply(code,c.getHeaderField("Location"),c.getContentType(),bytes);}finally{c.disconnect();}
 }
}
