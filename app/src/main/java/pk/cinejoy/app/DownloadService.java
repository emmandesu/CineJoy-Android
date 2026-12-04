package pk.cinejoy.app;

import android.Manifest;
import android.app.DownloadManager;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Runs queued transfers independently of the activity and posts CineJoy's progress notification. */
public final class DownloadService extends Service {
    static final String OPEN_DOWNLOADS = "pk.cinejoy.app.OPEN_DOWNLOADS";
    private static final String CHANNEL = "cinejoy-downloads";
    private static final int PROGRESS_ID = 732;
    private static final int RESULT_ID = 733;

    private final Handler handler = new Handler(Looper.getMainLooper());
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private final Runnable poll = this::poll;
    private ManagedDownloads downloads;
    private NotificationManager notifications;
    private boolean foreground;
    private boolean stopped;

    static void refresh(Context context) {
        if (!ManagedDownloads.get(context).hasWork()) return;
        try {
            context.startForegroundService(new Intent(context, DownloadService.class));
        } catch (IllegalStateException | SecurityException restricted) {
            DebugLog.get(context).record("WARN", "download-state", "CineJoy's background transfer service could not start");
        }
    }

    @Override public void onCreate() {
        super.onCreate();
        downloads = ManagedDownloads.get(this);
        notifications = getSystemService(NotificationManager.class);
        NotificationChannel channel = new NotificationChannel(CHANNEL, "CineJoy downloads",
                NotificationManager.IMPORTANCE_LOW);
        channel.setDescription("Progress and results for downloads started in CineJoy");
        channel.setShowBadge(false);
        notifications.createNotificationChannel(channel);
    }

    @Override public int onStartCommand(Intent intent, int flags, int startId) {
        if (!foreground) {
            startForeground(PROGRESS_ID, progress(new ArrayList<>()));
            foreground = true;
        }
        poll();
        return START_STICKY;
    }

    static boolean canNotify(Context context) {
        if (Build.VERSION.SDK_INT >= 33 && context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)
                != PackageManager.PERMISSION_GRANTED) return false;
        NotificationManager manager = context.getSystemService(NotificationManager.class);
        NotificationChannel channel = manager.getNotificationChannel(CHANNEL);
        return manager.areNotificationsEnabled()
                && (channel == null || channel.getImportance() != NotificationManager.IMPORTANCE_NONE);
    }

    private void poll() {
        if (stopped) return;
        handler.removeCallbacks(poll);
        List<ManagedDownloads.Job> active = new ArrayList<>();
        for (ManagedDownloads.Job job : downloads.entries()) {
            if (job.state == DownloadManager.STATUS_PENDING || job.state == DownloadManager.STATUS_RUNNING) {
                active.add(job);
            } else if (downloads.claimResult(job) && canNotify(this)) {
                String message = DownloadTransfer.status(job.state, job.reason);
                notifications.notify(Long.toString(job.id), RESULT_ID,
                        base(job.title()).setContentText(message).setAutoCancel(true).build());
            }
        }

        if (!downloads.hasWork()) {
            finish();
            return;
        }
        ManagedDownloads.Job job = downloads.claim();
        if (job != null) worker.execute(() -> {
            downloads.transfer(job);
            handler.post(poll);
        });
        if (canNotify(this)) notifications.notify(PROGRESS_ID, progress(active));
        handler.postDelayed(poll, 2000);
    }

    private Notification progress(List<ManagedDownloads.Job> active) {
        String title = "CineJoy downloads";
        String message = "Preparing downloads…";
        int percent = -1;
        if (active.size() == 1) {
            ManagedDownloads.Job job = active.get(0);
            title = job.title();
            message = DownloadTransfer.status(job.state, job.reason);
            percent = DownloadPolicy.percent(job.bytes, job.total);
            if (job.bytes > 0) message += " · " + Downloads.size(job.bytes)
                    + (job.total > 0 ? " / " + Downloads.size(job.total) : "");
        } else if (!active.isEmpty()) {
            title = active.size() + " CineJoy downloads";
            long bytes = 0, total = 0;
            boolean known = true;
            for (ManagedDownloads.Job job : active) {
                bytes += Math.max(0, job.bytes);
                total += Math.max(0, job.total);
                known &= job.total > 0;
            }
            if (known) percent = DownloadPolicy.percent(bytes, total);
            message = Downloads.size(bytes) + (known ? " / " + Downloads.size(total) : " downloaded");
        }
        Notification.Builder builder = base(title).setContentText(message).setOngoing(true)
                .setProgress(100, Math.max(0, percent), percent < 0);
        if (Build.VERSION.SDK_INT >= 31) builder.setForegroundServiceBehavior(Notification.FOREGROUND_SERVICE_IMMEDIATE);
        return builder.build();
    }

    private Notification.Builder base(String title) {
        Intent open = new Intent(this, MainActivity.class).setAction(OPEN_DOWNLOADS)
                .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        PendingIntent launch = PendingIntent.getActivity(this, 0, open, PendingIntent.FLAG_IMMUTABLE);
        return new Notification.Builder(this, CHANNEL).setSmallIcon(R.drawable.winking_logo)
                .setContentTitle(title).setCategory(Notification.CATEGORY_PROGRESS)
                .setOnlyAlertOnce(true).setContentIntent(launch).setVisibility(Notification.VISIBILITY_PRIVATE);
    }

    private void finish() {
        stopped = true;
        handler.removeCallbacksAndMessages(null);
        stopForeground(STOP_FOREGROUND_REMOVE);
        stopSelf();
    }

    @Override public void onTimeout(int startId, int type) {
        downloads.stopActive();
        finish();
    }

    @Override public void onDestroy() {
        stopped = true;
        downloads.stopActive();
        handler.removeCallbacksAndMessages(null);
        worker.shutdownNow();
        super.onDestroy();
    }

    @Override public IBinder onBind(Intent intent) { return null; }
}
