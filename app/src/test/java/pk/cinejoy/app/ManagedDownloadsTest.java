package pk.cinejoy.app;

import android.app.DownloadManager;
import android.content.Context;
import android.graphics.Bitmap;
import androidx.core.content.FileProvider;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.util.Arrays;
import java.util.Map;
import okhttp3.MediaType;
import okhttp3.OkHttpClient;
import okhttp3.Protocol;
import okhttp3.Request;
import okhttp3.Response;
import okhttp3.ResponseBody;
import okio.Buffer;
import okio.BufferedSource;
import org.junit.Test;
import org.junit.Before;
import org.json.JSONObject;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.util.ReflectionHelpers;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28)
public final class ManagedDownloadsTest {
    @Before public void resetStorageForEachSandbox() {
        // Robolectric gives each test a different external-files directory.
        Map<?, ?> providerPaths = ReflectionHelpers.getStaticField(FileProvider.class, "sCache");
        providerPaths.clear();
        ReflectionHelpers.setStaticField(ManagedDownloads.class, "instance", null);
    }

    @Test public void resumedGenericDownloadKeepsItsBytesAndOpensAsDetectedMedia() throws Exception {
        Context app = RuntimeEnvironment.getApplication();
        ManagedDownloads downloads = ManagedDownloads.get(app);
        byte[] movie = okio.ByteString.decodeHex(DownloadMediaTest.MATROSKA).toByteArray();
        byte[] partial = Arrays.copyOf(movie, 5);
        ManagedDownloads.Job job = downloads.enqueue("https://files.example/movie", "The.bin",
                "CineJoy test", "application/octet-stream", "https://cinejoy.pk/", null);
        assertSame(job, downloads.claim());
        downloads.transfer(job, new OkHttpClient.Builder().addInterceptor(chain ->
                response(chain.request(), 200, partial, movie.length).build()).build());
        assertEquals(partial.length, job.bytes);
        assertEquals(DownloadManager.STATUS_PENDING, job.state);

        downloads.pause(job.id);
        assertEquals(DownloadManager.STATUS_PAUSED, job.state);
        assertFalse(downloads.deleteCompleted(job.id));
        assertArrayEquals(partial, contents(app, job));
        assertTrue(downloads.resume(job.id, false));
        assertSame(job, downloads.claim());
        downloads.transfer(job, new OkHttpClient.Builder().addInterceptor(chain -> {
            assertEquals("bytes=5-", chain.request().header("Range"));
            assertEquals("\"same-file\"", chain.request().header("If-Range"));
            return response(chain.request(), 200, movie, movie.length).build();
        }).build());
        assertEquals(DownloadManager.ERROR_CANNOT_RESUME, job.reason);
        assertArrayEquals(partial, contents(app, job));

        assertTrue(downloads.resume(job.id, false));
        assertSame(job, downloads.claim());
        byte[] remainder = Arrays.copyOfRange(movie, partial.length, movie.length);
        downloads.transfer(job, new OkHttpClient.Builder().addInterceptor(chain ->
                response(chain.request(), 206, remainder, remainder.length)
                        .header("Content-Range", "bytes 5-" + (movie.length - 1) + "/" + movie.length).build()).build());
        assertEquals(DownloadManager.STATUS_SUCCESSFUL, job.state);
        assertArrayEquals(movie, contents(app, job));
        assertEquals("The.mkv", job.name);
        assertEquals("video/x-matroska", job.mime);

        DownloadLibrary library = new DownloadLibrary(app, (DownloadManager) app.getSystemService(Context.DOWNLOAD_SERVICE));
        DownloadLibrary.Entry file = library.selectedFile(job.uri);
        assertNotNull(file);
        assertTrue(file.playable());
        assertEquals(DownloadMedia.MKV, file.media);
        assertEquals("The.mkv", file.title);

        DownloadMetadata details = DownloadMetadata.fromTrustedPage(new JSONObject()
                .put("path", "/movie/694-the-shining").put("title", "The Shining").put("durationMinutes", 144)
                .put("summary", "A family stays at the Overlook Hotel.").put("poster", "/shining.jpg"));
        assertTrue(library.attachMovie(library.entries().get(0), details));
        assertEquals("The Shining.mkv", job.name);
        assertArrayEquals(movie, contents(app, job));
        Bitmap poster = Bitmap.createBitmap(2, 2, Bitmap.Config.ARGB_8888);
        DownloadMetadata previous = DownloadMetadata.read(new JSONObject(details.json()).put("poster", "/different.jpg"));
        assertFalse(library.saveArtwork(job.id, previous, poster, false));
        assertTrue(library.saveArtwork(job.id, details, poster, false));
        DownloadLibrary.Entry updated = library.entries().get(0);
        assertEquals("The Shining", updated.title);
        assertEquals(details.summary, updated.movie.summary);
        assertEquals(details.durationMs, updated.durationMs);
        assertNotNull(library.withArtwork(updated).cover);
        assertTrue(updated.playable());

        android.net.Uri savedUri = job.uri;
        PlaybackProgress history = new PlaybackProgress(app);
        history.save(updated.id, savedUri, 17_000, 90_000, false);
        assertFalse(library.removeSaved(updated, false));
        assertEquals(17_000, history.position(updated.id, savedUri));
        assertArrayEquals(movie, contents(app, job));
        assertTrue(library.removeSaved(updated, true));
        assertEquals(0, history.position(updated.id, savedUri));
        assertEquals(0, history.duration(updated.id, savedUri, 0));
        assertTrue(library.entries().isEmpty());
        assertThrows(java.io.FileNotFoundException.class,
                () -> app.getContentResolver().openInputStream(savedUri));
        assertFalse(library.removeSaved(updated, true));
    }

    @Test public void rateLimitPausesPartialAndQueuedTransfersForOnlyThatProvider() throws Exception {
        Context app = RuntimeEnvironment.getApplication();
        ManagedDownloads downloads = ManagedDownloads.get(app);
        byte[] partial = {1, 2, 3};
        ManagedDownloads.Job inProgress = downloads.enqueue("https://limited.example/movie", "movie.mp4",
                "", "video/mp4", "https://cinejoy.pk/", null);
        assertSame(inProgress, downloads.claim());
        downloads.transfer(inProgress, new OkHttpClient.Builder().addInterceptor(chain ->
                response(chain.request(), 200, partial, 10).build()).build());
        downloads.pause(inProgress.id);
        assertTrue(downloads.resume(inProgress.id, false));
        assertSame(inProgress, downloads.claim());
        downloads.transfer(inProgress, new OkHttpClient.Builder().addInterceptor(chain -> {
            assertEquals("bytes=3-", chain.request().header("Range"));
            return response(chain.request(), 429, new byte[0], 0).header("Retry-After", "120").build();
        }).build());
        assertEquals(DownloadManager.STATUS_PAUSED, inProgress.state);
        assertEquals(ManagedDownloads.PROVIDER_WAIT, inProgress.reason);
        assertTrue(downloads.cooldown(inProgress.id) > System.currentTimeMillis());
        assertFalse(downloads.resume(inProgress.id, false));
        assertArrayEquals(partial, contents(app, inProgress));

        ManagedDownloads.Job queued = downloads.enqueue("https://limited.example/another", "another.mp4",
                "", "video/mp4", "https://cinejoy.pk/", null);
        ManagedDownloads.Job unrelated = downloads.enqueue("https://other.example/video", "video.mp4",
                "", "video/mp4", "https://cinejoy.pk/", null);
        assertSame(unrelated, downloads.claim());
        assertEquals(DownloadManager.STATUS_PAUSED, queued.state);
        assertEquals(ManagedDownloads.PROVIDER_WAIT, queued.reason);
        downloads.transfer(unrelated, new OkHttpClient.Builder().addInterceptor(chain ->
                response(chain.request(), 410, new byte[0], 0).build()).build());
        downloads.cancel(unrelated.id);
        downloads.cancel(queued.id);
        downloads.cancel(inProgress.id);
    }

    private static Response.Builder response(Request request, int code, byte[] data, long size) {
        return new Response.Builder().request(request).protocol(Protocol.HTTP_1_1).code(code)
                .message("Fixture").header("ETag", "\"same-file\"").body(new ResponseBody() {
                    private final Buffer bytes = new Buffer().write(data);
                    @Override public MediaType contentType() { return MediaType.get("application/octet-stream"); }
                    @Override public long contentLength() { return size; }
                    @Override public BufferedSource source() { return bytes; }
                });
    }

    private static byte[] contents(Context app, ManagedDownloads.Job job) throws Exception {
        try (InputStream in = app.getContentResolver().openInputStream(job.uri);
             ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            byte[] buffer = new byte[32];
            for (int count; (count = in.read(buffer)) != -1; ) out.write(buffer, 0, count);
            return out.toByteArray();
        }
    }
}
