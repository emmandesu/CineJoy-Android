package pk.cinejoy.app;

import android.app.Activity;
import android.app.Dialog;
import android.content.ActivityNotFoundException;
import android.content.ClipData;
import android.content.ContentResolver;
import android.content.Intent;
import android.graphics.Color;
import android.net.Uri;
import android.os.Bundle;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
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
import androidx.media3.common.AudioAttributes;
import androidx.media3.common.C;
import androidx.media3.common.MediaItem;
import androidx.media3.common.PlaybackException;
import androidx.media3.common.Player;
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
    private Uri file;
    private String title;
    private String mime;
    private PlayerView playerView;
    private ExoPlayer player;
    private Dialog playbackError;
    private long position;
    private boolean playing = true;

    static void open(Activity activity, Uri uri, String title, String mime) {
        Intent intent = new Intent(activity, DownloadedPlayerActivity.class).setData(uri)
                .putExtra(TITLE, title).putExtra(MIME, mime).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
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
        if (state != null) {
            position = state.getLong("position");
            playing = state.getBoolean("playing", true);
        }
        WindowCompat.setDecorFitsSystemWindows(getWindow(), false);
        LinearLayout root = GlassUi.column(this);
        root.setBackgroundColor(Color.BLACK);
        ViewCompat.setOnApplyWindowInsetsListener(root, (view, windowInsets) -> {
            Insets insets = windowInsets.getInsets(WindowInsetsCompat.Type.systemBars()
                    | WindowInsetsCompat.Type.displayCutout());
            view.setPadding(insets.left, insets.top, insets.right, insets.bottom);
            return windowInsets;
        });

        LinearLayout toolbar = GlassUi.row(this);
        toolbar.setGravity(Gravity.CENTER_VERTICAL);
        toolbar.setPadding(GlassUi.dp(this, 10), GlassUi.dp(this, 5), GlassUi.dp(this, 10), GlassUi.dp(this, 5));
        int controlSize = GlassUi.dp(this, 44);
        toolbar.addView(GlassUi.iconButton(this, "back", "Back to downloads", this::finish),
                new LinearLayout.LayoutParams(controlSize, controlSize));
        TextView name = GlassUi.label(this, title, 16, GlassUi.WHITE, true);
        name.setMaxLines(2);
        name.setEllipsize(TextUtils.TruncateAt.END);
        name.setPadding(GlassUi.dp(this, 10), 0, GlassUi.dp(this, 10), 0);
        toolbar.addView(name, new LinearLayout.LayoutParams(0, -2, 1));
        toolbar.addView(GlassUi.iconButton(this, "external", "Play in external player", this::external),
                new LinearLayout.LayoutParams(controlSize, controlSize));
        root.addView(toolbar, new LinearLayout.LayoutParams(-1, -2));

        playerView = new PlayerView(this);
        playerView.setBackgroundColor(Color.BLACK);
        FrameLayout frame = new FrameLayout(this);
        frame.addView(playerView, new FrameLayout.LayoutParams(-1, -1));
        root.addView(frame, new LinearLayout.LayoutParams(-1, 0, 1));
        setContentView(root);
        ViewCompat.requestApplyInsets(root);
    }

    @Override protected void onStart() {
        super.onStart();
        if (playerView == null || player != null) return;
        // A ContentDataSource accepts Android content URIs. This player has no HTTP data source
        // and uses only the progressive extractors for local files.
        ProgressiveMediaSource.Factory files = new ProgressiveMediaSource.Factory(() -> new ContentDataSource(this));
        DefaultRenderersFactory renderers = new DefaultRenderersFactory(this).setEnableDecoderFallback(true);
        player = new ExoPlayer.Builder(this, renderers).setMediaSourceFactory(files).build();
        player.setAudioAttributes(new AudioAttributes.Builder().setUsage(C.USAGE_MEDIA)
                .setContentType(C.AUDIO_CONTENT_TYPE_MOVIE).build(), true);
        player.setHandleAudioBecomingNoisy(true);
        player.addListener(new Player.Listener() {
            @Override public void onIsPlayingChanged(boolean active) {
                playerView.setKeepScreenOn(active);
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
        player.setMediaItem(new MediaItem.Builder().setUri(file).setMimeType(mime).build(), position);
        player.prepare();
        player.setPlayWhenReady(playing);
    }

    private void external() {
        if (player != null) player.pause();
        openExternal(this, file, title, mime);
    }

    @Override protected void onSaveInstanceState(Bundle state) {
        super.onSaveInstanceState(state);
        rememberPosition();
        state.putLong("position", position);
        state.putBoolean("playing", playing);
    }

    @Override protected void onStop() {
        rememberPosition();
        if (player != null) {
            playerView.setPlayer(null);
            playerView.setKeepScreenOn(false);
            player.release();
            player = null;
        }
        if (playbackError != null) playbackError.dismiss();
        super.onStop();
    }

    private void rememberPosition() {
        if (player == null) return;
        position = player.getCurrentPosition();
        playing = player.getPlayWhenReady();
    }

    private static boolean localContent(Uri uri) {
        return uri != null && ContentResolver.SCHEME_CONTENT.equals(uri.getScheme());
    }
}
