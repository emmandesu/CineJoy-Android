package pk.cinejoy.app;

import static org.junit.Assert.*;

import java.net.ProtocolException;
import java.net.UnknownHostException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.Response;
import okhttp3.Protocol;
import org.junit.Test;

public final class DownloadProbeTest {
    @Test public void followsRelativeAndCrossHostRedirectsWithAPlainGet() throws Exception {
        List<String> hosts = new ArrayList<>();
        List<Integer> hops = new ArrayList<>();
        OkHttpClient client = new OkHttpClient.Builder().addInterceptor(chain -> {
            Request request = chain.request();
            hosts.add(request.url().host());
            assertEquals("GET", request.method());
            assertNull(request.header("Range"));
            assertNull(request.header("Cookie"));
            assertNull(request.header("Authorization"));
            assertEquals("https://cinejoy.pk/", request.header("Referer"));
            int hop = hosts.size() - 1;
            if (hop < 8) return response(request, 307).header("Location", "/step-" + (hop + 1)).build();
            if (hop == 8) return response(request, 302)
                    .header("Location", "https://files.example.org/movie.mp4?k=a%2Bb#ignored").build();
            assertEquals("k=a%2Bb", request.url().encodedQuery());
            assertNull(request.url().fragment());
            return response(request, 200).header("Content-Type", "video/mp4")
                    .header("Content-Length", "5000000000").build();
        }).build();
        try (DownloadProbe probe = new DownloadProbe(client)) {
            DownloadProbe.Result result = probe.resolve("https://provider.example.org/start", "CineJoy test",
                    "https://cinejoy.pk/watch/sample?private=ignored", (code, hop, url) -> hops.add(hop));
            assertEquals(10, hops.size());
            assertEquals("files.example.org", hosts.get(9));
            assertEquals("video/mp4", result.mime);
            assertEquals(5_000_000_000L, result.size);
        }
    }

    @Test public void stopsAtHttp403And429EvenWhenALocationIsPresent() throws Exception {
        for (int status : Arrays.asList(403, 429)) {
            List<String> requests = new ArrayList<>();
            OkHttpClient client = new OkHttpClient.Builder().addInterceptor(chain -> {
                requests.add(chain.request().url().toString());
                return response(chain.request(), status).header("Location", "https://other.example.org/").build();
            }).build();
            try (DownloadProbe probe = new DownloadProbe(client)) {
                assertEquals(status, probe.resolve("https://provider.example.org/file", null, null,
                        (code, hop, url) -> {}).code);
                assertEquals(1, requests.size());
            }
        }
    }

    @Test public void rejectsRedirectLoopsAndInsecureLocations() throws Exception {
        for (String location : Arrays.asList("/#fragment", "http://provider.example.org/file", "https://user@provider.example.org/file")) {
            OkHttpClient client = new OkHttpClient.Builder().addInterceptor(chain ->
                    response(chain.request(), 302).header("Location", location).build()).build();
            try (DownloadProbe probe = new DownloadProbe(client)) {
                assertThrows(ProtocolException.class, () ->
                        probe.resolve("https://provider.example.org/", null, null, (code, hop, url) -> {}));
            }
        }
    }

    @Test public void resolvesWithTheSuppliedDns() throws Exception {
        List<String> lookups = new ArrayList<>();
        try (DownloadProbe probe = new DownloadProbe(host -> {
            lookups.add(host);
            throw new UnknownHostException("test resolver rejected the name");
        })) {
            assertThrows(UnknownHostException.class, () ->
                    probe.resolve("https://provider.example.org/file", null, null, (code, hop, url) -> {}));
            assertEquals(Arrays.asList("provider.example.org"), lookups);
        }
    }

    private static Response.Builder response(Request request, int code) {
        return new Response.Builder().request(request).protocol(Protocol.HTTP_1_1).code(code)
                .message("Test").body(okhttp3.ResponseBody.create(null, new byte[0]));
    }
}
