package pk.cinejoy.app;

import android.app.DownloadManager;
import android.content.ContentResolver;
import android.content.Context;
import android.content.SharedPreferences;
import android.database.Cursor;
import android.media.MediaMetadataRetriever;
import android.net.Uri;
import android.os.ParcelFileDescriptor;
import android.provider.OpenableColumns;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/** Reads CineJoy's DownloadManager records and files explicitly selected in Android's picker. */
final class DownloadLibrary {
    private static final String PICKED_FILES = "picked-files";
    private static final String HIDDEN_FAILURES = "hidden-failures";
    private final Context context;
    private final DownloadManager manager;
    private final SharedPreferences preferences;
    private final Map<Uri, Metadata> metadata = new HashMap<>();

    DownloadLibrary(Context context, DownloadManager manager) {
        this.context = context;
        this.manager = manager;
        preferences = context.getSharedPreferences("downloads", Context.MODE_PRIVATE);
    }

    static final class Entry {
        final long id;
        final Uri uri;
        final String title;
        final String mime;
        final int status;
        final int reason;
        final long bytes;
        final long size;
        final long durationMs;

        Entry(long id, Uri uri, String title, String mime, int status, int reason,
              long bytes, long size, long durationMs) {
            this.id = id;
            this.uri = uri;
            this.title = title;
            this.mime = mime;
            this.status = status;
            this.reason = reason;
            this.bytes = bytes;
            this.size = size;
            this.durationMs = durationMs;
        }

        boolean complete() { return status == DownloadManager.STATUS_SUCCESSFUL; }
        boolean failed() { return status == DownloadManager.STATUS_FAILED; }
        boolean playable() { return complete() && uri != null && isMedia(title, mime); }

        @Override public boolean equals(Object other) {
            if (!(other instanceof Entry)) return false;
            Entry entry = (Entry) other;
            return id == entry.id && status == entry.status && reason == entry.reason
                    && bytes == entry.bytes && size == entry.size && durationMs == entry.durationMs
                    && title.equals(entry.title) && Objects.equals(mime, entry.mime)
                    && Objects.equals(uri, entry.uri);
        }

        @Override public int hashCode() {
            return Objects.hash(id, uri, title, mime, status, reason, bytes, size, durationMs);
        }
    }

    private static final class Metadata {
        final long size;
        final long durationMs;
        final long modified;
        Metadata(long size, long durationMs, long modified) {
            this.size = size;
            this.durationMs = durationMs;
            this.modified = modified;
        }
    }

    List<Entry> entries() {
        List<Entry> entries = new ArrayList<>();
        Set<String> hidden = preferences.getStringSet(HIDDEN_FAILURES, Collections.emptySet());
        // An ordinary app can only query the records it owns. This also recovers older records
        // even when their saved ID is missing from the app's preferences.
        try (Cursor cursor = manager.query(new DownloadManager.Query())) {
            if (cursor != null) {
                while (cursor.moveToNext() && !Thread.currentThread().isInterrupted()) {
                    long id = number(cursor, DownloadManager.COLUMN_ID);
                    int status = (int) number(cursor, DownloadManager.COLUMN_STATUS);
                    if (status == DownloadManager.STATUS_FAILED && hidden.contains(Long.toString(id))) continue;
                    long bytes = number(cursor, DownloadManager.COLUMN_BYTES_DOWNLOADED_SO_FAR);
                    long size = number(cursor, DownloadManager.COLUMN_TOTAL_SIZE_BYTES);
                    int reason = (int) number(cursor, DownloadManager.COLUMN_REASON);
                    String title = text(cursor, DownloadManager.COLUMN_TITLE, "Downloaded file");
                    String mime = text(cursor, DownloadManager.COLUMN_MEDIA_TYPE, null);
                    if (status == DownloadManager.STATUS_SUCCESSFUL) {
                        Uri uri = manager.getUriForDownloadedFile(id);
                        if (uri == null) continue;
                        long modified = number(cursor, DownloadManager.COLUMN_LAST_MODIFIED_TIMESTAMP);
                        Metadata info = fileMetadata(uri, title, mime, size >= 0 ? size : bytes, modified);
                        if (info != null) entries.add(new Entry(id, uri, title, mime, status, reason,
                                bytes, info.size, info.durationMs));
                    } else {
                        entries.add(new Entry(id, null, title, mime, status, reason, bytes, size, -1));
                    }
                }
            }
        }
        for (String saved : preferences.getStringSet(PICKED_FILES, Collections.emptySet())) {
            if (Thread.currentThread().isInterrupted()) break;
            Uri uri = Uri.parse(saved);
            if (entries.stream().anyMatch(entry -> uri.equals(entry.uri))) continue;
            Entry picked = selectedFile(uri);
            if (picked != null) entries.add(picked);
        }
        Set<Uri> current = new HashSet<>();
        for (Entry entry : entries) if (entry.uri != null) current.add(entry.uri);
        metadata.keySet().retainAll(current);
        return entries;
    }

    Entry selectedFile(Uri uri) {
        if (!ContentResolver.SCHEME_CONTENT.equals(uri.getScheme())) return null;
        ContentResolver resolver = context.getContentResolver();
        String title = "Downloaded file";
        long size = -1;
        try {
            try (Cursor cursor = resolver.query(uri,
                    new String[]{OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE}, null, null, null)) {
                if (cursor != null && cursor.moveToFirst()) {
                    title = text(cursor, OpenableColumns.DISPLAY_NAME, title);
                    size = number(cursor, OpenableColumns.SIZE);
                }
            }
            String mime = resolver.getType(uri);
            Metadata info = fileMetadata(uri, title, mime, size, 0);
            return info == null ? null : new Entry(0, uri, title, mime, DownloadManager.STATUS_SUCCESSFUL,
                    0, info.size, info.size, info.durationMs);
        } catch (RuntimeException e) {
            return null;
        }
    }

    void remember(Uri uri) {
        Set<String> files = new HashSet<>(preferences.getStringSet(PICKED_FILES, Collections.emptySet()));
        files.add(uri.toString());
        preferences.edit().putStringSet(PICKED_FILES, files).apply();
    }

    void hideFailure(long id) {
        Set<String> hidden = new HashSet<>(preferences.getStringSet(HIDDEN_FAILURES, Collections.emptySet()));
        hidden.add(Long.toString(id));
        preferences.edit().putStringSet(HIDDEN_FAILURES, hidden).apply();
    }

    private Metadata fileMetadata(Uri uri, String title, String mime, long size, long modified) {
        if (!ContentResolver.SCHEME_CONTENT.equals(uri.getScheme())) return null;
        // Check file visibility even for cached metadata. A moved or deleted file should disappear.
        try (ParcelFileDescriptor file = context.getContentResolver().openFileDescriptor(uri, "r")) {
            if (file == null) return null;
            long actualSize = file.getStatSize();
            if (actualSize >= 0) size = actualSize;
            Metadata known = metadata.get(uri);
            if (known != null && known.size == size && known.modified == modified) return known;
            long duration = -1;
            if (isMedia(title, mime)) {
                MediaMetadataRetriever retriever = new MediaMetadataRetriever();
                try {
                    retriever.setDataSource(file.getFileDescriptor());
                    String value = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION);
                    if (value != null) duration = Long.parseLong(value);
                } catch (RuntimeException unsupported) {
                    // Another player may still be able to open a file without metadata.
                } finally {
                    try { retriever.release(); } catch (IOException | RuntimeException ignored) { }
                }
            }
            Metadata info = new Metadata(size, duration, modified);
            metadata.put(uri, info);
            return info;
        } catch (IOException | RuntimeException unavailable) {
            return null;
        }
    }

    static boolean isMedia(String title, String mime) {
        String name = title.toLowerCase(Locale.ROOT);
        int dot = name.lastIndexOf('.');
        String extension = dot < 0 ? "" : name.substring(dot + 1);
        switch (extension) {
            case "m3u": case "m3u8": case "mpd": case "pls":
                return false;
            case "mp4": case "m4v": case "mkv": case "webm": case "mov": case "avi": case "3gp":
            case "ts": case "mpeg": case "mpg": case "flv": case "ogv":
            case "mp3": case "m4a": case "aac": case "flac": case "ogg": case "opus": case "wav":
                return true;
            default:
                String type = mime == null ? "" : mime.toLowerCase(Locale.ROOT);
                return (type.startsWith("video/") || type.startsWith("audio/"))
                        && !type.contains("mpegurl") && !type.contains("scpls");
        }
    }

    static String duration(long milliseconds) {
        if (milliseconds < 0) return "Duration unavailable";
        long seconds = milliseconds / 1000;
        if (seconds >= 3600) {
            return String.format(Locale.US, "%d:%02d:%02d", seconds / 3600, seconds / 60 % 60, seconds % 60);
        }
        return String.format(Locale.US, "%d:%02d", seconds / 60, seconds % 60);
    }

    private static long number(Cursor cursor, String column) {
        int index = cursor.getColumnIndex(column);
        return index >= 0 && !cursor.isNull(index) ? cursor.getLong(index) : -1;
    }

    private static String text(Cursor cursor, String column, String fallback) {
        int index = cursor.getColumnIndex(column);
        String value = index >= 0 ? cursor.getString(index) : null;
        return value == null || value.trim().isEmpty() ? fallback : value;
    }
}
