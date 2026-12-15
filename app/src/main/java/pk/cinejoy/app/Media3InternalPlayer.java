package pk.cinejoy.app;

import android.content.ContentResolver;
import android.content.Context;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import androidx.annotation.OptIn;
import androidx.media3.common.AudioAttributes;
import androidx.media3.common.C;
import androidx.media3.common.Format;
import androidx.media3.common.MediaItem;
import androidx.media3.common.PlaybackException;
import androidx.media3.common.Player;
import androidx.media3.common.TrackSelectionOverride;
import androidx.media3.common.TrackSelectionParameters;
import androidx.media3.common.Tracks;
import androidx.media3.common.VideoSize;
import androidx.media3.common.text.Cue;
import androidx.media3.common.text.CueGroup;
import androidx.media3.common.util.UnstableApi;
import androidx.media3.datasource.ContentDataSource;
import androidx.media3.exoplayer.DefaultRenderersFactory;
import androidx.media3.exoplayer.ExoPlayer;
import androidx.media3.exoplayer.SeekParameters;
import androidx.media3.exoplayer.source.ProgressiveMediaSource;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.function.Consumer;

/** Media3 owns the decoder and the local file. CineJoy owns the controls and lifecycle. */
@OptIn(markerClass = UnstableApi.class)
final class Media3InternalPlayer implements Player.Listener {
    private static final long SEEK_DELAY_MS = 120;
    private static final long SEEK_TIMEOUT_MS = 8_000;

    static final class Track {
        private final Tracks.Group group;
        private final int index;
        final Format format;
        final boolean selected;
        final boolean supported;

        Track(Tracks.Group group, int index) {
            this.group = group;
            this.index = index;
            format = group.getTrackFormat(index);
            selected = group.isTrackSelected(index);
            supported = group.isTrackSupported(index);
        }
    }

    private final InternalVideoView video;
    private final Runnable changed;
    private final Runnable error;
    private final Consumer<List<Cue>> captions;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Runnable sendSeek = this::sendSeek;
    private final Runnable checkSeek = this::checkSeek;
    private ExoPlayer engine;
    private Uri file;
    private TrackSelectionParameters trackSelection;
    private long pendingSeek = C.TIME_UNSET;
    private long sentSeek = C.TIME_UNSET;
    private boolean retriedSeek;
    private boolean stalledSeek;

    Media3InternalPlayer(InternalVideoView video, Runnable changed, Runnable error, Consumer<List<Cue>> captions) {
        this.video = video;
        this.changed = changed;
        this.error = error;
        this.captions = captions;
    }

    void open(Uri uri, long position, boolean autoplay, float speed) {
        if (!ContentResolver.SCHEME_CONTENT.equals(uri.getScheme())) {
            throw new IllegalArgumentException("Internal Player requires a content URI");
        }
        file = uri;
        Context context = video.getContext();
        DefaultRenderersFactory renderers = new DefaultRenderersFactory(context).setEnableDecoderFallback(true);
        engine = new ExoPlayer.Builder(context, renderers)
                .setMediaSourceFactory(new ProgressiveMediaSource.Factory(() -> new ContentDataSource(context)))
                .setAudioAttributes(new AudioAttributes.Builder().setUsage(C.USAGE_MEDIA)
                        .setContentType(C.AUDIO_CONTENT_TYPE_MOVIE).build(), true)
                .setHandleAudioBecomingNoisy(true)
                .build();
        TrackSelectionParameters initial = trackSelection;
        if (initial == null) {
            initial = engine.getTrackSelectionParameters().buildUpon().setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true).build();
        }
        engine.setTrackSelectionParameters(initial);
        engine.addListener(this);
        engine.setVideoSurfaceView(video);
        engine.setMediaItem(MediaItem.fromUri(file), position);
        engine.setPlaybackSpeed(speed);
        engine.setPlayWhenReady(autoplay);
        engine.prepare();
        changed.run();
    }

    boolean isOpen() { return engine != null; }
    boolean isPlaying() { return isOpen() && engine.isPlaying(); }
    boolean wantsPlay() { return isOpen() && engine.getPlayWhenReady(); }
    boolean ended() { return isOpen() && engine.getPlaybackState() == Player.STATE_ENDED; }
    boolean buffering() { return isOpen() && engine.getPlaybackState() == Player.STATE_BUFFERING; }
    boolean seeking() { return pendingSeek != C.TIME_UNSET || sentSeek != C.TIME_UNSET; }
    boolean stalled() { return stalledSeek; }
    boolean canSeek() { return isOpen() && engine.isCurrentMediaItemSeekable() && duration() > 0; }
    boolean tracksReady() { return isOpen() && !engine.getCurrentTracks().isEmpty(); }
    long duration() { return isOpen() ? Math.max(0, engine.getDuration()) : 0; }
    long position() {
        if (pendingSeek != C.TIME_UNSET) return pendingSeek;
        return isOpen() ? engine.getCurrentPosition() : 0;
    }

    void togglePlayback() {
        if (!isOpen()) return;
        if (ended()) {
            resetSeek();
            engine.seekTo(0);
            engine.play();
        } else {
            engine.setPlayWhenReady(!wantsPlay());
        }
    }

    void pause() {
        if (isOpen()) engine.pause();
    }

    float speed() { return isOpen() ? engine.getPlaybackParameters().speed : 1f; }

    void speed(float value) {
        if (isOpen()) engine.setPlaybackSpeed(value);
    }

    void seekBy(long delta) { seekTo(position() + delta); }

    void seekTo(long position) {
        if (!canSeek()) return;
        pendingSeek = Math.max(0, Math.min(position, duration()));
        handler.removeCallbacks(sendSeek);
        handler.removeCallbacks(checkSeek);
        handler.postDelayed(sendSeek, SEEK_DELAY_MS);
    }

    private void sendSeek() {
        if (!isOpen() || pendingSeek == C.TIME_UNSET) return;
        sentSeek = pendingSeek;
        pendingSeek = C.TIME_UNSET;
        retriedSeek = false;
        stalledSeek = false;
        captions.accept(Collections.emptyList());
        engine.setSeekParameters(SeekParameters.CLOSEST_SYNC);
        engine.seekTo(sentSeek);
        handler.postDelayed(checkSeek, SEEK_TIMEOUT_MS);
        changed.run();
    }

    private void checkSeek() {
        if (!buffering() || sentSeek == C.TIME_UNSET) return;
        if (!retriedSeek) {
            retriedSeek = true;
            restart(sentSeek);
            handler.postDelayed(checkSeek, SEEK_TIMEOUT_MS);
        } else {
            stalledSeek = true;
            changed.run();
        }
    }

    void retry() {
        if (!isOpen()) return;
        long target = sentSeek != C.TIME_UNSET ? sentSeek : position();
        resetSeek();
        sentSeek = target;
        retriedSeek = true;
        restart(target);
        handler.postDelayed(checkSeek, SEEK_TIMEOUT_MS);
    }

    private void restart(long position) {
        captions.accept(Collections.emptyList());
        engine.stop();
        engine.setMediaItem(MediaItem.fromUri(file), position);
        engine.prepare();
        changed.run();
    }

    private void resetSeek() {
        handler.removeCallbacks(sendSeek);
        handler.removeCallbacks(checkSeek);
        pendingSeek = C.TIME_UNSET;
        sentSeek = C.TIME_UNSET;
        retriedSeek = false;
        stalledSeek = false;
    }

    List<Track> tracks(int type) {
        List<Track> result = new ArrayList<>();
        if (!isOpen()) return result;
        for (Tracks.Group group : engine.getCurrentTracks().getGroups()) {
            if (group.getType() != type) continue;
            for (int i = 0; i < group.length; i++) result.add(new Track(group, i));
        }
        return result;
    }

    void selectTrack(int type, Track track) {
        if (!isOpen()) return;
        TrackSelectionParameters.Builder settings = engine.getTrackSelectionParameters().buildUpon()
                .clearOverridesOfType(type)
                .setTrackTypeDisabled(type, track == null);
        if (track != null) settings.setOverrideForType(new TrackSelectionOverride(track.group.getMediaTrackGroup(), track.index));
        if (type == C.TRACK_TYPE_TEXT) captions.accept(Collections.emptyList());
        engine.setTrackSelectionParameters(settings.build());
    }

    void restoreTrackSelection(Bundle state) {
        if (state != null) trackSelection = TrackSelectionParameters.fromBundle(state);
    }

    Bundle trackSelection() {
        TrackSelectionParameters params = isOpen() ? engine.getTrackSelectionParameters() : trackSelection;
        return params == null ? null : params.toBundle();
    }

    @Override public void onEvents(Player player, Player.Events events) {
        if (engine != player) return;
        if (events.containsAny(Player.EVENT_PLAYBACK_STATE_CHANGED, Player.EVENT_POSITION_DISCONTINUITY)
                && (engine.getPlaybackState() == Player.STATE_READY || ended())) {
            handler.removeCallbacks(checkSeek);
            sentSeek = C.TIME_UNSET;
            stalledSeek = false;
        }
        if (events.containsAny(Player.EVENT_PLAYBACK_STATE_CHANGED, Player.EVENT_PLAY_WHEN_READY_CHANGED,
                Player.EVENT_IS_PLAYING_CHANGED, Player.EVENT_POSITION_DISCONTINUITY,
                Player.EVENT_TIMELINE_CHANGED, Player.EVENT_TRACKS_CHANGED, Player.EVENT_PLAYBACK_PARAMETERS_CHANGED)) {
            changed.run();
        }
    }

    @Override public void onPlayerError(PlaybackException failure) {
        resetSeek();
        captions.accept(Collections.emptyList());
        error.run();
    }

    @Override public void onVideoSizeChanged(VideoSize size) {
        video.videoSize(size.width, size.height, size.pixelWidthHeightRatio);
    }

    @Override public void onCues(CueGroup cues) { captions.accept(cues.cues); }

    void close() {
        resetSeek();
        if (!isOpen()) return;
        trackSelection = engine.getTrackSelectionParameters();
        engine.removeListener(this);
        engine.release();
        engine = null;
        captions.accept(Collections.emptyList());
    }
}
