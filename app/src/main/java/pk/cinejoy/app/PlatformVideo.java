package pk.cinejoy.app;

import android.content.Context;
import android.media.AudioAttributes;
import android.media.AudioFocusRequest;
import android.media.AudioManager;
import android.media.MediaPlayer;
import android.media.PlaybackParams;
import android.net.Uri;
import android.view.SurfaceHolder;
import android.widget.VideoView;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

/** Offline playback through Android's extractors and codecs. */
final class PlatformVideo {
    private static final int AUDIO = MediaPlayer.TrackInfo.MEDIA_TRACK_TYPE_AUDIO;
    private static final int SUBTITLE = MediaPlayer.TrackInfo.MEDIA_TRACK_TYPE_SUBTITLE;
    private static final int TIMED_TEXT = MediaPlayer.TrackInfo.MEDIA_TRACK_TYPE_TIMEDTEXT;

    static final class Track {
        final int index;
        final String language;

        Track(int index, String language) {
            this.index = index;
            this.language = language;
        }
    }

    private final VideoView view;
    private final AudioManager audio;
    private final AudioFocusRequest focus;
    private final Runnable changed;
    private final Runnable error;
    private final Consumer<String> caption;
    private MediaPlayer decoder;
    private MediaPlayer.TrackInfo[] tracks = new MediaPlayer.TrackInfo[0];
    private boolean opened;
    private boolean wantsPlay;
    private boolean ended;
    private boolean hasFocus;
    private boolean resumeOnFocus;
    private boolean seeking;
    private long savedPosition;
    private long queuedSeek = -1;
    private long seekTarget;
    private int audioIndex = -1;
    private int subtitleIndex = -1;
    private float speed = 1f;

    PlatformVideo(Context context, VideoView view, Runnable changed, Runnable error, Consumer<String> caption) {
        this.view = view;
        this.changed = changed;
        this.error = error;
        this.caption = caption;
        AudioAttributes attributes = new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA)
                .setContentType(AudioAttributes.CONTENT_TYPE_MOVIE).build();
        audio = context.getSystemService(AudioManager.class);
        focus = new AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN).setAudioAttributes(attributes)
                .setWillPauseWhenDucked(true).setOnAudioFocusChangeListener(this::focusChanged).build();
        view.setAudioAttributes(attributes);
        view.setAudioFocusRequest(AudioManager.AUDIOFOCUS_NONE);
        view.setOnPreparedListener(this::prepared);
        view.setOnCompletionListener(player -> {
            if (decoder != player) return;
            ended = true;
            wantsPlay = false;
            seeking = false;
            queuedSeek = -1;
            savedPosition = 0;
            abandonFocus();
            caption.accept("");
            changed.run();
        });
        view.setOnErrorListener((player, what, extra) -> {
            if (opened) failed();
            return true;
        });
        view.getHolder().addCallback(new SurfaceHolder.Callback() {
            @Override public void surfaceCreated(SurfaceHolder holder) { }
            @Override public void surfaceChanged(SurfaceHolder holder, int format, int width, int height) { }
            @Override public void surfaceDestroyed(SurfaceHolder holder) {
                if (!opened) return;
                decoder = null;
                seeking = false;
                queuedSeek = -1;
                abandonFocus();
                caption.accept("");
                changed.run();
            }
        });
    }

    void open(Uri uri, long position, boolean autoplay, float playbackSpeed) {
        if (!"content".equals(uri.getScheme())) throw new IllegalArgumentException("Offline playback requires a content URI");
        opened = true;
        ended = false;
        wantsPlay = autoplay;
        savedPosition = Math.max(0, position);
        speed = playbackSpeed;
        try {
            view.setVideoURI(uri);
        } catch (SecurityException unavailable) {
            failed();
        }
    }

    private void failed() {
        decoder = null;
        wantsPlay = false;
        seeking = false;
        queuedSeek = -1;
        resumeOnFocus = false;
        abandonFocus();
        caption.accept("");
        changed.run();
        error.run();
    }

    private void prepared(MediaPlayer player) {
        if (!opened) return;
        decoder = player;
        tracks = player.getTrackInfo();
        player.setOnSeekCompleteListener(this::seekComplete);
        player.setOnTimedTextListener((current, text) -> {
            if (decoder == current && subtitleIndex >= 0 && subtitleIndex < tracks.length
                    && tracks[subtitleIndex].getTrackType() == TIMED_TEXT) {
                caption.accept(text == null || text.getText() == null ? "" : text.getText());
            }
        });
        if (audioIndex >= 0) selectTrack(false, audioIndex);
        selectTrack(true, subtitleIndex);
        if (savedPosition > 0 && canSeek()) seekTo(savedPosition);
        else startWhenReady();
        changed.run();
    }

    boolean isOpen() { return opened; }
    boolean isPlaying() { return decoder != null && view.isPlaying(); }
    boolean wantsPlay() { return wantsPlay; }
    boolean ended() { return ended; }
    boolean canSeek() { return decoder != null && duration() > 0 && (view.canSeekForward() || view.canSeekBackward()); }
    long duration() { return decoder == null ? 0 : Math.max(0, view.getDuration()); }

    long position() {
        if (ended) return duration();
        if (seeking) return queuedSeek >= 0 ? queuedSeek : seekTarget;
        if (decoder != null) savedPosition = Math.max(0, view.getCurrentPosition());
        return savedPosition;
    }

    void togglePlayback() {
        if (!opened) return;
        if (wantsPlay) pause();
        else {
            wantsPlay = true;
            if (ended) seekTo(0);
            startWhenReady();
            changed.run();
        }
    }

    void pause() {
        wantsPlay = false;
        resumeOnFocus = false;
        if (decoder != null) view.pause();
        abandonFocus();
        changed.run();
    }

    void seekBy(long delta) { seekTo(position() + delta); }

    void seekTo(long position) {
        if (!canSeek()) return;
        long target = Math.max(0, Math.min(position, duration()));
        ended = false;
        caption.accept("");
        if (seeking) queuedSeek = target;
        else {
            seeking = true;
            seekTarget = target;
            try {
                decoder.seekTo(target, MediaPlayer.SEEK_CLOSEST);
            } catch (IllegalStateException unavailable) {
                seeking = false;
            }
        }
        changed.run();
    }

    private void seekComplete(MediaPlayer player) {
        if (decoder != player) return;
        seeking = false;
        if (queuedSeek >= 0) {
            long target = queuedSeek;
            queuedSeek = -1;
            seekTo(target);
        } else {
            savedPosition = view.getCurrentPosition();
            startWhenReady();
            changed.run();
        }
    }

    private void startWhenReady() {
        if (decoder == null || !wantsPlay || seeking || isPlaying()) return;
        if (audio != null && !hasFocus) {
            hasFocus = audio.requestAudioFocus(focus) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED;
            if (!hasFocus) {
                wantsPlay = false;
                return;
            }
        }
        view.start();
        applySpeed();
    }

    private void focusChanged(int change) {
        if (!opened) return;
        if (change == AudioManager.AUDIOFOCUS_GAIN) {
            hasFocus = true;
            if (resumeOnFocus) {
                wantsPlay = true;
                resumeOnFocus = false;
                startWhenReady();
            }
        } else if (change == AudioManager.AUDIOFOCUS_LOSS_TRANSIENT
                || change == AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK) {
            resumeOnFocus |= wantsPlay;
            wantsPlay = false;
            if (decoder != null) view.pause();
        } else if (change == AudioManager.AUDIOFOCUS_LOSS) {
            pause();
            return;
        }
        changed.run();
    }

    private void abandonFocus() {
        if (hasFocus && audio != null) audio.abandonAudioFocusRequest(focus);
        hasFocus = false;
    }

    float speed() { return speed; }

    void speed(float value) {
        speed = value;
        if (isPlaying()) applySpeed();
    }

    private void applySpeed() {
        try {
            PlaybackParams parameters = decoder.getPlaybackParams();
            if (parameters.getSpeed() != speed) decoder.setPlaybackParams(parameters.setSpeed(speed));
        } catch (IllegalArgumentException | IllegalStateException unsupported) {
            speed = 1f;
        }
    }

    List<Track> tracks(boolean subtitles) {
        List<Track> matches = new ArrayList<>();
        if (decoder == null) return matches;
        for (int i = 0; i < tracks.length; i++) {
            if (matches(tracks[i], subtitles)) matches.add(new Track(i, tracks[i].getLanguage()));
        }
        return matches;
    }

    private static boolean matches(MediaPlayer.TrackInfo info, boolean subtitles) {
        int type = info.getTrackType();
        return subtitles ? type == SUBTITLE || type == TIMED_TEXT : type == AUDIO;
    }

    int selectedTrack(boolean subtitles) {
        if (decoder == null) return -1;
        int selected = decoder.getSelectedTrack(subtitles ? SUBTITLE : AUDIO);
        return subtitles && selected < 0 ? decoder.getSelectedTrack(TIMED_TEXT) : selected;
    }

    boolean selectTrack(boolean subtitles, int index) {
        if (decoder == null || index >= tracks.length || index < -1) return false;
        if (index >= 0 && !matches(tracks[index], subtitles)) return false;
        try {
            if (subtitles) {
                caption.accept("");
                for (int type : new int[]{SUBTITLE, TIMED_TEXT}) {
                    int selected = decoder.getSelectedTrack(type);
                    if (selected >= 0 && selected != index) decoder.deselectTrack(selected);
                }
            }
            if (index >= 0) decoder.selectTrack(index);
            if (subtitles) subtitleIndex = index;
            else audioIndex = index;
            return true;
        } catch (RuntimeException unsupported) {
            return false;
        }
    }

    void close() {
        opened = false;
        decoder = null;
        seeking = false;
        queuedSeek = -1;
        resumeOnFocus = false;
        tracks = new MediaPlayer.TrackInfo[0];
        abandonFocus();
        view.stopPlayback();
        caption.accept("");
    }
}
