package pk.cinejoy.app;

import static org.junit.Assert.*;

import java.time.Instant;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import okhttp3.MediaType;
import okhttp3.OkHttpClient;
import okhttp3.Protocol;
import okhttp3.Response;
import okhttp3.ResponseBody;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28)
public final class DownloadRateLimitTest {
    @Test public void retryAfterAcceptsBothDelayAndHttpDate() {
        long now = Instant.parse("2026-12-07T01:51:00Z").toEpochMilli();
        assertEquals(now + 45_000, DownloadRateLimit.deadline("45", now));
        assertEquals(now + 45_000, DownloadRateLimit.deadline("Mon, 07 Dec 2026 01:51:45 GMT", now));
        assertEquals(now + 120_000, DownloadRateLimit.deadline(null, now));
        assertEquals(now + 120_000, DownloadRateLimit.deadline("invalid", now));
    }

    @Test public void cloudflareErrorPageAlsoPausesThatProvider() throws Exception {
        AtomicLong now = new AtomicLong(10_000);
        DownloadRateLimit limits = new DownloadRateLimit(RuntimeEnvironment.getApplication(), now::get);
        OkHttpClient client = new OkHttpClient.Builder().addInterceptor(chain ->
                new Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1)
                        .code(403).message("Forbidden").header("CF-Ray", "fixture")
                        .header("Content-Type", "text/html")
                        .body(ResponseBody.create(MediaType.parse("text/html"),
                                "<h1>Error <span>1015</span></h1><p>You are being rate limited</p>"))
                        .build()).build();
        try (DownloadProbe probe = new DownloadProbe(client, limits)) {
            DownloadRateLimit.Waiting blocked = assertThrows(DownloadRateLimit.Waiting.class, () ->
                    probe.resolve("https://provider.example/download", null, null, (code, hop, url) -> {}));
            assertEquals(now.get() + 120_000, blocked.until);
        }
    }

    @Test public void blockedRedirectTargetIsSkippedUntilCooldownExpires() throws Exception {
        AtomicLong now = new AtomicLong(10_000);
        DownloadRateLimit limits = new DownloadRateLimit(RuntimeEnvironment.getApplication(), now::get);
        AtomicInteger providerCalls = new AtomicInteger();
        OkHttpClient client = new OkHttpClient.Builder().addInterceptor(chain -> {
            String host = chain.request().url().host();
            Response.Builder response = new Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1)
                    .message("Fixture").body(ResponseBody.create(null, new byte[0]));
            if (host.equals("links.example")) {
                return response.code(302).header("Location", "https://provider.example/file").build();
            }
            if (host.equals("provider.example") && providerCalls.incrementAndGet() == 1) {
                return response.code(429).header("Retry-After", "45").build();
            }
            return response.code(200).build();
        }).build();

        try (DownloadProbe probe = new DownloadProbe(client, limits)) {
            assertThrows(DownloadRateLimit.Waiting.class, () ->
                    probe.resolve("https://links.example/movie", null, null, (code, hop, url) -> {}));
            DownloadRateLimit reopened = new DownloadRateLimit(RuntimeEnvironment.getApplication(), now::get);
            assertEquals(55_000, reopened.until("https://provider.example/another-file"));
            assertEquals(0, reopened.until("https://links.example/movie"));

            assertThrows(DownloadRateLimit.Waiting.class, () ->
                    probe.resolve("https://links.example/movie", null, null, (code, hop, url) -> {}));
            assertEquals(1, providerCalls.get());
            assertEquals(200, probe.resolve("https://another.example/file", null, null, (code, hop, url) -> {}).code);
            now.set(55_000);
            assertEquals(200, probe.resolve("https://links.example/movie", null, null, (code, hop, url) -> {}).code);
            assertEquals(2, providerCalls.get());
        }
    }
}
