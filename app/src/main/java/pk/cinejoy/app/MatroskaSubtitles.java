package pk.cinejoy.app;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InterruptedIOException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.zip.InflaterInputStream;

/** Reads subtitle metadata and a selected track from a seekable Matroska file. */
final class MatroskaSubtitles {
    private static final long SEGMENT = 0x18538067;
    private static final long SEEK_HEAD = 0x114D9B74;
    private static final long INFO = 0x1549A966;
    private static final long TRACKS = 0x1654AE6B;
    private static final long CLUSTER = 0x1F43B675;
    private static final int MAX_PACKET = 2 * 1024 * 1024;
    private static final long MAX_TRACK_BYTES = 64L * 1024 * 1024;

    static final class Track {
        final long number;
        final String name;
        final String language;
        final String codec;
        final boolean forced;
        final long compression;
        final byte[] compressionSettings;

        Track(long number, String name, String language, String codec, boolean forced, long compression, byte[] compressionSettings) {
            this.number = number;
            this.name = name;
            this.language = language;
            this.codec = codec;
            this.forced = forced;
            this.compression = compression;
            this.compressionSettings = compressionSettings;
        }

        String format() {
            switch (codec) {
                case "S_TEXT/UTF8":
                case "S_TEXT/ASCII": return "SRT";
                case "S_TEXT/ASS":
                case "S_ASS": return "ASS";
                case "S_TEXT/SSA":
                case "S_SSA": return "SSA";
                case "S_TEXT/WEBVTT":
                case "S_WEBVTT/SUBTITLES":
                case "S_WEBVTT/CAPTIONS":
                case "D_WEBVTT/SUBTITLES":
                case "D_WEBVTT/CAPTIONS": return "WebVTT";
                case "S_HDMV/PGS": return "PGS";
                case "S_VOBSUB": return "VobSub";
                default: return codec.isEmpty() ? "Unknown format" : codec;
            }
        }

        boolean supported() {
            if (compression != -1 && compression != 0 && compression != 3) return false;
            switch (format()) {
                case "SRT":
                case "ASS":
                case "SSA":
                case "WebVTT":
                case "PGS": return true;
                default: return false;
            }
        }
    }

    static final class Catalog {
        final long start;
        final long end;
        final long scale;
        final List<Track> tracks;

        Catalog(long start, long end, long scale, List<Track> tracks) {
            this.start = start;
            this.end = end;
            this.scale = scale;
            this.tracks = tracks;
        }
    }
    private static final class Cue {
        final long start;
        final long end;
        final String text;

        Cue(long start, long end, String text) {
            this.start = start;
            this.end = end;
            this.text = text;
        }
    }

    static final class Timeline {
        private final List<Cue> cues;
        private final long[] lastEnd;
        private final PgsSubtitles.Timeline pictures;

        private Timeline(List<Cue> cues, PgsSubtitles.Timeline pictures) {
            cues.sort(Comparator.comparingLong(cue -> cue.start));
            this.cues = cues;
            this.pictures = pictures;
            lastEnd = new long[cues.size()];
            for (int i = 0; i < cues.size(); i++) {
                lastEnd[i] = Math.max(cues.get(i).end, i == 0 ? 0 : lastEnd[i - 1]);
            }
        }

        boolean isEmpty() { return cues.isEmpty() && (pictures == null || pictures.isEmpty()); }

        String textAt(long time) {
            int low = 0, high = cues.size();
            while (low < high) {
                int mid = (low + high) >>> 1;
                if (cues.get(mid).start <= time) low = mid + 1;
                else high = mid;
            }
            int end = low;
            low = 0;
            while (low < high) {
                int mid = (low + high) >>> 1;
                if (lastEnd[mid] <= time) low = mid + 1;
                else high = mid;
            }
            StringBuilder text = new StringBuilder();
            for (int i = low; i < end; i++) {
                Cue cue = cues.get(i);
                if (cue.end <= time) continue;
                if (text.length() != 0) text.append('\n');
                text.append(cue.text);
                if (text.length() >= 8000) break;
            }
            return text.toString();
        }

        PgsSubtitles.Picture pictureAt(long time) {
            return pictures == null ? null : pictures.at(time);
        }
    }

    static Catalog inspect(FileChannel channel) throws IOException {
        Reader reader = new Reader(channel);
        if (reader.length < 4 || reader.read(0) != 0x1A || reader.read(1) != 0x45
                || reader.read(2) != 0xDF || reader.read(3) != 0xA3) return null;
        Element header = reader.element(0, reader.length);
        long position = header.end;
        while (position < reader.length) {
            Element element = reader.element(position, reader.length);
            if (element.id == SEGMENT) return catalog(reader, element);
            position = element.end;
        }
        return null;
    }

    private static Catalog catalog(Reader reader, Element segment) throws IOException {
        List<Track> tracks = new ArrayList<>();
        long scale = 1_000_000;
        boolean foundInfo = false;
        boolean foundTracks = false;
        for (long position = segment.data; position < segment.end;) {
            Element element = reader.element(position, segment.end);
            if (element.id == SEEK_HEAD) {
                for (long cursor = element.data; cursor < element.end;) {
                    Element entry = reader.element(cursor, element.end);
                    cursor = entry.end;
                    if (entry.id != 0x4DBB) continue;
                    long id = 0, offset = -1;
                    for (long fieldOffset = entry.data; fieldOffset < entry.end;) {
                        Element field = reader.element(fieldOffset, entry.end);
                        fieldOffset = field.end;
                        if (field.id == 0x53AB) id = reader.number(field);
                        if (field.id == 0x53AC) offset = reader.number(field);
                    }
                    if (offset < 0 || offset >= segment.end - segment.data) continue;
                    if ((id == INFO && !foundInfo) || (id == TRACKS && !foundTracks)) {
                        Element target = reader.element(segment.data + offset, segment.end);
                        if (target.id == INFO && id == INFO) {
                            scale = timeScale(reader, target);
                            foundInfo = true;
                        } else if (target.id == TRACKS && id == TRACKS) {
                            readTracks(reader, target, tracks);
                            foundTracks = true;
                        }
                    }
                }
            } else if (element.id == INFO && !foundInfo) {
                scale = timeScale(reader, element);
                foundInfo = true;
            } else if (element.id == TRACKS && !foundTracks) {
                readTracks(reader, element, tracks);
                foundTracks = true;
            }
            if (foundInfo && foundTracks) break;
            position = nextSegmentElement(reader, element);
        }
        return new Catalog(segment.data, segment.end, scale, java.util.Collections.unmodifiableList(tracks));
    }

    private static long timeScale(Reader reader, Element info) throws IOException {
        for (long cursor = info.data; cursor < info.end;) {
            Element child = reader.element(cursor, info.end);
            cursor = child.end;
            if (child.id == 0x2AD7B1) {
                long scale = reader.number(child);
                if (scale <= 0) throw new IOException("Invalid Matroska timestamp scale");
                return scale;
            }
        }
        return 1_000_000;
    }

    private static void readTracks(Reader reader, Element parent, List<Track> tracks) throws IOException {
        for (long offset = parent.data; offset < parent.end;) {
            Element entry = reader.element(offset, parent.end);
            offset = entry.end;
            if (entry.id != 0xAE) continue;
            long type = 0, number = 0;
            String name = "", language = "eng", ietf = "", codec = "";
            boolean forced = false;
            Element encodings = null;
            for (long cursor = entry.data; cursor < entry.end;) {
                Element field = reader.element(cursor, entry.end);
                cursor = field.end;
                if (field.id == 0x83) type = reader.number(field);
                if (field.id == 0xD7) number = reader.number(field);
                if (field.id == 0x536E) name = reader.text(field);
                if (field.id == 0x22B59C) language = reader.text(field);
                if (field.id == 0x22B59D) ietf = reader.text(field);
                if (field.id == 0x86) codec = reader.text(field);
                if (field.id == 0x55AA) forced = reader.number(field) == 1;
                if (field.id == 0x6D80) encodings = field;
            }
            if (type != 17 || number <= 0) continue;
            if (tracks.size() >= 128) throw new IOException("Too many Matroska subtitle tracks");
            Compression compression = compression(reader, encodings);
            tracks.add(new Track(number, name, ietf.isEmpty() ? language : ietf, codec, forced,
                    compression.algorithm, compression.settings));
        }
    }

    private static final class Compression {
        final long algorithm;
        final byte[] settings;

        Compression(long algorithm, byte[] settings) {
            this.algorithm = algorithm;
            this.settings = settings;
        }
    }

    private static Compression compression(Reader reader, Element encodings) throws IOException {
        Compression result = new Compression(-1, new byte[0]);
        if (encodings == null) return result;
        boolean encoded = false;
        for (long cursor = encodings.data; cursor < encodings.end;) {
            Element entry = reader.element(cursor, encodings.end);
            cursor = entry.end;
            if (entry.id != 0x6240) continue;
            long scope = 1, type = 0;
            Element values = null;
            for (long fieldOffset = entry.data; fieldOffset < entry.end;) {
                Element field = reader.element(fieldOffset, entry.end);
                fieldOffset = field.end;
                if (field.id == 0x5032) scope = reader.number(field);
                if (field.id == 0x5033) type = reader.number(field);
                if (field.id == 0x5034) values = field;
            }
            if ((scope & 1) == 0) continue;
            if (encoded || type != 0 || values == null) return new Compression(-2, new byte[0]);
            encoded = true;
            long algorithm = 0;
            byte[] settings = new byte[0];
            for (long fieldOffset = values.data; fieldOffset < values.end;) {
                Element field = reader.element(fieldOffset, values.end);
                fieldOffset = field.end;
                if (field.id == 0x4254) algorithm = reader.number(field);
                if (field.id == 0x4255) settings = reader.bytes(field.data, field.end, 4096);
            }
            result = new Compression(algorithm, settings);
        }
        return result;
    }

    static Timeline read(FileChannel channel, Catalog catalog, Track track) throws IOException {
        Reader reader = new Reader(channel);
        List<Cue> cues = new ArrayList<>();
        PgsSubtitles pgs = track.format().equals("PGS") ? new PgsSubtitles() : null;
        long total = 0;
        for (long cursor = catalog.start; cursor < catalog.end;) {
            Element element = reader.element(cursor, catalog.end);
            if (element.id != CLUSTER) {
                cursor = element.end;
                continue;
            }
            long clusterTime = 0;
            long first = element.data;
            // Timestamp normally comes first. Find it before reading any blocks.
            for (long offset = first; offset < element.end;) {
                Element child = reader.element(offset, element.end);
                if (element.unknown && segmentLevel(child.id)) break;
                if (child.id == 0xE7) {
                    clusterTime = reader.number(child);
                    if (offset == first) first = child.end;
                    break;
                }
                offset = child.end;
            }
            cursor = element.end;
            for (long offset = first; offset < element.end;) {
                Element child = reader.element(offset, element.end);
                if (element.unknown && segmentLevel(child.id)) {
                    cursor = offset;
                    break;
                }
                offset = child.end;
                Element block = child.id == 0xA3 ? child : null;
                long duration = 0;
                if (child.id == 0xA0) {
                    for (long itemOffset = child.data; itemOffset < child.end;) {
                        Element item = reader.element(itemOffset, child.end);
                        itemOffset = item.end;
                        if (item.id == 0xA1) block = item;
                        if (item.id == 0x9B) duration = reader.number(item);
                    }
                }
                if (block == null) continue;
                Vint number = reader.vint(block.data, block.end, false, 8);
                if (number.value != track.number) continue;
                long clock = block.data + number.length;
                if (block.end - clock < 3) throw new IOException("Invalid subtitle block");
                int flags = reader.read(clock + 2);
                if ((flags & 6) != 0) continue;
                int relative = (short) ((reader.read(clock) << 8) | reader.read(clock + 1));
                long time = toMillis((double) clusterTime + relative, catalog.scale);
                byte[] data = reader.bytes(clock + 3, block.end, MAX_PACKET);
                data = unpack(track, data);
                total += data.length;
                if (total > MAX_TRACK_BYTES || cues.size() >= 100_000) {
                    throw new IOException("Matroska subtitle track exceeds memory limit");
                }
                long length = duration > 0 ? Math.max(1, toMillis(duration, catalog.scale)) : 0;
                if (pgs != null) {
                    pgs.accept(time, length, data);
                } else {
                    String text = caption(track, data);
                    if (!text.isEmpty()) {
                        long end = time + Math.min(length > 0 ? length : 5000, Long.MAX_VALUE - time);
                        cues.add(new Cue(time, end, text));
                    }
                }
            }
        }
        return new Timeline(cues, pgs == null ? null : pgs.timeline());
    }

    private static long nextSegmentElement(Reader reader, Element element) throws IOException {
        if (element.id == CLUSTER && element.unknown) {
            for (long offset = element.data; offset < element.end;) {
                Element child = reader.element(offset, element.end);
                if (segmentLevel(child.id)) return offset;
                offset = child.end;
            }
        }
        return element.end;
    }

    private static boolean segmentLevel(long id) {
        return id == SEEK_HEAD || id == INFO || id == TRACKS || id == CLUSTER || id == 0x1C53BB6B
                || id == 0x1941A469 || id == 0x1043A770 || id == 0x1254C367;
    }

    private static long toMillis(double ticks, long scale) {
        return (long) Math.max(0, ticks * scale / 1_000_000d);
    }

    private static byte[] unpack(Track track, byte[] data) throws IOException {
        if (track.compression == 3) {
            byte[] header = track.compressionSettings;
            if (header.length + data.length > MAX_PACKET) throw new IOException("Subtitle packet too large");
            byte[] combined = new byte[header.length + data.length];
            System.arraycopy(header, 0, combined, 0, header.length);
            System.arraycopy(data, 0, combined, header.length, data.length);
            return combined;
        }
        if (track.compression != 0) return data;
        try (InflaterInputStream input = new InflaterInputStream(new ByteArrayInputStream(data));
             ByteArrayOutputStream output = new ByteArrayOutputStream()) {
            byte[] buffer = new byte[4096];
            for (int count; (count = input.read(buffer)) != -1;) {
                if (output.size() + count > MAX_PACKET) throw new IOException("Subtitle packet too large");
                output.write(buffer, 0, count);
            }
            return output.toByteArray();
        }
    }

    private static String caption(Track track, byte[] data) {
        String format = track.format();
        String text = new String(data, 0, Math.min(data.length, 8192), StandardCharsets.UTF_8);
        if (format.equals("ASS") || format.equals("SSA")) {
            String[] parts = text.split(",", 9);
            if (parts.length != 9) return "";
            text = parts[8].replaceAll("\\{[^{}]*}", "").replace("\\N", "\n").replace("\\n", "\n").replace("\\h", " ");
        } else if (format.equals("WebVTT")) {
            if (!track.codec.equals("S_TEXT/WEBVTT")) {
                // WebM-style blocks prefix the caption with the cue ID and settings.
                String[] lines = text.split("\r?\n", 3);
                if (lines.length != 3) return "";
                text = lines[2];
            }
            text = text.replaceAll("<[^<>]*>", "").replace("&lt;", "<").replace("&gt;", ">")
                    .replace("&nbsp;", "\u00a0").replace("&lrm;", "\u200e").replace("&rlm;", "\u200f").replace("&amp;", "&");
        }
        if (format.equals("SRT")) {
            text = text.replaceAll("(?i)</?(?:b|i|u|s|font)(?:\\s+[^<>]*)?>", "");
        }
        return text.replace("\u0000", "").replace("\ufeff", "").trim();
    }

    private static final class Vint {
        final long value;
        final int length;

        Vint(long value, int length) {
            this.value = value;
            this.length = length;
        }
    }
    private static final class Element {
        final long id;
        final long data;
        final long end;
        final boolean unknown;

        Element(long id, long data, long end, boolean unknown) {
            this.id = id;
            this.data = data;
            this.end = end;
            this.unknown = unknown;
        }
    }

    private static final class Reader {
        private final FileChannel channel;
        private final long length;
        private final ByteBuffer buffer = ByteBuffer.allocate(4096);
        private long base = -4096;

        Reader(FileChannel channel) throws IOException {
            this.channel = channel;
            length = channel.size();
        }

        int read(long offset) throws IOException {
            if (offset < 0 || offset >= length) throw new IOException("Truncated Matroska file");
            if (offset < base || offset - base >= buffer.limit()) {
                buffer.clear();
                if (channel.read(buffer, offset) <= 0) throw new IOException("Couldn’t read Matroska file");
                buffer.flip();
                base = offset;
            }
            return buffer.get((int) (offset - base)) & 255;
        }

        Vint vint(long offset, long limit, boolean keepMarker, int max) throws IOException {
            if (offset >= limit) throw new IOException("Incomplete Matroska identifier");
            int first = read(offset);
            int marker = 128, size = 1;
            while (marker != 0 && (first & marker) == 0) {
                marker >>= 1;
                size++;
            }
            if (size > max || size > limit - offset) throw new IOException("Invalid Matroska identifier");
            long value = keepMarker ? first : first & (marker - 1);
            for (int i = 1; i < size; i++) value = (value << 8) | read(offset + i);
            return new Vint(value, size);
        }

        Element element(long offset, long limit) throws IOException {
            if (Thread.currentThread().isInterrupted()) throw new InterruptedIOException();
            Vint id = vint(offset, limit, true, 4);
            Vint size = vint(offset + id.length, limit, false, 8);
            long data = offset + id.length + size.length;
            boolean unknown = size.value == (1L << (size.length * 7)) - 1;
            if (!unknown && size.value > limit - data) throw new IOException("Incomplete Matroska element");
            return new Element(id.value, data, unknown ? limit : data + size.value, unknown);
        }

        long number(Element element) throws IOException {
            if (element.end - element.data > 8) throw new IOException("Invalid Matroska integer");
            long value = 0;
            for (long offset = element.data; offset < element.end; offset++) value = (value << 8) | read(offset);
            return value;
        }

        String text(Element element) throws IOException {
            return new String(bytes(element.data, element.end, 4096), StandardCharsets.UTF_8).trim();
        }

        byte[] bytes(long begin, long end, int max) throws IOException {
            if (begin < 0 || end > length || end < begin || end - begin > max) {
                throw new IOException("Invalid Matroska packet length");
            }
            ByteBuffer destination = ByteBuffer.allocate((int) (end - begin));
            while (destination.hasRemaining()) {
                if (channel.read(destination, begin + destination.position()) <= 0) {
                    throw new IOException("Incomplete Matroska packet");
                }
            }
            return destination.array();
        }
    }
}
