package pk.cinejoy.app;

import android.content.Context;
import android.content.Intent;
import android.content.pm.ActivityInfo;
import android.net.Uri;
import android.view.View;
import android.view.ViewGroup;
import android.widget.VideoView;
import java.util.ArrayList;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28)
public final class DownloadedPlayerTest {
    @Test public void playbackPositionSurvivesRenameAndClearsOnCompletion() {
        Context app = RuntimeEnvironment.getApplication();
        Uri original = Uri.parse("content://test/downloads/old.mkv");
        Uri renamed = Uri.parse("content://test/downloads/new.mkv");
        PlaybackProgress history = new PlaybackProgress(app);
        history.save(-9, original, 42_500, false);
        history.save(0, original, 12_000, false);

        PlaybackProgress reopened = new PlaybackProgress(app);
        assertEquals(42_500, reopened.position(-9, renamed));
        assertEquals(12_000, reopened.position(0, original));
        assertEquals(0, reopened.position(0, renamed));
        reopened.save(-9, renamed, 99_000, true);
        assertEquals(0, history.position(-9, original));
    }

    @Test public void fullscreenToggleKeepsTheSamePlayerAndBackRestoresOrientation() {
        Context app = RuntimeEnvironment.getApplication();
        Intent intent = new Intent(app, DownloadedPlayerActivity.class)
                .setData(Uri.parse("content://test/downloads/video.mkv")).putExtra("title", "Local test");
        try (ActivityController<DownloadedPlayerActivity> controller =
                     Robolectric.buildActivity(DownloadedPlayerActivity.class, intent).create()) {
            DownloadedPlayerActivity activity = controller.get();
            View root = activity.findViewById(android.R.id.content);
            VideoView video = videoView(root);
            assertNotNull(video);
            int initialOrientation = activity.getRequestedOrientation();
            View fullscreen = button(root, "Fullscreen");
            assertTrue(fullscreen.performClick());
            assertEquals(ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE, activity.getRequestedOrientation());
            assertSame(video, videoView(root));
            assertSame(fullscreen, button(root, "Exit fullscreen"));
            activity.onBackPressed();
            assertEquals(initialOrientation, activity.getRequestedOrientation());
            assertSame(fullscreen, button(root, "Fullscreen"));
            assertFalse(activity.isFinishing());
        }
    }

    private static VideoView videoView(View root) {
        if (root instanceof VideoView) return (VideoView) root;
        if (root instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) root;
            for (int i = 0; i < group.getChildCount(); i++) {
                VideoView match = videoView(group.getChildAt(i));
                if (match != null) return match;
            }
        }
        return null;
    }

    private static View button(View root, String caption) {
        ArrayList<View> results = new ArrayList<>();
        root.findViewsWithText(results, caption, View.FIND_VIEWS_WITH_CONTENT_DESCRIPTION);
        assertEquals(1, results.size());
        return results.get(0);
    }
}
