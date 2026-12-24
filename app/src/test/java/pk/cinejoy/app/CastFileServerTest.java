package pk.cinejoy.app;

import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import org.junit.Test;
import static org.junit.Assert.*;

public class CastFileServerTest {
    private String request(String url, String method, String headers) throws Exception {
        URI uri = new URI(url);
        try (Socket client = new Socket(uri.getHost(), uri.getPort())) {
            client.setSoTimeout(3000);
            client.getOutputStream().write((method + " " + uri.getPath() + " HTTP/1.1\r\nHost: test\r\n"
                    + headers + "\r\n").getBytes(StandardCharsets.US_ASCII));
            ByteArrayOutputStream response = new ByteArrayOutputStream();
            byte[] buf = new byte[1024];
            int n;
            while ((n = client.getInputStream().read(buf)) != -1) response.write(buf, 0, n);
            return response.toString("UTF-8");
        }
    }

    @Test public void receiverSeeksAndFetchesCaptionsAndLosesAccessAfterStop() throws Exception {
        byte[] file = "abcdefghij".getBytes(StandardCharsets.UTF_8);
        String url;
        try (CastFileServer server = new CastFileServer(InetAddress.getByName("127.0.0.1"),
                offset -> new ByteArrayInputStream(file, (int)offset, file.length - (int)offset),
                file.length, "video/mp4", "WEBVTT\n\n".getBytes(StandardCharsets.UTF_8))) {
            url = server.video();
            assertTrue(request(url, "GET", "").endsWith("\r\n\r\nabcdefghij"));
            String partial = request(url, "GET", "Range: bytes=2-5\r\n");
            assertTrue(partial.startsWith("HTTP/1.1 206"));
            assertTrue(partial.contains("Content-Range: bytes 2-5/10"));
            assertTrue(partial.endsWith("\r\n\r\ncdef"));
            assertTrue(request(url, "GET", "range: bytes=6-\r\n").endsWith("\r\n\r\nghij"));
            assertTrue(request(url, "GET", "Range: bytes=-2\r\n").endsWith("\r\n\r\nij"));
            assertTrue(request(url, "GET", "Range: bytes=12-\r\n").contains("416 Range"));
            assertTrue(request(url, "GET", "Range: bytes=4-2\r\n").contains("416 Range"));
            assertTrue(request(url, "HEAD", "").endsWith("\r\n\r\n"));
            assertTrue(request(url, "POST", "").contains("405 Method"));
            assertTrue(request(url.replace("movie","other"), "GET", "").contains("404 Not Found"));
            assertTrue(request(server.subtitles(), "OPTIONS", "").contains("Access-Control-Allow-Origin"));
            String track = request(server.subtitles(), "GET", "");
            assertTrue(track.contains("text/vtt"));
            assertTrue(track.endsWith("WEBVTT\n\n"));
        }
        // A connect racing the kernel's listener shutdown can get EOF or a
        // reset instead of connection refused. No HTTP response may be sent.
        try { assertEquals("", request(url, "GET", "")); }
        catch (SocketException disconnected) { }
    }

    @Test public void stopClosesAnExistingReceiverConnection() throws Exception {
        try (CastFileServer server = new CastFileServer(InetAddress.getByName("127.0.0.1"), null,
                0, null, new byte[]{42})) {
            URI url = new URI(server.subtitles());
            try (Socket client = new Socket(url.getHost(), url.getPort())) {
                client.setSoTimeout(3000);
                // Hold a request open while another one confirms that the listener is active.
                client.getOutputStream().write(("GET " + url.getPath() + " HTTP/1.1\r\n")
                        .getBytes(StandardCharsets.US_ASCII));
                assertTrue(request(server.subtitles(), "GET", "").endsWith("*"));
                server.close();
                try {
                    client.getOutputStream().write("\r\n".getBytes(StandardCharsets.US_ASCII));
                    assertEquals(-1, client.getInputStream().read());
                } catch (SocketException disconnected) { }
            }
        }
    }

    @Test public void captionOnlySessionCannotServeAMovie() throws Exception {
        try (CastFileServer server = new CastFileServer(InetAddress.getByName("127.0.0.1"), null,
                0, null, new byte[]{42})) {
            assertTrue(request(server.video(), "GET", "").contains("404 Not Found"));
            assertTrue(request(server.subtitles(), "GET", "").endsWith("*"));
        }
    }
}
