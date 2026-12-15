package pk.cinejoy.app;

import android.app.Activity;
import android.app.Dialog;
import android.content.ActivityNotFoundException;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Build;
import android.view.Gravity;
import android.view.View;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.Locale;

import static pk.cinejoy.app.GlassUi.*;

/** The installed app owns the notes, independent of the signed-in account and network. */
final class ReleaseAnnouncement {
    private static final String SEEN = "seen-install";
    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("d MMMM uuuu", Locale.ENGLISH);
    private final Activity activity;
    private final SharedPreferences prefs;
    private final String installation;
    private Dialog dialog;
    private boolean foreground, destroyed;

    ReleaseAnnouncement(Activity activity) {
        this.activity = activity;
        prefs = activity.getSharedPreferences("release-announcements", Context.MODE_PRIVATE);
        long updated = 0;
        try {
            // Test APKs can replace each other while retaining the public version number.
            updated = activity.getPackageManager().getPackageInfo(activity.getPackageName(), 0).lastUpdateTime;
        } catch (PackageManager.NameNotFoundException ignored) {}
        installation = BuildConfig.VERSION_NAME + ":" + BuildConfig.VERSION_CODE + ":" + updated;
    }

    boolean isShowing() { return dialog != null && dialog.isShowing(); }
    void foreground(boolean value) { foreground = value; }
    void dismissForPlayback() { if (dialog != null) dialog.dismiss(); }
    void close() { destroyed = true; dismissForPlayback(); }

    void maybeShow(boolean ready, boolean blocked) {
        if (ready && !blocked && foreground && !installation.equals(prefs.getString(SEEN, null))) {
            openNotes();
        }
    }

    void openNotes() {
        if (destroyed || isShowing() || activity.isFinishing() || activity.isDestroyed()) return;
        LinearLayout page = column(activity);
        Dialog screen = translucentPage(activity, page);
        screen.setTitle("Changelog");
        page.addView(header(screen));
        ScrollView scroll = new ScrollView(activity);
        LinearLayout list = column(activity);
        list.setPadding(px(15), px(6), px(15), px(30));
        scroll.addView(list);
        page.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1));
        try (BufferedReader input = new BufferedReader(new InputStreamReader(
                activity.getAssets().open("changelog.json"), StandardCharsets.UTF_8))) {
            StringBuilder source = new StringBuilder();
            String line;
            while ((line = input.readLine()) != null) source.append(line);
            JSONArray releases = new JSONArray(source.toString());
            for (int i = 0; i < releases.length(); i++) {
                list.addView(section(releases.getJSONObject(i), releases.optJSONObject(i + 1)));
                gap(list, 16);
            }
        } catch (IOException | JSONException | java.time.DateTimeException error) {
            android.util.Log.e("CineJoy", "Cannot read bundled changelog", error);
            Toast.makeText(activity, "Couldn’t open the changelog.", Toast.LENGTH_SHORT).show();
            return;
        }
        TextView credit = label(activity, ATTRIBUTION, 12, MUTED, false);
        credit.setGravity(Gravity.CENTER);
        list.addView(credit);
        screen.setOnDismissListener(ignored -> { if (dialog == screen) dialog = null; });
        screen.show();
        dialog = screen;
        prefs.edit().putString(SEEN, installation).apply();
    }

    private int px(int value) { return dp(activity, value); }

    private TextView heading(String title, int size) {
        TextView view = label(activity, title, size, WHITE, true);
        if (Build.VERSION.SDK_INT >= 28) view.setAccessibilityHeading(true);
        return view;
    }

    private View header(Dialog screen) {
        LinearLayout header = row(activity);
        header.setPadding(px(18), px(10), px(14), px(10));
        ImageView logo = new ImageView(activity);
        logo.setImageResource(R.drawable.holiday_logo);
        header.addView(logo, px(38), px(38));
        LinearLayout words = column(activity);
        words.setPaddingRelative(px(12), 0, px(6), 0);
        words.addView(heading("Changelog", 21));
        gap(words, 2);
        words.addView(label(activity, "CineJoy v" + BuildConfig.VERSION_NAME.replace("-debug", "")
                + " (" + BuildConfig.VERSION_CODE + ")", 12, MUTED, false));
        header.addView(words, new LinearLayout.LayoutParams(0, -2, 1));
        header.addView(iconButton(activity, "close", "Close changelog", screen::dismiss), px(48), px(48));
        return header;
    }

    private View section(JSONObject release, JSONObject previous) throws JSONException {
        boolean preview = release.optBoolean("preview");
        String version = preview ? "main" : "v" + release.getString("version");
        int highlight = SiteTheme.of(activity).highlight(GREEN);
        LinearLayout card = column(activity);
        card.setBackground(GlassBackdrop.card(activity, 22));
        card.setPadding(px(16), px(16), px(16), px(6));
        TextView status = label(activity, preview ? "IN TESTING" : "RELEASE", 11, highlight, true);
        status.setLetterSpacing(.14f);
        card.addView(status);
        gap(card, 4);
        LinearLayout meta = row(activity);
        String title = preview ? "Next release" : version + " (" + release.getInt("build") + ")";
        meta.addView(heading(title, 19), new LinearLayout.LayoutParams(0, -2, 1));
        String date = LocalDate.parse(release.getString("date")).format(DATE);
        TextView day = label(activity, date, 13, MUTED, false);
        day.setGravity(Gravity.END);
        meta.addView(day, new LinearLayout.LayoutParams(0, -2, 1));
        card.addView(meta);
        gap(card, 13);
        View divider = new View(activity);
        divider.setBackgroundColor(SiteTheme.of(activity).border(0x25FFFFFF));
        card.addView(divider, -1, px(1));
        JSONArray changes = release.getJSONArray("changes");
        for (int i = 0; i < changes.length(); i++) {
            gap(card, 12);
            addChange(card, changes.getJSONArray(i));
        }
        gap(card, 6);
        String comparison = previous == null ? null : "v" + previous.getString("version") + "..." + version;
        String url = previous == null ? GitHubUpdates.RELEASES + "/tag/" + version
                : GitHubUpdates.REPOSITORY + "/compare/" + comparison;
        TextView link = label(activity, comparison == null ? "View release on GitHub"
                : "Full list of changes · " + comparison, 13, highlight, true);
        link.setGravity(Gravity.CENTER_VERTICAL);
        link.setMinHeight(px(48));
        tappable(link, 10, null);
        link.setOnClickListener(v -> {
            try {
                activity.startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(url)));
            } catch (ActivityNotFoundException missing) {
                Toast.makeText(activity, "No browser is available.", Toast.LENGTH_SHORT).show();
            }
        });
        card.addView(link);
        return card;
    }

    private void addChange(LinearLayout card, JSONArray change) throws JSONException {
        String kind = change.getString(0);
        int ink = "New".equals(kind) ? 0xFF70EDB5 : "Improve".equals(kind) ? 0xFFCEAFFF : 0xFFFFD36B;
        TextView badge = label(activity, kind, 12, ink, true);
        GradientDrawable pill = new GradientDrawable();
        pill.setCornerRadius(px(20));
        pill.setColor((ink & 0x00FFFFFF) | 0x23000000);
        badge.setBackground(pill);
        badge.setPadding(px(9), px(4), px(9), px(4));
        LinearLayout line = row(activity);
        line.setGravity(Gravity.TOP);
        line.addView(badge, -2, -2);
        TextView title = label(activity, change.getString(1), 15, WHITE, change.length() > 2);
        title.setLineSpacing(px(2), 1);
        title.setPaddingRelative(px(9), px(1), 0, 0);
        line.addView(title, new LinearLayout.LayoutParams(0, -2, 1));
        card.addView(line);
        if (change.length() > 2) {
            gap(card, 5);
            TextView detail = label(activity, change.getString(2), 14, 0xFFC0C0C4, false);
            detail.setLineSpacing(px(3), 1);
            card.addView(detail);
        }
    }
}
