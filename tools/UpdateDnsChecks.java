package pk.cinejoy.app;
import okhttp3.*;
import java.net.*;import java.util.*;import java.io.*;import javax.net.ssl.SSLHandshakeException;
public final class UpdateDnsChecks {
 static int checks;
 static void expect(boolean ok,String label){checks++;if(!ok)throw new AssertionError(label);}
 interface Task{void run()throws Exception;}
 static void rejects(Task task,String label)throws Exception{checks++;try{task.run();}catch(IOException expected){return;}throw new AssertionError(label);}
 public static void main(String[] args)throws Exception{
  DebugLog log=new DebugLog();
  for(String address:new String[]{"0.0.0.0","0.1.2.3","127.0.0.1","10.0.0.1","192.168.1.1","169.254.0.1","100.64.0.1","198.18.0.1","224.0.0.1","255.255.255.255","::","::1","fc00::1","fe80::1","ff02::1"}){
   InetAddress a=InetAddress.getByName(address);expect(!UpdateDns.publicAddress(a),"reject "+address);
   rejects(()->new UpdateDns(h->Arrays.asList(a),false,log).lookup("cinejoy.pk"),"blocked resolver "+address);
  }
  for(String address:new String[]{"1.1.1.1","8.8.8.8","2606:4700:4700::1111"})expect(UpdateDns.publicAddress(InetAddress.getByName(address)),"public answer "+address);
  List<InetAddress> mixed=Arrays.asList(InetAddress.getByName("0.0.0.0"),InetAddress.getByName("8.8.8.8"));expect(new UpdateDns(h->mixed,false,log).lookup("cinejoy.pk").size()==1,"mixed answers filter sinkhole");
  rejects(()->new UpdateDns(h->Collections.emptyList(),true,log).lookup("cinejoy.pk"),"empty secure DNS answer");
  rejects(()->new UpdateDns(h->{throw new UnknownHostException("NXDOMAIN");},false,log).lookup("cinejoy.pk"),"NXDOMAIN reported");
  rejects(()->new UpdateDns(h->{throw new AssertionError("must not contact provider");},true,log).lookup("unrelated.example"),"no unrelated DNS lookups");
  for(String url:new String[]{"http://cinejoy.pk/","https://cinejoy.pk.evil.test/","https://cinejoy.pk@evil.test/","https://u:p@cinejoy.pk/","https://cinejoy.pk:8443/","https://127.0.0.1/"})rejects(()->AssetHttp.requireOrigin(url),"reject foreign origin "+url);
  AssetHttp.requireOrigin("https://cinejoy.pk/_app/entry.js");checks++;
  java.lang.reflect.Field field=AssetHttp.class.getDeclaredField("client");field.setAccessible(true);
  for(boolean secure:new boolean[]{false,true}){
   OkHttpClient c=(OkHttpClient)field.get(new AssetHttp(secure,log));OkHttpClient standard=new OkHttpClient();
   expect(c.hostnameVerifier()==standard.hostnameVerifier(),"normal hostname verification retained");expect(c.certificatePinner().equals(standard.certificatePinner()),"normal certificate policy retained");
   expect(!c.followRedirects()&&!c.followSslRedirects(),"redirects validated by updater");expect(c.cookieJar()==CookieJar.NO_COOKIES,"no account cookies");
   java.lang.reflect.Field resolver=UpdateDns.class.getDeclaredField("resolver");resolver.setAccessible(true);expect((resolver.get(c.dns()) instanceof AppDnsResolver)==secure,"secure DNS only when selected");
  }
  expect(UpdateFailure.dns(new ConnectException("Failed to connect to cinejoy.pk/0.0.0.0:443")),"screenshot regression");
  expect(!UpdateFailure.dns(new SSLHandshakeException("certificate rejected")),"TLS error is not DNS");
  expect(UpdateFailure.message(new SSLHandshakeException("certificate rejected"),false).contains("could not be verified"),"TLS verification failure remains visible");
  System.out.println("PASS: "+checks+" scoped-DNS, sinkhole, IPv4/IPv6, opt-in, origin and TLS-policy checks");
 }
}
