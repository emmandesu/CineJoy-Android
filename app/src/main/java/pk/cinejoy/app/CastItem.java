package pk.cinejoy.app;

import android.content.ContentResolver;
import android.net.Uri;
import android.os.ParcelFileDescriptor;
import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import org.json.JSONObject;

/** A site stream may only supply HTTPS media. Only the native downloads player can supply a file. */
final class CastItem {
    final String title, type, url;
    final long position;
    final Uri file;
    final byte[] captions;
    final boolean subtitleSelected;

    CastItem(String title, String type, long position, Uri file, String url, byte[] captions, boolean selected) {
        this.title = title;
        this.type = type;
        this.position = Math.max(0, position);
        this.file = file;
        this.url = url;
        this.captions = captions;
        subtitleSelected = selected;
    }

    static String type(String path, String declared) {
        path = path.toLowerCase(Locale.ROOT);
        if (path.endsWith(".m3u8") || declared.equalsIgnoreCase("application/vnd.apple.mpegurl")
                || declared.equalsIgnoreCase("application/x-mpegurl")) return "application/x-mpegURL";
        if (path.endsWith(".mpd") || declared.equalsIgnoreCase("application/dash+xml")) return "application/dash+xml";
        if (path.endsWith(".webm") || declared.equalsIgnoreCase("video/webm")) return "video/webm";
        if (path.endsWith(".mkv") || declared.equalsIgnoreCase("video/x-matroska")) return "video/x-matroska";
        return "video/mp4";
    }

    static CastItem stream(String json) {
        if (json == null || json.length() > 1100000) return null;
        try {
            JSONObject source = new JSONObject(json);
            String url = source.getString("url");
            URI u = new URI(url);
            if (url.length() > 8192 || !"https".equalsIgnoreCase(u.getScheme()) || u.getHost() == null
                    || u.getRawUserInfo() != null || u.getFragment() != null
                    || (u.getPort() != -1 && u.getPort() != 443)) return null;
            String title = source.optString("title", "CineJoy");
            String vtt = source.optString("vtt");
            byte[] track = vtt.startsWith("WEBVTT\n") && vtt.length() <= 500000
                    ? vtt.getBytes(StandardCharsets.UTF_8) : null;
            return new CastItem(title.substring(0, Math.min(160, title.length())),
                    type(u.getPath(), source.optString("type")), source.optLong("position"),
                    null, url, track, source.optBoolean("selected"));
        } catch (Exception invalid) {
            return null;
        }
    }

    CastFileServer serve(ContentResolver resolver, InetAddress receiver) throws IOException {
        if (file == null) return captions == null ? null :
                new CastFileServer(receiver, null, 0, null, captions);
        if (!"content".equals(file.getScheme())) throw new IOException("Invalid download");
        long size;
        try (ParcelFileDescriptor fd = resolver.openFileDescriptor(file, "r")) {
            if (fd == null || fd.getStatSize() <= 0) throw new IOException("File unavailable");
            size = fd.getStatSize();
        }
        return new CastFileServer(receiver, offset -> {
            ParcelFileDescriptor fd = resolver.openFileDescriptor(file, "r");
            if (fd == null) throw new IOException("File unavailable");
            FileInputStream input = new ParcelFileDescriptor.AutoCloseInputStream(fd);
            try {
                input.getChannel().position(offset);
                return input;
            } catch (IOException failure) {
                input.close();
                throw failure;
            }
        }, size, type, captions);
    }
}
