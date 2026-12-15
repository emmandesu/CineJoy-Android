package pk.cinejoy.app;

import android.app.DownloadManager;
import android.content.ContentValues;
import android.content.Context;
import android.content.SharedPreferences;
import android.net.Uri;
import android.os.Build;
import android.os.Environment;
import android.os.ParcelFileDescriptor;
import android.os.PowerManager;
import android.provider.MediaStore;
import android.provider.OpenableColumns;
import androidx.core.content.FileProvider;
import java.io.EOFException;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.Proxy;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import okhttp3.Call;
import okhttp3.CookieJar;
import okhttp3.HttpUrl;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.Response;
import okhttp3.ResponseBody;
import org.json.JSONException;
import org.json.JSONObject;

/** Durable, app-owned transfers. A partial is visible to other apps only after it is complete. */
final class ManagedDownloads {
    static final int USER_PAUSED = 2001;
    static final int RETRY_PAUSED = 2002;
    static final int CANCELLING = 2003;
    static final int PROVIDER_WAIT = 2004;
    private static ManagedDownloads instance;

    static synchronized ManagedDownloads get(Context context) {
        if (instance == null) instance = new ManagedDownloads(context.getApplicationContext());
        return instance;
    }

    static final class Job {
        final long id;
        volatile String name;
        volatile Uri uri;
        volatile String mime;
        String agent;
        String referrer;
        volatile DownloadMetadata movie;
        String url;
        String tag = "";
        volatile int state = DownloadManager.STATUS_PENDING;
        volatile int reason;
        volatile long bytes;
        volatile long total = -1;
        volatile boolean running;
        volatile boolean notified;
        boolean restart;
        int retries;
        long retryAt;
        Call call;

        Job(long id, String name, Uri uri, String mime, String url, String agent,
            String referrer, DownloadMetadata movie) {
            this.id = id;
            this.name = name;
            this.uri = uri;
            this.mime = mime;
            this.url = url;
            this.agent = agent;
            this.referrer = referrer;
            this.movie = movie;
        }

        String title() { return movie == null ? name : movie.title; }
    }

    private final Context context;
    private final SharedPreferences preferences;
    final DownloadRateLimit limits;
    private final Map<Long, Job> jobs = new LinkedHashMap<>();
    private final Set<Long> repairs = new HashSet<>();

    private ManagedDownloads(Context context) {
        this.context = context;
        limits = new DownloadRateLimit(context);
        preferences = context.getSharedPreferences("managed-downloads", Context.MODE_PRIVATE);
        for (Map.Entry<String, ?> item : preferences.getAll().entrySet()) {
            try {
                JSONObject saved = new JSONObject((String) item.getValue());
                JSONObject movie = saved.optJSONObject("movie");
                Job job = new Job(Long.parseLong(item.getKey()), saved.getString("name"), Uri.parse(saved.getString("uri")),
                        saved.optString("mime"), saved.optString("url"), saved.optString("agent"),
                        saved.optString("referrer"), movie == null ? null : DownloadMetadata.read(movie));
                job.state = saved.optInt("state", DownloadManager.STATUS_PENDING);
                if (job.state == DownloadManager.STATUS_RUNNING) job.state = DownloadManager.STATUS_PENDING;
                job.reason = saved.optInt("reason");
                if (job.state == DownloadManager.STATUS_FAILED && job.reason == 429) {
                    job.state = DownloadManager.STATUS_PAUSED;
                    job.reason = PROVIDER_WAIT;
                }
                job.bytes = saved.optLong("bytes");
                job.total = saved.optLong("total", -1);
                job.tag = saved.optString("etag");
                job.restart = saved.optBoolean("restart");
                job.retries = saved.optInt("retries");
                job.retryAt = saved.optLong("retryAt");
                job.notified = saved.optBoolean("notified");
                if (Build.VERSION.SDK_INT < 29) recoverLegacyName(job);
                jobs.put(job.id, job);
            } catch (JSONException | IllegalArgumentException | ClassCastException invalid) {
                DebugLog.get(context).record("WARN", "download-state", "A saved transfer record could not be read");
            }
        }
    }

    synchronized Job enqueue(String url, String name, String agent, String mime, String referrer,
                             DownloadMetadata movie) throws IOException {
        if (DownloadProbe.https(url) == null) throw new IOException("Invalid download address");
        long id = -System.currentTimeMillis();
        while (jobs.containsKey(id)) id--;
        String type = mime == null || mime.isEmpty() ? "application/octet-stream" : mime.split(";", 2)[0].trim();
        Job job = new Job(id, name, createFile(name, type, id), type, url, agent, referrer, movie);
        jobs.put(job.id, job);
        if (!save(job, true)) {
            jobs.remove(job.id);
            delete(job.uri);
            throw new IOException("Unable to save transfer state");
        }
        return job;
    }

    synchronized List<Job> entries() {
        List<Job> entries = new ArrayList<>(jobs.values());
        entries.sort(Comparator.comparingLong(job -> job.id));
        return entries;
    }

    synchronized DownloadMetadata movie(long id) {
        Job job = jobs.get(id);
        return job == null ? null : job.movie;
    }

    synchronized boolean deleteCompleted(long id) {
        Job job = jobs.get(id);
        if (job == null || job.running || job.state != DownloadManager.STATUS_SUCCESSFUL || !delete(job.uri)) return false;
        forget(job);
        return true;
    }

    synchronized boolean attachMovie(long id, DownloadMetadata movie, DownloadMedia media) {
        Job job = jobs.get(id);
        if (job == null || job.state != DownloadManager.STATUS_SUCCESSFUL) return false;
        DownloadMetadata previous = job.movie;
        job.movie = movie;
        if (!save(job, true)) {
            job.movie = previous;
            return false;
        }
        String name = movie.baseFilename();
        String episode = DownloadShelf.code(job.name);
        if (!episode.isEmpty() && movie.catalogPath().startsWith("/tv/") && DownloadShelf.code(name).isEmpty()) {
            name += " " + episode;
        }
        if (media != null) name = media.filename(name);
        else name += job.name.substring(DownloadMedia.stem(job.name).length());
        if (renameFile(job, name, job.mime)) save(job, true);
        return true;
    }

    synchronized boolean hasWork() {
        for (Job job : jobs.values()) {
            if (job.running || job.state == DownloadManager.STATUS_PENDING || job.reason == CANCELLING) return true;
        }
        return false;
    }

    synchronized Job claim() {
        for (Job job : jobs.values()) if (job.running) return null;
        for (Job job : new ArrayList<>(jobs.values())) {
            if (job.reason == CANCELLING) remove(job);
            else if (job.state == DownloadManager.STATUS_PENDING) {
                long cooldown = limits.until(job.url);
                if (cooldown > 0) {
                    job.retryAt = cooldown;
                    pause(job, PROVIDER_WAIT);
                    continue;
                }
                if (System.currentTimeMillis() < job.retryAt) continue;
                job.running = true;
                job.state = DownloadManager.STATUS_RUNNING;
                job.reason = 0;
                save(job, false);
                return job;
            }
        }
        return null;
    }

    synchronized void pause(long id) {
        Job job = jobs.get(id);
        if (job != null && (job.running || job.state == DownloadManager.STATUS_PENDING)
                && job.reason != CANCELLING && job.state != DownloadManager.STATUS_SUCCESSFUL) {
            pause(job, USER_PAUSED);
        }
    }

    synchronized boolean resume(long id, boolean restart) {
        Job job = jobs.get(id);
        if (job == null || job.running || job.reason == CANCELLING || job.url.isEmpty()
                || cooldown(id) > 0
                || (job.state != DownloadManager.STATUS_PAUSED && job.state != DownloadManager.STATUS_FAILED)) return false;
        job.restart |= restart;
        job.notified = false;
        job.retries = 0;
        job.retryAt = 0;
        job.reason = 0;
        job.state = DownloadManager.STATUS_PENDING;
        save(job, true);
        return true;
    }

    synchronized long cooldown(long id) {
        Job job = jobs.get(id);
        if (job == null) return 0;
        long previous = job.reason == PROVIDER_WAIT && job.retryAt > System.currentTimeMillis() ? job.retryAt : 0;
        return Math.max(previous, limits.until(job.url));
    }

    synchronized boolean refreshLink(long id, String url, String agent, String referrer, DownloadMetadata movie) {
        Job job = jobs.get(id);
        if (job == null || job.running || job.state != DownloadManager.STATUS_FAILED
                || !DownloadTransfer.expiredLink(job.reason) || DownloadProbe.https(url) == null
                || job.movie == null || movie == null || !java.util.Objects.equals(job.movie.pageUrl(), movie.pageUrl())) {
            return false;
        }
        job.url = url;
        job.agent = agent;
        job.referrer = referrer;
        return resume(id, false);
    }

    synchronized void cancel(long id) {
        Job job = jobs.get(id);
        if (job == null || job.state == DownloadManager.STATUS_SUCCESSFUL) return;
        if (job.running) pause(job, CANCELLING);
        else remove(job);
    }

    synchronized void stopActive() {
        for (Job job : jobs.values()) {
            if (job.running && job.state == DownloadManager.STATUS_RUNNING) pause(job, RETRY_PAUSED);
        }
    }

    synchronized boolean claimResult(Job job) {
        if (job.notified || job.running || (job.state != DownloadManager.STATUS_SUCCESSFUL
                && job.state != DownloadManager.STATUS_FAILED
                && !(job.state == DownloadManager.STATUS_PAUSED && job.reason == RETRY_PAUSED))) return false;
        job.notified = true;
        save(job, false);
        return true;
    }

    private void pause(Job job, int reason) {
        job.reason = reason;
        job.state = DownloadManager.STATUS_PAUSED;
        save(job, true);
        if (job.call != null) job.call.cancel();
    }

    /** Runs on the service's worker. State transitions are serialized with pause, resume and cancel. */
    void transfer(Job job) {
        AppNetwork network = AppNetwork.get(context);
        DebugLog log = DebugLog.get(context);
        AppDnsResolver resolver = new AppDnsResolver(network.mode(), (level, event) -> log.record(level, "app-dns", event));
        OkHttpClient client = new OkHttpClient.Builder().dns(resolver).proxy(Proxy.NO_PROXY)
                .cookieJar(CookieJar.NO_COOKIES).followRedirects(false).followSslRedirects(false)
                .retryOnConnectionFailure(false)
                .connectTimeout(15, TimeUnit.SECONDS).readTimeout(25, TimeUnit.SECONDS).build();
        transfer(job, client);
    }

    void transfer(Job job, OkHttpClient client) {
        PowerManager.WakeLock wake = context.getSystemService(PowerManager.class)
                .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "CineJoy:download");
        try {
            wake.acquire(TimeUnit.HOURS.toMillis(6));
            write(job, client);
        } catch (DownloadRateLimit.Waiting wait) {
            synchronized (this) {
                if (job.state == DownloadManager.STATUS_RUNNING) {
                    job.reason = PROVIDER_WAIT;
                    job.retryAt = wait.until;
                    job.state = DownloadManager.STATUS_PAUSED;
                }
            }
        } catch (TransferError error) {
            synchronized (this) {
                if (job.state == DownloadManager.STATUS_RUNNING) {
                    job.reason = error.reason;
                    job.state = DownloadManager.STATUS_FAILED;
                }
            }
        } catch (IOException | RuntimeException error) {
            synchronized (this) {
                if (job.state == DownloadManager.STATUS_RUNNING) {
                    job.reason = RETRY_PAUSED;
                    if ((job.bytes == 0 || !job.tag.isEmpty()) && job.retries < 3) {
                        long delay = 5000L << job.retries++;
                        job.retryAt = System.currentTimeMillis() + delay;
                        job.state = DownloadManager.STATUS_PENDING;
                    } else job.state = DownloadManager.STATUS_PAUSED;
                }
            }
            DebugLog.get(context).record("WARN", "download-state", "Transfer " + job.id + " interrupted · "
                    + error.getClass().getSimpleName());
        } finally {
            if (wake.isHeld()) wake.release();
            client.dispatcher().cancelAll();
            client.connectionPool().evictAll();
            synchronized (this) {
                job.running = false;
                job.call = null;
                if (job.reason == CANCELLING) remove(job);
                else save(job, true);
            }
            DebugLog.get(context).record("INFO", "download-state", "id " + job.id + " · status " + job.state
                    + " · reason " + job.reason + " · bytes " + job.bytes + "/" + job.total);
        }
    }

    private void write(Job job, OkHttpClient client) throws IOException {
        ParcelFileDescriptor descriptor = context.getContentResolver().openFileDescriptor(job.uri, "rw");
        if (descriptor == null) throw new TransferError(DownloadManager.ERROR_DEVICE_NOT_FOUND);
        try (FileOutputStream file = new ParcelFileDescriptor.AutoCloseOutputStream(descriptor)) {
            long offset = file.getChannel().size();
            synchronized (this) {
                checkRunning(job);
                if (job.restart) {
                    file.getChannel().truncate(0);
                    offset = 0;
                    job.restart = false;
                    job.tag = "";
                    job.total = -1;
                }
                job.bytes = offset;
                if (offset > 0 && offset == job.total) {
                    complete(job);
                    return;
                }
                if (offset > 0 && DownloadRanges.strongTag(job.tag).isEmpty()) {
                    throw new TransferError(DownloadManager.ERROR_CANNOT_RESUME);
                }
                save(job, true);
            }
            try (Response response = connect(job, client, offset)) {
                int status = response.code();
                if (!response.isSuccessful()) throw new TransferError(status);
                ResponseBody body = response.body();
                if (body == null || body.contentType() != null
                        && ("html".equals(body.contentType().subtype()) || "json".equals(body.contentType().subtype()))) {
                    throw new TransferError(DownloadManager.ERROR_UNHANDLED_HTTP_CODE);
                }
                String encoding = response.header("Content-Encoding");
                if (encoding != null && !"identity".equalsIgnoreCase(encoding)) {
                    throw new TransferError(DownloadManager.ERROR_CANNOT_RESUME);
                }
                long total = offset == 0 && status == 200 ? body.contentLength()
                        : DownloadRanges.resumeTotal(offset, job.total, job.tag, status,
                            response.header("Content-Range"), response.header("ETag"), body.contentLength());
                if ((offset > 0 && total < 0) || (offset == 0 && status != 200)) {
                    throw new TransferError(DownloadManager.ERROR_CANNOT_RESUME);
                }
                synchronized (this) {
                    checkRunning(job);
                    if (offset == 0) job.tag = DownloadRanges.strongTag(response.header("ETag"));
                    job.total = total;
                    if (!save(job, true)) throw new IOException("Could not save resume information");
                }
                file.getChannel().position(offset);
                try (InputStream in = body.byteStream()) {
                    byte[] buffer = new byte[128 * 1024];
                    for (int count; (count = in.read(buffer)) != -1; ) {
                        checkRunning(job);
                        if (total >= 0 && job.bytes > total - count) throw new EOFException("Unexpected length");
                        file.write(buffer, 0, count);
                        job.bytes += count;
                    }
                }
                if (total >= 0 && job.bytes != total) throw new EOFException("Transfer incomplete");
                file.getFD().sync();
            }
        }
        synchronized (this) {
            checkRunning(job);
            complete(job);
        }
    }

    private Response connect(Job job, OkHttpClient client, long offset) throws IOException {
        HttpUrl url = DownloadProbe.https(job.url);
        for (int hops = 0; hops <= 16 && url != null; hops++) {
            limits.check(url);
            Request.Builder request = new Request.Builder().url(url).header("Accept-Encoding", "identity")
                    .header("Referer", DownloadProbe.origin(job.referrer));
            if (job.agent != null && !job.agent.isEmpty()) request.header("User-Agent", job.agent);
            if (offset > 0) request.header("Range", "bytes=" + offset + "-").header("If-Range", job.tag);
            Call call = client.newCall(request.build());
            synchronized (this) {
                checkRunning(job);
                job.call = call;
            }
            Response response = call.execute();
            try {
                limits.check(response);
            } catch (IOException blocked) {
                response.close();
                throw blocked;
            }
            if (!DownloadProbe.redirect(response.code())) return response;
            String location = response.header("Location");
            response.close();
            HttpUrl target = location == null ? null : url.resolve(location);
            url = target == null ? null : DownloadProbe.https(target.toString());
        }
        throw new TransferError(DownloadManager.ERROR_TOO_MANY_REDIRECTS);
    }

    private static void checkRunning(Job job) throws IOException {
        if (job.state != DownloadManager.STATUS_RUNNING) throw new IOException("Transfer stopped");
    }

    private void complete(Job job) throws IOException {
        DownloadMedia media = DownloadMedia.read(context.getContentResolver(), job.uri);
        if (Build.VERSION.SDK_INT >= 29) {
            if (media == null || !updateMediaStore(job, media.filename(job.name), media.mime, true)) {
                ContentValues values = new ContentValues();
                values.put(MediaStore.Downloads.IS_PENDING, 0);
                if (context.getContentResolver().update(job.uri, values, null, null) != 1) {
                    throw new IOException("Could not publish download");
                }
            }
        } else if (media != null) {
            renameLegacy(job, media.filename(job.name));
        }
        if (media != null) job.mime = media.mime;
        job.state = DownloadManager.STATUS_SUCCESSFUL;
        job.reason = 0;
        job.total = job.bytes;
        job.url = "";
    }

    synchronized void repairCompleted(Job job, DownloadMedia media) {
        if (media == null || job.state != DownloadManager.STATUS_SUCCESSFUL
                || !repairs.add(job.id)) return;
        renameFile(job, media.filename(job.name), media.mime);
        job.mime = media.mime;
        save(job, false);
    }

    synchronized void rename(long id, String name, String mime) {
        Job job = jobs.get(id);
        if (job != null && job.state == DownloadManager.STATUS_SUCCESSFUL && renameFile(job, name, mime)) {
            save(job, false);
        }
    }

    private boolean renameFile(Job job, String name, String mime) {
        return Build.VERSION.SDK_INT >= 29 ? updateMediaStore(job, name, mime, false) : renameLegacy(job, name);
    }

    private File legacyDirectory(long id) {
        File folder = context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS);
        return folder == null ? null : new File(folder, Long.toString(-id));
    }

    private void recoverLegacyName(Job job) {
        File folder = legacyDirectory(job.id);
        if (folder == null || new File(folder, job.name).isFile()) return;
        File[] files = folder.listFiles(File::isFile);
        if (files != null && files.length == 1) {
            job.uri = legacyUri(files[0]);
            job.name = files[0].getName();
        }
    }

    private boolean renameLegacy(Job job, String name) {
        if (name.equals(job.name)) return true;
        File folder = legacyDirectory(job.id);
        if (folder == null || !new File(name).getName().equals(name)) return false;
        File target = new File(folder, name);
        if (target.exists() || !new File(folder, job.name).renameTo(target)) return false;
        job.uri = legacyUri(target);
        job.name = name;
        return true;
    }

    private Uri legacyUri(File file) {
        return FileProvider.getUriForFile(context, context.getPackageName() + ".apk-updates", file);
    }

    @androidx.annotation.RequiresApi(29)
    private boolean updateMediaStore(Job job, String name, String mime, boolean publish) {
        try {
            ContentValues values = new ContentValues();
            if (!name.equals(job.name)) values.put(MediaStore.Downloads.DISPLAY_NAME, name);
            if (mime != null && !mime.equals(job.mime)) values.put(MediaStore.Downloads.MIME_TYPE, mime);
            if (publish) values.put(MediaStore.Downloads.IS_PENDING, 0);
            if (values.size() == 0) return true;
            if (context.getContentResolver().update(job.uri, values, null, null) != 1) return false;
            job.name = name;
            if (mime != null) job.mime = mime;
            try (android.database.Cursor rows = context.getContentResolver().query(job.uri,
                    new String[]{OpenableColumns.DISPLAY_NAME}, null, null, null)) {
                if (rows != null && rows.moveToFirst() && rows.getString(0) != null) job.name = rows.getString(0);
            }
            return true;
        } catch (RuntimeException unavailable) {
            DebugLog.get(context).record("WARN", "download-state", "Storage provider did not accept the filename update");
            return false;
        }
    }

    private Uri createFile(String name, String mime, long id) throws IOException {
        if (Build.VERSION.SDK_INT >= 29) {
            ContentValues values = new ContentValues();
            values.put(MediaStore.Downloads.DISPLAY_NAME, name);
            values.put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + "/CineJoy");
            values.put(MediaStore.Downloads.MIME_TYPE, mime);
            values.put(MediaStore.Downloads.IS_PENDING, 1);
            Uri uri = context.getContentResolver().insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values);
            if (uri == null) throw new IOException("Download storage unavailable");
            return uri;
        }
        File directory = legacyDirectory(id);
        if (directory == null) throw new IOException("Download storage unavailable");
        if (!directory.mkdirs()) throw new IOException("Could not prepare download folder");
        File file = new File(directory, name);
        if (!file.createNewFile()) throw new IOException("Could not prepare download file");
        return legacyUri(file);
    }

    private void remove(Job job) {
        delete(job.uri);
        forget(job);
    }

    private void forget(Job job) {
        jobs.remove(job.id);
        repairs.remove(job.id);
        preferences.edit().remove(Long.toString(job.id)).apply();
    }

    private boolean delete(Uri uri) {
        try { return context.getContentResolver().delete(uri, null, null) > 0; }
        catch (RuntimeException error) {
            DebugLog.get(context).record("WARN", "download-state", "Storage provider could not delete a download");
            return false;
        }
    }

    private boolean save(Job job, boolean durable) {
        try {
            JSONObject saved = new JSONObject().put("name", job.name).put("uri", job.uri.toString())
                    .put("mime", job.mime).put("url", job.url).put("agent", job.url.isEmpty() ? "" : job.agent)
                    .put("referrer", job.url.isEmpty() ? "" : job.referrer)
                    .put("etag", job.tag).put("state", job.state).put("reason", job.reason).put("bytes", job.bytes)
                    .put("total", job.total).put("restart", job.restart).put("notified", job.notified)
                    .put("retries", job.retries).put("retryAt", job.retryAt);
            if (job.movie != null) saved.put("movie", new JSONObject(job.movie.json()));
            SharedPreferences.Editor edit = preferences.edit().putString(Long.toString(job.id), saved.toString());
            if (durable) return edit.commit();
            edit.apply();
            return true;
        } catch (JSONException invalid) {
            return false;
        }
    }

    private static final class TransferError extends IOException {
        final int reason;
        TransferError(int reason) { this.reason = reason; }
    }
}
