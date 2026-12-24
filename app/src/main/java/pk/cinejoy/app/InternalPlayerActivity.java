package pk.cinejoy.app;

import android.app.Activity;
import android.app.Dialog;
import android.content.ActivityNotFoundException;
import android.content.ClipData;
import android.content.ContentResolver;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.ActivityInfo;
import android.content.res.Configuration;
import android.graphics.Color;
import android.net.Uri;
import android.os.Bundle;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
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
import androidx.annotation.OptIn;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.core.view.WindowInsetsControllerCompat;
import androidx.media3.common.C;
import androidx.media3.common.Format;
import androidx.media3.common.MimeTypes;
import androidx.media3.common.util.UnstableApi;
import androidx.media3.ui.SubtitleView;
import java.util.List;
import java.util.Locale;

/** A player for local content selected through Downloads. */
@OptIn(markerClass = UnstableApi.class)
public final class InternalPlayerActivity extends Activity implements SiteTheme.Source {
    private static final String TITLE = "title";
    private static final String MIME = "mime";
    private static final String DOWNLOAD_ID = "download-id";
    private static final String START_OVER = "start-over";
    private static final String VIDEO_FIT = "video-fit";
    private SiteTheme theme;
    private SharedPreferences preferences;
    private Uri file;
    private String title;
    private String mime;
    private FrameLayout videoRegion;
    private InternalVideoView playerView;
    private SubtitleView subtitles;
    private InternalPlayerControls controls;
    private PlayerScreenCast screenCast;
    private Media3InternalPlayer player;
    private Dialog playbackError;
    private Dialog playerMenu;
    private Dialog trackMenu;
    private int trackMenuType;
    private boolean returnToCast;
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
    static void open(Activity activity, DownloadLibrary.Entry entry, boolean startOver) {
        Intent intent = new Intent(activity, InternalPlayerActivity.class).setData(entry.uri)
                .putExtra(TITLE, new DownloadShelf.Part(entry).title()).putExtra(MIME, entry.mime).putExtra(DOWNLOAD_ID, entry.id)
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

    @Override public SiteTheme toolsTheme() {
        return theme;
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
        theme = SiteTheme.load(this);
        preferences = getSharedPreferences("internal-player", MODE_PRIVATE);
        // Before the rename, Activity.getPreferences used the fully qualified activity name.
        if (!preferences.contains(VIDEO_FIT)) {
            String previous = getSharedPreferences("pk.cinejoy.app.DownloadedPlayerActivity", MODE_PRIVATE)
                    .getString(VIDEO_FIT, null);
            preferences.edit().putString(VIDEO_FIT, InternalVideoView.Fit.fromPreference(previous).name()).apply();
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
        } else {
            normalOrientation = getRequestedOrientation();
        }
        WindowCompat.setDecorFitsSystemWindows(getWindow(), false);
        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(Color.BLACK);
        videoRegion = new FrameLayout(this);
        playerView = new InternalVideoView(this);
        playerView.fit(InternalVideoView.Fit.fromPreference(preferences.getString(VIDEO_FIT, null)));
        videoRegion.addView(playerView, new FrameLayout.LayoutParams(-1, -1, Gravity.CENTER));
        subtitles = new SubtitleView(this);
        // Keep text and bitmap cues in the same mirrored window, outside the auto-hiding controls.
        subtitles.setViewType(SubtitleView.VIEW_TYPE_CANVAS);
        subtitles.setUserDefaultStyle();
        subtitles.setUserDefaultTextSize();
        subtitles.setBottomPaddingFraction(0.02f);
        videoRegion.addView(subtitles, new FrameLayout.LayoutParams(-1, -1));
        root.addView(videoRegion, new FrameLayout.LayoutParams(-1, -1));
        if (state != null) windowBrightness(state.getFloat("brightness", WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE));
        controls = new InternalPlayerControls(this, title, this::goBack,
                () -> setFullscreen(!fullscreen), this::showSubtitles, this::showVideoFit, this::settings,
                this::showCast,
                brightnessPercent(), percent -> windowBrightness(percent / 100f), clearance -> {
                    int edge = GlassUi.dp(this, 16);
                    subtitles.setPadding(edge, 0, edge, clearance);
                });
        screenCast = new PlayerScreenCast(this, controls::castStatus);
        screenCast.source(new DirectCast.Source() {
            @Override public void read(java.util.function.Consumer<CastItem> result) {
                if (player == null || !player.isOpen()) { result.accept(null); return; }
                boolean selected = player.tracks(C.TRACK_TYPE_TEXT).stream().anyMatch(track -> track.selected);
                result.accept(new CastItem(title, CastItem.type(title, mime == null ? "" : mime),
                        player.position(), file, null, null, selected));
            }
            @Override public void pause() {
                if (player.isOpen()) player.pause();
                playing = false;
            }
            @Override public void returnToPhone(long ms) {
                position = ms;
                playing = false;
                if (player.isOpen()) {
                    player.pause();
                    player.seekTo(ms);
                }
            }
        });
        controls.previewSource(file);
        root.addView(controls, new FrameLayout.LayoutParams(-1, -1));
        if (state != null && state.getBoolean("controls-locked")) controls.setLocked(true);
        player = new Media3InternalPlayer(playerView, this::playbackChanged, this::playbackError, subtitles::setCues);
        if (state != null) player.restoreTrackSelection(state.getBundle("track-selection"));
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
    }

    @Override protected void onStart() {
        super.onStart();
        if (screenCast != null) screenCast.start();
        if (player == null || player.isOpen()) return;
        controls.attach(player);
        player.open(file, position, playing && !screenCast.remote(), speed);
    }

    private void playbackChanged() {
        if (player == null || !player.isOpen()) return;
        speed = player.speed();
        playerView.setKeepScreenOn(player.wantsPlay());
        controls.playbackChanged();
        screenCast.playbackChanged();
        if (trackMenu != null && trackMenu == playerMenu && trackMenu.isShowing()) fillTracks(trackMenu, trackMenuType);
        rememberPosition();
        handler.removeCallbacks(checkpoint);
        if (player.wantsPlay()) handler.postDelayed(checkpoint, 5000);
    }

    private void playbackError() {
        if (isFinishing() || (playbackError != null && playbackError.isShowing())) return;
        playbackError = sheet("Playback stopped");
        menuMessage(playbackError, "Retry from the current position or open this file in another player.");
        option(playbackError, "reload", "Retry playback", false, player::retry);
        option(playbackError, "external", "Play in external player", false, this::external);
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
            screenCast.dismissed(dialog);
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
        Dialog dialog = sheet("Internal Player");
        setting(dialog, "sliders", "Playback speed", speed == 1f ? "1×" : speed + "×", this::showSpeeds);
        setting(dialog, "activity", "Audio track", trackSummary(C.TRACK_TYPE_AUDIO), this::showAudioTracks);
        option(dialog, "external", "Play in external player", false, this::external);
        dialog.show();
    }

    private void showCast() {
        screenCast.show(sheet("Cast video"), this::addCastSubtitles);
    }

    private void addCastSubtitles(Dialog dialog) {
        setting(dialog, "subtitles", "Subtitles", trackSummary(C.TRACK_TYPE_TEXT),
                () -> showTracks("Subtitles", C.TRACK_TYPE_TEXT, true));
        menuMessage(dialog, "Your TV must support the file format. For embedded subtitles, use screen mirroring.");
    }

    private String trackSummary(int type) {
        List<Media3InternalPlayer.Track> tracks = player.tracks(type);
        for (int i = 0; i < tracks.size(); i++) {
            Media3InternalPlayer.Track track = tracks.get(i);
            if (track.selected) return trackName(track.format, i + 1);
        }
        if (type == C.TRACK_TYPE_TEXT) {
            if (tracks.isEmpty() && player.buffering() && !player.tracksReady()) return "Loading…";
            return tracks.stream().anyMatch(track -> track.supported) ? "Off" : "Unavailable";
        }
        return "Default";
    }

    private void showVideoFit() {
        Dialog dialog = sheet("Video fit");
        for (InternalVideoView.Fit fit : InternalVideoView.Fit.values()) {
            option(dialog, "video-fit", fit.label, playerView.fit() == fit, () -> {
                playerView.fit(fit);
                preferences.edit().putString(VIDEO_FIT, fit.name()).apply();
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

    private void showAudioTracks() { showTracks("Audio track", C.TRACK_TYPE_AUDIO, false); }

    private void showSubtitles() { showTracks("Subtitles", C.TRACK_TYPE_TEXT, false); }

    private void chooseTrack(int type, Media3InternalPlayer.Track track) {
        player.selectTrack(type, track);
        if (returnToCast) showCast();
    }

    private void showTracks(String heading, int type, boolean fromCast) {
        returnToCast = fromCast;
        Dialog dialog = sheet(heading);
        trackMenu = dialog;
        trackMenuType = type;
        fillTracks(dialog, type);
        dialog.show();
    }

    private void fillTracks(Dialog dialog, int type) {
        GlassUi.content(dialog).removeAllViews();
        List<Media3InternalPlayer.Track> tracks = player.tracks(type);
        boolean text = type == C.TRACK_TYPE_TEXT;
        String icon = text ? "subtitles" : "activity";
        if (text) {
            option(dialog, icon, "Off", tracks.stream().noneMatch(track -> track.selected),
                    () -> chooseTrack(type, null));
        }
        for (int i = 0; i < tracks.size(); i++) {
            Media3InternalPlayer.Track track = tracks.get(i);
            String name = trackName(track.format, i + 1);
            if (track.supported) {
                option(dialog, icon, name, track.selected, () -> chooseTrack(type, track));
            } else {
                menuMessage(dialog, name + " · External player required");
            }
        }
        if (tracks.isEmpty()) {
            if (player.buffering() && !player.tracksReady()) menuMessage(dialog, "Reading tracks…");
            else menuMessage(dialog, text ? "No embedded subtitles were found." : "No audio tracks are available.");
        }
    }

    private void menuMessage(Dialog dialog, String message) {
        LinearLayout content = GlassUi.content(dialog);
        content.addView(GlassUi.label(this, message, 14, GlassUi.MUTED, false));
        GlassUi.gap(content, 8);
    }

    private static String trackName(Format format, int index) {
        String language = format.language;
        String localized = language == null || "und".equals(language) ? ""
                : Locale.forLanguageTag(language).getDisplayLanguage();
        String label = format.label == null || format.label.isEmpty() ? "Track " + index : format.label;
        if (!localized.isEmpty() && !localized.equalsIgnoreCase(label)) label = localized + " · " + label;
        String subtitleFormat = subtitleFormat(format);
        if (!subtitleFormat.isEmpty()) label += " · " + subtitleFormat;
        if ((format.selectionFlags & C.SELECTION_FLAG_FORCED) != 0) label += " · Forced";
        return label;
    }

    private static String subtitleFormat(Format format) {
        String type = MimeTypes.APPLICATION_MEDIA3_CUES.equals(format.sampleMimeType)
                ? format.codecs : format.sampleMimeType;
        if (type == null) return "";
        switch (type) {
            case MimeTypes.APPLICATION_SUBRIP: return "SRT";
            case MimeTypes.TEXT_SSA: return "ASS/SSA";
            case MimeTypes.APPLICATION_PGS: return "PGS";
            case MimeTypes.APPLICATION_VOBSUB: return "VobSub";
            case MimeTypes.TEXT_VTT:
            case MimeTypes.APPLICATION_MP4VTT: return "WebVTT";
            case MimeTypes.APPLICATION_TX3G: return "Timed text";
            default: return "";
        }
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
        if (player != null) state.putBundle("track-selection", player.trackSelection());
    }

    @Override protected void onPause() {
        rememberPosition();
        super.onPause();
    }

    @Override protected void onStop() {
        if (screenCast != null) screenCast.stop();
        handler.removeCallbacks(checkpoint);
        rememberPosition();
        if (player != null && player.isOpen()) {
            controls.attach(null);
            playerView.setKeepScreenOn(false);
            player.close();
        }
        if (playbackError != null) playbackError.dismiss();
        if (playerMenu != null && (screenCast == null || !screenCast.remote())) playerMenu.dismiss();
        super.onStop();
    }

    @Override protected void onDestroy() {
        if (screenCast != null) screenCast.destroy();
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
