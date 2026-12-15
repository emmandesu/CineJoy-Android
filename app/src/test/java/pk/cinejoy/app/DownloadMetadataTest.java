package pk.cinejoy.app;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;

import org.json.JSONObject;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28)
public final class DownloadMetadataTest {
    @Test public void classifyActualVideoDimensionsIncludingCroppedAndRotatedVideo() {
        assertEquals("UHD", DownloadLibrary.videoQuality(1920, 1080));
        assertEquals("UHD", DownloadLibrary.videoQuality(800, 1920));
        assertEquals("UHD", DownloadLibrary.videoQuality(3840, 2160));
        assertEquals("HD", DownloadLibrary.videoQuality(1280, 720));
        assertEquals("HD", DownloadLibrary.videoQuality(1280, 536));
        assertEquals("SD", DownloadLibrary.videoQuality(854, 480));
        assertEquals("", DownloadLibrary.videoQuality(0, 0));
    }

    @Test public void storageNeverCountsMoreCineJoyBytesThanTheVolumeUses() {
        DownloadLibrary.Storage storage = new DownloadLibrary.Storage(100, 80, 30);
        assertEquals(100, storage.total);
        assertEquals(80, storage.free);
        assertEquals(20, storage.cineJoy);
    }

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

    @Test public void oldHeroArtworkCanRecoverAPortraitFromTheMatchingCatalogPage() throws Exception {
        DownloadMetadata movie = DownloadMetadata.read(new JSONObject()
                .put("path", "/watch/movie/496243-parasite").put("title", "Parasite")
                .put("poster", "/hero.jpg").put("backdrop", "https://example.com/art.jpg"));
        assertEquals("/movie/496243", movie.catalogPath());
        assertEquals("", movie.backdrop);
        String head = "<meta property=\"og:image\" content=\"https://media.themoviedb.org/t/p/w500/poster.jpg\">"
                + "<meta property=\"og:image\" content=\"https://media.themoviedb.org/t/p/w780/hero.jpg\">";
        assertEquals("/poster.jpg", DownloadArtwork.posterFromPage(head));
        assertEquals("", DownloadArtwork.posterFromPage(head.replace("media.themoviedb.org", "example.com")));
    }

    @Test public void aTrustedMovieSelectionCanBeEnrichedOnlyFromItsOwnPage() throws Exception {
        JSONObject selection = new JSONObject().put("path", "/movie/694-the-shining").put("title", "The Shining");
        DownloadMetadata selected = DownloadMetadata.fromTrustedPage(selection);
        JSONObject details = new JSONObject(selection.toString()).put("title", "The Shining (1980)")
                .put("durationMinutes", 144).put("summary", "A family stays at the Overlook Hotel.")
                .put("poster", "/shining.jpg");
        DownloadMetadata merged = DownloadMetadata.enrich(selected, DownloadMetadata.fromTrustedPage(details));
        assertEquals("The Shining", merged.title);
        assertEquals("A family stays at the Overlook Hotel.", merged.summary);
        assertEquals("/shining.jpg", merged.poster);
        assertEquals(8_640_000, merged.durationMs);
        assertEquals("https://cinejoy.pk/movie/694-the-shining", merged.pageUrl());
        assertSame(selected, DownloadMetadata.enrich(selected,
                DownloadMetadata.fromTrustedPage(details.put("path", "/movie/999"))));
        assertNull(DownloadMetadata.fromTrustedPage(details.put("path", "//another.example/movie/694")));
    }
}
