package pk.cinejoy.app;

import android.app.Activity;
import android.app.Dialog;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ActivityInfo;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Bundle;
import android.os.Looper;
import android.os.SystemClock;
import android.provider.Settings;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.SeekBar;
import android.widget.TextView;
import android.view.accessibility.AccessibilityNodeInfo;
import androidx.annotation.OptIn;
import androidx.media3.common.Player;
import androidx.media3.common.util.UnstableApi;
import androidx.media3.exoplayer.ExoPlayer;
import androidx.media3.exoplayer.SeekParameters;
import androidx.media3.ui.SubtitleView;
import java.lang.reflect.Proxy;
import java.time.Duration;
import java.util.ArrayList;
import org.json.JSONObject;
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
@OptIn(markerClass = UnstableApi.class)
public final class InternalPlayerTest {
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
        Intent intent = new Intent(app, InternalPlayerActivity.class)
                .setData(Uri.parse("content://test/downloads/video.mkv")).putExtra("title", "Local test");
        try (ActivityController<InternalPlayerActivity> controller =
                     Robolectric.buildActivity(InternalPlayerActivity.class, intent).create()) {
            InternalPlayerActivity activity = controller.get();
            View root = activity.findViewById(android.R.id.content);
            InternalVideoView video = videoView(root);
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
        InternalVideoView view = new InternalVideoView(RuntimeEnvironment.getApplication());
        view.videoSize(1920, 1080, 1f);

        assertSize(view, 360, 640, 360, 203);
        view.fit(InternalVideoView.Fit.CROP);
        assertSize(view, 360, 640, 1138, 640);
        assertSize(view, 720, 360, 720, 405);
        view.fit(InternalVideoView.Fit.STRETCH);
        assertSize(view, 360, 640, 360, 640);
        view.fit(InternalVideoView.Fit.ORIGINAL);
        assertSize(view, 2000, 2000, 1920, 1080);
        assertSize(view, 360, 640, 360, 203);
    }

    @Test public void internalPlayerRestoresPreviousFitAndUsesTheSavedSiteTheme() throws Exception {
        Context app = RuntimeEnvironment.getApplication();
        app.getSharedPreferences("pk.cinejoy.app.DownloadedPlayerActivity", Context.MODE_PRIVATE)
                .edit().putString("video-fit", "STRETCH").apply();
        SiteTheme theme = SiteTheme.fromWebsite(new JSONObject()
                .put("themed", true).put("glass", false)
                .put("accent", "#56d6bf").put("background", "#102b28"));
        theme.save(app);
        Intent intent = new Intent(app, InternalPlayerActivity.class)
                .setData(Uri.parse("content://test/downloads/video.mkv")).putExtra("title", "Local test");
        try (ActivityController<InternalPlayerActivity> controller =
                     Robolectric.buildActivity(InternalPlayerActivity.class, intent).create()) {
            View root = controller.get().findViewById(android.R.id.content);
            assertEquals(InternalVideoView.Fit.STRETCH, videoView(root).fit());
            for (String label : new String[]{"Playback position", "Screen brightness"}) {
                SeekBar bar = (SeekBar) button(root, label);
                assertEquals(0xff56d6bf, bar.getProgressTintList().getDefaultColor());
                assertEquals(0xff56d6bf, bar.getThumbTintList().getDefaultColor());
            }
            View dock = (View) button(root, "Settings").getParent();
            GradientDrawable surface = (GradientDrawable) dock.getBackground();
            assertEquals(theme.surface(0xC0141417), surface.getColor().getDefaultColor());
            assertTrue(button(root, "Settings").performClick());
            Dialog settings = ShadowDialog.getLatestDialog();
            assertTrue(theme.sameAs(SiteTheme.of(settings.getContext())));
            settings.dismiss();
        }
    }

    @Test public void videoFitPickerAppliesAndRemembersTheSelection() {
        Context app = RuntimeEnvironment.getApplication();
        Intent intent = new Intent(app, InternalPlayerActivity.class)
                .setData(Uri.parse("content://test/downloads/video.mkv")).putExtra("title", "Local test");
        try (ActivityController<InternalPlayerActivity> controller =
                     Robolectric.buildActivity(InternalPlayerActivity.class, intent).create()) {
            View root = controller.get().findViewById(android.R.id.content);
            InternalVideoView video = videoView(root);
            assertEquals(InternalVideoView.Fit.FIT, video.fit());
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
            assertEquals(InternalVideoView.Fit.CROP, video.fit());
            Shadows.shadowOf(Looper.getMainLooper()).idle();
            assertTrue(button(root, "Fullscreen").performClick());
            assertSame(video, videoView(root));
            assertEquals(InternalVideoView.Fit.CROP, video.fit());
        }
        try (ActivityController<InternalPlayerActivity> controller =
                     Robolectric.buildActivity(InternalPlayerActivity.class, intent).create()) {
            View root = controller.get().findViewById(android.R.id.content);
            assertEquals(InternalVideoView.Fit.CROP, (videoView(root)).fit());
        }
    }

    @Test public void brightnessChangesThePlayerWindowAndLockDisablesTheControls() {
        Context app = RuntimeEnvironment.getApplication();
        Intent intent = new Intent(app, InternalPlayerActivity.class)
                .setData(Uri.parse("content://test/downloads/video.mkv")).putExtra("title", "Local test");
        try (ActivityController<InternalPlayerActivity> controller =
                     Robolectric.buildActivity(InternalPlayerActivity.class, intent).create().visible()) {
            InternalPlayerActivity activity = controller.get();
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
            InternalPlayerControls controls = new InternalPlayerControls(activity, "Local test",
                    () -> {}, () -> {}, () -> {}, () -> {}, () -> {}, 60, percent -> {}, margin -> {});
            FakeEngine engine = new FakeEngine();
            Media3InternalPlayer player = engine.attach(new InternalVideoView(activity));
            activity.setContentView(controls);
            controls.attach(player);
            layout(controls, 640, 360);
            View target = button(controls, "Hide playback controls");

            doubleTap(target, target.getWidth() * .2f);
            assertEquals(30_000, player.position());
            advanceBy(1000);
            assertEquals(30_000, engine.position);

            doubleTap(target, target.getWidth() * .8f);
            assertEquals(40_000, player.position());
            advanceBy(1000);
            assertEquals(40_000, engine.position);

            controls.setLocked(true);
            doubleTap(target, target.getWidth() * .8f);
            assertEquals(40_000, player.position());
            assertTrue(controls.locked());
            player.close();
        }
    }

    @Test public void rapidSeeksReachTheLatestTargetWithoutWaitingForTheFirst() {
        FakeEngine engine = new FakeEngine();
        Media3InternalPlayer player = engine.attach(new InternalVideoView(RuntimeEnvironment.getApplication()));
        try {
            player.seekBy(10_000);
            player.seekBy(10_000);
            player.seekBy(10_000);
            assertEquals(70_000, player.position());
            advanceBy(150);
            assertEquals(70_000, engine.position);
            assertEquals(1, engine.seeks);
            assertSame(SeekParameters.CLOSEST_SYNC, engine.seekParameters);

            engine.state = Player.STATE_BUFFERING;
            player.seekBy(10_000);
            advanceBy(150);
            assertEquals(80_000, engine.position);
            assertEquals(2, engine.seeks);
        } finally {
            player.close();
        }
    }

    @Test public void stalledSeekReopensTheFileOnceAtTheRequestedPosition() {
        FakeEngine engine = new FakeEngine();
        Media3InternalPlayer player = engine.attach(new InternalVideoView(RuntimeEnvironment.getApplication()));
        try {
            engine.state = Player.STATE_BUFFERING;
            player.seekTo(60_000);
            advanceBy(8_200);
            assertEquals(1, engine.prepares);
            assertEquals(60_000, engine.position);
            assertFalse(player.stalled());
            advanceBy(8_000);
            assertEquals(1, engine.prepares);
            assertTrue(player.stalled());

            player.retry();
            assertEquals(2, engine.prepares);
            assertFalse(player.stalled());
        } finally {
            player.close();
        }
    }

    private static final class FakeEngine {
        long position = 40_000;
        int state = Player.STATE_READY;
        int seeks;
        int prepares;
        SeekParameters seekParameters;

        Media3InternalPlayer attach(InternalVideoView view) {
            Media3InternalPlayer player = new Media3InternalPlayer(view, () -> {}, () -> {}, cues -> {});
            ExoPlayer engine = (ExoPlayer) Proxy.newProxyInstance(ExoPlayer.class.getClassLoader(),
                    new Class<?>[]{ExoPlayer.class}, (proxy, method, args) -> {
                        switch (method.getName()) {
                            case "getPlaybackState": return state;
                            case "getDuration": return 100_000L;
                            case "getCurrentPosition": return position;
                            case "isCurrentMediaItemSeekable": return true;
                            case "getPlayWhenReady":
                            case "isPlaying": return false;
                            case "setSeekParameters": seekParameters = (SeekParameters) args[0]; return null;
                            case "seekTo": position = (long) args[0]; seeks++; return null;
                            case "setMediaItem": position = (long) args[1]; return null;
                            case "prepare": prepares++; return null;
                            case "removeListener":
                            case "stop":
                            case "release":
                            case "getTrackSelectionParameters": return null;
                            default: throw new AssertionError(method.getName());
                        }
                    });
            ReflectionHelpers.setField(player, "engine", engine);
            ReflectionHelpers.setField(player, "file", Uri.parse("content://test/downloads/movie.mkv"));
            return player;
        }
    }

    private static void advanceBy(long millis) {
        Shadows.shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(millis));
    }

    @Test public void textCaptionsClearThePlaybackToolbarAndDropWhenItHides() {
        Context app = RuntimeEnvironment.getApplication();
        Intent intent = new Intent(app, InternalPlayerActivity.class)
                .setData(Uri.parse("content://test/downloads/video.mkv")).putExtra("title", "Local test");
        try (ActivityController<InternalPlayerActivity> controller =
                     Robolectric.buildActivity(InternalPlayerActivity.class, intent).create().visible()) {
            InternalPlayerActivity activity = controller.get();
            View root = activity.findViewById(android.R.id.content);
            SubtitleView caption = ReflectionHelpers.getField(activity, "subtitles");
            layout(root, 640, 360);
            int shown = caption.getPaddingBottom();
            assertTrue(shown > GlassUi.dp(activity, 80));
            assertTrue(button(root, "Hide playback controls").performClick());
            assertEquals(GlassUi.dp(activity, 24),
                    caption.getPaddingBottom());
            assertTrue(button(root, "Show playback controls").performClick());
            assertEquals(shown, caption.getPaddingBottom());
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

    private static void assertSize(InternalVideoView view, int width, int height, int expectedWidth, int expectedHeight) {
        view.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY));
        assertEquals(expectedWidth, view.getMeasuredWidth());
        assertEquals(expectedHeight, view.getMeasuredHeight());
    }

    private static InternalVideoView videoView(View root) {
        if (root instanceof InternalVideoView) return (InternalVideoView) root;
        if (root instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) root;
            for (int i = 0; i < group.getChildCount(); i++) {
                InternalVideoView match = videoView(group.getChildAt(i));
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
