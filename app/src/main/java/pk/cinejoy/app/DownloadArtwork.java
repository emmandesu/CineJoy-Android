package pk.cinejoy.app;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import java.io.IOException;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.Response;
import okhttp3.ResponseBody;

/** Fetch only bounded, public TMDB artwork, including upgrades for old landscape-only covers. */
final class DownloadArtwork {
    private static final Pattern POSTER = Pattern.compile(
            "<meta\\s+property=\"og:image\"\\s+content=\"https://(?:media\\.themoviedb|image\\.tmdb)\\.org/t/p/w500(/[a-zA-Z0-9_.-]+)\"");
    private final OkHttpClient client;
    private final DownloadLibrary library;

    DownloadArtwork(OkHttpClient client, DownloadLibrary library) {
        this.client = client;
        this.library = library;
    }

    static boolean needsRefresh(DownloadLibrary.Entry entry, boolean grid) {
        if (!grid && entry.backdrop != null) return false;
        return entry.cover == null || entry.cover.getWidth() <= 342
                || entry.cover.getWidth() >= entry.cover.getHeight()
                || (!grid && !entry.movie.backdrop.isEmpty());
    }

    static String posterFromPage(String head) {
        Matcher match = POSTER.matcher(head);
        return match.find() ? DownloadMetadata.artworkPath(match.group(1)) : "";
    }

    private String findPoster(String catalogPath) throws IOException {
        if (catalogPath.isEmpty()) return "";
        Request request = new Request.Builder().url("https://www.themoviedb.org" + catalogPath).build();
        try (Response response = client.newCall(request).execute()) {
            if (!response.isSuccessful() || response.body() == null) return "";
            return posterFromPage(response.peekBody(64 * 1024).string());
        }
    }

    private Bitmap fetch(String path, int width) throws IOException {
        if (path.isEmpty()) return null;
        Request request = new Request.Builder().url("https://image.tmdb.org/t/p/w" + width + path).build();
        try (Response response = client.newCall(request).execute()) {
            ResponseBody body = response.body();
            int limit = 2 * 1024 * 1024;
            if (!response.isSuccessful() || body == null || body.contentLength() > limit
                    || body.contentType() == null || !"image".equals(body.contentType().type())
                    || body.source().request(limit + 1L)) return null;
            byte[] data = body.source().readByteArray();
            BitmapFactory.Options options = new BitmapFactory.Options();
            options.inJustDecodeBounds = true;
            BitmapFactory.decodeByteArray(data, 0, data.length, options);
            if (options.outWidth < 1 || options.outHeight < 1
                    || options.outWidth > width || options.outHeight > width * 2) return null;
            options.inJustDecodeBounds = false;
            return BitmapFactory.decodeByteArray(data, 0, data.length, options);
        }
    }

    boolean refresh(long id, DownloadMetadata movie) throws IOException {
        Bitmap poster = fetch(movie.poster, 500);
        if (poster != null && poster.getWidth() >= poster.getHeight()) {
            // Older versions stored the page hero in the poster field. Keep it for the list.
            library.saveArtwork(id, movie, poster, true);
            poster = null;
        }
        IOException lookupFailure = null;
        if (poster == null) {
            try {
                String path = findPoster(movie.catalogPath());
                if (!path.equals(movie.poster)) poster = fetch(path, 500);
            } catch (IOException unavailable) {
                // The separate list image may still be available from the CDN.
                lookupFailure = unavailable;
            }
        }
        boolean saved = poster != null && poster.getHeight() > poster.getWidth()
                && library.saveArtwork(id, movie, poster, false);
        if (!movie.backdrop.isEmpty() && !movie.backdrop.equals(movie.poster)) {
            Bitmap wide = fetch(movie.backdrop, 780);
            if (wide != null && wide.getWidth() > wide.getHeight()) library.saveArtwork(id, movie, wide, true);
        }
        if (lookupFailure != null) throw lookupFailure;
        return saved;
    }
}
