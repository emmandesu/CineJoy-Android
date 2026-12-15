package pk.cinejoy.app;

import android.app.DownloadManager;
import android.content.ContentResolver;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.media.MediaMetadataRetriever;
import android.net.Uri;
import android.os.Environment;
import android.os.ParcelFileDescriptor;
import android.os.Process;
import android.os.StatFs;
import android.provider.DocumentsContract;
import android.provider.OpenableColumns;
import android.util.AtomicFile;
import android.util.LruCache;
import android.webkit.MimeTypeMap;
import java.io.File;
import java.io.FileOutputStream;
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
import org.json.JSONException;
import org.json.JSONObject;

/** Reads CineJoy's DownloadManager records and files explicitly selected in Android's picker. */
final class DownloadLibrary {
    private static final String PICKED_FILES = "picked-files";
    private static final String HIDDEN_FAILURES = "hidden-failures";
    private static final String POSTER_GRID = "poster-grid";
    private final Context context;
    private final DownloadManager manager;
    private final SharedPreferences preferences;
    private final Map<Uri, Metadata> metadata = new HashMap<>();
    // Decoded covers are shared between the visible cards and the details page.
    private final LruCache<String, Bitmap> covers = new LruCache<String, Bitmap>(
            (int) Math.min(24 * 1024 * 1024, Runtime.getRuntime().maxMemory() / 12)) {
        @Override protected int sizeOf(String name, Bitmap bitmap) { return bitmap.getAllocationByteCount(); }
    };
    void trimArtwork() { covers.evictAll(); }

    private final File artwork;

    DownloadLibrary(Context context, DownloadManager manager) {
        this.context = context;
        this.manager = manager;
        preferences = context.getSharedPreferences("downloads", Context.MODE_PRIVATE);
        artwork = new File(context.getFilesDir(), "download-covers");
    }

    static final class Entry {
        final long id;
        final long added;
        final Uri uri;
        final String title;
        final String filename;
        final String mime;
        final int status;
        final int reason;
        final long bytes;
        final long size;
        final long durationMs;
        final long fileDurationMs;
        final DownloadMetadata movie;
        final Bitmap cover;
        final Bitmap backdrop;
        final DownloadMedia media;
        final int width;
        final int height;

        Entry(long id, Uri uri, String title, String mime, int status, int reason,
              long bytes, long size, long durationMs, DownloadMetadata movie, Bitmap cover) {
            this(id, uri, title, mime, status, reason, bytes, size, durationMs, movie, cover, null, null, null, 0, 0);
        }

        Entry(long id, Uri uri, String title, String mime, int status, int reason,
              long bytes, long size, long durationMs, DownloadMetadata movie, Bitmap cover,
              Bitmap backdrop, DownloadMedia media, String label, int width, int height) {
            this(id, uri, title, mime, status, reason, bytes, size, durationMs, movie, cover, backdrop,
                    media, label, width, height, id < 0 ? -id : 0);
        }

        private Entry(long id, Uri uri, String title, String mime, int status, int reason,
              long bytes, long size, long durationMs, DownloadMetadata movie, Bitmap cover,
              Bitmap backdrop, DownloadMedia media, String label, int width, int height, long added) {
            this.added = added;
            this.id = id;
            this.uri = uri;
            this.title = label != null ? label : movie != null ? movie.title : title;
            filename = title;
            this.mime = mime;
            this.status = status;
            this.reason = reason;
            this.bytes = bytes;
            this.size = size;
            fileDurationMs = durationMs;
            this.durationMs = movie != null && movie.durationMs > 0 ? movie.durationMs : durationMs;
            this.movie = movie;
            this.cover = cover;
            this.backdrop = backdrop;
            this.media = media;
            this.width = width;
            this.height = height;
        }

        boolean complete() { return status == DownloadManager.STATUS_SUCCESSFUL; }
        boolean failed() { return status == DownloadManager.STATUS_FAILED; }
        boolean playable() { return complete() && uri != null && (media != null || isMedia(filename, mime)); }
        String quality() { return videoQuality(width, height); }

        @Override public boolean equals(Object other) {
            if (!(other instanceof Entry)) return false;
            Entry entry = (Entry) other;
            return bytes == entry.bytes && size == entry.size && sameDetails(entry);
        }

        boolean sameDetails(Entry entry) {
            return id == entry.id && status == entry.status && reason == entry.reason
                    && durationMs == entry.durationMs && fileDurationMs == entry.fileDurationMs
                    && title.equals(entry.title)
                    && Objects.equals(filename, entry.filename) && Objects.equals(mime, entry.mime)
                    && media == entry.media && width == entry.width && height == entry.height
                    && Objects.equals(movie == null ? null : movie.json(),
                            entry.movie == null ? null : entry.movie.json())
                    && cover == entry.cover && backdrop == entry.backdrop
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
        final String mime;
        final DownloadMedia media;
        final String embeddedTitle;
        final int width;
        final int height;
        Metadata(long size, long durationMs, long modified, String mime, DownloadMedia media,
                 String embeddedTitle, int width, int height) {
            this.size = size;
            this.durationMs = durationMs;
            this.modified = modified;
            this.mime = mime;
            this.media = media;
            this.embeddedTitle = embeddedTitle;
            this.width = width;
            this.height = height;
        }
    }

    static String videoQuality(int width, int height) {
        if (width <= 0 || height <= 0) return "";
        int shorter = Math.min(width, height);
        int longer = Math.max(width, height);
        // The long edge also identifies cropped, widescreen encodes.
        if (shorter >= 1080 || longer >= 1920) return "UHD";
        if (shorter >= 720 || longer >= 1280) return "HD";
        return "SD";
    }

    DownloadShelf.Sort sort() {
        return DownloadShelf.Sort.read(preferences.getString("shelf-sort", ""));
    }

    void sort(DownloadShelf.Sort sort) {
        preferences.edit().putString("shelf-sort", sort.name()).apply();
    }

    boolean posterGrid() { return preferences.getBoolean(POSTER_GRID, false); }

    void setPosterGrid(boolean enabled) { preferences.edit().putBoolean(POSTER_GRID, enabled).apply(); }

    static final class Storage {
        final long total;
        final long free;
        final long cineJoy;

        Storage(long total, long free, long cineJoy) {
            this.total = Math.max(0, total);
            this.free = Math.max(0, Math.min(this.total, free));
            this.cineJoy = Math.max(0, Math.min(this.total - this.free, cineJoy));
        }
    }

    Storage storage(List<Entry> entries) {
        long cineJoy = 0;
        for (Entry entry : entries) {
            // Files picked from other apps are shortcuts and belong to other storage usage.
            if (entry.id != 0) cineJoy += Math.max(0, entry.complete() ? entry.size : entry.bytes);
        }
        File folder = context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS);
        if (folder != null) {
            try {
                StatFs volume = new StatFs(folder.getPath());
                return new Storage(volume.getTotalBytes(), volume.getAvailableBytes(), cineJoy);
            } catch (IllegalArgumentException ignored) { }
        }
        return new Storage(0, 0, 0);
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
                    DownloadMetadata movie = movie(id);
                    Bitmap cover = movie == null || status == DownloadManager.STATUS_SUCCESSFUL ? null : cover(id, false);
                    if (status == DownloadManager.STATUS_SUCCESSFUL) {
                        Uri uri = manager.getUriForDownloadedFile(id);
                        if (uri == null) continue;
                        long modified = number(cursor, DownloadManager.COLUMN_LAST_MODIFIED_TIMESTAMP);
                        Metadata info = fileMetadata(uri, title, mime, size >= 0 ? size : bytes, modified, movie);
                        if (info != null) entries.add(completedEntry(id, uri, title, bytes, info, movie, cover));
                    } else {
                        entries.add(new Entry(id, null, title, mime, status, reason, bytes, size, -1, movie, cover));
                    }
                }
            }
        }
        ManagedDownloads managed = ManagedDownloads.get(context);
        for (ManagedDownloads.Job job : managed.entries()) {
            Bitmap cover = job.movie == null || job.state == DownloadManager.STATUS_SUCCESSFUL ? null : cover(job.id, false);
            if (job.state == DownloadManager.STATUS_SUCCESSFUL) {
                Metadata info = fileMetadata(job.uri, job.name, job.mime, job.total, 0, job.movie);
                if (info != null) {
                    managed.repairCompleted(job, info.media);
                    entries.add(completedEntry(job.id, job.uri, job.name, info.size, info, job.movie, cover));
                }
            } else {
                entries.add(new Entry(job.id, null, job.name, job.mime, job.state, job.reason,
                        job.bytes, job.total, -1, job.movie, cover));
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
            Metadata info = fileMetadata(uri, title, mime, size, 0, null);
            return info == null ? null : completedEntry(0, uri, title, info.size, info, null, null);
        } catch (RuntimeException e) {
            return null;
        }
    }

    private Entry completedEntry(long id, Uri uri, String filename, long bytes, Metadata info,
                                 DownloadMetadata movie, Bitmap cover) {
        String label = preferences.getString(titleKey(id, uri), "");
        if (label.isEmpty()) {
            if (movie != null) label = movie.title;
            else if (!info.embeddedTitle.isEmpty()) {
                label = info.embeddedTitle;
                preferences.edit().putString(titleKey(id, uri), label).apply();
            } else label = info.media == null ? filename : info.media.filename(filename);
        }
        return new Entry(id, uri, filename, info.mime, DownloadManager.STATUS_SUCCESSFUL, 0,
                bytes, info.size, info.durationMs, movie, cover,
                null, info.media, label, info.width, info.height,
                id < 0 ? -id : id > 0 ? info.modified : preferences.getLong("added-" + uri, 0));
    }

    private static String titleKey(long id, Uri uri) {
        return "title-" + (id == 0 ? uri.toString() : Long.toString(id));
    }

    void rename(Entry entry, String title) {
        preferences.edit().putString(titleKey(entry.id, entry.uri), title).apply();
        if (entry.id < 0) {
            String suffix = entry.filename.substring(DownloadMedia.stem(entry.filename).length());
            String name = entry.media == null ? DownloadMedia.stem(title) + suffix : entry.media.filename(title);
            ManagedDownloads.get(context).rename(entry.id, DownloadPolicy.filename(name), entry.mime);
        }
    }

    void remember(Uri uri) {
        Set<String> files = new HashSet<>(preferences.getStringSet(PICKED_FILES, Collections.emptySet()));
        if (!files.add(uri.toString())) return;
        preferences.edit().putLong("added-" + uri, System.currentTimeMillis())
                .putStringSet(PICKED_FILES, files).apply();
    }

    boolean canDelete(Entry entry) {
        if (!entry.complete() || entry.uri == null) return false;
        if (entry.id != 0) return true;
        Uri uri = entry.uri;
        if (!DocumentsContract.isDocumentUri(context, uri)
                || context.checkUriPermission(uri, Process.myPid(), Process.myUid(),
                        Intent.FLAG_GRANT_WRITE_URI_PERMISSION) != PackageManager.PERMISSION_GRANTED) return false;
        try (Cursor cursor = context.getContentResolver().query(uri,
                new String[]{DocumentsContract.Document.COLUMN_FLAGS}, null, null, null)) {
            return cursor != null && cursor.moveToFirst()
                    && (cursor.getInt(0) & DocumentsContract.Document.FLAG_SUPPORTS_DELETE) != 0;
        } catch (RuntimeException unavailable) {
            return false;
        }
    }

    boolean removeSaved(Entry entry, boolean deleteFile) {
        if (!entry.complete() || entry.uri == null) return false;
        Uri uri = entry.uri;
        try {
            if (entry.id < 0) {
                if (!deleteFile || !ManagedDownloads.get(context).deleteCompleted(entry.id)) return false;
            } else if (entry.id > 0) {
                try (Cursor rows = manager.query(new DownloadManager.Query().setFilterById(entry.id))) {
                    if (!deleteFile || rows == null || !rows.moveToFirst()
                            || number(rows, DownloadManager.COLUMN_STATUS) != DownloadManager.STATUS_SUCCESSFUL) return false;
                }
                if (manager.remove(entry.id) != 1) return false;
            } else {
                if (deleteFile && (!canDelete(entry)
                        || !DocumentsContract.deleteDocument(context.getContentResolver(), uri))) return false;
                Set<String> files = new HashSet<>(preferences.getStringSet(PICKED_FILES, Collections.emptySet()));
                files.remove(uri.toString());
                preferences.edit().remove("added-" + uri).putStringSet(PICKED_FILES, files).apply();
                for (android.content.UriPermission permission : context.getContentResolver().getPersistedUriPermissions()) {
                    if (!uri.equals(permission.getUri())) continue;
                    int flags = (permission.isReadPermission() ? Intent.FLAG_GRANT_READ_URI_PERMISSION : 0)
                            | (permission.isWritePermission() ? Intent.FLAG_GRANT_WRITE_URI_PERMISSION : 0);
                    try { context.getContentResolver().releasePersistableUriPermission(uri, flags); }
                    catch (SecurityException ignored) { }
                }
            }
        } catch (java.io.FileNotFoundException | RuntimeException unavailable) {
            return false;
        }
        preferences.edit().remove(titleKey(entry.id, uri)).apply();
        if (entry.id != 0) removeMovie(entry.id);
        new PlaybackProgress(context).clear(entry.id, uri);
        metadata.remove(uri);
        return true;
    }

    void hideFailure(long id) {
        Set<String> hidden = new HashSet<>(preferences.getStringSet(HIDDEN_FAILURES, Collections.emptySet()));
        hidden.add(Long.toString(id));
        preferences.edit().putStringSet(HIDDEN_FAILURES, hidden).apply();
        removeMovie(id);
    }

    synchronized boolean attachMovie(Entry entry, DownloadMetadata movie) {
        if (entry.id == 0 || !entry.complete()) return false;
        DownloadMetadata previous = movie(entry.id);
        SharedPreferences.Editor edit = preferences.edit().remove(titleKey(entry.id, entry.uri));
        if (entry.id < 0) {
            if (!ManagedDownloads.get(context).attachMovie(entry.id, movie, entry.media)) return false;
            edit.remove("movie-" + entry.id);
        } else {
            edit.putString("movie-" + entry.id, movie.json());
        }
        edit.apply();
        if (!movie.sameArtwork(previous)) {
            clearArtwork(entry.id);
        }
        return true;
    }

    String failedAddress(long id) {
        try (Cursor cursor = manager.query(new DownloadManager.Query().setFilterById(id))) {
            if (cursor == null || !cursor.moveToFirst() || number(cursor, DownloadManager.COLUMN_STATUS)
                    != DownloadManager.STATUS_FAILED) return null;
            String url = text(cursor, DownloadManager.COLUMN_URI, null);
            return DownloadProbe.https(url) == null ? null : url;
        }
    }

    private DownloadMetadata movie(long id) {
        if (id < 0) {
            DownloadMetadata managed = ManagedDownloads.get(context).movie(id);
            if (managed != null) return managed;
        }
        String data = preferences.getString("movie-" + id, "");
        if (data.isEmpty()) return null;
        try { return DownloadMetadata.read(new JSONObject(data)); }
        catch (JSONException invalid) { return null; }
    }

    private String artworkName(long id, boolean backdrop) {
        return id + (backdrop ? "-backdrop.webp" : ".webp");
    }

    synchronized Entry withArtwork(Entry e) {
        if (e.movie == null) return e;
        return illustrated(e, cover(e.id, false), cover(e.id, true));
    }

    synchronized Entry cardArtwork(Entry e, boolean grid) {
        if (e.movie == null) return e;
        if (grid) {
            Bitmap poster = cover(e.id, false);
            return illustrated(e, poster, poster == null || poster.getWidth() >= poster.getHeight()
                    ? cover(e.id, true) : null);
        }
        Bitmap scene = cover(e.id, true);
        return illustrated(e, scene == null ? cover(e.id, false) : null, scene);
    }

    private Entry illustrated(Entry e, Bitmap poster, Bitmap scene) {
        return new Entry(e.id, e.uri, e.filename, e.mime, e.status, e.reason, e.bytes, e.size,
                e.fileDurationMs, e.movie, poster, scene, e.media, e.title, e.width, e.height, e.added);
    }

    private synchronized Bitmap cover(long id, boolean backdrop) {
        String name = artworkName(id, backdrop);
        Bitmap cached = covers.get(name);
        if (cached != null) return cached;
        File file = new File(artwork, name);
        if (!file.isFile()) return null;
        Bitmap image = BitmapFactory.decodeFile(file.getPath());
        if (image != null) covers.put(name, image);
        return image;
    }

    synchronized boolean saveArtwork(long id, DownloadMetadata expected, Bitmap image, boolean backdrop) throws IOException {
        DownloadMetadata movie = movie(id);
        if (!expected.sameArtwork(movie)
                || (!artwork.isDirectory() && !artwork.mkdirs())) return false;
        String name = artworkName(id, backdrop);
        AtomicFile target = new AtomicFile(new File(artwork, name));
        FileOutputStream output = target.startWrite();
        try {
            if (!image.compress(Bitmap.CompressFormat.WEBP, 95, output)) throw new IOException("Could not encode cover");
            target.finishWrite(output);
            covers.put(name, image);
            return true;
        } catch (IOException | RuntimeException failure) {
            target.failWrite(output);
            throw failure;
        }
    }

    private void clearArtwork(long id) {
        for (boolean backdrop : new boolean[]{false, true}) {
            String name = artworkName(id, backdrop);
            covers.remove(name);
            new AtomicFile(new File(artwork, name)).delete();
        }
    }

    synchronized void removeMovie(long id) {
        preferences.edit().remove("movie-" + id).apply();
        clearArtwork(id);
    }

    private Metadata fileMetadata(Uri uri, String title, String mime, long size, long modified, DownloadMetadata movie) {
        if (!ContentResolver.SCHEME_CONTENT.equals(uri.getScheme())) return null;
        // Check file visibility even for cached metadata. A moved or deleted file should disappear.
        try (ParcelFileDescriptor file = context.getContentResolver().openFileDescriptor(uri, "r")) {
            if (file == null) return null;
            long actualSize = file.getStatSize();
            if (actualSize >= 0) size = actualSize;
            Metadata known = metadata.get(uri);
            if (known != null && known.size == size && known.modified == modified) return known;
            long duration = -1;
            int width = 0;
            int height = 0;
            String embeddedTitle = "";
            DownloadMedia media = DownloadMedia.read(context.getContentResolver(), uri);
            if (media != null) mime = media.mime;
            boolean knownMedia = media != null || isMedia(title, mime);
            boolean genericName = title.toLowerCase(Locale.ROOT).matches(".*\\.(bin|dat|download)$");
            if (knownMedia || mime == null || mime.isEmpty() || "application/octet-stream".equals(mime) || genericName) {
                if (knownMedia && !isMedia("", mime)) {
                    String extension = MimeTypeMap.getFileExtensionFromUrl(Uri.encode(title));
                    String inferred = MimeTypeMap.getSingleton().getMimeTypeFromExtension(extension.toLowerCase(Locale.ROOT));
                    mime = inferred == null ? "video/*" : inferred;
                }
                MediaMetadataRetriever retriever = new MediaMetadataRetriever();
                try {
                    retriever.setDataSource(file.getFileDescriptor());
                    String value = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION);
                    if (value != null) duration = Long.parseLong(value);
                    String detected = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_MIMETYPE);
                    if (media == null && isMedia("", detected)) mime = detected;
                    width = dimension(retriever, MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH);
                    height = dimension(retriever, MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT);
                    if (movie == null && genericName) {
                        String valueTitle = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_TITLE);
                        if (valueTitle != null) embeddedTitle = valueTitle.replaceAll("[\\p{Cntrl}\\p{Cf}]", " ").trim();
                        if (embeddedTitle.length() > 180) embeddedTitle = "";
                    }
                } catch (RuntimeException unsupported) {
                    // Another player may still be able to open a file without metadata.
                } finally {
                    try { retriever.release(); } catch (IOException | RuntimeException ignored) { }
                }
            }
            Metadata info = new Metadata(size, duration, modified, mime, media, embeddedTitle, width, height);
            metadata.put(uri, info);
            return info;
        } catch (IOException | RuntimeException unavailable) {
            return null;
        }
    }

    private static int dimension(MediaMetadataRetriever retriever, int key) {
        String value = retriever.extractMetadata(key);
        try { return value == null ? 0 : Integer.parseInt(value); }
        catch (NumberFormatException invalid) { return 0; }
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
