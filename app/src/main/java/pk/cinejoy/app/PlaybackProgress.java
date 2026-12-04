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

    void save(long id, Uri uri, long position, boolean finished) {
        String key = key(id, uri);
        if (finished || position < 1000) {
            if (preferences.contains(key)) preferences.edit().remove(key).apply();
        } else if (preferences.getLong(key, 0) != position) {
            preferences.edit().putLong(key, position).apply();
        }
    }

    private static String key(long id, Uri uri) {
        return id == 0 ? uri.toString() : "download:" + id;
    }
}
