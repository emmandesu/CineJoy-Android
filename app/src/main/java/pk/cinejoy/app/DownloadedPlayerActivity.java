package pk.cinejoy.app;

import android.app.Activity;
import android.app.Dialog;
import android.content.ActivityNotFoundException;
import android.content.BroadcastReceiver;
import android.content.ClipData;
import android.content.Context;
import android.content.ContentResolver;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.ActivityInfo;
import android.content.res.Configuration;
import android.graphics.Color;
import android.media.AudioManager;
import android.net.Uri;
import android.os.Bundle;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.ParcelFileDescriptor;
import android.provider.Settings;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;
import android.webkit.MimeTypeMap;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.core.view.WindowInsetsControllerCompat;
import java.io.FileNotFoundException;
import java.io.IOException;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

/** A player for local content selected through the Downloads sheet. */
public final class DownloadedPlayerActivity extends Activity {
    private static final String TITLE = "title";
    private static final String MIME = "mime";
    private static final String DOWNLOAD_ID = "download-id";
    private static final String START_OVER = "start-over";
    private static final String VIDEO_FIT = "video-fit";
    private Uri file;
    private String title;
    private String mime;
    private FrameLayout videoRegion;
    private OfflineVideoView playerView;
    private TextView timedText;
    private SubtitlePictureView subtitlePicture;
    private OfflinePlayerControls controls;
    private PlatformVideo player;
    private Dialog playbackError;
    private Dialog playerMenu;
    private Dialog subtitleMenu;
    private ExecutorService subtitleWorker;
    private Future<?> subtitleRead;
    private MatroskaSubtitles.Catalog subtitleCatalog;
    private MatroskaSubtitles.Timeline subtitleTimeline;
    private long subtitleNumber;
    private int subtitleRequest;
    private boolean checkingSubtitles = true;
    private boolean subtitleScanFailed;
    private boolean loadingSubtitles;
    private boolean playerVisible;
    private String renderedSubtitle = "";
    private String subtitleError;
    private final Runnable subtitleTick = this::updateSubtitle;
    private PlaybackProgress progress;
    private long downloadId;
    private long position;
    private boolean playing = true;
    private boolean fullscreen;
    private int normalOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED;
    private float speed = 1f;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Runnable checkpoint = new Runnable() {
        @Override public void run() {
            rememberPosition();
            if (player != null && player.wantsPlay()) handler.postDelayed(this, 5000);
        }
    };
    private final BroadcastReceiver audioOutput = new BroadcastReceiver() {
        @Override public void onReceive(Context context, Intent intent) {
            if (AudioManager.ACTION_AUDIO_BECOMING_NOISY.equals(intent.getAction()) && player != null) player.pause();
        }
    };
    private boolean registeredAudioOutput;

    static void open(Activity activity, DownloadLibrary.Entry entry, boolean startOver) {
        Intent intent = new Intent(activity, DownloadedPlayerActivity.class).setData(entry.uri)
                .putExtra(TITLE, entry.title).putExtra(MIME, entry.mime).putExtra(DOWNLOAD_ID, entry.id)
                .putExtra(START_OVER, startOver).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        activity.startActivity(intent);
    }

    static void openExternal(Activity activity, Uri uri, String title, String mime) {
        if (!localContent(uri)) return;
        String type = mime;
        if (type == null || type.equals("application/octet-stream") || type.startsWith("text/")) {
            int dot = title.lastIndexOf('.');
            String ext = dot < 0 ? "" : title.substring(dot + 1).toLowerCase(Locale.ROOT);
            String inferred = MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext);
            if (inferred != null) type = inferred;
            else if (DownloadLibrary.isMedia(title, mime)) type = "video/*";
            else if (type == null) type = "application/octet-stream";
        }
        Intent open = new Intent(Intent.ACTION_VIEW).setDataAndType(uri, type)
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        open.setClipData(ClipData.newRawUri("Downloaded file", uri));
        try {
            activity.startActivity(Intent.createChooser(open, "Open with external player"));
        } catch (ActivityNotFoundException | SecurityException unavailable) {
            Toast.makeText(activity, "No compatible app could open this file.", Toast.LENGTH_LONG).show();
        }
    }

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        file = getIntent().getData();
        title = getIntent().getStringExtra(TITLE);
        mime = getIntent().getStringExtra(MIME);
        if (!localContent(file) || title == null) {
            finish();
            return;
        }
        progress = new PlaybackProgress(this);
        downloadId = getIntent().getLongExtra(DOWNLOAD_ID, 0);
        if (state == null && getIntent().getBooleanExtra(START_OVER, false)) {
            progress.clear(downloadId, file);
        }
        position = progress.position(downloadId, file);
        if (state != null) {
            position = state.getLong("position");
            playing = state.getBoolean("playing", true);
            fullscreen = state.getBoolean("fullscreen");
            normalOrientation = state.getInt("normal-orientation", ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED);
            speed = state.getFloat("speed", 1f);
            subtitleNumber = state.getLong("embedded-subtitle");
        } else {
            normalOrientation = getRequestedOrientation();
        }
        WindowCompat.setDecorFitsSystemWindows(getWindow(), false);
        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(Color.BLACK);
        videoRegion = new FrameLayout(this);
        playerView = new OfflineVideoView(this);
        playerView.fit(OfflineVideoView.Fit.fromPreference(getPreferences(MODE_PRIVATE).getString(VIDEO_FIT, null)));
        videoRegion.addView(playerView, new FrameLayout.LayoutParams(-1, -1, Gravity.CENTER));
        timedText = GlassUi.label(this, "", 17, Color.WHITE, true);
        timedText.setGravity(Gravity.CENTER);
        timedText.setShadowLayer(GlassUi.dp(this, 3), 0, 1, Color.BLACK);
        timedText.setVisibility(View.GONE);
        FrameLayout.LayoutParams cue = new FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM);
        cue.setMargins(GlassUi.dp(this, 24), 0, GlassUi.dp(this, 24), GlassUi.dp(this, 24));
        videoRegion.addView(timedText, cue);
        subtitlePicture = new SubtitlePictureView(playerView);
        videoRegion.addView(subtitlePicture, new FrameLayout.LayoutParams(-1, -1));
        root.addView(videoRegion, new FrameLayout.LayoutParams(-1, -1));
        if (state != null) windowBrightness(state.getFloat("brightness", WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE));
        controls = new OfflinePlayerControls(this, title, this::goBack,
                () -> setFullscreen(!fullscreen), this::showSubtitles, this::showVideoFit, this::settings,
                brightnessPercent(), percent -> windowBrightness(percent / 100f), clearance -> {
                    if (cue.bottomMargin != clearance) {
                        cue.bottomMargin = clearance;
                        timedText.setLayoutParams(cue);
                    }
                });
        root.addView(controls, new FrameLayout.LayoutParams(-1, -1));
        if (state != null && state.getBoolean("controls-locked")) controls.setLocked(true);
        player = new PlatformVideo(this, playerView, this::playbackChanged, this::playbackError, text -> {
            if (subtitleNumber == 0) showCaption(text);
        });
        ViewCompat.setOnApplyWindowInsetsListener(root, (view, windowInsets) -> {
            int insetTypes = WindowInsetsCompat.Type.displayCutout();
            if (!fullscreen) insetTypes |= WindowInsetsCompat.Type.systemBars();
            Insets safe = windowInsets.getInsets(insetTypes);
            controls.setPadding(safe.left, safe.top, safe.right, safe.bottom);
            videoRegion.setPadding(safe.left, safe.top, safe.right, safe.bottom);
            return windowInsets;
        });
        setContentView(root);
        if (Build.VERSION.SDK_INT >= 33) getOnBackInvokedDispatcher().registerOnBackInvokedCallback(0, this::goBack);
        if (fullscreen) setFullscreen(true);
        ViewCompat.requestApplyInsets(root);
        scanSubtitles();
    }

    @Override protected void onStart() {
        super.onStart();
        if (player == null || player.isOpen()) return;
        IntentFilter filter = new IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY);
        if (Build.VERSION.SDK_INT >= 33) registerReceiver(audioOutput, filter, Context.RECEIVER_NOT_EXPORTED);
        else registerReceiver(audioOutput, filter);
        registeredAudioOutput = true;
        playerVisible = true;
        controls.attach(player);
        player.open(file, position, playing, speed);
        updateSubtitle();
    }

    private void playbackChanged() {
        if (player == null || !player.isOpen()) return;
        speed = player.speed();
        playerView.setKeepScreenOn(player.wantsPlay());
        controls.playbackChanged();
        updateSubtitle();
        rememberPosition();
        handler.removeCallbacks(checkpoint);
        if (player.wantsPlay()) handler.postDelayed(checkpoint, 5000);
    }

    private void playbackError() {
        if (isFinishing() || (playbackError != null && playbackError.isShowing())) return;
        playbackError = GlassUi.message(this, "This file couldn’t play", title,
                "The file may be unavailable or use a codec Android can’t play on this device.",
                "Play in external player", this::external);
        playbackError.show();
    }

    private void external() {
        if (player != null) player.pause();
        rememberPosition();
        openExternal(this, file, title, mime);
    }

    private void setFullscreen(boolean enabled) {
        fullscreen = enabled;
        controls.fullscreen(enabled);
        setRequestedOrientation(enabled ? ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE : normalOrientation);
        updateSystemBars();
    }

    private void updateSystemBars() {
        WindowInsetsControllerCompat bars = WindowCompat.getInsetsController(getWindow(), getWindow().getDecorView());
        int systemBars = WindowInsetsCompat.Type.systemBars();
        if (fullscreen) {
            bars.setSystemBarsBehavior(WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE);
            bars.hide(systemBars);
        } else {
            bars.show(systemBars);
        }
        ViewCompat.requestApplyInsets(getWindow().getDecorView());
    }

    @Override public void onWindowFocusChanged(boolean focused) {
        super.onWindowFocusChanged(focused);
        if (focused && fullscreen) updateSystemBars();
    }

    @Override public void onConfigurationChanged(Configuration configuration) {
        super.onConfigurationChanged(configuration);
        if (controls != null) updateSystemBars();
    }

    private int brightnessPercent() {
        float override = getWindow().getAttributes().screenBrightness;
        if (override >= 0) return Math.round(100 * override);
        int systemLevel = Settings.System.getInt(getContentResolver(), Settings.System.SCREEN_BRIGHTNESS, 128);
        return Math.round(100f * systemLevel / 255);
    }

    private void windowBrightness(float brightness) {
        WindowManager.LayoutParams attributes = getWindow().getAttributes();
        if (attributes.screenBrightness == brightness) return;
        attributes.screenBrightness = brightness;
        getWindow().setAttributes(attributes);
    }

    private void goBack() {
        if (controls != null && controls.unlockIfLocked()) return;
        if (fullscreen) setFullscreen(false);
        else finish();
    }

    @Override public void onBackPressed() { goBack(); }

    private Dialog sheet(String heading) {
        if (playerMenu != null) playerMenu.dismiss();
        Dialog dialog = GlassUi.sheet(this, heading, null);
        WindowManager.LayoutParams attributes = dialog.getWindow().getAttributes();
        attributes.screenBrightness = getWindow().getAttributes().screenBrightness;
        dialog.getWindow().setAttributes(attributes);
        playerMenu = dialog;
        controls.menuOpen(true);
        dialog.setOnDismissListener(ignored -> {
            if (playerMenu == dialog) {
                playerMenu = null;
                controls.menuOpen(false);
            }
        });
        return dialog;
    }

    private void option(Dialog dialog, String icon, String name, boolean selected, Runnable action) {
        LinearLayout content = GlassUi.content(dialog);
        content.addView(GlassUi.menuItem(this, icon, name, selected, () -> {
            dialog.dismiss();
            action.run();
        }), new LinearLayout.LayoutParams(-1, -2));
    }

    private void setting(Dialog dialog, String icon, String name, String value, Runnable action) {
        LinearLayout item = (LinearLayout) GlassUi.menuItem(this, icon, name, false, () -> {
            dialog.dismiss();
            action.run();
        });
        TextView summary = GlassUi.label(this, value, 12, GlassUi.MUTED, false);
        summary.setSingleLine();
        summary.setEllipsize(TextUtils.TruncateAt.END);
        summary.setMaxWidth(GlassUi.dp(this, 108));
        summary.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        item.setContentDescription(name + ", " + value);
        item.addView(summary, new LinearLayout.LayoutParams(-2, -2));
        GlassUi.content(dialog).addView(item, new LinearLayout.LayoutParams(-1, -2));
    }

    private void settings() {
        if (player == null) return;
        Dialog dialog = sheet("Playback settings");
        setting(dialog, "sliders", "Playback speed", speed == 1f ? "1×" : speed + "×", this::showSpeeds);
        setting(dialog, "activity", "Audio track", audioTrackSummary(), this::showAudioTracks);
        option(dialog, "external", "Play in external player", false, this::external);
        dialog.show();
    }

    private String audioTrackSummary() {
        int selected = player.selectedTrack(false);
        List<PlatformVideo.Track> tracks = player.tracks(false);
        for (int i = 0; i < tracks.size(); i++) {
            PlatformVideo.Track track = tracks.get(i);
            if (track.index == selected) return trackName(track.language, i + 1);
        }
        return "Default";
    }

    private void showVideoFit() {
        Dialog dialog = sheet("Video fit");
        for (OfflineVideoView.Fit fit : OfflineVideoView.Fit.values()) {
            option(dialog, "video-fit", fit.label, playerView.fit() == fit, () -> {
                playerView.fit(fit);
                getPreferences(MODE_PRIVATE).edit().putString(VIDEO_FIT, fit.name()).apply();
            });
        }
        dialog.show();
    }

    private void showSpeeds() {
        if (player == null) return;
        Dialog dialog = sheet("Playback speed");
        for (float value : new float[]{.5f, .75f, 1, 1.25f, 1.5f, 2}) {
            String label = value == 1 ? "Normal (1×)" : value + "×";
            option(dialog, "sliders", label, speed == value, () -> {
                speed = value;
                if (player != null) {
                    player.speed(value);
                    speed = player.speed();
                }
            });
        }
        dialog.show();
    }

    private void showAudioTracks() {
        Dialog dialog = sheet("Audio track");
        int selected = player.selectedTrack(false);
        List<PlatformVideo.Track> tracks = player.tracks(false);
        for (int i = 0; i < tracks.size(); i++) {
            PlatformVideo.Track track = tracks.get(i);
            option(dialog, "activity", trackName(track.language, i + 1), selected == track.index,
                    () -> selectPlatformTrack(false, track.index));
        }
        if (tracks.isEmpty()) menuMessage(dialog, "No audio tracks are available.");
        dialog.show();
    }

    private void showSubtitles() {
        subtitleMenu = sheet("Subtitles");
        fillSubtitleMenu();
        subtitleMenu.show();
    }

    private void fillSubtitleMenu() {
        Dialog dialog = subtitleMenu;
        LinearLayout content = GlassUi.content(dialog);
        content.removeAllViews();
        int nativeSelection = player.selectedTrack(true);
        option(dialog, "subtitles", "Off", subtitleNumber == 0 && nativeSelection < 0, () -> {
            clearEmbeddedSubtitle();
            if (nativeSelection >= 0) selectPlatformTrack(true, -1);
        });
        if (loadingSubtitles) menuMessage(dialog, "Loading subtitle track…");
        else if (subtitleError != null) menuMessage(dialog, subtitleError);

        boolean embedded = subtitleCatalog != null && !subtitleCatalog.tracks.isEmpty();
        if (embedded) {
            List<MatroskaSubtitles.Track> tracks = subtitleCatalog.tracks;
            for (int i = 0; i < tracks.size(); i++) {
                MatroskaSubtitles.Track track = tracks.get(i);
                String name = track.name.isEmpty() ? trackName(track.language, i + 1)
                        : track.name + languageSuffix(track.language);
                String label = name + " · " + track.format() + (track.forced ? " · Forced" : "");
                if (track.supported()) {
                    option(dialog, "subtitles", label, track.number == subtitleNumber, () -> readSubtitle(track));
                } else {
                    menuMessage(dialog, label + " · External player required");
                }
            }
        }

        List<PlatformVideo.Track> nativeTracks = player.tracks(true);
        // Use the container's own track names and formats when it has supported MKV tracks.
        if (!embedded || subtitleCatalog.tracks.stream().noneMatch(MatroskaSubtitles.Track::supported)) {
            for (int i = 0; i < nativeTracks.size(); i++) {
                PlatformVideo.Track track = nativeTracks.get(i);
                option(dialog, "subtitles", trackName(track.language, i + 1) + (embedded ? " · Android" : ""),
                        subtitleNumber == 0 && nativeSelection == track.index, () -> {
                            clearEmbeddedSubtitle();
                            selectPlatformTrack(true, track.index);
                        });
            }
        }
        if (checkingSubtitles) menuMessage(dialog, "Checking the file for embedded subtitles…");
        else if (subtitleScanFailed) menuMessage(dialog, "Couldn’t check this file for additional subtitles.");
        else if (!embedded && nativeTracks.isEmpty()) menuMessage(dialog, "No embedded subtitles were found.");
    }

    private void menuMessage(Dialog dialog, String message) {
        LinearLayout content = GlassUi.content(dialog);
        content.addView(GlassUi.label(this, message, 14, GlassUi.MUTED, false));
        GlassUi.gap(content, 8);
    }

    private void refreshSubtitleMenu() {
        if (subtitleMenu != null && subtitleMenu == playerMenu && subtitleMenu.isShowing()) fillSubtitleMenu();
    }

    private void selectPlatformTrack(boolean subtitles, int index) {
        if (!player.selectTrack(subtitles, index)) {
            Toast.makeText(this, "Android couldn’t select that track.", Toast.LENGTH_SHORT).show();
        }
    }

    private ParcelFileDescriptor.AutoCloseInputStream subtitleFile() throws FileNotFoundException {
        ParcelFileDescriptor descriptor = getContentResolver().openFileDescriptor(file, "r");
        if (descriptor == null) throw new FileNotFoundException();
        return new ParcelFileDescriptor.AutoCloseInputStream(descriptor);
    }

    private void scanSubtitles() {
        subtitleWorker = Executors.newSingleThreadExecutor();
        subtitleWorker.execute(() -> {
            MatroskaSubtitles.Catalog result;
            try (ParcelFileDescriptor.AutoCloseInputStream input = subtitleFile()) {
                result = MatroskaSubtitles.inspect(input.getChannel());
            } catch (IOException | RuntimeException unavailable) {
                handler.post(() -> finishSubtitleScan(null, true));
                return;
            }
            handler.post(() -> finishSubtitleScan(result, false));
        });
    }

    private void finishSubtitleScan(MatroskaSubtitles.Catalog result, boolean failed) {
        if (isDestroyed() || isFinishing()) return;
        subtitleCatalog = result;
        checkingSubtitles = false;
        subtitleScanFailed = failed;
        long restore = subtitleNumber;
        subtitleNumber = 0;
        if (result != null && restore != 0) {
            for (MatroskaSubtitles.Track track : result.tracks) {
                if (track.number == restore && track.supported()) {
                    readSubtitle(track);
                    break;
                }
            }
        }
        refreshSubtitleMenu();
    }

    private void readSubtitle(MatroskaSubtitles.Track track) {
        if (subtitleNumber == track.number && (subtitleTimeline != null || loadingSubtitles)) return;
        clearEmbeddedSubtitle();
        player.selectTrack(true, -1);
        subtitleNumber = track.number;
        loadingSubtitles = true;
        int request = subtitleRequest;
        MatroskaSubtitles.Catalog catalog = subtitleCatalog;
        subtitleRead = subtitleWorker.submit(() -> {
            MatroskaSubtitles.Timeline result;
            try (ParcelFileDescriptor.AutoCloseInputStream input = subtitleFile()) {
                result = MatroskaSubtitles.read(input.getChannel(), catalog, track);
            } catch (IOException | RuntimeException unavailable) {
                handler.post(() -> finishSubtitleRead(request, null));
                return;
            }
            handler.post(() -> finishSubtitleRead(request, result));
        });
    }

    private void finishSubtitleRead(int request, MatroskaSubtitles.Timeline result) {
        if (request != subtitleRequest || isDestroyed() || isFinishing()) return;
        loadingSubtitles = false;
        if (result == null || result.isEmpty()) {
            subtitleNumber = 0;
            subtitleError = result == null ? "Couldn’t read the selected subtitle track."
                    : "The selected subtitle track has no readable captions.";
            if (playerVisible) Toast.makeText(this, subtitleError, Toast.LENGTH_LONG).show();
        } else {
            subtitleTimeline = result;
        }
        refreshSubtitleMenu();
        updateSubtitle();
    }

    private void clearEmbeddedSubtitle() {
        ++subtitleRequest;
        if (subtitleRead != null) subtitleRead.cancel(true);
        subtitleNumber = 0;
        loadingSubtitles = false;
        subtitleTimeline = null;
        subtitleError = null;
        handler.removeCallbacks(subtitleTick);
        subtitlePicture.show(null);
        showCaption("");
    }

    private void showCaption(String text) {
        if (renderedSubtitle.equals(text)) return;
        renderedSubtitle = text;
        timedText.setText(text);
        timedText.setVisibility(text.isEmpty() ? View.GONE : View.VISIBLE);
    }

    private void updateSubtitle() {
        handler.removeCallbacks(subtitleTick);
        if (!playerVisible || subtitleTimeline == null) return;
        if (!player.isOpen() || player.ended()) {
            subtitlePicture.show(null);
            showCaption("");
            return;
        }
        long time = player.position();
        showCaption(subtitleTimeline.textAt(time));
        subtitlePicture.show(subtitleTimeline.pictureAt(time));
        if (player.wantsPlay()) handler.postDelayed(subtitleTick, 100);
    }

    private static String languageSuffix(String language) {
        if (language == null || language.isEmpty() || "und".equals(language)) return "";
        return " · " + Locale.forLanguageTag(language).getDisplayLanguage();
    }

    private static String trackName(String language, int index) {
        if (language != null && !language.isEmpty() && !"und".equals(language)) {
            return Locale.forLanguageTag(language).getDisplayLanguage() + " · Track " + index;
        }
        return "Track " + index;
    }

    @Override protected void onSaveInstanceState(Bundle state) {
        super.onSaveInstanceState(state);
        rememberPosition();
        state.putLong("position", position);
        state.putBoolean("playing", playing);
        state.putBoolean("fullscreen", fullscreen);
        state.putBoolean("controls-locked", controls != null && controls.locked());
        state.putInt("normal-orientation", normalOrientation);
        state.putFloat("speed", speed);
        state.putFloat("brightness", getWindow().getAttributes().screenBrightness);
        state.putLong("embedded-subtitle", subtitleNumber);
    }

    @Override protected void onPause() {
        rememberPosition();
        super.onPause();
    }

    @Override protected void onStop() {
        playerVisible = false;
        handler.removeCallbacks(checkpoint);
        handler.removeCallbacks(subtitleTick);
        if (subtitlePicture != null) subtitlePicture.show(null);
        if (timedText != null) showCaption("");
        rememberPosition();
        if (player != null && player.isOpen()) {
            controls.attach(null);
            playerView.setKeepScreenOn(false);
            player.close();
        }
        if (registeredAudioOutput) {
            unregisterReceiver(audioOutput);
            registeredAudioOutput = false;
        }
        if (playbackError != null) playbackError.dismiss();
        if (playerMenu != null) playerMenu.dismiss();
        super.onStop();
    }

    @Override protected void onDestroy() {
        if (subtitleWorker != null) subtitleWorker.shutdownNow();
        handler.removeCallbacksAndMessages(null);
        super.onDestroy();
    }

    private void rememberPosition() {
        if (player == null || !player.isOpen()) return;
        boolean ended = player.ended();
        position = ended ? 0 : player.position();
        playing = player.wantsPlay();
        progress.save(downloadId, file, position, player.duration(), ended);
    }

    private static boolean localContent(Uri uri) {
        return uri != null && ContentResolver.SCHEME_CONTENT.equals(uri.getScheme());
    }
}
