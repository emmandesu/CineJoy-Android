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
import android.view.Gravity;
import android.view.View;
import android.webkit.MimeTypeMap;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;
import android.widget.VideoView;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.core.view.WindowInsetsControllerCompat;
import java.util.List;
import java.util.Locale;

/** A player for local content selected through the Downloads sheet. */
public final class DownloadedPlayerActivity extends Activity {
    private static final String TITLE = "title";
    private static final String MIME = "mime";
    private static final String DOWNLOAD_ID = "download-id";
    private static final String START_OVER = "start-over";
    private Uri file;
    private String title;
    private String mime;
    private FrameLayout videoRegion;
    private VideoView playerView;
    private TextView timedText;
    private OfflinePlayerControls controls;
    private PlatformVideo player;
    private Dialog playbackError;
    private Dialog playerMenu;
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
        videoRegion = new FrameLayout(this);
        playerView = new VideoView(this);
        videoRegion.addView(playerView, new FrameLayout.LayoutParams(-1, -1, Gravity.CENTER));
        timedText = GlassUi.label(this, "", 17, Color.WHITE, true);
        timedText.setGravity(Gravity.CENTER);
        timedText.setShadowLayer(GlassUi.dp(this, 3), 0, 1, Color.BLACK);
        timedText.setVisibility(View.GONE);
        FrameLayout.LayoutParams cue = new FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM);
        cue.setMargins(GlassUi.dp(this, 24), 0, GlassUi.dp(this, 24), GlassUi.dp(this, 76));
        videoRegion.addView(timedText, cue);
        root.addView(videoRegion, new FrameLayout.LayoutParams(-1, -1));
        controls = new OfflinePlayerControls(this, title, this::goBack,
                () -> setFullscreen(!fullscreen), () -> showTracks(true), this::settings);
        root.addView(controls, new FrameLayout.LayoutParams(-1, -1));
        player = new PlatformVideo(this, playerView, this::playbackChanged, this::playbackError, text -> {
            timedText.setText(text);
            timedText.setVisibility(text.isEmpty() ? View.GONE : View.VISIBLE);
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
    }

    @Override protected void onStart() {
        super.onStart();
        if (player == null || player.isOpen()) return;
        IntentFilter filter = new IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY);
        if (Build.VERSION.SDK_INT >= 33) registerReceiver(audioOutput, filter, Context.RECEIVER_NOT_EXPORTED);
        else registerReceiver(audioOutput, filter);
        registeredAudioOutput = true;
        controls.attach(player);
        player.open(file, position, playing, speed);
    }

    private void playbackChanged() {
        if (player == null || !player.isOpen()) return;
        playerView.setKeepScreenOn(player.wantsPlay());
        controls.playbackChanged();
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
        option(dialog, "activity", "Audio track", false, () -> showTracks(false));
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
                if (player != null) {
                    player.speed(value);
                    speed = player.speed();
                }
            });
        }
        dialog.show();
    }

    private void showTracks(boolean subtitles) {
        if (player == null) return;
        Dialog dialog = sheet(subtitles ? "Subtitles" : "Audio track");
        int selected = player.selectedTrack(subtitles);
        if (subtitles) {
            option(dialog, "subtitles", "Off", selected < 0, () -> selectTrack(true, -1));
        }
        List<PlatformVideo.Track> tracks = player.tracks(subtitles);
        for (int i = 0; i < tracks.size(); i++) {
            PlatformVideo.Track track = tracks.get(i);
            option(dialog, subtitles ? "subtitles" : "activity", trackName(track.language, i + 1),
                    selected == track.index, () -> selectTrack(subtitles, track.index));
        }
        if (tracks.isEmpty()) {
            String unavailable = subtitles ? "Android found no supported embedded subtitles." : "No audio tracks are available.";
            GlassUi.content(dialog).addView(GlassUi.label(this, unavailable, 14, GlassUi.MUTED, false));
        }
        dialog.show();
    }

    private void selectTrack(boolean subtitles, int index) {
        if (player != null && !player.selectTrack(subtitles, index)) {
            Toast.makeText(this, "Android couldn’t select that track.", Toast.LENGTH_SHORT).show();
        }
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

    private void rememberPosition() {
        if (player == null || !player.isOpen()) return;
        boolean ended = player.ended();
        position = ended ? 0 : player.position();
        playing = player.wantsPlay();
        progress.save(downloadId, file, position, ended);
    }

    private static boolean localContent(Uri uri) {
        return uri != null && ContentResolver.SCHEME_CONTENT.equals(uri.getScheme());
    }
}
