package pk.cinejoy.app;

import okhttp3.Dns;
import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.*;

/** Loopback-only CONNECT transport: chooses DNS while TLS stays end-to-end in WebView. */
final class LocalDnsProxy implements Closeable {
    interface Connector { Socket connect(InetAddress ip,int timeout)throws IOException; }
    private final ServerSocket server;private final Dns dns;private final AppDnsResolver.Events events;private final Connector connector;
    private final Set<Socket> sockets=ConcurrentHashMap.newKeySet();private final Semaphore capacity=new Semaphore(32);
    private final ExecutorService workers=new ThreadPoolExecutor(0,64,30,TimeUnit.SECONDS,new SynchronousQueue<>(),r->{Thread t=new Thread(r,"CineJoy-Tunnel");t.setDaemon(true);return t;});
    private volatile boolean closed;
    LocalDnsProxy(Dns dns,AppDnsResolver.Events events)throws IOException {this(dns,events,(ip,timeout)->{Socket s=new Socket();try{s.connect(new InetSocketAddress(ip,443),timeout);return s;}catch(IOException e){s.close();throw e;}});}
    LocalDnsProxy(Dns dns,AppDnsResolver.Events events,Connector connector)throws IOException {
        this.dns=dns;this.events=events;this.connector=connector;
        server=new ServerSocket();server.bind(new InetSocketAddress(InetAddress.getByAddress(new byte[]{127,0,0,1}),0),32);
        Thread accept=new Thread(this::accept,"CineJoy-Proxy");accept.setDaemon(true);accept.start();
    }
    int port(){return server.getLocalPort();}
    private void accept(){while(!closed)try{
        Socket socket=server.accept();if(!capacity.tryAcquire()){socket.close();continue;}sockets.add(socket);
        try{workers.execute(()->serve(socket));}catch(RejectedExecutionException e){sockets.remove(socket);socket.close();capacity.release();}
    }catch(IOException e){if(!closed)events.event("WARN","Local DNS transport stopped");}}
    static String host(String line)throws IOException {
        java.util.regex.Matcher m=java.util.regex.Pattern.compile("^CONNECT ([A-Za-z0-9.-]+):443 HTTP/1\\.[01]$").matcher(line);
        if(!m.matches())throw new IOException("Only HTTPS CONNECT is supported");String host=m.group(1).toLowerCase(Locale.ROOT);
        if(host.length()>253||!host.contains(".")||host.matches("[0-9.]+")||host.endsWith(".")||host.contains(".."))throw new IOException("Invalid public hostname");
        for(String part:host.split("\\."))if(!part.matches("[a-z0-9](?:[a-z0-9-]{0,61}[a-z0-9])?"))throw new IOException("Invalid hostname");return host;
    }
    private static String headers(InputStream in)throws IOException {
        ByteArrayOutputStream out=new ByteArrayOutputStream();int state=0;
        while(out.size()<16384){int b=in.read();if(b<0)throw new EOFException();out.write(b);state=(state==0&&b==13)?1:(state==1&&b==10)?2:(state==2&&b==13)?3:(state==3&&b==10)?4:0;if(state==4)return out.toString("US-ASCII");}
        throw new IOException("Proxy header too large");
    }
    private void serve(Socket local){Socket remote=null;boolean established=false;String hostname="";
        try{
            local.setSoTimeout(10000);hostname=host(headers(local.getInputStream()).split("\r\n",2)[0]);
            List<InetAddress> addresses=dns.lookup(hostname);long end=System.nanoTime()+TimeUnit.SECONDS.toNanos(12);IOException last=null;
            for(InetAddress ip:addresses){if(!UpdateDns.publicAddress(ip))continue;long left=TimeUnit.NANOSECONDS.toMillis(end-System.nanoTime());if(left<=0)break;
                try{remote=connector.connect(ip,(int)Math.min(4000,left));break;}catch(IOException e){last=e;}}
            if(remote==null)throw last==null?new IOException("No reachable public address"):last;
            sockets.add(remote);if(closed)throw new IOException("Transport closed");
            local.getOutputStream().write("HTTP/1.1 200 Connection Established\r\n\r\n".getBytes(StandardCharsets.US_ASCII));local.getOutputStream().flush();established=true;
            local.setSoTimeout(180000);remote.setSoTimeout(180000);Socket upstream=remote;
            workers.execute(()->{try{copy(local.getInputStream(),upstream.getOutputStream());upstream.shutdownOutput();}catch(IOException ignored){quiet(upstream);}});
            copy(remote.getInputStream(),local.getOutputStream());
        }catch(IOException|RejectedExecutionException e){
            if(!closed&&!established){events.event("WARN","HTTPS connection failed · "+hostname+" · "+e.getClass().getSimpleName());try{local.getOutputStream().write("HTTP/1.1 502 Bad Gateway\r\nContent-Length: 0\r\nConnection: close\r\n\r\n".getBytes(StandardCharsets.US_ASCII));}catch(IOException ignored){}}
        }finally{quiet(local);sockets.remove(local);if(remote!=null){quiet(remote);sockets.remove(remote);}capacity.release();}
    }
    private static void copy(InputStream in,OutputStream out)throws IOException {byte[] b=new byte[32768];int n;while((n=in.read(b))!=-1){out.write(b,0,n);out.flush();}}
    private static void quiet(Socket s){try{s.close();}catch(IOException ignored){}}
    void disconnect(){for(Socket s:sockets)quiet(s);}
    @Override public void close(){closed=true;try{server.close();}catch(IOException ignored){}disconnect();workers.shutdownNow();}
}
