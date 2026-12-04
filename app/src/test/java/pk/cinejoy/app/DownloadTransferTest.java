package pk.cinejoy.app;

import static android.app.DownloadManager.*;
import static org.junit.Assert.*;

import org.junit.Test;

public final class DownloadTransferTest {
    @Test public void pausedNetworkAndRetryStatesStayDistinct() {
        assertEquals("Waiting for a connection", DownloadTransfer.status(STATUS_PAUSED, PAUSED_WAITING_FOR_NETWORK));
        assertEquals("Connection interrupted · retry scheduled", DownloadTransfer.status(STATUS_PAUSED, PAUSED_WAITING_TO_RETRY));
        assertEquals("Waiting for Wi-Fi", DownloadTransfer.status(STATUS_PAUSED, PAUSED_QUEUED_FOR_WIFI));
    }

    @Test public void failedTransfersExplainWhenTheyNeedARefreshOrRestart() {
        assertTrue(DownloadTransfer.expiredLink(403));
        assertTrue(DownloadTransfer.expiredLink(410));
        assertFalse(DownloadTransfer.expiredLink(ERROR_CANNOT_RESUME));
        assertEquals("The provider could not resume this file", DownloadTransfer.status(STATUS_FAILED, ERROR_CANNOT_RESUME));
        assertEquals("The provider could not resume this file", DownloadTransfer.status(STATUS_FAILED, 416));
    }
}
