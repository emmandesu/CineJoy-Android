package pk.cinejoy.app;

import android.app.Activity;
import android.app.Dialog;
import android.content.ActivityNotFoundException;
import android.content.ClipData;
import android.content.ContentResolver;
import android.content.Intent;
import android.content.pm.ActivityInfo;
import android.content.res.Configuration;
import android.graphics.Color;
import android.net.Uri;
import android.os.Bundle;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.webkit.MimeTypeMap;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.Toast;
import androidx.annotation.OptIn;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.core.view.WindowInsetsControllerCompat;
import androidx.media3.common.AudioAttributes;
import androidx.media3.common.C;
import androidx.media3.common.Format;
import androidx.media3.common.MediaItem;
import androidx.media3.common.PlaybackException;
import androidx.media3.common.Player;
import androidx.media3.common.TrackSelectionOverride;
import androidx.media3.common.TrackSelectionParameters;
import androidx.media3.common.Tracks;
import androidx.media3.common.util.UnstableApi;
import androidx.media3.datasource.ContentDataSource;
import androidx.media3.exoplayer.ExoPlayer;
import androidx.media3.exoplayer.DefaultRenderersFactory;
import androidx.media3.exoplayer.source.ProgressiveMediaSource;
import androidx.media3.ui.PlayerView;
import java.util.Locale;

/** A player for local content selected through the Downloads sheet. */
@OptIn(markerClass = UnstableApi.class)
public final class DownloadedPlayerActivity extends Activity {
    private static final String TITLE = "title";
    private static final String MIME = "mime";
    private static final String DOWNLOAD_ID = "download-id";
    private static final String START_OVER = "start-over";
    private Uri file;
    private String title;
    private String mime;
    private PlayerView playerView;
    private OfflinePlayerControls controls;
    private ExoPlayer player;
    private Dialog playbackError;
    private Dialog playerMenu;
    private PlaybackProgress progress;
    private long downloadId;
    private long position;
    private boolean playing = true;
    private boolean fullscreen;
    private int normalOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED;
    private TrackSelectionParameters tracks;
    private float speed = 1f;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Runnable checkpoint = new Runnable() {
        @Override public void run() {
            rememberPosition();
            if (player != null && player.isPlaying()) handler.postDelayed(this, 5000);
        }
    };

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
            progress.save(downloadId, file, 0, true);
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
        playerView = new PlayerView(this);
        playerView.setUseController(false);
        playerView.setShutterBackgroundColor(Color.BLACK);
        root.addView(playerView, new FrameLayout.LayoutParams(-1, -1));
        controls = new OfflinePlayerControls(this, title, this::goBack,
                () -> setFullscreen(!fullscreen), () -> showTracks(C.TRACK_TYPE_TEXT), this::settings);
        root.addView(controls, new FrameLayout.LayoutParams(-1, -1));
        ViewCompat.setOnApplyWindowInsetsListener(root, (view, windowInsets) -> {
            int insetTypes = WindowInsetsCompat.Type.displayCutout();
            if (!fullscreen) insetTypes |= WindowInsetsCompat.Type.systemBars();
            Insets safe = windowInsets.getInsets(insetTypes);
            controls.setPadding(safe.left, safe.top, safe.right, safe.bottom);
            playerView.setPadding(safe.left, safe.top, safe.right, safe.bottom);
            return windowInsets;
        });
        setContentView(root);
        if (Build.VERSION.SDK_INT >= 33) getOnBackInvokedDispatcher().registerOnBackInvokedCallback(0, this::goBack);
        if (fullscreen) setFullscreen(true);
        ViewCompat.requestApplyInsets(root);
    }

    @Override protected void onStart() {
        super.onStart();
        if (playerView == null || player != null) return;
        // A ContentDataSource accepts Android content URIs. This player has no HTTP data source
        // and uses only the progressive extractors for local files.
        ProgressiveMediaSource.Factory files = new ProgressiveMediaSource.Factory(() -> new ContentDataSource(this));
        DefaultRenderersFactory renderers = new DefaultRenderersFactory(this).setEnableDecoderFallback(true);
        player = new ExoPlayer.Builder(this, renderers).setMediaSourceFactory(files)
                .setSeekBackIncrementMs(10_000).setSeekForwardIncrementMs(10_000).build();
        player.setAudioAttributes(new AudioAttributes.Builder().setUsage(C.USAGE_MEDIA)
                .setContentType(C.AUDIO_CONTENT_TYPE_MOVIE).build(), true);
        player.setHandleAudioBecomingNoisy(true);
        player.setPlaybackSpeed(speed);
        if (tracks != null) player.setTrackSelectionParameters(tracks);
        player.addListener(new Player.Listener() {
            @Override public void onIsPlayingChanged(boolean active) {
                playerView.setKeepScreenOn(active);
                handler.removeCallbacks(checkpoint);
                if (active) handler.postDelayed(checkpoint, 5000);
                else rememberPosition();
            }

            @Override public void onPlaybackStateChanged(int state) {
                if (state == Player.STATE_ENDED) rememberPosition();
            }

            @Override public void onPlayerError(PlaybackException error) {
                if (isFinishing() || (playbackError != null && playbackError.isShowing())) return;
                playbackError = GlassUi.message(DownloadedPlayerActivity.this, "This file couldn’t play",
                        title, "The file may be unavailable or use a format this device doesn’t support.",
                        "Play in external player", DownloadedPlayerActivity.this::external);
                playbackError.show();
            }
        });
        playerView.setPlayer(player);
        controls.attach(player);
        player.setMediaItem(new MediaItem.Builder().setUri(file).setMimeType(mime).build(), position);
        player.prepare();
        player.setPlayWhenReady(playing);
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

    private void goBack() {
        if (fullscreen) setFullscreen(false);
        else finish();
    }

    @Override public void onBackPressed() { goBack(); }

    private Dialog sheet(String heading) {
        if (playerMenu != null) playerMenu.dismiss();
        Dialog dialog = GlassUi.sheet(this, heading, title);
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
        content.addView(GlassUi.pillAction(this, selected ? "check" : icon, name, selected, () -> {
            dialog.dismiss();
            action.run();
        }), new LinearLayout.LayoutParams(-1, -2));
        GlassUi.gap(content, 8);
    }

    private void settings() {
        if (player == null) return;
        Dialog dialog = sheet("Playback settings");
        option(dialog, "sliders", "Playback speed", false, this::showSpeeds);
        option(dialog, "activity", "Audio track", false, () -> showTracks(C.TRACK_TYPE_AUDIO));
        option(dialog, "external", "Play in external player", false, this::external);
        dialog.show();
    }

    private void showSpeeds() {
        if (player == null) return;
        Dialog dialog = sheet("Playback speed");
        for (float value : new float[]{.5f, .75f, 1, 1.25f, 1.5f, 2}) {
            String label = value == 1 ? "Normal (1×)" : value + "×";
            option(dialog, "sliders", label, speed == value, () -> {
                speed = value;
                if (player != null) player.setPlaybackSpeed(value);
            });
        }
        dialog.show();
    }

    private void showTracks(int type) {
        if (player == null) return;
        boolean subtitles = type == C.TRACK_TYPE_TEXT;
        Dialog dialog = sheet(subtitles ? "Subtitles" : "Audio track");
        TrackSelectionParameters selection = player.getTrackSelectionParameters();
        if (subtitles) {
            option(dialog, "subtitles", "Off", !player.getCurrentTracks().isTypeSelected(type),
                    () -> selectTrack(type, null, true));
        } else {
            boolean automatic = selection.overrides.values().stream().noneMatch(value -> value.getType() == type);
            option(dialog, "activity", "Automatic", automatic, () -> selectTrack(type, null, false));
        }
        int count = 0;
        for (Tracks.Group group : player.getCurrentTracks().getGroups()) {
            if (group.getType() != type) continue;
            for (int index = 0; index < group.length; index++) {
                if (!group.isTrackSupported(index)) continue;
                Format format = group.getTrackFormat(index);
                String label = trackName(format, ++count);
                TrackSelectionOverride override = new TrackSelectionOverride(group.getMediaTrackGroup(), index);
                option(dialog, subtitles ? "subtitles" : "activity", label, group.isTrackSelected(index),
                        () -> selectTrack(type, override, false));
            }
        }
        if (count == 0) {
            String unavailable = subtitles ? "No embedded subtitles are available." : "No audio tracks are available.";
            GlassUi.content(dialog).addView(GlassUi.label(this, unavailable, 14, GlassUi.MUTED, false));
        }
        dialog.show();
    }

    private void selectTrack(int type, TrackSelectionOverride override, boolean disabled) {
        if (player == null) return;
        TrackSelectionParameters.Builder selection = player.getTrackSelectionParameters().buildUpon()
                .clearOverridesOfType(type).setTrackTypeDisabled(type, disabled);
        if (override != null) selection.setOverrideForType(override);
        player.setTrackSelectionParameters(selection.build());
    }

    private static String trackName(Format format, int index) {
        if (format.label != null && !format.label.trim().isEmpty()) return format.label;
        if (format.language != null && !format.language.isEmpty() && !"und".equals(format.language)) {
            return Locale.forLanguageTag(format.language).getDisplayLanguage() + " · Track " + index;
        }
        return "Track " + index;
    }

    @Override protected void onSaveInstanceState(Bundle state) {
        super.onSaveInstanceState(state);
        rememberPosition();
        state.putLong("position", position);
        state.putBoolean("playing", playing);
        state.putBoolean("fullscreen", fullscreen);
        state.putInt("normal-orientation", normalOrientation);
        state.putFloat("speed", speed);
    }

    @Override protected void onPause() {
        rememberPosition();
        super.onPause();
    }

    @Override protected void onStop() {
        handler.removeCallbacks(checkpoint);
        rememberPosition();
        if (player != null) {
            tracks = player.getTrackSelectionParameters();
            controls.attach(null);
            playerView.setPlayer(null);
            playerView.setKeepScreenOn(false);
            ExoPlayer stopped = player;
            player = null;
            stopped.release();
        }
        if (playbackError != null) playbackError.dismiss();
        if (playerMenu != null) playerMenu.dismiss();
        super.onStop();
    }

    private void rememberPosition() {
        if (player == null) return;
        boolean ended = player.getPlaybackState() == Player.STATE_ENDED;
        position = ended ? 0 : player.getCurrentPosition();
        playing = !ended && player.getPlayWhenReady();
        progress.save(downloadId, file, position, ended);
    }

    private static boolean localContent(Uri uri) {
        return uri != null && ContentResolver.SCHEME_CONTENT.equals(uri.getScheme());
    }
}
