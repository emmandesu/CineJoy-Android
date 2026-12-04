package pk.cinejoy.app;

import android.net.Uri;
import android.webkit.MimeTypeMap;
import android.webkit.URLUtil;
import java.util.Locale;
import org.json.JSONObject;

/** Movie details captured on CineJoy before opening the download provider. */
final class DownloadMetadata {
    final String title;
    final String summary;
    final long durationMs;
    final String poster;
    private final JSONObject data;

    private DownloadMetadata(JSONObject data) {
        this.data = data;
        title = text(data, "title", 180);
        summary = text(data, "summary", 2500);
        long minutes = data.optLong("durationMinutes");
        durationMs = minutes > 0 && minutes <= 1440 ? minutes * 60000 : -1;
        String path = data.optString("poster");
        poster = path.matches("/[a-zA-Z0-9_-]{1,180}\\.(?i:jpg|jpeg|png|webp)") ? path : "";
    }

    static DownloadMetadata fromPage(JSONObject data, String pageUrl) {
        if (data == null || !NavigationPolicy.trusted(pageUrl)) return null;
        String path = Uri.parse(pageUrl).getEncodedPath();
        if (path == null || !path.matches("/(?:watch/)?movie/[0-9]+(?:-[^/]+)?/?")
                || !path.equals(data.optString("path"))) return null;
        return read(data);
    }

    static DownloadMetadata read(JSONObject data) {
        DownloadMetadata movie = new DownloadMetadata(data);
        return movie.title.isEmpty() ? null : movie;
    }

    String pageUrl() {
        String path = data.optString("path");
        return path.matches("/(?:watch/)?movie/[0-9]+(?:-[^/?#]+)?/?") ? "https://cinejoy.pk" + path : null;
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
        // Limit UTF-8 path length even for titles with multibyte characters.
        int end = title.offsetByCodePoints(0, Math.min(58, title.codePointCount(0, title.length())));
        String name = title.substring(0, end).replaceAll("[\\\\/:*?\"<>|]", " ").trim();
        name = name.replaceAll("^[ .]+|[ .]+$", "").replaceAll(" +", " ");
        if (name.isEmpty()) name = "CineJoy download";
        return name + (suffix.isEmpty() ? "" : "." + suffix);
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
