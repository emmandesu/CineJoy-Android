package pk.cinejoy.app;

import android.content.Context;
import android.content.SharedPreferences;
import java.io.IOException;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.Response;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/** Supplement legacy download records by exact catalog ID. Never rename or replace a saved file. */
final class DownloadCatalog {
    private static final String SITE = "https://www.themoviedb.org";
    private static final Pattern SCHEMA = Pattern.compile(
            "<script\\s+type=[\"']application/ld\\+json[\"'][^>]*>(.*?)</script>", Pattern.DOTALL | Pattern.CASE_INSENSITIVE);
    private static final Pattern LENGTH = Pattern.compile("PT(?:(\\d{1,2})H)?(?:(\\d{1,3})M)?(?:\\d{1,2}S)?");
    private final SharedPreferences saved;
    private final OkHttpClient client;

    DownloadCatalog(Context context, OkHttpClient client) {
        saved = context.getSharedPreferences("downloads", Context.MODE_PRIVATE);
        this.client = client;
    }

    DownloadMetadata cached(DownloadMetadata movie) {
        if (movie == null || movie.catalogPath().isEmpty()) return movie;
        String raw = saved.getString("catalog" + movie.catalogPath(), "");
        if (raw.isEmpty()) return movie;
        try {
            return supplement(movie, new JSONObject(raw));
        } catch (JSONException invalid) {
            return movie;
        }
    }

    static boolean missing(DownloadMetadata movie) {
        return movie != null && !movie.catalogPath().isEmpty()
                && (movie.year.isEmpty() || movie.genres.isEmpty() || movie.summary.isEmpty()
                || (movie.durationMs <= 0 && movie.catalogPath().startsWith("/movie/")));
    }

    DownloadMetadata refresh(DownloadMetadata movie) throws IOException {
        if (!missing(movie)) return movie;
        String path = movie.catalogPath();
        String key = "catalog" + path;
        // Avoid fetching the same incomplete listing every time the sheet opens.
        long checked = saved.getLong(key + "/checked", 0);
        if (checked > 0 && System.currentTimeMillis() - checked < 86400000L) return movie;
        Request request = new Request.Builder().url(SITE + path).build();
        try (Response response = client.newCall(request).execute()) {
            if (!response.isSuccessful() || response.body() == null) return movie;
            JSONObject fields = extract(path, response.peekBody(384 * 1024).string());
            if (fields == null) return movie;
            saved.edit().putString(key, fields.toString()).putLong(key + "/checked", System.currentTimeMillis()).apply();
            return supplement(movie, fields);
        } catch (JSONException malformed) {
            return movie;
        }
    }

    private static DownloadMetadata supplement(DownloadMetadata movie, JSONObject fields) throws JSONException {
        fields.put("title", movie.title);
        fields.put("path", new JSONObject(movie.json()).optString("path"));
        return DownloadMetadata.enrich(movie, DownloadMetadata.read(fields));
    }

    static JSONObject extract(String path, String html) {
        Matcher scripts = SCHEMA.matcher(html);
        while (scripts.find()) {
            try {
                JSONObject source = new JSONObject(scripts.group(1));
                if (!(SITE + path).equals(source.optString("url"))) continue;
                boolean film = path.startsWith("/movie/");
                if (!(film ? "Movie" : "TVSeries").equals(source.optString("@type"))) continue;
                JSONObject fields = new JSONObject();
                String date = source.optString("datePublished");
                if (date.matches("[0-9]{4}(?:-[0-9]{2}-[0-9]{2})?")) fields.put("year", date.substring(0, 4));
                JSONArray genres = source.optJSONArray("genre");
                if (genres == null && source.opt("genre") instanceof String) genres = new JSONArray().put(source.getString("genre"));
                if (genres != null) fields.put("genres", genres);
                if (source.opt("description") instanceof String && !source.optString("description").isEmpty()) {
                    String text = source.getString("description");
                    fields.put("summary", text.substring(0, Math.min(text.length(), 2500)));
                }
                Matcher length = LENGTH.matcher(source.optString("duration"));
                if (film && length.matches()) {
                    int hours = length.group(1) == null ? 0 : Integer.parseInt(length.group(1));
                    int minutes = length.group(2) == null ? 0 : Integer.parseInt(length.group(2));
                    if (hours + minutes > 0) fields.put("durationMinutes", hours * 60 + minutes);
                }
                return fields.length() == 0 ? null : fields;
            } catch (JSONException ignored) {
                // A page may contain other unrelated JSON-LD blocks.
            }
        }
        return null;
    }
}
