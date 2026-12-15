package pk.cinejoy.app;

import android.app.Dialog;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;

/** A local-only detail page. Artwork, metadata and playback position come from the saved file. */
final class DownloadDetails {
    final Dialog dialog;
    final LinearLayout content;

    DownloadDetails(Context context, DownloadLibrary.Entry file, String detail, long position) {
        ScrollView scroll = new ScrollView(context);
        scroll.setFillViewport(true);
        scroll.setVerticalScrollBarEnabled(false);
        LinearLayout page = GlassUi.column(context);
        int surface = SiteTheme.of(context).surface(0xff101014);
        page.setBackgroundColor(surface);
        scroll.addView(page);
        dialog = GlassUi.fullPage(context, scroll);
        int edge = GlassUi.dp(context, 20);
        Bitmap image = file.backdrop == null ? file.cover : file.backdrop;
        FrameLayout hero = new FrameLayout(context);
        if (image != null) {
            ImageView art = new ImageView(context);
            art.setImageBitmap(image);
            art.setScaleType(ImageView.ScaleType.CENTER_CROP);
            art.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
            hero.addView(art, new FrameLayout.LayoutParams(-1, -1));
        }
        View fade = new View(context);
        fade.setBackground(new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                new int[]{0x58000000, 0x13000000, 0x75000000, surface}));
        hero.addView(fade, new FrameLayout.LayoutParams(-1, -1));
        int height = image == null ? 158 : Math.max(222, Math.min(370,
                context.getResources().getConfiguration().screenHeightDp * 42 / 100));
        hero.setMinimumHeight(GlassUi.dp(context, height));
        TextView title = GlassUi.label(context, new DownloadShelf.Part(file).title(), 28, Color.WHITE, true);
        title.setGravity(Gravity.CENTER);
        title.setPadding(edge, GlassUi.dp(context, 76), edge, GlassUi.dp(context, 8));
        title.setShadowLayer(8, 0, 2, Color.BLACK);
        hero.addView(title, new FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM));
        View back = GlassUi.iconButton(context, "back", "Back to downloads", dialog::dismiss);
        int side = GlassUi.dp(context, 48);
        FrameLayout.LayoutParams backSize = new FrameLayout.LayoutParams(side, side, Gravity.TOP | Gravity.START);
        backSize.setMarginStart(GlassUi.dp(context, 12));
        backSize.topMargin = GlassUi.dp(context, 10);
        hero.addView(back, backSize);
        page.addView(hero, new LinearLayout.LayoutParams(-1, -2));

        content = GlassUi.column(context);
        content.setPadding(edge, 0, edge, edge);
        LinearLayout.LayoutParams width = new LinearLayout.LayoutParams(-1, -2);
        width.gravity = Gravity.CENTER_HORIZONTAL;
        page.addView(content, width);
        String quality = file.quality().isEmpty() ? "" : "  ·  " + file.quality();
        TextView info = GlassUi.label(context, detail + quality, 14, 0xffd3d3d6, false);
        info.setGravity(Gravity.CENTER);
        content.addView(info, new LinearLayout.LayoutParams(-1, -2));
        GlassUi.gap(content, 18);
        long duration = file.fileDurationMs > 0 ? file.fileDurationMs : file.durationMs;
        if (position > 0 && duration > position) {
            ProgressBar progress = Downloads.downloadProgress(context, 0x42ffffff);
            progress.setMax(1000);
            progress.setProgress((int) (1000d * position / duration));
            content.addView(progress, new LinearLayout.LayoutParams(-1, GlassUi.dp(context, 4)));
            GlassUi.gap(content, 12);
        }
    }

    void synopsis(DownloadLibrary.Entry entry) {
        Context context = content.getContext();
        if (entry.movie != null && !entry.movie.summary.isEmpty()) {
            GlassUi.gap(content, 18);
            TextView summary = GlassUi.label(context, entry.movie.summary, 15, 0xffd2d2d5, false);
            summary.setLineSpacing(GlassUi.dp(context, 5), 1);
            content.addView(summary);
        }
        GlassUi.gap(content, 18);
        String resolution = entry.width > 0 && entry.height > 0 ? entry.width + " × " + entry.height + "  ·  " : "";
        content.addView(GlassUi.label(context, resolution + entry.filename, 13, GlassUi.MUTED, false));
    }
}
