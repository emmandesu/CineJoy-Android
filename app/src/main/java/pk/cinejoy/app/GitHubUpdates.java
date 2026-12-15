package pk.cinejoy.app;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.concurrent.TimeUnit;
import java.util.function.IntConsumer;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import okhttp3.Call;
import okhttp3.HttpUrl;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.Response;
import okhttp3.ResponseBody;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

final class GitHubUpdates {
    static final String REPOSITORY = "https://github.com/emmandesu/CineJoy-Android";
    static final String RELEASES = REPOSITORY + "/releases";
    private static final String API = "https://api.github.com/repos/emmandesu/CineJoy-Android";
    private static final long APK_LIMIT = 128L * 1024 * 1024;
    private static final Pattern VERSION = Pattern.compile("v?(\\d{1,5})\\.(\\d{1,5})\\.(\\d{1,5})");
    private final OkHttpClient client = new OkHttpClient.Builder()
            .followRedirects(false).connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(20, TimeUnit.SECONDS).callTimeout(4, TimeUnit.MINUTES).build();

    static final class UpdateException extends IOException {
        UpdateException(String message) {
            super(message);
        }
    }

    static final class Release {
        final String version;
        final String downloadUrl;
        final long bytes;
        final String digest;
        final String notes;

        Release(String version, String downloadUrl, long bytes, String digest, String notes) {
            this.version = version;
            this.downloadUrl = downloadUrl;
            this.bytes = bytes;
            this.digest = digest;
            this.notes = notes;
        }
    }

    Release latest(String installedVersion, String[] abis) throws IOException, JSONException {
        Call call = client.newCall(request("/releases/latest", "application/vnd.github+json"));
        call.timeout().timeout(15, TimeUnit.SECONDS);
        try (Response response = call.execute()) {
            requireSuccess(response);
            return select(new JSONObject(response.peekBody(256 * 1024).string()), installedVersion, abis);
        }
    }

    static Release select(JSONObject metadata, String installed, String[] abis) throws IOException {
        String tag = metadata.optString("tag_name");
        String version = tag.startsWith("v") ? tag.substring(1) : tag;
        if (metadata.optBoolean("draft") || metadata.optBoolean("prerelease")
                || !VERSION.matcher(tag).matches() || versionNumber(version) <= versionNumber(installed)) {
            return null;
        }
        JSONArray assets = metadata.optJSONArray("assets");
        String notes = metadata.optString("body", "").trim();
        if (assets != null) {
            for (String abi : abis) {
                Release match = asset(assets, tag, version, abi, notes);
                if (match != null) return match;
            }
            Release universal = asset(assets, tag, version, "universal", notes);
            if (universal != null) return universal;
        }
        throw new UpdateException("GitHub has no verified APK for this device in v" + version + ".");
    }

    private static long versionNumber(String version) {
        Matcher parts = VERSION.matcher(version);
        if (!parts.matches()) return -1;
        return Long.parseLong(parts.group(1)) * 10_000_000_000L
                + Long.parseLong(parts.group(2)) * 100_000L + Long.parseLong(parts.group(3));
    }

    private static Release asset(JSONArray assets, String tag, String version, String abi, String notes) {
        String name = "CineJoy-" + version + "-" + abi + ".apk";
        String url = RELEASES + "/download/" + tag + "/" + name;
        for (int i = 0; i < assets.length(); i++) {
            JSONObject asset = assets.optJSONObject(i);
            if (asset == null || !name.equals(asset.optString("name"))
                    || !"uploaded".equals(asset.optString("state"))) continue;
            String digest = asset.optString("digest");
            long bytes = asset.optLong("size");
            if (url.equals(asset.optString("browser_download_url")) && bytes > 0
                    && bytes <= APK_LIMIT && digest.matches("sha256:[a-f0-9]{64}")) {
                return new Release(version, url, bytes, digest.substring(7), notes);
            }
        }
        return null;
    }

    void download(Release release, File destination, IntConsumer progress) throws IOException {
        Request request = new Request.Builder().url(release.downloadUrl).build();
        try (Response response = client.newCall(request).execute()) {
            if (response.code() == 302) {
                String location = response.header("Location", "");
                HttpUrl url = HttpUrl.parse(location);
                if (url == null || !url.isHttps() || url.port() != 443
                        || !("release-assets.githubusercontent.com".equals(url.host())
                             || "objects.githubusercontent.com".equals(url.host()))
                        || !url.username().isEmpty() || !url.password().isEmpty()) {
                    throw new UpdateException("GitHub returned an unsupported APK download address.");
                }
                try (Response asset = client.newCall(new Request.Builder().url(url).build()).execute()) {
                    save(asset, release, destination, progress);
                }
            } else {
                save(response, release, destination, progress);
            }
        }
    }

    private static void save(Response response, Release release, File file, IntConsumer progress) throws IOException {
        requireSuccess(response);
        ResponseBody body = response.body();
        if (body == null) throw new IOException("GitHub returned an empty APK.");
        MessageDigest digest;
        try {
            digest = MessageDigest.getInstance("SHA-256");
        } catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException(impossible);
        }
        long total = 0;
        int percent = 0;
        try (InputStream in = body.byteStream(); FileOutputStream out = new FileOutputStream(file)) {
            byte[] buffer = new byte[64 * 1024];
            int count;
            while ((count = in.read(buffer)) != -1) {
                total += count;
                if (total > release.bytes) throw new UpdateException("APK is larger than GitHub reported.");
                out.write(buffer, 0, count);
                digest.update(buffer, 0, count);
                int next = (int) (total * 100 / release.bytes);
                if (next != percent) {
                    percent = next;
                    progress.accept(percent);
                }
            }
        }
        StringBuilder hex = new StringBuilder(64);
        for (byte value : digest.digest()) {
            hex.append(Character.forDigit((value & 0xff) >>> 4, 16));
            hex.append(Character.forDigit(value & 0xf, 16));
        }
        if (total != release.bytes || !release.digest.contentEquals(hex)) {
            throw new UpdateException("APK verification failed. Check for updates again.");
        }
    }

    private static Request request(String path, String accept) {
        return new Request.Builder().url(API + path).header("Accept", accept)
                .header("X-GitHub-Api-Version", "2022-11-28").header("User-Agent", "CineJoy-Android").build();
    }

    private static void requireSuccess(Response response) throws IOException {
        switch (response.code()) {
            case 200: return;
            case 404:
                throw new UpdateException("The CineJoy release is unavailable on GitHub.");
            case 403: case 429:
                throw new UpdateException("GitHub denied the request or limited update checks. Try again later.");
            default: throw new UpdateException("GitHub returned HTTP " + response.code() + ".");
        }
    }

    void close() {
        client.dispatcher().cancelAll();
    }
}
