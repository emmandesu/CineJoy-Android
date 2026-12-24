package pk.cinejoy.app;

import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.*;

/** Short-lived, read-only endpoint for one receiver, one file and its optional captions. */
final class CastFileServer implements Closeable {
    interface Source {
        InputStream open(long offset) throws IOException;
    }
    private final InetAddress receiver;
    private final ServerSocket socket;
    private final String path = "/" + UUID.randomUUID() + "/";
    private final String base;
    private final Source movie;
    private final long length;
    private final String type;
    private final byte[] captions;
    private final Set<Socket> clients = ConcurrentHashMap.newKeySet();
    private final ExecutorService workers = Executors.newFixedThreadPool(4);

    CastFileServer(InetAddress receiver, Source movie, long length, String type, byte[] captions)
            throws IOException {
        if (receiver == null || receiver.isAnyLocalAddress() || receiver.isMulticastAddress()
                || receiver.isLinkLocalAddress() || (movie != null && length <= 0))
            throw new IOException("No usable route or file");
        this.receiver = receiver;
        this.movie = movie;
        this.length = length;
        this.type = type;
        this.captions = captions;
        // Ask the kernel for the interface used to reach this TV. No datagram is sent.
        InetAddress local;
        try (DatagramSocket route = new DatagramSocket()) {
            route.connect(receiver, 8009);
            local = route.getLocalAddress();
        }
        if (local == null || local.isAnyLocalAddress()) throw new IOException("No local address");
        socket = new ServerSocket(0, 4, local);
        String host = local.getHostAddress();
        base = "http://" + (local instanceof Inet6Address ? "[" + host + "]" : host)
                + ":" + socket.getLocalPort() + path;
        new Thread(this::listen, "CineJoy Cast").start();
    }

    String video() { return base + "movie"; }
    String subtitles() { return base + "subtitles.vtt"; }

    private void listen() {
        try {
            while (!socket.isClosed()) {
                Socket client = socket.accept();
                // An accept can complete while close() is retiring the listener.
                // Register under the same lock so no connection escapes shutdown.
                synchronized (this) {
                    if (socket.isClosed() || !receiver.equals(client.getInetAddress()) || clients.size() >= 4) {
                        client.close();
                        continue;
                    }
                    clients.add(client);
                }
                workers.execute(() -> {
                    try (Socket connection = client) {
                        connection.setSoTimeout(6000);
                        serve(connection.getInputStream(), connection.getOutputStream());
                    } catch (IOException ignored) {
                        // Seeking usually cancels an in-flight GET.
                    } finally {
                        clients.remove(client);
                    }
                });
            }
        } catch (IOException | RejectedExecutionException closed) {
            close();
        }
    }

    private void serve(InputStream raw, OutputStream out) throws IOException {
        BufferedInputStream in = new BufferedInputStream(raw);
        ByteArrayOutputStream header = new ByteArrayOutputStream();
        int end = 0;
        while (end != 0x0d0a0d0a) {
            int b = in.read();
            if (b == -1 || header.size() >= 16384) return;
            header.write(b);
            end = end << 8 | b;
        }
        String[] lines = header.toString("US-ASCII").split("\\r\\n");
        if (lines.length == 0) return;
        String[] request = lines[0].split(" ");
        if (request.length != 3) return;
        boolean video = request[1].equals(path + "movie") && movie != null;
        if (!video && !(request[1].equals(path + "subtitles.vtt") && captions != null)) {
            reply(out, "404 Not Found", 0, "");
            return;
        }
        if ("OPTIONS".equals(request[0])) {
            reply(out, "204 No Content", 0, "");
            return;
        }
        boolean head = "HEAD".equals(request[0]);
        if (!head && !"GET".equals(request[0])) {
            reply(out, "405 Method Not Allowed", 0, "");
            return;
        }
        long size = video ? length : captions.length;
        String range = null;
        for (String line : lines)
            if (line.regionMatches(true, 0, "Range:", 0, 6)) range = line.substring(6).trim();
        long first = 0, last = size - 1;
        if (range != null) {
            try {
                if (!range.matches("bytes=[0-9]*-[0-9]*")) throw new NumberFormatException();
                String[] parts = range.substring(6).split("-", -1);
                if (parts[0].isEmpty()) first = Math.max(0, size - Long.parseLong(parts[1]));
                else {
                    first = Long.parseLong(parts[0]);
                    if (!parts[1].isEmpty()) last = Math.min(last, Long.parseLong(parts[1]));
                }
                if (first > last) throw new NumberFormatException();
            } catch (NumberFormatException bad) {
                reply(out, "416 Range Not Satisfiable", 0, "Content-Range: bytes */" + size + "\r\n");
                return;
            }
        }
        long count = last - first + 1;
        String extra = "Content-Type: " + (video ? type : "text/vtt; charset=utf-8") + "\r\n"
                + (range == null ? "" : "Content-Range: bytes " + first + "-" + last + "/" + size + "\r\n");
        reply(out, range == null ? "200 OK" : "206 Partial Content", count, extra);
        if (head) return;
        if (!video) {
            out.write(captions, (int)first, (int)count);
            return;
        }
        try (InputStream data = movie.open(first)) {
            byte[] buffer = new byte[65536];
            while (count > 0) {
                int n = data.read(buffer, 0, (int)Math.min(count, buffer.length));
                if (n <= 0) break;
                out.write(buffer, 0, n);
                count -= n;
            }
        }
    }

    private static void reply(OutputStream out, String status, long length, String extra) throws IOException {
        out.write(("HTTP/1.1 " + status + "\r\nConnection: close\r\nCache-Control: no-store\r\n"
                + "Access-Control-Allow-Origin: *\r\nAccess-Control-Allow-Methods: GET, HEAD, OPTIONS\r\n"
                + "Access-Control-Allow-Headers: Range, Content-Type\r\nAccept-Ranges: bytes\r\n"
                + "Access-Control-Expose-Headers: Content-Length, Content-Range, Accept-Ranges\r\n"
                + extra + "Content-Length: " + length + "\r\n\r\n").getBytes(StandardCharsets.US_ASCII));
    }

    @Override public synchronized void close() {
        try { socket.close(); } catch (IOException ignored) {}
        for (Socket client : clients) try { client.close(); } catch (IOException ignored) {}
        workers.shutdownNow();
    }
}
