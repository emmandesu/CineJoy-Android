package pk.cinejoy.app;

import android.app.Activity;
import android.os.Handler;
import android.os.Looper;
import android.widget.LinearLayout;
import androidx.mediarouter.media.MediaRouter;
import com.google.android.gms.cast.*;
import com.google.android.gms.cast.framework.*;
import com.google.android.gms.cast.framework.media.RemoteMediaClient;
import com.google.android.gms.common.ConnectionResult;
import com.google.android.gms.common.GoogleApiAvailability;
import java.net.InetAddress;
import java.util.Collections;
import java.util.concurrent.Executor;
import java.util.function.Consumer;

/** One user-selected receiver and item. The TV decodes media, the phone is its remote. */
final class DirectCast implements SessionManagerListener<CastSession> {
    interface Source {
        void read(Consumer<CastItem> callback);
        void pause();
        void returnToPhone(long position);
    }

    private static final Executor IO = r -> new Thread(r, "CineJoy Cast setup").start();
    private final Activity activity;
    private final Source source;
    private final Runnable refresh;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Runnable timeout = () -> fail("TV didn’t start playback. Check Wi-Fi or try another source.");
    private final MediaRouter.Callback discovery = new MediaRouter.Callback() {
        @Override public void onRouteAdded(MediaRouter r, MediaRouter.RouteInfo route) { refresh.run(); }
        @Override public void onRouteRemoved(MediaRouter r, MediaRouter.RouteInfo route) { refresh.run(); }
        @Override public void onRouteChanged(MediaRouter r, MediaRouter.RouteInfo route) { refresh.run(); }
    };
    private final RemoteMediaClient.Callback changes = new RemoteMediaClient.Callback() {
        @Override public void onStatusUpdated() { updatePlayback(); }
    };
    private MediaRouter router;
    private CastContext context;
    private SessionManager manager;
    private CastSession session;
    private RemoteMediaClient client;
    private CastFileServer server;
    private CastDevice target;
    private CastItem pending;
    private String mediaUrl, error;
    private int generation;
    private boolean closed, playingOnTV, subtitles, captionsActive;
    private long position;
    private final RemoteMediaClient.ProgressListener progress = (ms, duration) -> {
        if (playingOnTV && ms >= 0) position = ms;
    };

    DirectCast(Activity activity, Source source, Runnable refresh) {
        this.activity = activity;
        this.source = source;
        this.refresh = refresh;
    }

    void discover() {
        try {
            if (GoogleApiAvailability.getInstance().isGooglePlayServicesAvailable(activity)
                    != ConnectionResult.SUCCESS) {
                error = "Google Cast requires Google Play services.";
                return;
            }
            CastContext.getSharedInstance(activity.getApplicationContext(), IO).addOnCompleteListener(task -> {
                if (closed) return;
                if (task.isSuccessful()) {
                    try {
                        context = task.getResult();
                        manager = context.getSessionManager();
                        manager.addSessionManagerListener(this, CastSession.class);
                        router = MediaRouter.getInstance(activity);
                        router.addCallback(context.getMergedSelector(), discovery, MediaRouter.CALLBACK_FLAG_PERFORM_ACTIVE_SCAN);
                    } catch (RuntimeException failed) {
                        error = "Google Cast is unavailable on this device.";
                    }
                } else error = "Google Cast is unavailable on this device.";
                refresh.run();
            });
        } catch (RuntimeException unavailable) {
            error = "Google Cast is unavailable on this device.";
        }
    }

    String name() { return target == null ? null : target.getFriendlyName(); }
    boolean active() { return target != null; }
    boolean connecting() { return active() && !playingOnTV; }

    private void note(LinearLayout body, String text) {
        body.addView(GlassUi.label(activity, text, 14, GlassUi.MUTED, false));
        GlassUi.gap(body, 8);
    }

    private void action(LinearLayout body, String icon, String text, Runnable click) {
        body.addView(GlassUi.menuItem(activity, icon, text, false, click), new LinearLayout.LayoutParams(-1, -2));
    }

    void render(LinearLayout body) {
        if (active()) {
            if (playingOnTV) {
                note(body, "Playing on " + name() + ". Close this panel to return to your phone.");
                if (client.isPaused()) action(body, "play", "Play", () -> { if (client != null) client.play(); });
                else action(body, "pause", "Pause", () -> { if (client != null) client.pause(); });
                action(body, "skip-back", "Back 10 seconds", () -> seek(-10000));
                action(body, "skip-forward", "Forward 10 seconds", () -> seek(10000));
                if (subtitles) action(body, "subtitles", captionsActive ? "Turn subtitles off" : "Turn subtitles on",
                        this::toggleCaptions);
                if (error != null) note(body, error);
            } else note(body, "Connecting to " + name() + "…");
            action(body, "close", playingOnTV ? "Stop casting" : "Cancel connection", () -> finish(true));
            return;
        }
        note(body, error != null ? error : "Google Cast · Play directly on your TV over Wi-Fi.");
        if (router == null || context == null) return;
        int count = 0;
        for (MediaRouter.RouteInfo route : router.getRoutes()) {
            if (!route.isEnabled() || !route.matchesSelector(context.getMergedSelector())) continue;
            if (route.getExtras() == null) continue;
            CastDevice device = CastDevice.getFromBundle(route.getExtras());
            if (device == null || !device.hasCapability(CastDevice.CAPABILITY_VIDEO_OUT)) continue;
            action(body, "cast", route.getName(), () -> select(route, device));
            count++;
        }
        if (count == 0 && error == null) note(body, "Looking for Google Cast TVs on this network…");
    }

    private void select(MediaRouter.RouteInfo route, CastDevice device) {
        if (closed || active()) return;
        target = device;
        error = null;
        int request = ++generation;
        handler.postDelayed(timeout, 30000);
        refresh.run();
        source.read(item -> {
            if (!valid(request)) return;
            if (item == null) {
                fail("This video has no shareable stream. Try another source or use screen mirroring.");
                return;
            }
            pending = item;
            try {
                CastSession current = manager.getCurrentCastSession();
                if (matches(current) && current.isConnected()) load(current);
                else route.select();
            } catch (RuntimeException failed) { fail("Couldn’t connect to this TV."); }
        });
    }

    private boolean valid(int request) { return !closed && active() && request == generation; }
    private boolean matches(CastSession s) {
        return active() && s != null && s.getCastDevice() != null
                && target.getDeviceId().equals(s.getCastDevice().getDeviceId());
    }

    private void load(CastSession connected) {
        if (!matches(connected) || pending == null || closed) return;
        session = connected;
        CastItem item = pending;
        pending = null;
        int request = generation;
        InetAddress receiver = target.getInetAddress();
        IO.execute(() -> {
            try {
                CastFileServer local = item.serve(activity.getContentResolver(), receiver);
                handler.post(() -> {
                    if (!valid(request)) {
                        if (local != null) local.close();
                        return;
                    }
                    server = local;
                    try { send(item, request); }
                    catch (RuntimeException failed) { fail("Couldn’t send the video to your TV."); }
                });
            } catch (Exception failed) {
                handler.post(() -> {
                    if (valid(request)) fail("TV can’t reach this file. Check Wi-Fi or use screen mirroring.");
                });
            }
        });
    }

    private void send(CastItem item, int request) {
        client = session.getRemoteMediaClient();
        if (client == null) { fail("TV media controls unavailable."); return; }
        mediaUrl = item.file == null ? item.url : server.video();
        position = item.position;
        subtitles = captionsActive = item.captions != null;
        if (!subtitles && item.subtitleSelected) error = "This subtitle track needs screen mirroring.";
        MediaLoadRequestData requestData = request(item, mediaUrl, subtitles ? server.subtitles() : null);
        client.registerCallback(changes);
        client.load(requestData).setResultCallback(result -> {
            if (!valid(request)) return;
            if (!result.getStatus().isSuccess()) fail("TV couldn’t open this source. Try another format or mirror your screen.");
            else updatePlayback();
        });
    }

    static MediaLoadRequestData request(CastItem item, String mediaUrl, String subtitleUrl) {
        MediaMetadata meta = new MediaMetadata(MediaMetadata.MEDIA_TYPE_MOVIE);
        meta.putString(MediaMetadata.KEY_TITLE, item.title);
        MediaInfo.Builder info = new MediaInfo.Builder(mediaUrl).setContentUrl(mediaUrl).setContentType(item.type)
                .setStreamType(MediaInfo.STREAM_TYPE_BUFFERED).setMetadata(meta);
        MediaLoadRequestData.Builder load = new MediaLoadRequestData.Builder()
                .setAutoplay(true).setCurrentTime(item.position);
        if (subtitleUrl != null) {
            MediaTrack track = new MediaTrack.Builder(1, MediaTrack.TYPE_TEXT)
                    .setSubtype(MediaTrack.SUBTYPE_SUBTITLES).setName("CineJoy subtitles")
                    .setLanguage("und").setContentType("text/vtt").setContentId(subtitleUrl).build();
            info.setMediaTracks(Collections.singletonList(track));
            load.setActiveTrackIds(new long[]{1});
        }
        return load.setMediaInfo(info.build()).build();
    }

    private void updatePlayback() {
        if (client == null || !active()) return;
        MediaInfo media = client.getMediaInfo();
        if (media == null || !mediaUrl.equals(media.getContentId())) {
            if (playingOnTV) finish(false);
            return;
        }
        if (client.getPlayerState() == MediaStatus.PLAYER_STATE_IDLE) {
            if (client.getIdleReason() == MediaStatus.IDLE_REASON_ERROR) fail("The TV can’t play this stream or format.");
            else if (playingOnTV) {
                if (client.getIdleReason() == MediaStatus.IDLE_REASON_FINISHED) position = 0;
                finish(false);
            }
            return;
        }
        if (client.isPlaying() || client.isPaused()) {
            handler.removeCallbacks(timeout);
            if (!playingOnTV) {
                playingOnTV = true;
                source.pause();
                client.addProgressListener(progress, 2000);
            }
            position = client.getApproximateStreamPosition();
        }
        refresh.run();
    }

    private void seek(long delta) {
        if (client == null) return;
        long ms = Math.max(0, client.getApproximateStreamPosition() + delta);
        if (client.getStreamDuration() > 0) ms = Math.min(ms, client.getStreamDuration());
        client.seek(new MediaSeekOptions.Builder().setPosition(ms).build());
    }

    private void toggleCaptions() {
        if (client == null) return;
        boolean enable = !captionsActive;
        int request = generation;
        client.setActiveMediaTracks(enable ? new long[]{1} : new long[0]).setResultCallback(result -> {
            if (!valid(request)) return;
            if (result.getStatus().isSuccess()) captionsActive = enable;
            else error = "TV couldn’t change subtitles.";
            refresh.run();
        });
    }

    private void fail(String message) {
        error = message;
        finish(true);
    }

    private void finish(boolean end) {
        if (!active()) return;
        generation++;
        handler.removeCallbacks(timeout);
        boolean restore = playingOnTV;
        playingOnTV = false;
        if (client != null) {
            if (end && restore && (client.isPlaying() || client.isPaused()))
                position = client.getApproximateStreamPosition();
            if (restore) client.removeProgressListener(progress);
            client.unregisterCallback(changes);
        }
        CastSession current = manager == null ? null : manager.getCurrentCastSession();
        boolean ownsSession = current != null && (session == current || (pending != null && matches(current)));
        target = null;
        session = null;
        client = null;
        pending = null;
        if (server != null) server.close();
        server = null;
        if (end && ownsSession) manager.endCurrentSession(true);
        if (restore) source.returnToPhone(position);
        if (!closed) refresh.run();
    }

    void close() {
        closed = true;
        finish(true);
        if (router != null) router.removeCallback(discovery);
        if (manager != null) manager.removeSessionManagerListener(this, CastSession.class);
    }

    @Override public void onSessionStarted(CastSession s, String id) { load(s); }
    @Override public void onSessionResumed(CastSession s, boolean suspended) {
        if (session == s && client != null) {
            if (playingOnTV) handler.removeCallbacks(timeout);
            updatePlayback();
        } else load(s);
    }
    @Override public void onSessionStartFailed(CastSession s, int reason) {
        if (active() && pending != null) fail("Google Cast connection failed.");
    }
    @Override public void onSessionEnded(CastSession s, int reason) {
        if (s == session) finish(false);
    }
    @Override public void onSessionSuspended(CastSession s, int reason) {
        if (s == session) {
            handler.removeCallbacks(timeout);
            handler.postDelayed(timeout, 30000);
        }
    }
    @Override public void onSessionStarting(CastSession s) {}
    @Override public void onSessionEnding(CastSession s) {}
    @Override public void onSessionResuming(CastSession s, String id) {}
    @Override public void onSessionResumeFailed(CastSession s, int reason) { if (s == session) finish(false); }
}
