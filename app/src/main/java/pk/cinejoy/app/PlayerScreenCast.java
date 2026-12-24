package pk.cinejoy.app;

import android.app.Activity;
import android.app.Dialog;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.media.MediaRouter;
import android.media.MediaRouter.RouteInfo;
import android.provider.Settings;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;
import java.util.function.Consumer;

/** Direct media playback first, Android display mirroring as an explicit fallback. */
final class PlayerScreenCast extends MediaRouter.SimpleCallback {
    private static final int VIDEO = MediaRouter.ROUTE_TYPE_LIVE_VIDEO;
    private final Activity activity;
    interface Status { void changed(String device, boolean connecting); }
    private final Status status;
    private final MediaRouter router;
    private Consumer<Dialog> addSubtitles;
    private boolean started;
    private Dialog picker;
    private DirectCast.Source source;
    private DirectCast direct;

    void source(DirectCast.Source source) { this.source = source; }

    boolean remote() { return direct != null && direct.active(); }

    private void releaseDirect() {
        DirectCast previous = direct;
        direct = null;
        if (previous != null) previous.close();
    }

    void destroy() {
        releaseDirect();
        stop();
    }

    PlayerScreenCast(Activity activity, Status status) {
        this.activity = activity;
        this.status = status;
        router = activity.getSystemService(MediaRouter.class);
    }

    void start() {
        started = true;
        observe();
    }

    void stop() {
        started = false;
        if (router != null) router.removeCallback(this);
        if (remote()) return;
        releaseDirect();
        if (picker != null) picker.dismiss();
        picker = null;
        addSubtitles = null;
    }

    void show(Dialog dialog, Consumer<Dialog> addSubtitles) {
        this.addSubtitles = addSubtitles;
        picker = dialog;
        if (source != null) {
            direct = new DirectCast(activity, source, this::refresh);
            direct.discover();
        }
        observe();
        dialog.show();
    }

    void dismissed(Dialog dialog) {
        if (picker != dialog) return;
        picker = null;
        releaseDirect();
        addSubtitles = null;
        observe();
    }

    private void observe() {
        // Changing an existing callback only adds flags, so remove it to end active discovery.
        if (router != null) {
            router.removeCallback(this);
            if (started) {
                try {
                    router.addCallback(VIDEO, this, picker == null ? 0 : MediaRouter.CALLBACK_FLAG_PERFORM_ACTIVE_SCAN);
                } catch (SecurityException restricted) {
                    // Some devices allow only the system Cast screen to discover displays.
                    router.removeCallback(this);
                }
            }
        }
        refresh();
    }

    private boolean videoRoute(RouteInfo route) {
        return route != null && route != router.getDefaultRoute() && (route.getSupportedTypes() & VIDEO) != 0;
    }

    private RouteInfo selected() {
        RouteInfo route = router == null ? null : router.getSelectedRoute(VIDEO);
        return videoRoute(route) ? route : null;
    }

    void playbackChanged() {
        if (picker != null && !remote()) refresh();
    }

    private void refresh() {
        RouteInfo active = selected();
        boolean connecting = active != null && active.isConnecting();
        if (remote()) status.changed(direct.name(), direct.connecting());
        else status.changed(active == null ? null : active.getName().toString(), connecting);
        if (picker == null) return;

        LinearLayout content = GlassUi.content(picker);
        content.removeAllViews();
        if (remote()) {
            direct.render(content);
            return;
        }
        if (active != null) {
            message(content, (connecting ? "Connecting to " : "Casting to ") + active.getName());
            action(content, "close", connecting ? "Cancel connection" : "Stop casting", () -> {
                if (active == selected()) select(router.getDefaultRoute());
                else refresh();
            });
        } else {
            if (direct != null) direct.render(content);
            if (addSubtitles != null) addSubtitles.accept(picker);
            GlassUi.gap(content, 12);
            message(content, "Screen mirroring · May lag and show phone notifications.");
        }

        if (router != null) {
            for (int i = 0; i < router.getRouteCount(); i++) {
                RouteInfo route = router.getRouteAt(i);
                if (!videoRoute(route) || route == active || !route.isEnabled()) continue;
                action(content, "cast", "Mirror to " + route.getName(), () -> select(route));
            }
        }

        action(content, "sliders", "Screen mirroring settings", this::settings);
        if (active != null && addSubtitles != null) addSubtitles.accept(picker);
    }

    private void message(LinearLayout content, String text) {
        TextView label = GlassUi.label(activity, text, 14, GlassUi.MUTED, false);
        label.setLineSpacing(GlassUi.dp(activity, 3), 1);
        content.addView(label);
        GlassUi.gap(content, 10);
    }

    private void action(LinearLayout content, String icon, String title, Runnable click) {
        content.addView(GlassUi.menuItem(activity, icon, title, false, click),
                new LinearLayout.LayoutParams(-1, -2));
    }

    private void select(RouteInfo route) {
        if (picker == null) return;
        try {
            if (route.isEnabled()) {
                router.selectRoute(VIDEO, route);
                if (router.getSelectedRoute(VIDEO) == route) {
                    refresh();
                    picker.dismiss();
                    return;
                }
            }
        } catch (SecurityException | IllegalArgumentException unavailable) {
            // A route may disappear or require confirmation in Android settings.
        }
        settings();
    }

    private void settings() {
        if (picker == null) return;
        for (String action : new String[]{Settings.ACTION_CAST_SETTINGS, "android.settings.WIFI_DISPLAY_SETTINGS"}) {
            try {
                activity.startActivity(new Intent(action));
                picker.dismiss();
                return;
            } catch (ActivityNotFoundException | SecurityException unavailable) {
                // Try the older wireless display panel on manufacturer builds.
            }
        }
        Toast.makeText(activity, "Open Quick Settings and tap Cast or Screen mirroring.", Toast.LENGTH_LONG).show();
    }

    @Override public void onRouteSelected(MediaRouter r, int type, RouteInfo route) { refresh(); }
    @Override public void onRouteUnselected(MediaRouter r, int type, RouteInfo route) { refresh(); }
    @Override public void onRouteChanged(MediaRouter r, RouteInfo route) { refresh(); }
    @Override public void onRouteAdded(MediaRouter r, RouteInfo route) { refresh(); }
    @Override public void onRouteRemoved(MediaRouter r, RouteInfo route) { refresh(); }
}
