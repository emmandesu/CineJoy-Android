package pk.cinejoy.app;

import static org.junit.Assert.*;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.util.zip.DeflaterOutputStream;
import org.junit.Test;

public class MatroskaSubtitlesTest {
    @Test public void discoversTextFormatsAndUsesTheirOwnTiming() throws IOException {
        byte[] tracks = tag(0x1654AE6B, track(1, "V_MPEG4/ISO/AVC", 1), track(2, "S_TEXT/UTF8", 17),
                track(3, "S_TEXT/ASS", 17), track(4, "D_WEBVTT/SUBTITLES", 17), track(5, "S_VOBSUB", 17),
                track(6, "S_TEXT/SSA", 17), track(7, "S_TEXT/WEBVTT", 17));
        byte[] cluster = tag(0x1F43B675, integer(0xE7, 500),
                block(1, 10, 5, bytes(0, 255, 14)), block(2, -20, 100, utf8("<i>Hello</i>")),
                block(2, 10, 20, utf8("世界")), block(3, 0, 10, utf8("0,0,Default,,0,0,0,,{\\i1}Hello, world\\NSecond line")),
                block(4, 20, 20, utf8("cue ID\nline:80%\n<c>Local</c> &amp; offline")),
                block(6, 0, 10, utf8("1,0,Default,,0,0,0,,SSA text")),
                block(7, 0, 10, utf8("A standard <i>cue</i>.")));
        byte[] info = tag(0x1549A966, tag(0x2AD7B1, bytes(0x1E, 0x84, 0x80)));
        withFile(mkv(info, tracks, cluster), channel -> {
            MatroskaSubtitles.Catalog catalog = MatroskaSubtitles.inspect(channel);
            assertEquals(6, catalog.tracks.size());
            MatroskaSubtitles.Track srt = catalog.tracks.get(0);
            assertEquals("SRT", srt.format());
            assertEquals("en-GB", srt.language);
            assertEquals("Test track", srt.name);
            assertTrue(srt.forced);
            MatroskaSubtitles.Timeline text = MatroskaSubtitles.read(channel, catalog, srt);
            assertEquals("", text.textAt(959));
            assertEquals("Hello", text.textAt(960));
            assertEquals("Hello\n世界", text.textAt(1020));
            assertEquals("Hello", text.textAt(1060));
            assertEquals("", text.textAt(1160));
            assertEquals("Hello, world\nSecond line", MatroskaSubtitles.read(channel, catalog, catalog.tracks.get(1)).textAt(1000));
            assertEquals("Local & offline", MatroskaSubtitles.read(channel, catalog, catalog.tracks.get(2)).textAt(1040));
            assertEquals("VobSub", catalog.tracks.get(3).format());
            assertFalse(catalog.tracks.get(3).supported());
            assertEquals("SSA text", MatroskaSubtitles.read(channel, catalog, catalog.tracks.get(4)).textAt(1000));
            assertEquals("A standard cue.", MatroskaSubtitles.read(channel, catalog, catalog.tracks.get(5)).textAt(1000));
        });
    }

    @Test public void handlesCompressedTracksInUnknownSizeClusters() throws IOException {
        ByteArrayOutputStream compressed = new ByteArrayOutputStream();
        try (DeflaterOutputStream writer = new DeflaterOutputStream(compressed)) {
            writer.write(utf8("Compressed"));
        }
        byte[] encodings = tag(0x6D80, tag(0x6240, tag(0x5034, integer(0x4254, 0))));
        byte[] header = tag(0x6D80, tag(0x6240, tag(0x5034, integer(0x4254, 3), tag(0x4255, utf8("Restored ")))));
        byte[] tracks = tag(0x1654AE6B, track(1, "S_TEXT/UTF8", 17, encodings),
                track(2, "S_TEXT/UTF8", 17, header));
        byte[] firstCluster = bytes(0x1F, 0x43, 0xB6, 0x75, 255);
        byte[] second = tag(0x1F43B675, integer(0xE7, 300), block(1, 0, 20, compressed.toByteArray()),
                block(2, 0, 20, utf8("header")));
        withFile(mkv(firstCluster, integer(0xE7, 0), block(1, 0, 20, compressed.toByteArray()), second, tracks), channel -> {
            MatroskaSubtitles.Catalog catalog = MatroskaSubtitles.inspect(channel);
            MatroskaSubtitles.Timeline compressedTrack = MatroskaSubtitles.read(channel, catalog, catalog.tracks.get(0));
            assertEquals("Compressed", compressedTrack.textAt(0));
            assertEquals("", compressedTrack.textAt(20));
            assertEquals("Compressed", compressedTrack.textAt(301));
            assertEquals("Restored header", MatroskaSubtitles.read(channel, catalog, catalog.tracks.get(1)).textAt(301));
        });
    }

    @Test public void displaysPgsAtItsOriginalCoordinatesUntilItsClearPacket() throws IOException {
        byte[] composition = pgs(0x16, bytes(0x07, 0x80, 0x04, 0x38, 0, 0, 1, 0x80, 0, 0, 1,
                0, 1, 0, 0, 0, 5, 0, 6));
        byte[] white = pgs(0x14, bytes(0, 0, 1, 235, 128, 128, 255));
        byte[] head = pgs(0x15, bytes(0, 1, 0, 0x80, 0, 0, 9, 0, 2, 0, 1, 0, 0x82));
        byte[] tail = pgs(0x15, bytes(0, 1, 0, 0x40, 1, 0, 0));
        byte[] end = pgs(0x80, bytes());
        byte[] clear = pgs(0x16, bytes(0x07, 0x80, 0x04, 0x38, 0, 0, 2, 0, 0, 0, 0));
        byte[] tracks = tag(0x1654AE6B, track(1, "S_HDMV/PGS", 17));
        byte[] cluster = tag(0x1F43B675, integer(0xE7, 1000), block(1, 0, 0, composition),
                block(1, 0, 0, concat(white, head)), block(1, 0, 0, concat(tail, end)),
                block(1, 2000, 0, concat(clear, end)));
        withFile(mkv(tracks, cluster), channel -> {
            MatroskaSubtitles.Catalog catalog = MatroskaSubtitles.inspect(channel);
            MatroskaSubtitles.Timeline timeline = MatroskaSubtitles.read(channel, catalog, catalog.tracks.get(0));
            assertFalse(timeline.isEmpty());
            assertNull(timeline.pictureAt(999));
            PgsSubtitles.Picture picture = timeline.pictureAt(1000);
            assertNotNull(picture);
            assertEquals(1920, picture.width);
            assertEquals(1080, picture.height);
            PgsSubtitles.Pixels layer = picture.pixels().get(0);
            assertEquals(5, layer.x);
            assertEquals(6, layer.y);
            assertEquals(2, layer.width);
            assertEquals(1, layer.height);
            assertArrayEquals(new int[]{-1, -1}, layer.argb);
            assertSame(picture, timeline.pictureAt(2999));
            assertNull(timeline.pictureAt(3000));
        });
    }

    @Test public void skipsNonMatroskaAndRejectsTruncatedElements() throws IOException {
        withFile(bytes(0, 0, 0, 24, 'f', 't', 'y', 'p'), channel -> assertNull(MatroskaSubtitles.inspect(channel)));
        withFile(bytes(0x1A, 0x45, 0xDF, 0xA3, 0x8F), channel -> {
            try {
                MatroskaSubtitles.inspect(channel);
                fail("The element declares a size past the end of the file");
            } catch (IOException expected) {
                assertEquals("Incomplete Matroska element", expected.getMessage());
            }
        });
    }

    private interface Check { void run(FileChannel channel) throws IOException; }

    private static void withFile(byte[] contents, Check check) throws IOException {
        Path path = Files.createTempFile("cinejoy-subtitles-", ".mkv");
        try {
            Files.write(path, contents);
            try (FileChannel channel = FileChannel.open(path)) { check.run(channel); }
        } finally {
            Files.deleteIfExists(path);
        }
    }

    private static byte[] mkv(byte[]... elements) {
        return concat(tag(0x1A45DFA3), tag(0x18538067, elements));
    }

    private static byte[] track(int number, String codec, int type, byte[]... extra) {
        return tag(0xAE, integer(0xD7, number), integer(0x83, type), tag(0x86, utf8(codec)),
                tag(0x536E, utf8("Test track")), tag(0x22B59D, utf8("en-GB")), integer(0x55AA, 1), concat(extra));
    }

    private static byte[] block(int track, int time, int duration, byte[] data) {
        return tag(0xA0, tag(0xA1, bytes(128 | track, time >> 8, time, 0), data), integer(0x9B, duration));
    }

    private static byte[] pgs(int type, byte[] payload) {
        return concat(bytes(type, payload.length >> 8, payload.length), payload);
    }

    private static byte[] integer(int id, int value) {
        return tag(id, value <= 255 ? bytes(value) : bytes(value >> 8, value));
    }

    private static byte[] tag(int id, byte[]... fields) {
        byte[] content = concat(fields);
        byte[] tag = id <= 0xFF ? bytes(id) : id <= 0xFFFF ? bytes(id >> 8, id)
                : id <= 0xFFFFFF ? bytes(id >> 16, id >> 8, id) : bytes(id >> 24, id >> 16, id >> 8, id);
        byte[] size = content.length < 127 ? bytes(0x80 | content.length) : bytes(0x40 | (content.length >> 8), content.length);
        return concat(tag, size, content);
    }

    private static byte[] bytes(int... values) {
        byte[] bytes = new byte[values.length];
        for (int i = 0; i < values.length; i++) bytes[i] = (byte) values[i];
        return bytes;
    }

    private static byte[] concat(byte[]... chunks) {
        ByteArrayOutputStream merged = new ByteArrayOutputStream();
        for (byte[] chunk : chunks) merged.write(chunk, 0, chunk.length);
        return merged.toByteArray();
    }

    private static byte[] utf8(String text) { return text.getBytes(StandardCharsets.UTF_8); }
}
