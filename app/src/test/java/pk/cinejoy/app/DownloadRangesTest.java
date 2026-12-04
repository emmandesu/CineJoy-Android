package pk.cinejoy.app;

import static org.junit.Assert.assertEquals;
import org.junit.Test;

public final class DownloadRangesTest {
    @Test public void appendsOnlyTheExpectedRemainder() {
        assertEquals(100, DownloadRanges.resumeTotal(40, 100, "\"movie\"", 206, "bytes 40-99/100", "\"movie\"", 60));
        assertEquals(100, DownloadRanges.resumeTotal(40, 100, "\"movie\"", 206, "bytes 40-99/100", null, 60));
        assertEquals(-1, DownloadRanges.resumeTotal(40, 100, "\"movie\"", 200, null, "\"movie\"", 100));
        assertEquals(-1, DownloadRanges.resumeTotal(40, 100, "\"movie\"", 206, "bytes 41-99/100", "\"movie\"", 59));
        assertEquals(-1, DownloadRanges.resumeTotal(40, 100, "\"movie\"", 206, "bytes 40-98/100", "\"movie\"", 59));
        assertEquals(-1, DownloadRanges.resumeTotal(40, 100, "\"movie\"", 206, "bytes 40-99/100", "\"different\"", 60));
        assertEquals(-1, DownloadRanges.resumeTotal(40, 100, "\"movie\"", 206, "bytes 40-109/110", null, 70));
        assertEquals(-1, DownloadRanges.resumeTotal(40, 100, "\"movie\"", 206, "bytes 40-99/100", null, 59));
        assertEquals(-1, DownloadRanges.resumeTotal(40, 100, "W/\"movie\"", 206, "bytes 40-99/100", null, 60));
    }
}
