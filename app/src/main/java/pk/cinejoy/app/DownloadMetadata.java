package pk.cinejoy.app;

import android.webkit.MimeTypeMap;
import android.webkit.URLUtil;
import java.util.Locale;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/** Movie details captured on CineJoy before opening the download provider. */
final class DownloadMetadata {
    final String title;
    final String summary;
    final String year;
    final String genres;
    final long durationMs;
    final String poster;
    final String backdrop;
    private final JSONObject data;

    private DownloadMetadata(JSONObject data) {
        this.data = data;
        title = text(data, "title", 180);
        summary = text(data, "summary", 2500);
        String release = data.optString("year");
        year = release.matches("(?:18|19|20|21)[0-9]{2}") ? release : "";
        JSONArray categories = data.optJSONArray("genres");
        java.util.Set<String> labels = new java.util.LinkedHashSet<>();
        for (int i = 0; categories != null && i < Math.min(5, categories.length()); i++) {
            if (!(categories.opt(i) instanceof String)) continue;
            String label = categories.optString(i).replaceAll("[\\p{Cntrl}\\p{Cf}]", "").trim();
            if (!label.isEmpty() && label.length() <= 40) labels.add(label);
        }
        genres = String.join("  •  ", labels);
        long minutes = data.optLong("durationMinutes");
        durationMs = minutes > 0 && minutes <= 1440 ? minutes * 60000 : -1;
        poster = artworkPath(data.optString("poster"));
        backdrop = artworkPath(data.optString("backdrop"));
    }

    static String artworkPath(String path) {
        return path.matches("/[a-zA-Z0-9_-]{1,180}\\.(?i:jpg|jpeg|png|webp)") ? path : "";
    }

    String episodeCode() { return DownloadShelf.code(data.optString("episode")); }

    String catalogPath() {
        java.util.regex.Matcher match = java.util.regex.Pattern.compile(
                "^/(?:watch/)?(movies?|tv|series)/([0-9]{1,10})(?:-[^/]+)?/?$").matcher(data.optString("path"));
        if (!match.matches()) return "";
        return (match.group(1).startsWith("movie") ? "/movie/" : "/tv/") + match.group(2);
    }

    boolean sameArtwork(DownloadMetadata other) {
        return other != null && poster.equals(other.poster) && backdrop.equals(other.backdrop)
                && catalogPath().equals(other.catalogPath());
    }

    /** The caller verifies the live, top-level CineJoy origin before accepting this payload. */
    static DownloadMetadata fromTrustedPage(JSONObject data) {
        if (data == null || !validPath(data.optString("path"))) return null;
        return read(data);
    }

    static DownloadMetadata read(JSONObject data) {
        DownloadMetadata movie = new DownloadMetadata(data);
        return movie.title.isEmpty() ? null : movie;
    }

    String pageUrl() {
        String path = data.optString("path");
        return validPath(path) ? "https://cinejoy.pk" + path : null;
    }

    private static boolean validPath(String path) {
        return path.length() <= 1024 && path.matches("/(?!/)[^\\\\?#\\p{Cntrl}]*");
    }

    boolean hasDetails() { return !summary.isEmpty() && !poster.isEmpty(); }

    /** Fill missing fields from a fresh snapshot of the same CineJoy selection. */
    static DownloadMetadata enrich(DownloadMetadata selected, DownloadMetadata snapshot) {
        if (selected == null) return snapshot;
        if (snapshot == null || !titleKey(selected.title).equals(titleKey(snapshot.title))
                || !selected.data.optString("path").equals(snapshot.data.optString("path"))) return selected;
        try {
            JSONObject merged = new JSONObject(selected.json());
            if (selected.year.isEmpty() && !snapshot.year.isEmpty()) merged.put("year", snapshot.year);
            if (selected.genres.isEmpty() && !snapshot.genres.isEmpty()) merged.put("genres", snapshot.data.getJSONArray("genres"));
            if (selected.summary.isEmpty()) merged.put("summary", snapshot.summary);
            if (selected.poster.isEmpty() || selected.poster.equals(snapshot.backdrop)) merged.put("poster", snapshot.poster);
            if (selected.backdrop.isEmpty()) merged.put("backdrop", snapshot.backdrop);
            if (selected.durationMs < 0 && snapshot.durationMs > 0) {
                merged.put("durationMinutes", snapshot.durationMs / 60000);
            }
            return read(merged);
        } catch (JSONException malformed) {
            return selected;
        }
    }

    private static String titleKey(String value) {
        return value.replaceFirst("\\s*\\(\\d{4}\\)\\s*$", "").trim().toLowerCase(Locale.ROOT);
    }

    String json() { return data.toString(); }

    private static String text(JSONObject data, String key, int max) {
        String value = data.optString(key).replaceAll("[\\p{Cntrl}\\p{Cf}]", " ").trim().replaceAll("\\s+", " ");
        if (value.length() <= max) return value;
        int end = Character.isHighSurrogate(value.charAt(max - 1)) ? max - 1 : max;
        return value.substring(0, end);
    }

    String filename(String url, String suggested, String disposition, String mime) {
        String type = mime == null ? "" : mime.split(";", 2)[0].trim().toLowerCase(Locale.ROOT);
        String fromResponse = extension(URLUtil.guessFileName(url, disposition, mime));
        String fromMime = MimeTypeMap.getSingleton().getExtensionFromMimeType(type);
        if ("video/x-matroska".equals(type)) fromMime = "mkv";
        // Prefer the file's reported extension, then its media type or the clicked link's name.
        String suffix = !fromResponse.isEmpty() ? fromResponse
                : fromMime != null ? extension("file." + fromMime) : "";
        if (suffix.isEmpty()) suffix = extension(suggested);
        String base = baseFilename();
        if (!catalogPath().startsWith("/movie/") && DownloadShelf.code(title).isEmpty()) {
            String episode = DownloadShelf.code(suggested);
            if (episode.isEmpty()) episode = DownloadShelf.code(URLUtil.guessFileName(url, disposition, mime));
            if (episode.isEmpty()) episode = episodeCode();
            if (!episode.isEmpty()) base += " " + episode;
        }
        return base + (suffix.isEmpty() ? "" : "." + suffix);
    }

    String baseFilename() {
        // Limit UTF-8 path length even for titles with multibyte characters.
        int end = title.offsetByCodePoints(0, Math.min(58, title.codePointCount(0, title.length())));
        String name = title.substring(0, end).replaceAll("[\\\\/:*?\"<>|]", " ").trim();
        name = name.replaceAll("^[ .]+|[ .]+$", "").replaceAll(" +", " ");
        if (name.isEmpty()) name = "CineJoy download";
        return name;
    }

    private static String extension(String filename) {
        if (filename == null) return "";
        int dot = filename.lastIndexOf('.');
        if (dot < 0) return "";
        String value = filename.substring(dot + 1).toLowerCase(Locale.ROOT);
        switch (value) {
            case "bin": case "dat": case "php": case "html": case "htm": case "txt":
                return "";
            default:
                return value.matches("[a-z0-9]{1,8}") ? value : "";
        }
    }
}
