package pk.cinejoy.app;

import org.junit.Test;
import static org.junit.Assert.*;

public final class DownloadMediaTest {
    static final String MATROSKA = "1a45dfa38b4282886d6174726f736b61";

    @Test public void usesContainerBytesInsteadOfGenericOrMisleadingNames() {
        DownloadMedia matroska = fromHex(MATROSKA);
        assertEquals(DownloadMedia.MKV, matroska);
        assertEquals("The Shining.mkv", matroska.filename("The Shining.bin"));
        assertEquals("The Shining.mkv", matroska.filename("The Shining.mp4"));
        assertEquals("Dr. No.mkv", matroska.filename("Dr. No"));
        assertEquals(DownloadMedia.WEBM, fromHex("1a45dfa3874282847765626d"));
        assertEquals(DownloadMedia.MP4, fromHex("000000186674797069736f6d0000020069736f6d6d703432"));
        assertEquals(DownloadMedia.M4A, fromHex("00000018667479704d344120000002004d3441206d703432"));
    }

    @Test public void rejectsDisguisedWebPagesImagesAndTruncatedHeaders() {
        assertNull(fromHex("3c68746d6c3e"));
        assertNull(fromHex("00000018667479706865696300000000686569636d696631"));
        assertNull(fromHex("524946460000000057454250"));
        assertNull(fromHex("1a45dfa38b4282886d"));
    }

    private static DownloadMedia fromHex(String hex) {
        byte[] bytes = new byte[hex.length() / 2];
        for (int i = 0; i < bytes.length; i++) bytes[i] = (byte) Integer.parseInt(hex.substring(i * 2, i * 2 + 2), 16);
        return DownloadMedia.detect(bytes, bytes.length);
    }
}
