package pk.cinejoy.app;

import android.content.ContentResolver;
import android.net.Uri;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.Locale;

/** Identifies the container from a bounded prefix of the local file. */
enum DownloadMedia {
    MKV("mkv", "video/x-matroska"), WEBM("webm", "video/webm"),
    MP4("mp4", "video/mp4"), M4A("m4a", "audio/mp4"), MOV("mov", "video/quicktime"),
    THREE_GP("3gp", "video/3gpp"), AVI("avi", "video/x-msvideo"),
    WAV("wav", "audio/wav"), FLAC("flac", "audio/flac"), OGG("ogg", "audio/ogg"),
    OPUS("opus", "audio/ogg"), OGV("ogv", "video/ogg"), MP3("mp3", "audio/mpeg"),
    TS("ts", "video/mp2t"), FLV("flv", "video/x-flv");

    private static final int HEADER_LIMIT = 4096;
    final String extension;
    final String mime;

    DownloadMedia(String extension, String mime) {
        this.extension = extension;
        this.mime = mime;
    }

    static DownloadMedia read(ContentResolver resolver, Uri uri) {
        try (InputStream input = resolver.openInputStream(uri)) {
            if (input == null) return null;
            byte[] prefix = new byte[HEADER_LIMIT];
            int length = 0;
            while (length < prefix.length) {
                int count = input.read(prefix, length, prefix.length - length);
                if (count <= 0) break;
                length += count;
            }
            return detect(prefix, length);
        } catch (IOException | RuntimeException unavailable) {
            return null;
        }
    }

    static DownloadMedia detect(byte[] bytes, int length) {
        if (length >= 5 && (bytes[0] & 255) == 0x1a && (bytes[1] & 255) == 0x45
                && (bytes[2] & 255) == 0xdf && (bytes[3] & 255) == 0xa3) {
            return ebml(bytes, length);
        }
        if (matches(bytes, length, 0, "RIFF")) {
            if (matches(bytes, length, 8, "AVI ")) return AVI;
            if (matches(bytes, length, 8, "WAVE")) return WAV;
            return null;
        }
        if (matches(bytes, length, 0, "fLaC")) return FLAC;
        if (matches(bytes, length, 0, "OggS") && length > 27 && bytes[4] == 0) {
            int packet = 27 + (bytes[26] & 255);
            if (matches(bytes, length, packet, "OpusHead")) return OPUS;
            if (matches(bytes, length, packet, "\u0001vorbis") || matches(bytes, length, packet, "\u007fFLAC")) return OGG;
            if (matches(bytes, length, packet + 1, "theora")) return OGV;
        }
        if (matches(bytes, length, 0, "FLV") && length >= 9 && bytes[3] == 1 && (bytes[4] & 5) != 0) return FLV;
        if (length > 376 && bytes[0] == 0x47 && bytes[188] == 0x47 && bytes[376] == 0x47) return TS;
        DownloadMedia mp4 = isoBaseMedia(bytes, length);
        if (mp4 != null) return mp4;
        int offset = 0;
        if (length >= 10 && matches(bytes, length, 0, "ID3")) {
            for (int i = 6; i < 10; i++) if (bytes[i] < 0) return null;
            offset = 10 + ((bytes[6] & 127) << 21) + ((bytes[7] & 127) << 14)
                    + ((bytes[8] & 127) << 7) + (bytes[9] & 127);
        }
        if (matches(bytes, length, offset, "fLaC")) return FLAC;
        if (offset <= length - 4 && (bytes[offset] & 255) == 255 && (bytes[offset + 1] & 0xe6) == 0xe2
                && (bytes[offset + 1] & 0x18) != 0x08 && (bytes[offset + 2] & 0xf0) != 0
                && (bytes[offset + 2] & 0xf0) != 0xf0 && (bytes[offset + 2] & 0x0c) != 0x0c) return MP3;
        return null;
    }

    private static DownloadMedia ebml(byte[] bytes, int length) {
        int headerWidth = width(bytes[4], 8);
        if (headerWidth == 0 || 4 + headerWidth > length) return null;
        long end = Math.min(length, 4L + headerWidth + size(bytes, 4, headerWidth));
        for (int offset = 4 + headerWidth; offset < end; ) {
            int idWidth = width(bytes[offset], 4);
            int sizeStart = offset + idWidth;
            if (idWidth == 0 || sizeStart >= end) return null;
            int sizeWidth = width(bytes[sizeStart], 8);
            int body = sizeStart + sizeWidth;
            if (sizeWidth == 0 || body > end) return null;
            long count = size(bytes, sizeStart, sizeWidth);
            if (count > end - body) return null;
            if (idWidth == 2 && bytes[offset] == 0x42 && bytes[offset + 1] == (byte) 0x82) {
                if (count == 8 && matches(bytes, length, body, "matroska")) return MKV;
                if (count == 4 && matches(bytes, length, body, "webm")) return WEBM;
                return null;
            }
            offset = body + (int) count;
        }
        return null;
    }

    private static int width(byte value, int limit) {
        for (int i = 1, bit = 128; i <= limit; i++, bit >>= 1) {
            if ((value & bit) != 0) return i;
        }
        return 0;
    }

    private static long size(byte[] bytes, int start, int width) {
        long value = bytes[start] & (255 >>> width);
        for (int i = 1; i < width; i++) value = (value << 8) | (bytes[start + i] & 255);
        return value;
    }

    private static DownloadMedia isoBaseMedia(byte[] bytes, int length) {
        for (int offset = 0; offset <= length - 16; ) {
            long size = ((bytes[offset] & 255L) << 24) | ((bytes[offset + 1] & 255L) << 16)
                    | ((bytes[offset + 2] & 255L) << 8) | (bytes[offset + 3] & 255L);
            if (matches(bytes, length, offset + 4, "ftyp") && size >= 16) {
                String brand = new String(bytes, offset + 8, 4, StandardCharsets.US_ASCII);
                if (brand.startsWith("3gp")) return THREE_GP;
                switch (brand) {
                    case "qt  ": return MOV;
                    case "M4A ": case "M4B ": return M4A;
                    case "isom": case "mp41": case "mp42": case "avc1": case "hvc1": case "hev1":
                    case "av01": case "dby1": case "dvh1": case "dvhe": case "dash": case "M4V ":
                    case "MSNV": case "cmfc": case "cmfs": return MP4;
                    default: return brand.matches("iso[2-9]") ? MP4 : null;
                }
            }
            if ((!matches(bytes, length, offset + 4, "free") && !matches(bytes, length, offset + 4, "wide"))
                    || size < 8 || size > length - offset) return null;
            offset += (int) size;
        }
        return null;
    }

    private static boolean matches(byte[] bytes, int length, int offset, String expected) {
        if (offset < 0 || offset > length - expected.length()) return false;
        for (int i = 0; i < expected.length(); i++) if ((bytes[offset + i] & 255) != expected.charAt(i)) return false;
        return true;
    }

    static String stem(String name) {
        return name.replaceFirst("(?i)\\.(mkv|webm|mov|mp4|m4v|m4a|m4b|3gp|avi|wav|flac|ogg|opus|ogv|mp3|ts|flv|mpeg|mpg|aac|bin|dat|tmp|part|download)$", "");
    }

    String filename(String name) {
        if (name.toLowerCase(Locale.ROOT).endsWith("." + extension)) return name;
        return stem(name) + "." + extension;
    }
}
