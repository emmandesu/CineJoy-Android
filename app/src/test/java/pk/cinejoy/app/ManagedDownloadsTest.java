package pk.cinejoy.app;

import android.app.DownloadManager;
import android.content.Context;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import okhttp3.MediaType;
import okhttp3.OkHttpClient;
import okhttp3.Protocol;
import okhttp3.Request;
import okhttp3.Response;
import okhttp3.ResponseBody;
import okio.Buffer;
import okio.BufferedSource;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28)
public final class ManagedDownloadsTest {
    @Test public void reconnectKeepsThePartialAndAppendsOnlyAVerifiedRange() throws Exception {
        Context app = RuntimeEnvironment.getApplication();
        ManagedDownloads downloads = ManagedDownloads.get(app);
        ManagedDownloads.Job job = downloads.enqueue("https://files.example/movie.mp4", "Sample.mp4",
                "CineJoy test", "video/mp4", "https://cinejoy.pk/", null);
        assertSame(job, downloads.claim());
        downloads.transfer(job, new OkHttpClient.Builder().addInterceptor(chain ->
                response(chain.request(), 200, "01234", 10).build()).build());
        assertEquals(5, job.bytes);
        assertEquals(DownloadManager.STATUS_PENDING, job.state);

        downloads.pause(job.id);
        assertEquals(DownloadManager.STATUS_PAUSED, job.state);
        assertTrue(downloads.resume(job.id, false));
        assertSame(job, downloads.claim());
        downloads.transfer(job, new OkHttpClient.Builder().addInterceptor(chain -> {
            assertEquals("bytes=5-", chain.request().header("Range"));
            assertEquals("\"same-file\"", chain.request().header("If-Range"));
            return response(chain.request(), 200, "0123456789", 10).build();
        }).build());
        assertEquals(DownloadManager.ERROR_CANNOT_RESUME, job.reason);
        assertEquals("01234", contents(app, job));

        assertTrue(downloads.resume(job.id, false));
        assertSame(job, downloads.claim());
        downloads.transfer(job, new OkHttpClient.Builder().addInterceptor(chain ->
                response(chain.request(), 206, "56789", 5).header("Content-Range", "bytes 5-9/10").build()).build());
        assertEquals(DownloadManager.STATUS_SUCCESSFUL, job.state);
        assertEquals("0123456789", contents(app, job));
    }

    private static Response.Builder response(Request request, int code, String data, long size) {
        return new Response.Builder().request(request).protocol(Protocol.HTTP_1_1).code(code)
                .message("Fixture").header("ETag", "\"same-file\"").body(new ResponseBody() {
                    private final Buffer bytes = new Buffer().writeUtf8(data);
                    @Override public MediaType contentType() { return MediaType.get("video/mp4"); }
                    @Override public long contentLength() { return size; }
                    @Override public BufferedSource source() { return bytes; }
                });
    }

    private static String contents(Context app, ManagedDownloads.Job job) throws Exception {
        try (InputStream in = app.getContentResolver().openInputStream(job.uri)) {
            byte[] data = new byte[10];
            int length = in.read(data);
            return new String(data, 0, length, StandardCharsets.UTF_8);
        }
    }
}
