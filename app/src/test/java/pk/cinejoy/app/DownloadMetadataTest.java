package pk.cinejoy.app;

import static org.junit.Assert.assertEquals;

import org.json.JSONObject;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28)
public final class DownloadMetadataTest {
    @Test public void movieTitleSurvivesGenericFilenameAndKeepsKnownExtension() throws Exception {
        DownloadMetadata movie = DownloadMetadata.read(new JSONObject()
                .put("title", "The Shining").put("durationMinutes", 144)
                .put("summary", "A family stays at the Overlook Hotel during winter.")
                .put("poster", "/movie-cover.jpg"));
        String url = "https://provider.example/download?id=42";
        assertEquals("The Shining", movie.filename(url, "", "attachment; filename=The.bin", "application/octet-stream"));
        assertEquals("The Shining.mkv", movie.filename(url, "", "attachment; filename=The.bin", "video/x-matroska"));
        assertEquals("The Shining.mp4", movie.filename(url, "", "attachment; filename=movie.mp4", "video/mp4"));
        DownloadMetadata saved = DownloadMetadata.read(new JSONObject(movie.json()));
        assertEquals("The Shining", saved.title);
        assertEquals(8_640_000, saved.durationMs);
        assertEquals(movie.summary, saved.summary);
        assertEquals("/movie-cover.jpg", saved.poster);
    }

    @Test public void filenamesAndCoverPathsStayWithinTheirDirectories() throws Exception {
        DownloadMetadata movie = DownloadMetadata.read(new JSONObject()
                .put("title", "../../A: Movie?").put("poster", "/../../cover.jpg"));
        assertEquals("A Movie", movie.filename("https://provider.example/download", "", null, "application/octet-stream"));
        assertEquals("", movie.poster);
    }
}
