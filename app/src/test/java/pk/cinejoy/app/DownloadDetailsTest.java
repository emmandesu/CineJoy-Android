package pk.cinejoy.app;

import android.app.Activity;
import android.app.DownloadManager;
import android.graphics.Bitmap;
import android.graphics.Rect;
import android.net.Uri;
import android.view.Gravity;
import android.view.View;
import java.util.concurrent.atomic.AtomicInteger;
import okhttp3.MediaType;
import okhttp3.OkHttpClient;
import okhttp3.Protocol;
import okhttp3.Response;
import okhttp3.ResponseBody;
import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28, qualifiers = "w360dp-h780dp-xhdpi")
public final class DownloadDetailsTest {
    private static final String PAGE = "<script type=\"application/ld+json\">"
            + "{\"@type\":\"Movie\",\"url\":\"https://www.themoviedb.org/movie/496243\","
            + "\"genre\":[\"Comedy\",\"Thriller\",\"Drama\"],\"datePublished\":\"2019-05-30\","
            + "\"duration\":\"PT2H13M\",\"description\":\"A catalog synopsis.\"}</script>";

    private DownloadMetadata legacy() throws Exception {
        return DownloadMetadata.read(new JSONObject().put("title","Parasite")
                .put("path","/movie/496243-parasite").put("summary","Original saved synopsis."));
    }

    @Test public void legacyRecordKeepsItsSynopsisAndCachesOnlyMatchingCatalogFields() throws Exception {
        Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
        AtomicInteger requests = new AtomicInteger();
        OkHttpClient client = new OkHttpClient.Builder().addInterceptor(chain -> {
            requests.incrementAndGet();
            assertEquals("https://www.themoviedb.org/movie/496243", chain.request().url().toString());
            return new Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1)
                    .code(200).message("OK").body(ResponseBody.create(MediaType.parse("text/html"), PAGE)).build();
        }).build();
        DownloadCatalog catalog = new DownloadCatalog(activity, client);
        DownloadMetadata old = legacy();
        assertTrue(DownloadCatalog.missing(old));
        DownloadMetadata movie = catalog.refresh(old);
        assertEquals("Original saved synopsis.", movie.summary);
        assertEquals(7980000L, movie.durationMs);
        assertEquals("2019", movie.year);
        assertEquals("Comedy  •  Thriller  •  Drama", movie.genres);
        assertEquals("", old.year);
        assertEquals(movie.json(), new DownloadCatalog(activity, client).cached(old).json());
        assertFalse(DownloadCatalog.missing(movie));
        assertEquals(1, requests.get());
        assertNull(DownloadCatalog.extract("/movie/999", PAGE));
        assertNull(DownloadCatalog.extract("/tv/496243", PAGE));
        assertNull(DownloadCatalog.extract("/movie/496243", PAGE.replace("www.themoviedb.org","example.org")));
    }

    @Test public void oldOversizedArtworkCannotPushResumeOrSynopsisOffScreen() throws Exception {
        Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
        Bitmap backdrop = Bitmap.createBitmap(780, 440, Bitmap.Config.ARGB_8888);
        backdrop.setDensity(72);
        DownloadLibrary.Entry file = new DownloadLibrary.Entry(77, Uri.parse("content://test/movie.mkv"),
                "Parasite.mkv", "video/x-matroska", DownloadManager.STATUS_SUCCESSFUL, 0, 1000, 1000, 7980000,
                legacy(), null, backdrop, DownloadMedia.MKV, null, 3840, 2160);
        AtomicInteger plays = new AtomicInteger();
        DownloadDetails sheet = new DownloadDetails(activity, file, 240000, plays::incrementAndGet, ()->{}, ()->{}, ()->{});
        assertEquals(Gravity.BOTTOM, sheet.dialog.getWindow().getAttributes().gravity & Gravity.VERTICAL_GRAVITY_MASK);
        assertEquals(R.style.CineJoyDetailsMotion, sheet.dialog.getWindow().getAttributes().windowAnimations);
        assertEquals(View.GONE, sheet.genres.getVisibility());
        assertTrue(sheet.facts.getText().toString().contains("2h 13m"));
        assertEquals("Original saved synopsis.", sheet.summary.getText().toString());
        sheet.update(DownloadMetadata.read(new JSONObject(legacy().json()).put("year", "2019")
                .put("genres", new JSONArray().put("Comedy").put("Drama"))));
        assertTrue(sheet.facts.getText().toString().contains("2019"));
        assertEquals(View.VISIBLE, sheet.genres.getVisibility());
        for (int height : new int[]{1490, 1060, 660}) {
            sheet.scroll.measure(View.MeasureSpec.makeMeasureSpec(720, View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.AT_MOST));
            sheet.scroll.layout(0, 0, sheet.scroll.getMeasuredWidth(), sheet.scroll.getMeasuredHeight());
            assertTrue(sheet.hero.getHeight() <= height / 2);
            Rect bounds = new Rect();
            sheet.actions.getDrawingRect(bounds);
            sheet.scroll.offsetDescendantRectToMyCoords(sheet.actions, bounds);
            assertTrue(bounds.bottom <= sheet.scroll.getHeight());
            if (height >= 1060) {
                sheet.summary.getDrawingRect(bounds);
                sheet.scroll.offsetDescendantRectToMyCoords(sheet.summary, bounds);
                assertTrue(bounds.bottom <= sheet.scroll.getHeight());
            }
        }
        sheet.actions.getChildAt(0).performClick();
        assertEquals(1, plays.get());
    }

    @Test public void playWithoutArtworkOrRuntimeHidesUnavailableFields() {
        Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
        DownloadLibrary.Entry file = new DownloadLibrary.Entry(12, Uri.parse("content://test/a.mp4"),
                "Local video.mp4", "video/mp4", DownloadManager.STATUS_SUCCESSFUL, 0, 24, 24, -1, null, null);
        DownloadDetails sheet = new DownloadDetails(activity, file, 0, ()->{}, ()->{}, ()->{}, ()->{});
        assertEquals(View.GONE, sheet.summary.getVisibility());
        assertEquals(View.GONE, sheet.facts.getVisibility());
        assertEquals(View.GONE, sheet.genres.getVisibility());
        assertEquals(3, sheet.actions.getChildCount());
        assertEquals("Play in Internal Player", sheet.actions.getChildAt(0).getContentDescription());
    }
}
