package pk.cinejoy.app;

import org.junit.Test;
import static org.junit.Assert.*;
import java.net.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;

public class NetworkTest {
    private final AppDnsResolver.Events silent=(l,m)->{};
    @Test public void everySecureResolverUsesAnHttpsEndpointAndPublicLiteralBootstrap()throws Exception{
        Set<String> modes=new HashSet<>();
        for(String mode:AppDnsResolver.options()){
            assertTrue(modes.add(mode));assertEquals(mode,AppDnsResolver.valid(mode));
            if(mode.equals(AppDnsResolver.SYSTEM)){assertTrue(AppDnsResolver.bootstrap(mode).isEmpty());continue;}
            assertTrue(NavigationPolicy.https(AppDnsResolver.endpoint(mode)));
            assertEquals(2,AppDnsResolver.bootstrap(mode).size());
            for(InetAddress ip:AppDnsResolver.bootstrap(mode))assertTrue(UpdateDns.publicAddress(ip));
            new AppDnsResolver(mode,silent); // Includes real OkHttp DoH construction, no live queries.
        }
        assertTrue(modes.containsAll(Arrays.asList("adguard","controld","quad9","google","cloudflare","system")));
        assertEquals("https://freedns.controld.com/p2",AppDnsResolver.endpoint("controld"));
        assertEquals("76.76.2.11",AppDnsResolver.bootstrap("controld").get(0).getHostAddress());
        assertEquals("94.140.14.14",AppDnsResolver.bootstrap("adguard").get(0).getHostAddress());
    }
    @Test public void cachesPublicAnswersAndRejectsSinkholeAddresses()throws Exception{
        AtomicInteger calls=new AtomicInteger();AppDnsResolver dns=new AppDnsResolver("cloudflare",host->{calls.incrementAndGet();return Arrays.asList(InetAddress.getByAddress(new byte[]{0,0,0,0}),InetAddress.getByAddress(new byte[]{1,1,1,1}));},silent);
        assertEquals("1.1.1.1",dns.lookup("cinejoy.pk").get(0).getHostAddress());dns.lookup("cinejoy.pk");assertEquals(1,calls.get());dns.clear();dns.lookup("cinejoy.pk");assertEquals(2,calls.get());
        AppDnsResolver blocked=new AppDnsResolver("system",host->Collections.singletonList(InetAddress.getLoopbackAddress()),silent);
        try{blocked.lookup("cinejoy.pk");fail();}catch(UnknownHostException expected){assertTrue(expected.getMessage().contains("no public address"));}
    }
    @Test public void missingDomainAndTimeoutAreNotReportedAsHttpOrSubtitleErrors(){
        assertTrue(AppDnsResolver.reason(new UnknownHostException("trailer.wing.st: NXDOMAIN")).startsWith("NXDOMAIN"));
        assertEquals("DNS lookup timed out",AppDnsResolver.reason(new SocketTimeoutException()));assertEquals("system",AppDnsResolver.valid("untrusted"));
    }
    @Test public void connectOnlyAcceptsPublicHttpsHostnames()throws Exception{
        assertEquals("cinejoy.pk",LocalDnsProxy.host("CONNECT cinejoy.pk:443 HTTP/1.1"));
        for(String line:new String[]{"GET http://cinejoy.pk/ HTTP/1.1","CONNECT cinejoy.pk:80 HTTP/1.1","CONNECT 127.0.0.1:443 HTTP/1.1","CONNECT localhost:443 HTTP/1.1","CONNECT user@cinejoy.pk:443 HTTP/1.1","CONNECT a..test:443 HTTP/1.1"})try{LocalDnsProxy.host(line);fail(line);}catch(IOException expected){}
    }
    @Test public void tunnelPreservesBinaryPayloadAndDoesNotReadPastConnectHeader()throws Exception{
        ExecutorService exec=Executors.newSingleThreadExecutor();
        try(ServerSocket origin=new ServerSocket(0,1,InetAddress.getLoopbackAddress())){
            byte[] payload=new byte[65537];new Random(22).nextBytes(payload);
            Future<byte[]> received=exec.submit(()->{try(Socket s=origin.accept()){s.setSoTimeout(5000);byte[] b=new byte[payload.length];new DataInputStream(s.getInputStream()).readFully(b);s.getOutputStream().write(b);return b;}});
            try(LocalDnsProxy proxy=new LocalDnsProxy(host->Collections.singletonList(InetAddress.getByAddress(new byte[]{1,1,1,1})),silent,(ip,timeout)->new Socket(InetAddress.getLoopbackAddress(),origin.getLocalPort()));Socket client=new Socket("127.0.0.1",proxy.port())){
                client.setSoTimeout(5000);OutputStream out=client.getOutputStream();out.write("CONNECT cinejoy.pk:443 HTTP/1.1\r\nHost: cinejoy.pk:443\r\n\r".getBytes(StandardCharsets.US_ASCII));out.write('\n');out.write(payload);out.flush();
                InputStream in=client.getInputStream();ByteArrayOutputStream header=new ByteArrayOutputStream();while(!header.toString("US-ASCII").endsWith("\r\n\r\n")){int b=in.read();assertTrue(b>=0);header.write(b);}
                assertTrue(header.toString("US-ASCII").startsWith("HTTP/1.1 200"));byte[] reply=new byte[payload.length];new DataInputStream(in).readFully(reply);assertArrayEquals(payload,reply);assertArrayEquals(payload,received.get(5,TimeUnit.SECONDS));
            }
        }finally{exec.shutdownNow();}
    }
    @Test public void privateDnsAnswerNeverReachesConnector()throws Exception{
        AtomicInteger connected=new AtomicInteger();try(LocalDnsProxy proxy=new LocalDnsProxy(host->Collections.singletonList(InetAddress.getLoopbackAddress()),silent,(ip,timeout)->{connected.incrementAndGet();throw new IOException();});Socket client=new Socket("127.0.0.1",proxy.port())){
            client.setSoTimeout(3000);client.getOutputStream().write("CONNECT cinejoy.pk:443 HTTP/1.1\r\n\r\n".getBytes(StandardCharsets.US_ASCII));assertTrue(new BufferedReader(new InputStreamReader(client.getInputStream())).readLine().contains("502"));assertEquals(0,connected.get());
        }
    }
    @Test public void publicResourcePolicyRejectsCredentialsWritesAndUnexpectedHosts(){
        assertEquals("image/png",PublicResourcePolicy.mime("https://flagsapi.com/PH/flat/64.png"));
        assertEquals("application/json",PublicResourcePolicy.mime("https://api.introdb.app/intro?imdb_id=tt0903747&season=1&episode=1"));
        assertEquals("application/json",PublicResourcePolicy.mime("https://api.introdb.app/segments?imdb_id=tt0371746&is_movie=true"));
        for(String url:new String[]{"https://api.introdb.app/submit","https://api.introdb.app/intro?imdb_id=tt0903747&token=secret","https://flagsapi.com/PH/flat/64.png?secret=1","https://user:secret@flagsapi.com/PH/flat/64.png","http://flagsapi.com/PH/flat/64.png","https://flagsapi.com.evil.example/PH/flat/64.png","https://api.introdb.app/intro?imdb_id=tt0903747&imdb_id=tt1234567"})assertNull(url,PublicResourcePolicy.mime(url));
        assertEquals("https://cinejoy.pk",PublicResourcePolicy.origin(Collections.singletonMap("Origin","https://cinejoy.pk")));
        assertNull(PublicResourcePolicy.origin(Collections.singletonMap("Origin","https://evil.example")));assertNull(PublicResourcePolicy.origin(Collections.emptyMap()));
    }
}
