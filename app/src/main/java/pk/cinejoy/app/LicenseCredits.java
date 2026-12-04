package pk.cinejoy.app;

import android.app.Activity;
import android.app.Dialog;
import android.graphics.Typeface;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ArrayAdapter;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.ScrollView;
import android.widget.TextView;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

final class LicenseCredits {
    private final Activity activity;
    private final Consumer<Dialog> show;
    private final Runnable about;

    LicenseCredits(Activity activity, Consumer<Dialog> show, Runnable about) {
        this.activity = activity;
        this.show = show;
        this.about = about;
    }

    void show() {
        Dialog dialog = GlassUi.sheet(activity, "Licenses & credits", null);
        dialog.setOnCancelListener(ignored -> about.run());
        LinearLayout content = GlassUi.content(dialog);
        action(content, "CineJoy Android · MIT", () -> text("CineJoy Android", "Original Android integration by EMFLO.",
                read("licenses/CineJoy-MIT.txt"), this::show));
        action(content, "Android libraries", () -> list("Android libraries", "licenses/android.json", "licenses/"));
        action(content, "Website libraries", () -> list("Website libraries", "licenses/website.json", "licenses/"));
        action(content, "Rust crates", () -> list("Rust crates", "rust-licenses/inventory.json", "rust-licenses/"));
        content.addView(GlassUi.label(activity,
                "CineJoy website and artwork belong to their respective owners. Intro data is provided by IntroDB. Flag images are provided by FlagsAPI.",
                13, GlassUi.MUTED, false));
        GlassUi.gap(content, 12);
        action(content, "Back to About", about);
        show.accept(dialog);
    }

    private void action(LinearLayout content, String title, Runnable onClick) {
        content.addView(GlassUi.pillAction(activity, "info", title, false, onClick),
                new LinearLayout.LayoutParams(-1, -2));
        GlassUi.gap(content, 8);
    }

    private void list(String title, String inventory, String folder) {
        List<JSONObject> credits = new ArrayList<>();
        try {
            JSONArray data = new JSONArray(read(inventory));
            for (int i = 0; i < data.length(); i++) credits.add(data.getJSONObject(i));
        } catch (JSONException malformed) {
            text(title, "", "The bundled license index could not be read.", this::show);
            return;
        }

        LinearLayout page = GlassUi.column(activity);
        Dialog dialog = page(title, page, this::show);
        ListView list = new ListView(activity);
        int horizontal = GlassUi.dp(activity, 18);
        list.setPadding(horizontal, 0, horizontal, GlassUi.dp(activity, 10));
        list.setClipToPadding(false);
        list.setDivider(null);
        list.setAdapter(new ArrayAdapter<JSONObject>(activity, android.R.layout.simple_list_item_2, credits) {
            @Override public View getView(int position, View convertView, ViewGroup parent) {
                LinearLayout row;
                if (convertView == null) {
                    row = GlassUi.column(activity);
                    row.setPadding(horizontal, GlassUi.dp(activity, 13), horizontal, GlassUi.dp(activity, 13));
                    row.addView(GlassUi.label(activity, "", 16, GlassUi.WHITE, true));
                    GlassUi.gap(row, 5);
                    row.addView(GlassUi.label(activity, "", 12, GlassUi.MUTED, false));
                } else row = (LinearLayout) convertView;
                JSONObject credit = getItem(position);
                ((TextView) row.getChildAt(0)).setText(name(credit));
                ((TextView) row.getChildAt(2)).setText(credit.optString("license"));
                return row;
            }
        });
        list.setOnItemClickListener((parent, view, position, id) ->
                license(credits.get(position), folder, () -> list(title, inventory, folder)));
        page.addView(list, new LinearLayout.LayoutParams(-1, 0, 1));
        show.accept(dialog);
    }

    private void license(JSONObject credit, String folder, Runnable back) {
        StringBuilder info = new StringBuilder(credit.optString("license"));
        append(info, credit.optString("credit"));
        append(info, credit.optString("repository"));
        JSONArray modules = credit.optJSONArray("components");
        if (modules != null) {
            info.append("\n\n");
            for (int i = 0; i < modules.length(); i++) {
                if (i > 0) info.append('\n');
                info.append(modules.optString(i));
            }
        }
        StringBuilder terms = new StringBuilder();
        JSONArray files = credit.optJSONArray("licenseFiles");
        if (files != null) {
            for (int i = 0; i < files.length(); i++) {
                String path = files.optString(i);
                if (!path.isEmpty()) append(terms, read(folder + path));
            }
        }
        text(name(credit), info.toString(), terms.length() > 0 ? terms.toString()
                : "The upstream package lists the license above. See its source for license details.", back);
    }

    private static String name(JSONObject credit) {
        String version = credit.optString("version");
        return credit.optString("name") + (version.isEmpty() ? "" : " " + version);
    }

    private static void append(StringBuilder buffer, String value) {
        if (value.isEmpty()) return;
        if (buffer.length() > 0) buffer.append("\n\n");
        buffer.append(value);
    }

    private Dialog page(String title, LinearLayout page, Runnable back) {
        page.setBackground(GlassUi.backdrop());
        Dialog dialog = GlassUi.fullPage(activity, page);
        dialog.setOnCancelListener(ignored -> back.run());
        page.addView(GlassUi.pageHeader(activity, title, "info", back));
        return dialog;
    }

    private void text(String title, String info, String body, Runnable back) {
        LinearLayout page = GlassUi.column(activity);
        Dialog dialog = page(title, page, back);
        ScrollView scroll = new ScrollView(activity);
        LinearLayout content = GlassUi.column(activity);
        int pad = GlassUi.dp(activity, 20);
        content.setPadding(pad, 0, pad, pad);
        if (!info.isEmpty()) {
            TextView summary = GlassUi.label(activity, info, 14, GlassUi.MUTED, false);
            summary.setTextIsSelectable(true);
            content.addView(summary);
            GlassUi.gap(content, 18);
        }
        TextView license = GlassUi.label(activity, body, 13, GlassUi.WHITE, false);
        license.setTypeface(Typeface.MONOSPACE);
        license.setTextIsSelectable(true);
        license.setLineSpacing(GlassUi.dp(activity, 3), 1);
        content.addView(license);
        scroll.addView(content);
        page.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1));
        show.accept(dialog);
    }

    private String read(String file) {
        try (InputStreamReader input = new InputStreamReader(activity.getAssets().open(file), StandardCharsets.UTF_8)) {
            StringBuilder text = new StringBuilder();
            char[] buffer = new char[4096];
            for (int read; (read = input.read(buffer)) != -1;) text.append(buffer, 0, read);
            return text.toString();
        } catch (IOException unavailable) {
            return "The bundled license file could not be read.";
        }
    }
}
