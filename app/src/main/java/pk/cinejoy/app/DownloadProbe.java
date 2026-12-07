package pk.cinejoy.app;

import java.io.IOException;
import java.net.Proxy;
import java.net.ProtocolException;
import java.util.HashSet;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import okhttp3.Call;
import okhttp3.CookieJar;
import okhttp3.Dns;
import okhttp3.HttpUrl;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.Response;

/** Identifies a user-selected HTTPS link before offering it as a download. */
final class DownloadProbe implements AutoCloseable {
    static final String CINEJOY_ORIGIN = "https://cinejoy.pk/";
    private static final int MAX_REDIRECTS = 16;
    private final OkHttpClient client;
    private final DownloadRateLimit limits;

    interface HttpEvent {
        void received(int code, int hop, String url);
    }

    static final class Result {
        final String url;
        final String mime;
        final String disposition;
        final long size;
        final int code;

        Result(String url, String mime, String disposition, long size, int code) {
            this.url = url;
            this.mime = mime;
            this.disposition = disposition;
            this.size = size;
            this.code = code;
        }
    }

    DownloadProbe(Dns resolver) {
        this(resolver, null);
    }

    DownloadProbe(Dns resolver, DownloadRateLimit limits) {
        this(new OkHttpClient.Builder().dns(resolver).proxy(Proxy.NO_PROXY)
                .cookieJar(CookieJar.NO_COOKIES).followRedirects(false).followSslRedirects(false)
                .connectTimeout(10, TimeUnit.SECONDS).readTimeout(12, TimeUnit.SECONDS)
                .retryOnConnectionFailure(false).build(), limits);
    }

    DownloadProbe(OkHttpClient client) {
        this(client, null);
    }

    DownloadProbe(OkHttpClient client, DownloadRateLimit limits) {
        this.client = client;
        this.limits = limits;
    }

    Result resolve(String initial, String agent, String referer, HttpEvent event) throws IOException {
        HttpUrl url = https(initial);
        if (url == null) throw new ProtocolException("Invalid HTTPS download link");
        Set<HttpUrl> visited = new HashSet<>();
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(45);
        for (int hop = 0; hop <= MAX_REDIRECTS; hop++) {
            if (limits != null) limits.check(url);
            if (!visited.add(url)) throw new ProtocolException("The provider returned a redirect loop");
            // Read headers from a normal GET. Some providers reject speculative Range requests.
            Request request = new Request.Builder().url(url)
                    .header("User-Agent", agent == null || agent.isEmpty() ? "CineJoy Android" : agent)
                    .header("Referer", origin(referer)).build();
            Call call = client.newCall(request);
            call.timeout().deadlineNanoTime(deadline);
            try (Response response = call.execute()) {
                int code = response.code();
                event.received(code, hop, url.toString());
                if (limits != null) limits.check(response);
                if (!redirect(code)) {
                    return new Result(url.toString(), response.header("Content-Type"),
                            response.header("Content-Disposition"), size(response), code);
                }
                String location = response.header("Location");
                url = location == null ? null : validated(url.resolve(location));
                if (url == null) throw new ProtocolException("The provider did not return an HTTPS redirect");
            }
        }
        throw new ProtocolException("The provider returned too many redirects");
    }

    static boolean redirect(int code) {
        return code == 301 || code == 302 || code == 303 || code == 307 || code == 308;
    }

    private static long size(Response response) {
        String range = response.header("Content-Range");
        String header = range != null && range.lastIndexOf('/') >= 0
                ? range.substring(range.lastIndexOf('/') + 1) : response.header("Content-Length");
        try { return Long.parseLong(header); } catch (NumberFormatException ignored) { return -1; }
    }

    static HttpUrl https(String url) {
        return url == null ? null : validated(HttpUrl.parse(url));
    }

    private static HttpUrl validated(HttpUrl url) {
        if (url == null || !url.isHttps() || url.port() != 443
                || !url.username().isEmpty() || !url.password().isEmpty()) return null;
        return url.fragment() == null ? url : url.newBuilder().fragment(null).build();
    }

    static String origin(String url) {
        HttpUrl parsed = https(url);
        return parsed == null ? CINEJOY_ORIGIN
                : parsed.newBuilder().encodedPath("/").query(null).build().toString();
    }

    static String serverMessage(int code) {
        if (code == 401) return "The provider requires sign-in (HTTP 401).";
        if (code == 403) return "The provider refused this request (HTTP 403). The link may have expired or need a browser session.";
        if (code == 429) return "The provider is limiting requests (HTTP 429). Wait before trying again.";
        return "The provider returned HTTP " + code + ".";
    }

    @Override public void close() {
        client.dispatcher().cancelAll();
        client.connectionPool().evictAll();
    }
}
