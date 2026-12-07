package pk.cinejoy.app;

import android.app.DownloadManager;
import android.database.Cursor;

/** The state Android reports for a transfer, shared by the library and notifications. */
final class DownloadTransfer {
    final long id;
    final String title;
    final int status;
    final int reason;
    final long bytes;
    final long total;

    DownloadTransfer(Cursor cursor) {
        id = number(cursor, DownloadManager.COLUMN_ID);
        title = cursor.getString(cursor.getColumnIndexOrThrow(DownloadManager.COLUMN_TITLE));
        status = (int) number(cursor, DownloadManager.COLUMN_STATUS);
        reason = (int) number(cursor, DownloadManager.COLUMN_REASON);
        bytes = number(cursor, DownloadManager.COLUMN_BYTES_DOWNLOADED_SO_FAR);
        total = number(cursor, DownloadManager.COLUMN_TOTAL_SIZE_BYTES);
    }

    boolean complete() { return status == DownloadManager.STATUS_SUCCESSFUL; }
    boolean failed() { return status == DownloadManager.STATUS_FAILED; }

    static String status(int status, int reason) {
        switch (status) {
            case DownloadManager.STATUS_FAILED: return failure(reason);
            case DownloadManager.STATUS_SUCCESSFUL: return "Download complete";
            case DownloadManager.STATUS_PENDING: return reason == ManagedDownloads.RETRY_PAUSED ? "Waiting to retry" : "Queued";
            case DownloadManager.STATUS_PAUSED:
                switch (reason) {
                    case ManagedDownloads.USER_PAUSED: return "Paused";
                    case ManagedDownloads.RETRY_PAUSED: return "Connection interrupted · tap Resume";
                    case ManagedDownloads.PROVIDER_WAIT: return "Provider rate limited · resume later";
                    case ManagedDownloads.CANCELLING: return "Cancelling…";
                    case DownloadManager.PAUSED_WAITING_FOR_NETWORK: return "Waiting for a connection";
                    case DownloadManager.PAUSED_WAITING_TO_RETRY: return "Connection interrupted · retry scheduled";
                    case DownloadManager.PAUSED_QUEUED_FOR_WIFI: return "Waiting for Wi-Fi";
                    default: return "Paused by Android";
                }
            default: return "Downloading";
        }
    }

    static boolean expiredLink(int reason) {
        return reason == 401 || reason == 403 || reason == 404 || reason == 410;
    }

    private static String failure(int reason) {
        switch (reason) {
            case 401: case 403: case 429: return DownloadProbe.serverMessage(reason);
            case 404: case 410: return "Download link is no longer available (HTTP " + reason + ")";
            case 416: case DownloadManager.ERROR_CANNOT_RESUME: return "The provider could not resume this file";
            case DownloadManager.ERROR_INSUFFICIENT_SPACE: return "Not enough storage";
            case DownloadManager.ERROR_FILE_ALREADY_EXISTS: return "File already exists";
            case DownloadManager.ERROR_HTTP_DATA_ERROR: return "Connection interrupted";
            case DownloadManager.ERROR_UNHANDLED_HTTP_CODE: return "The provider returned an unsupported response";
            case DownloadManager.ERROR_TOO_MANY_REDIRECTS: return "The provider redirected too many times";
            case DownloadManager.ERROR_DEVICE_NOT_FOUND: return "Download storage is unavailable";
            default: return reason >= 400 && reason <= 599 ? DownloadProbe.serverMessage(reason) : "Android error " + reason;
        }
    }

    static long number(Cursor cursor, String column) {
        int index = cursor.getColumnIndex(column);
        return index < 0 || cursor.isNull(index) ? -1 : cursor.getLong(index);
    }
}
