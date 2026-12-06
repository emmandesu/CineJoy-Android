package pk.cinejoy.app;

import android.app.Activity;
import android.app.Dialog;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ActivityInfo;
import android.media.MediaPlayer;
import android.net.Uri;
import android.os.Bundle;
import android.os.Looper;
import android.os.SystemClock;
import android.provider.Settings;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.VideoView;
import android.widget.SeekBar;
import android.widget.TextView;
import android.view.accessibility.AccessibilityNodeInfo;
import java.time.Duration;
import java.util.ArrayList;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.Shadows;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowDialog;
import org.robolectric.util.ReflectionHelpers;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28)
public final class DownloadedPlayerTest {
    @Test public void playbackPositionSurvivesRenameAndClearsOnCompletion() {
        Context app = RuntimeEnvironment.getApplication();
        Uri original = Uri.parse("content://test/downloads/old.mkv");
        Uri renamed = Uri.parse("content://test/downloads/new.mkv");
        PlaybackProgress history = new PlaybackProgress(app);
        history.save(-9, original, 42_500, 100_000, false);
        history.save(0, original, 12_000, 0, false);

        PlaybackProgress reopened = new PlaybackProgress(app);
        assertEquals(42_500, reopened.position(-9, renamed));
        assertEquals(12_000, reopened.position(0, original));
        assertEquals(0, reopened.position(0, renamed));
        assertEquals(100_000, reopened.duration(-9, renamed, 90_000));
        assertEquals(90_000, reopened.duration(0, original, 90_000));
        reopened.save(-9, renamed, 50_000, 0, false);
        assertEquals(100_000, history.duration(-9, original, 0));
        reopened.save(-9, renamed, 99_000, 100_000, true);
        assertEquals(0, history.position(-9, original));
        assertEquals(0, history.duration(-9, original, 0));
    }

    @Test public void oldResumePositionsUseTheFileDurationAndCanStillBeCleared() {
        Context app = RuntimeEnvironment.getApplication();
        Uri uri = Uri.parse("content://test/downloads/old.mkv");
        app.getSharedPreferences("offline-playback", Context.MODE_PRIVATE).edit()
                .putLong("download:-33", 60_000).apply();
        PlaybackProgress history = new PlaybackProgress(app);

        assertEquals(60_000, history.position(-33, uri));
        assertEquals(7_320_000, history.duration(-33, uri, 7_320_000));
        assertEquals("2h 1m left", Downloads.playbackStatus(60_000, 7_320_000));
        assertEquals("Less than 1m left", Downloads.playbackStatus(90_000, 100_000));
        assertEquals("Resume from 1:00", Downloads.playbackStatus(60_000, 0));
        assertEquals("", Downloads.playbackStatus(0, 7_320_000));
        history.clear(-33, uri);
        assertEquals(0, history.position(-33, uri));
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

    @Test public void cropFillsWhileStretchUsesTheExactViewport() {
        OfflineVideoView view = new OfflineVideoView(RuntimeEnvironment.getApplication());
        // Emulate the video dimensions VideoView receives from the platform decoder.
        ReflectionHelpers.setField(view, "mVideoWidth", 1920);
        ReflectionHelpers.setField(view, "mVideoHeight", 1080);

        assertSize(view, 360, 640, 360, 202);
        view.fit(OfflineVideoView.Fit.CROP);
        assertSize(view, 360, 640, 1138, 640);
        assertSize(view, 720, 360, 720, 405);
        view.fit(OfflineVideoView.Fit.STRETCH);
        assertSize(view, 360, 640, 360, 640);
        view.fit(OfflineVideoView.Fit.ORIGINAL);
        assertSize(view, 2000, 2000, 1920, 1080);
        assertSize(view, 360, 640, 360, 203);
    }

    @Test public void videoFitPickerAppliesAndRemembersTheSelection() {
        Context app = RuntimeEnvironment.getApplication();
        Intent intent = new Intent(app, DownloadedPlayerActivity.class)
                .setData(Uri.parse("content://test/downloads/video.mkv")).putExtra("title", "Local test");
        try (ActivityController<DownloadedPlayerActivity> controller =
                     Robolectric.buildActivity(DownloadedPlayerActivity.class, intent).create()) {
            View root = controller.get().findViewById(android.R.id.content);
            OfflineVideoView video = (OfflineVideoView) videoView(root);
            assertEquals(OfflineVideoView.Fit.FIT, video.fit());
            View fit = button(root, "Video fit");
            for (String label : new String[]{"Subtitles", "Video fit", "Settings", "Fullscreen"}) {
                ViewGroup tool = (ViewGroup) button(root, label);
                assertSame(fit.getParent(), tool.getParent());
                assertEquals(1, tool.getChildCount());
                assertFalse(tool.getChildAt(0) instanceof TextView);
            }
            assertTrue(button(root, "Subtitles").performClick());
            Dialog subtitles = ShadowDialog.getLatestDialog();
            assertNotNull(button(subtitles.getWindow().getDecorView(), "Close"));
            assertEquals(0, buttons(GlassUi.content(subtitles), "Close").size());
            subtitles.dismiss();
            Shadows.shadowOf(Looper.getMainLooper()).idle();

            assertTrue(fit.performClick());
            assertTrue(button(GlassUi.content(ShadowDialog.getLatestDialog()), "Crop to fill").performClick());
            assertEquals(OfflineVideoView.Fit.CROP, video.fit());
            Shadows.shadowOf(Looper.getMainLooper()).idle();
            assertTrue(button(root, "Fullscreen").performClick());
            assertSame(video, videoView(root));
            assertEquals(OfflineVideoView.Fit.CROP, video.fit());
        }
        try (ActivityController<DownloadedPlayerActivity> controller =
                     Robolectric.buildActivity(DownloadedPlayerActivity.class, intent).create()) {
            View root = controller.get().findViewById(android.R.id.content);
            assertEquals(OfflineVideoView.Fit.CROP, ((OfflineVideoView) videoView(root)).fit());
        }
    }

    @Test public void brightnessChangesThePlayerWindowAndLockDisablesTheControls() {
        Context app = RuntimeEnvironment.getApplication();
        Intent intent = new Intent(app, DownloadedPlayerActivity.class)
                .setData(Uri.parse("content://test/downloads/video.mkv")).putExtra("title", "Local test");
        try (ActivityController<DownloadedPlayerActivity> controller =
                     Robolectric.buildActivity(DownloadedPlayerActivity.class, intent).create().visible()) {
            DownloadedPlayerActivity activity = controller.get();
            View root = activity.findViewById(android.R.id.content);
            SeekBar brightness = (SeekBar) button(root, "Screen brightness");
            int systemBrightness = Settings.System.getInt(app.getContentResolver(), Settings.System.SCREEN_BRIGHTNESS, 128);
            Bundle progress = new Bundle();
            progress.putFloat(AccessibilityNodeInfo.ACTION_ARGUMENT_PROGRESS_VALUE, 75);
            assertTrue(brightness.performAccessibilityAction(
                    AccessibilityNodeInfo.AccessibilityAction.ACTION_SET_PROGRESS.getId(), progress));
            assertEquals(0.75f, activity.getWindow().getAttributes().screenBrightness, 0.001f);
            assertEquals(systemBrightness,
                    Settings.System.getInt(app.getContentResolver(), Settings.System.SCREEN_BRIGHTNESS, 128));

            View settings = button(root, "Settings");
            View lock = button(root, "Lock controls");
            assertTrue(settings.isShown());
            assertTrue(lock.performClick());
            assertFalse(settings.isShown());
            assertFalse(brightness.isShown());
            assertSame(lock, button(root, "Unlock controls"));
            assertTrue(lock.isShown());

            Shadows.shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(4));
            assertFalse(lock.isShown());
            assertFalse(settings.isShown());
            assertTrue(button(root, "Show unlock control").performClick());
            assertTrue(lock.isShown());
            assertFalse(settings.isShown());

            activity.onBackPressed();
            Shadows.shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(4));
            assertFalse(activity.isFinishing());
            assertTrue(settings.isShown());
            assertTrue(brightness.isShown());
            assertSame(lock, button(root, "Lock controls"));
        }
    }

    @Test public void doubleTapSeeksBothWaysAndLeavesPlaybackAloneWhileLocked() {
        try (ActivityController<Activity> controller = Robolectric.buildActivity(Activity.class).setup()) {
            Activity activity = controller.get();
            OfflinePlayerControls controls = new OfflinePlayerControls(activity, "Local test",
                    () -> {}, () -> {}, () -> {}, () -> {}, () -> {}, 60, percent -> {}, margin -> {});
            VideoView video = new VideoView(activity) {
                @Override public int getDuration() { return 100_000; }
                @Override public int getCurrentPosition() { return 40_000; }
                @Override public boolean canSeekForward() { return true; }
            };
            PlatformVideo player = new PlatformVideo(activity, video, () -> {}, () -> {}, cue -> {});
            MediaPlayer decoder = new MediaPlayer() {
                @Override public void seekTo(long position, int mode) {}
            };
            try {
                ReflectionHelpers.setField(player, "decoder", decoder);
                activity.setContentView(controls);
                controls.attach(player);
                layout(controls, 640, 360);
                View target = button(controls, "Hide playback controls");

                doubleTap(target, target.getWidth() * .2f);
                assertEquals(30_000, player.position());
                Shadows.shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(1));

                doubleTap(target, target.getWidth() * .8f);
                assertEquals(40_000, player.position());
                Shadows.shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(1));

                controls.setLocked(true);
                doubleTap(target, target.getWidth() * .8f);
                assertEquals(40_000, player.position());
                assertTrue(controls.locked());
            } finally {
                decoder.release();
            }
        }
    }

    @Test public void textCaptionsClearThePlaybackToolbarAndDropWhenItHides() {
        Context app = RuntimeEnvironment.getApplication();
        Intent intent = new Intent(app, DownloadedPlayerActivity.class)
                .setData(Uri.parse("content://test/downloads/video.mkv")).putExtra("title", "Local test");
        try (ActivityController<DownloadedPlayerActivity> controller =
                     Robolectric.buildActivity(DownloadedPlayerActivity.class, intent).create().visible()) {
            DownloadedPlayerActivity activity = controller.get();
            View root = activity.findViewById(android.R.id.content);
            TextView caption = ReflectionHelpers.getField(activity, "timedText");
            caption.setText("A subtitle");
            caption.setVisibility(View.VISIBLE);
            layout(root, 640, 360);
            int shown = ((FrameLayout.LayoutParams) caption.getLayoutParams()).bottomMargin;
            assertTrue(shown > GlassUi.dp(activity, 80));
            assertTrue(button(root, "Hide playback controls").performClick());
            assertEquals(GlassUi.dp(activity, 24),
                    ((FrameLayout.LayoutParams) caption.getLayoutParams()).bottomMargin);
            assertTrue(button(root, "Show playback controls").performClick());
            assertEquals(shown, ((FrameLayout.LayoutParams) caption.getLayoutParams()).bottomMargin);
        }
    }

    private static void doubleTap(View target, float x) {
        long now = SystemClock.uptimeMillis();
        for (int offset : new int[]{0, 120}) {
            long downTime = now + offset;
            for (int action : new int[]{MotionEvent.ACTION_DOWN, MotionEvent.ACTION_UP}) {
                MotionEvent event = MotionEvent.obtain(downTime, downTime + (action == MotionEvent.ACTION_UP ? 20 : 0),
                        action, x, target.getHeight() / 3f, 0);
                target.dispatchTouchEvent(event);
                event.recycle();
            }
        }
    }

    private static void layout(View view, int width, int height) {
        view.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY));
        view.layout(0, 0, width, height);
    }

    private static void assertSize(OfflineVideoView view, int width, int height, int expectedWidth, int expectedHeight) {
        view.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY));
        assertEquals(expectedWidth, view.getMeasuredWidth());
        assertEquals(expectedHeight, view.getMeasuredHeight());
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
        ArrayList<View> results = buttons(root, caption);
        assertEquals(1, results.size());
        return results.get(0);
    }

    private static ArrayList<View> buttons(View root, String caption) {
        ArrayList<View> results = new ArrayList<>();
        root.findViewsWithText(results, caption, View.FIND_VIEWS_WITH_CONTENT_DESCRIPTION);
        return results;
    }
}
