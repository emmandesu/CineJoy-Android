package pk.cinejoy.app;

import android.app.Activity;
import android.app.Dialog;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.content.pm.Signature;
import android.net.Uri;
import android.os.Build;
import android.provider.Settings;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;
import androidx.core.content.FileProvider;
import java.io.File;
import java.io.IOException;
import java.util.Arrays;
import java.util.HashSet;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

final class AppUpdateUi {
    private final Activity activity;
    private final Runnable onStartupResult;
    private final GitHubUpdates github = new GitHubUpdates();
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private Dialog sheet;
    private GitHubUpdates.Release release;
    private File apk;
    private TextView statusView;
    private View checkButton;
    private View downloadButton;
    private View installButton;
    private TextView notesView;
    private ProgressBar downloadProgress;
    private boolean checking;
    private boolean downloading;
    private boolean promptShown;
    private boolean closed;
    private int downloadedPercent;
    private String status = "";

    AppUpdateUi(Activity activity, Runnable onStartupResult) {
        this.activity = activity;
        this.onStartupResult = onStartupResult;
    }

    private boolean releaseBuild() {
        return "release".equals(BuildConfig.BUILD_TYPE);
    }

    void start() {
        if (releaseBuild()) check();
    }

    boolean checking() {
        return checking;
    }

    boolean showStartupPrompt() {
        if (release == null || promptShown || closed) return false;
        promptShown = true;
        sheet = GlassUi.sheet(activity, "CineJoy " + release.version + " is available", "App update · GitHub");
        LinearLayout content = GlassUi.content(sheet);
        addReleaseNotes(content).setText(releaseNotes());
        GlassUi.gap(content, 16);
        button(content, "download", "Download update", true, () -> {
            openSettings(false);
            download();
        });
        Dialog prompt = sheet;
        button(content, "close", "Later", false, prompt::dismiss);
        prompt.show();
        return true;
    }

    void openSettings(boolean checkNow) {
        promptShown = true;
        if (sheet != null) sheet.dismiss();
        sheet = GlassUi.sheet(activity, "App updates", "Installed version " + BuildConfig.VERSION_NAME);
        LinearLayout content = GlassUi.content(sheet);
        statusView = GlassUi.label(activity, "", 14, GlassUi.MUTED, false);
        content.addView(statusView);
        downloadProgress = new ProgressBar(activity, null, android.R.attr.progressBarStyleHorizontal);
        downloadProgress.setMax(100);
        downloadProgress.setProgressTintList(android.content.res.ColorStateList.valueOf(GlassUi.GREEN));
        content.addView(downloadProgress, new LinearLayout.LayoutParams(-1, -2));
        GlassUi.gap(content, 14);
        checkButton = button(content, "reload", "Check for app updates", true, this::check);
        downloadButton = button(content, "download", "Download update", true, this::download);
        installButton = button(content, "download", "Install downloaded update", true, this::install);
        notesView = addReleaseNotes(content);
        button(content, "external", "Open GitHub releases", false, () -> open(GitHubUpdates.RELEASES));
        render();
        sheet.show();
        if (checkNow && releaseBuild() && apk == null) check();
    }

    private void check() {
        if (closed || checking || downloading) return;
        checking = true;
        release = null;
        status = "Checking GitHub for app updates…";
        render();
        worker.execute(() -> {
            GitHubUpdates.Release candidate = null;
            String result;
            try {
                candidate = github.latest(BuildConfig.VERSION_NAME, Build.SUPPORTED_ABIS);
                result = candidate == null ? "You’re on the latest release." : "CineJoy " + candidate.version + " is available.";
            } catch (GitHubUpdates.UpdateException e) {
                result = e.getMessage();
            } catch (Exception e) {
                result = "Couldn’t check GitHub. Check your connection and try again.";
            }
            GitHubUpdates.Release found = candidate;
            String message = result;
            activity.runOnUiThread(() -> {
                if (closed) return;
                checking = false;
                release = found;
                status = message;
                render();
                onStartupResult.run();
            });
        });
    }

    private void download() {
        GitHubUpdates.Release candidate = release;
        if (closed || candidate == null || checking || downloading || apk != null) return;
        downloading = true;
        downloadedPercent = 0;
        status = "Downloading and verifying CineJoy " + candidate.version + "…";
        render();
        worker.execute(() -> {
            File file = null;
            String result;
            try {
                File directory = new File(activity.getCacheDir(), "apk-updates");
                if (!directory.isDirectory() && !directory.mkdirs()) throw new IOException("APK cache unavailable");
                File[] previous = directory.listFiles();
                if (previous != null) for (File old : previous) old.delete();
                file = File.createTempFile("cinejoy-", ".apk", directory);
                github.download(candidate, file, percent -> activity.runOnUiThread(() -> {
                    if (!closed && downloading) {
                        downloadedPercent = percent;
                        if (downloadProgress != null) downloadProgress.setProgress(percent);
                    }
                }));
                verifyArchive(file, candidate.version);
                result = "CineJoy " + candidate.version + " is ready to install.";
            } catch (GitHubUpdates.UpdateException e) {
                result = e.getMessage();
                if (file != null) file.delete();
                file = null;
            } catch (Exception e) {
                result = "Couldn’t download the update. Check your connection and try again.";
                if (file != null) file.delete();
                file = null;
            }
            File ready = file;
            String message = result;
            activity.runOnUiThread(() -> {
                if (closed) {
                    if (ready != null) ready.delete();
                    return;
                }
                downloading = false;
                apk = ready;
                status = message;
                render();
            });
        });
    }

    private void verifyArchive(File file, String version) throws PackageManager.NameNotFoundException, IOException {
        PackageManager manager = activity.getPackageManager();
        int flags = Build.VERSION.SDK_INT >= 28 ? PackageManager.GET_SIGNING_CERTIFICATES : PackageManager.GET_SIGNATURES;
        PackageInfo installed = manager.getPackageInfo(activity.getPackageName(), flags);
        PackageInfo update = manager.getPackageArchiveInfo(file.getPath(), flags);
        if (update == null || !installed.packageName.equals(update.packageName)
                || !version.equals(update.versionName) || code(update) <= code(installed)
                || !sameSigner(installed, update)) {
            throw new GitHubUpdates.UpdateException("This APK cannot update your installed CineJoy version.");
        }
    }

    private static long code(PackageInfo info) {
        return Build.VERSION.SDK_INT >= 28 ? info.getLongVersionCode() : info.versionCode;
    }

    private static boolean sameSigner(PackageInfo installed, PackageInfo update) {
        Signature[] installedSigners = signers(installed);
        Signature[] updateSigners = signers(update);
        return installedSigners != null && installedSigners.length > 0 && updateSigners != null
                && new HashSet<>(Arrays.asList(installedSigners)).equals(new HashSet<>(Arrays.asList(updateSigners)));
    }

    private static Signature[] signers(PackageInfo info) {
        if (Build.VERSION.SDK_INT < 28) return info.signatures;
        return info.signingInfo == null ? null : info.signingInfo.getApkContentsSigners();
    }

    private void install() {
        if (apk == null) return;
        if (!apk.isFile()) {
            apk = null;
            status = "Android cleared the download. Download it again.";
            render();
            return;
        }
        try {
            if (!activity.getPackageManager().canRequestPackageInstalls()) {
                status = "Allow CineJoy to install apps in Android settings, then tap Install downloaded update again.";
                render();
                activity.startActivity(new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                        Uri.parse("package:" + activity.getPackageName())));
                return;
            }
            Uri uri = FileProvider.getUriForFile(activity, activity.getPackageName() + ".apk-updates", apk);
            activity.startActivity(new Intent(Intent.ACTION_VIEW)
                    .setDataAndType(uri, "application/vnd.android.package-archive")
                    .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION));
        } catch (ActivityNotFoundException | SecurityException unavailable) {
            toast("Android couldn’t open the package installer.");
        }
    }

    private void render() {
        if (statusView == null) return;
        boolean idle = !checking && !downloading;
        statusView.setText(!releaseBuild() ? "Install the signed release from GitHub to receive in-app updates."
                : status.isEmpty() ? "Check GitHub for the latest signed APK." : status);
        checkButton.setVisibility(releaseBuild() && release == null ? View.VISIBLE : View.GONE);
        checkButton.setEnabled(idle);
        downloadButton.setVisibility(release != null && apk == null && !downloading ? View.VISIBLE : View.GONE);
        installButton.setVisibility(apk != null ? View.VISIBLE : View.GONE);
        downloadProgress.setVisibility(downloading ? View.VISIBLE : View.GONE);
        downloadProgress.setProgress(downloadedPercent);
        notesView.setVisibility(release == null ? View.GONE : View.VISIBLE);
        if (release != null) notesView.setText(releaseNotes());
    }

    private TextView addReleaseNotes(LinearLayout content) {
        TextView view = GlassUi.label(activity, "", 14, GlassUi.MUTED, false);
        view.setLineSpacing(GlassUi.dp(activity, 4), 1);
        view.setPadding(0, GlassUi.dp(activity, 8), 0, GlassUi.dp(activity, 12));
        content.addView(view, new LinearLayout.LayoutParams(-1, -2));
        return view;
    }

    private String releaseNotes() {
        if (release.notes.isEmpty()) return "GitHub has no changelog for this version.";
        return "What’s new\n\n" + release.notes.replaceFirst("^## Changelog\\s+", "")
                .replace("<br>", "").replaceAll("(?m)^#{1,6} +", "")
                .replaceAll("\\[([^\\]]+)]\\(https://github\\.com/[^)]+\\)", "$1")
                .replaceAll("(?m)^[-*] +", "• ").replace("**", "").replace("`", "");
    }

    private View button(LinearLayout content, String icon, String title, boolean primary, Runnable action) {
        View view = GlassUi.action(activity, icon, title, primary, action);
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, -2);
        params.bottomMargin = GlassUi.dp(activity, 8);
        content.addView(view, params);
        return view;
    }

    private void open(String url) {
        try {
            activity.startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(url)));
        } catch (ActivityNotFoundException unavailable) {
            toast("No browser is available.");
        }
    }

    private void toast(String message) {
        Toast.makeText(activity, message, Toast.LENGTH_LONG).show();
    }

    void close() {
        closed = true;
        github.close();
        worker.shutdownNow();
        if (sheet != null) sheet.dismiss();
    }
}
