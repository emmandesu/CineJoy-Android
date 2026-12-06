package pk.cinejoy.app;

import android.content.Context;
import android.content.SharedPreferences;
import android.net.Uri;

/** View history for offline files. Download IDs survive changes to the display name and file URI. */
final class PlaybackProgress {
    private final SharedPreferences preferences;

    PlaybackProgress(Context context) {
        preferences = context.getSharedPreferences("offline-playback", Context.MODE_PRIVATE);
    }

    long position(long id, Uri uri) {
        return preferences.getLong(key(id, uri), 0);
    }

    long duration(long id, Uri uri, long fallback) {
        return preferences.getLong("duration:" + key(id, uri), fallback);
    }

    void save(long id, Uri uri, long position, long duration, boolean finished) {
        if (finished || position < 1000) {
            clear(id, uri);
            return;
        }
        String key = key(id, uri);
        String durationKey = "duration:" + key;
        boolean durationChanged = duration > 0 && duration != preferences.getLong(durationKey, 0);
        if (preferences.getLong(key, 0) == position && !durationChanged) return;
        SharedPreferences.Editor editor = preferences.edit().putLong(key, position);
        if (durationChanged) editor.putLong(durationKey, duration);
        editor.apply();
    }

    void clear(long id, Uri uri) {
        String key = key(id, uri);
        String durationKey = "duration:" + key;
        if (preferences.contains(key) || preferences.contains(durationKey)) {
            preferences.edit().remove(key).remove(durationKey).apply();
        }
    }

    private static String key(long id, Uri uri) {
        return id == 0 ? uri.toString() : "download:" + id;
    }
}
