package pk.cinejoy.app;

import android.content.Context;
import android.content.SharedPreferences;
import java.io.IOException;
import java.text.ParsePosition;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;
import java.util.TimeZone;
import java.util.concurrent.TimeUnit;
import java.util.function.LongSupplier;
import java.util.regex.Pattern;
import okhttp3.HttpUrl;
import okhttp3.Response;

/** A host's cooldown applies across download UI, link probes, and background transfers. */
final class DownloadRateLimit {
    private static final long FALLBACK_MS = TimeUnit.MINUTES.toMillis(2);
    private static final Pattern SECONDS = Pattern.compile("[0-9]+");
    private static final Pattern CLOUDFLARE_LIMIT =
            Pattern.compile("(?:error(?:\\s|<[^>]+>)*|error code:\\s*)1015\\b|you are being rate limited",
                    Pattern.CASE_INSENSITIVE);
    private static final String[] HTTP_DATE_FORMATS = {
            "EEE, dd MMM yyyy HH:mm:ss z", "EEEE, dd-MMM-yy HH:mm:ss z", "EEE MMM d HH:mm:ss yyyy"
    };

    static final class Waiting extends IOException {
        final long until;

        Waiting(long until) { this.until = until; }
    }

    private final SharedPreferences deadlines;
    private final LongSupplier clock;

    DownloadRateLimit(Context context) {
        this(context, System::currentTimeMillis);
    }

    DownloadRateLimit(Context context, LongSupplier clock) {
        deadlines = context.getSharedPreferences("download-provider-cooldowns", Context.MODE_PRIVATE);
        this.clock = clock;
    }

    long until(String address) { return until(DownloadProbe.https(address)); }

    private long until(HttpUrl url) {
        if (url == null) return 0;
        long deadline = deadlines.getLong(url.host(), 0);
        return deadline > clock.getAsLong() ? deadline : 0;
    }

    synchronized long remember(String address, String retryAfter) {
        HttpUrl url = DownloadProbe.https(address);
        long now = clock.getAsLong();
        long deadline = Math.max(until(url), deadline(retryAfter, now));
        if (url != null) deadlines.edit().putLong(url.host(), deadline).apply();
        return deadline;
    }

    void check(HttpUrl url) throws Waiting {
        long deadline = until(url);
        if (deadline > 0) throw new Waiting(deadline);
    }

    void check(Response response) throws IOException {
        int status = response.code();
        boolean limited = status == 429;
        String type = response.header("Content-Type", "").toLowerCase(Locale.ROOT);
        if (!limited && status >= 400 && type.startsWith("text/html")
                && (response.header("CF-Ray") != null || "cloudflare".equalsIgnoreCase(response.header("Server")))) {
            try {
                limited = cloudflareLimit(response.peekBody(16 * 1024).string());
            } catch (IOException unreadable) {
                // The status is still available to the caller if the error body cannot be read.
            }
        }
        if (limited) {
            throw new Waiting(remember(response.request().url().toString(), response.header("Retry-After")));
        }
    }

    static boolean cloudflareLimit(String html) {
        return html != null && html.contains("1015") && CLOUDFLARE_LIMIT.matcher(html).find();
    }

    static long deadline(String retryAfter, long now) {
        if (retryAfter != null) {
            String value = retryAfter.trim();
            if (SECONDS.matcher(value).matches()) {
                try {
                    return Math.addExact(now, Math.multiplyExact(Math.max(1, Long.parseLong(value)), 1000L));
                } catch (NumberFormatException | ArithmeticException overflow) {
                    return Long.MAX_VALUE;
                }
            }
            for (String pattern : HTTP_DATE_FORMATS) {
                SimpleDateFormat date = new SimpleDateFormat(pattern, Locale.US);
                date.setTimeZone(TimeZone.getTimeZone("GMT"));
                date.setLenient(false);
                ParsePosition position = new ParsePosition(0);
                Date target = date.parse(value, position);
                if (target != null && position.getIndex() == value.length() && target.getTime() > now) {
                    return target.getTime();
                }
            }
        }
        return now + FALLBACK_MS;
    }

    static String message(long until) {
        long milliseconds = until - System.currentTimeMillis();
        if (milliseconds <= 0) return "You can try the provider again.";
        long seconds = 1 + (milliseconds - 1) / 1000;
        String wait = seconds < 60 ? seconds + "s" : (1 + (seconds - 1) / 60) + " min";
        return "The provider is limiting requests. Try again in " + wait + ".";
    }
}
