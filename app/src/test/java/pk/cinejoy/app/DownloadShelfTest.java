package pk.cinejoy.app;

import android.app.DownloadManager;
import android.net.Uri;
import java.util.Arrays;
import java.util.List;
import org.json.JSONObject;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28)
public class DownloadShelfTest {
    private DownloadLibrary.Entry file(int id, String title, long size, DownloadMetadata movie) {
        return new DownloadLibrary.Entry(-id, Uri.parse("content://files/" + id), title + ".mkv",
                "video/x-matroska", DownloadManager.STATUS_SUCCESSFUL, 0, size, size, id * 1000, movie, null);
    }

    @Test public void separatesMoviesAndOrdersSeasonsNumerically() {
        List<DownloadLibrary.Entry> entries = Arrays.asList(file(5,"Signal.S02E10",7,null),
                file(3,"Signal 2x4",4,null), file(1,"Signal - Season 1 Episode 3",3,null),
                file(4,"Parasite 1920x1080",10,null),file(2,"Parasite 1920x1080",10,null));
        List<DownloadShelf.Group> groups = DownloadShelf.build(entries, "", DownloadShelf.Sort.RECENT);
        assertEquals(3, groups.size());
        assertEquals("Signal", groups.get(0).title());
        assertEquals("2 seasons · 3 episodes", groups.get(0).summary());
        assertEquals("S01E03", groups.get(0).parts.get(0).code);
        assertEquals("S02E04", groups.get(0).parts.get(1).code);
        assertEquals(14, groups.get(0).bytes);
        assertEquals(2, DownloadShelf.build(entries, "SIGNAL season 2", DownloadShelf.Sort.SIZE).get(0).parts.size());
        assertEquals(-3, DownloadShelf.build(entries, "s02e04", DownloadShelf.Sort.NAME).get(0).representative().id);
        assertTrue(DownloadShelf.build(entries, "not present", DownloadShelf.Sort.NAME).isEmpty());
    }

    @Test public void preservesEpisodeNumbersAndRespectsCatalogIds() throws Exception {
        DownloadMetadata first = DownloadMetadata.read(new JSONObject().put("title","Signal").put("path","/tv/100")
                .put("episode","S2E10"));
        DownloadMetadata other = DownloadMetadata.read(new JSONObject().put("title","Signal").put("path","/tv/101"));
        assertEquals("S02E10", new DownloadShelf.Part(file(5, "generic", 20, first)).code);
        assertEquals("Signal S02E10.mkv", first.filename("https://example.org/f.mkv","","","video/x-matroska"));
        assertEquals("Signal S02E04.mkv", first.filename("https://example.org/f.mkv","Signal.S02E04.mkv","","video/x-matroska"));
        List<DownloadLibrary.Entry> entries = Arrays.asList(file(1,"Signal S02E01",20,first),
                file(2,"Signal S02E02",20,other));
        assertEquals(2, DownloadShelf.build(entries, "", DownloadShelf.Sort.RECENT).size());
    }

    @Test public void sortChoicesApplyToWholeGroupsAndPersist() {
        List<DownloadLibrary.Entry> files = Arrays.asList(file(4,"Beta",10,null),
                file(1,"Alpha",11,null),file(2,"Gamma S01E01",7,null),file(3,"Gamma S01E02",7,null));
        assertEquals("Gamma", DownloadShelf.build(files,"", DownloadShelf.Sort.SIZE).get(0).title());
        assertEquals("Gamma", DownloadShelf.build(files,"", DownloadShelf.Sort.DURATION).get(0).title());
        assertTrue(DownloadShelf.build(files,"", DownloadShelf.Sort.NAME).get(0).title().startsWith("Alpha"));
        assertTrue(DownloadShelf.build(files,"", DownloadShelf.Sort.RECENT).get(0).title().startsWith("Beta"));
        DownloadLibrary lib = new DownloadLibrary(org.robolectric.RuntimeEnvironment.getApplication(), null);
        lib.sort(DownloadShelf.Sort.SIZE);
        assertEquals(DownloadShelf.Sort.SIZE, lib.sort());
    }

    @org.robolectric.annotation.GraphicsMode(org.robolectric.annotation.GraphicsMode.Mode.NATIVE)
    @Test public void cardsDecodeOnlyTheirOwnArtworkAndRecoverAfterMemoryPressure() throws Exception {
        android.content.Context app = org.robolectric.RuntimeEnvironment.getApplication();
        DownloadLibrary library = new DownloadLibrary(app, null);
        DownloadMetadata movie = DownloadMetadata.read(new JSONObject().put("title", "Example")
                .put("poster", "/poster.jpg").put("backdrop", "/scene.jpg"));
        app.getSharedPreferences("downloads", 0).edit().putString("movie-70", movie.json()).apply();
        DownloadLibrary.Entry entry = file(-70, "Example", 600, movie);
        android.graphics.Bitmap poster = android.graphics.Bitmap.createBitmap(500, 750, android.graphics.Bitmap.Config.ARGB_8888);
        android.graphics.Bitmap scene = android.graphics.Bitmap.createBitmap(780, 440, android.graphics.Bitmap.Config.ARGB_8888);
        assertTrue(library.saveArtwork(70, movie, poster, false));
        assertTrue(library.saveArtwork(70, movie, scene, true));
        library.trimArtwork();
        DownloadLibrary.Entry grid = library.cardArtwork(entry, true);
        DownloadLibrary.Entry list = library.cardArtwork(entry, false);
        assertNotNull(grid.cover);
        assertNull(grid.backdrop);
        assertNotNull(list.backdrop);
        assertNull(list.cover);
        assertFalse(DownloadArtwork.needsRefresh(grid, true));
        assertFalse(DownloadArtwork.needsRefresh(list, false));
        assertSame(grid.cover, library.withArtwork(entry).cover);
        assertSame(list.backdrop, library.withArtwork(entry).backdrop);
    }
}
