package pk.cinejoy.app;

import android.app.Dialog;
import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.Outline;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewOutlineProvider;
import android.view.Window;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;
import androidx.core.graphics.ColorUtils;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** A bottom sheet that opens from saved data, independently of catalog availability. */
final class DownloadDetails {
    final Dialog dialog;
    final FrameLayout hero;
    final LinearLayout actions;
    final TextView genres, facts, summary;
    final ScrollView scroll;
    private final DownloadLibrary.Entry entry;
    private final Context context;

    DownloadDetails(Context context, DownloadLibrary.Entry file, long position, Runnable play,
                    Runnable restart, Runnable external, Runnable options) {
        this.context = context;
        entry = file;
        dialog = new Dialog(context, R.style.Theme_CineJoy_GlassDialog);
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);
        dialog.setCanceledOnTouchOutside(true);
        Bitmap image = file.backdrop != null ? file.backdrop : file.cover;
        int surface = SiteTheme.of(context).surface(0xff121217);
        if (image != null) {
            int tint = image.getPixel(image.getWidth() / 2, image.getHeight() / 2) | Color.BLACK;
            surface = ColorUtils.blendARGB(surface, tint, .18f);
        }
        hero = new FrameLayout(context);
        LinearLayout page = GlassUi.column(context);
        page.setBackgroundColor(surface);
        scroll = new ScrollView(context) {
            @Override protected void onMeasure(int widthSpec, int heightSpec) {
                int available = MeasureSpec.getSize(heightSpec);
                if (MeasureSpec.getMode(heightSpec) == MeasureSpec.UNSPECIFIED || available == 0) {
                    available = getResources().getDisplayMetrics().heightPixels;
                }
                int limit = Math.min(available, getResources().getDisplayMetrics().heightPixels * 92 / 100);
                int width = Math.min(dp(620), MeasureSpec.getSize(widthSpec));
                // Measure the image against the window, never its intrinsic bitmap or density.
                hero.getLayoutParams().height = image == null ? dp(110)
                        : Math.min(dp(344), Math.max(dp(100), Math.min(limit * 44 / 100, limit - dp(262))));
                super.onMeasure(MeasureSpec.makeMeasureSpec(width, MeasureSpec.EXACTLY),
                        MeasureSpec.makeMeasureSpec(limit, MeasureSpec.AT_MOST));
            }
        };
        scroll.setVerticalScrollBarEnabled(false);
        scroll.setOverScrollMode(View.OVER_SCROLL_NEVER);
        scroll.setOutlineProvider(new ViewOutlineProvider() {
            @Override public void getOutline(View view, Outline outline) {
                outline.setRoundRect(0, 0, view.getWidth(), view.getHeight() + dp(26), dp(26));
            }
        });
        scroll.setClipToOutline(true);
        scroll.addView(page);
        page.addView(hero, new LinearLayout.LayoutParams(-1, dp(100)));
        if (image != null) {
            ImageView art = new ImageView(context);
            art.setImageBitmap(image);
            art.setScaleType(ImageView.ScaleType.CENTER_CROP);
            art.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
            hero.addView(art, new FrameLayout.LayoutParams(-1, -1));
        }
        View fade = new View(context);
        fade.setBackground(new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                new int[]{0x55000000, 0x08000000, 0x26000000, ColorUtils.setAlphaComponent(surface, 190), surface}));
        hero.addView(fade, new FrameLayout.LayoutParams(-1, -1));
        TextView title = GlassUi.label(context, new DownloadShelf.Part(file).title(), 27, Color.WHITE, true);
        title.setGravity(Gravity.CENTER);
        title.setMaxLines(2);
        title.setEllipsize(TextUtils.TruncateAt.END);
        title.setPadding(dp(18), 0, dp(18), dp(5));
        title.setShadowLayer(8, 0, 2, Color.BLACK);
        hero.addView(title, new FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM));
        addHandle();
        View close = circle("close", "Close movie details", dialog::dismiss);
        FrameLayout.LayoutParams closeSize = new FrameLayout.LayoutParams(dp(46), dp(46), Gravity.TOP | Gravity.END);
        closeSize.setMarginEnd(dp(10));
        closeSize.topMargin = dp(9);
        hero.addView(close, closeSize);

        LinearLayout body = GlassUi.column(context);
        body.setPadding(dp(20), 0, dp(20), dp(24));
        page.addView(body, new LinearLayout.LayoutParams(-1, -2));
        genres = GlassUi.label(context, "", 14, 0xffe4e4e7, true);
        genres.setGravity(Gravity.CENTER);
        body.addView(genres, new LinearLayout.LayoutParams(-1, -2));
        GlassUi.gap(body, 16);
        actions = GlassUi.row(context);
        actions.setGravity(Gravity.CENTER);
        boolean resume = position > 0;
        String label = resume ? "Resume" : "Play";
        LinearLayout primary = GlassUi.row(context);
        primary.setGravity(Gravity.CENTER);
        primary.setFocusable(true);
        primary.setOnClickListener(view -> play.run());
        primary.setBackground(new RippleDrawable(ColorStateList.valueOf(0x23000000),
                pill(0xfff5f5f5, false), null));
        // Keep the primary action readable for every website accent.
        primary.addView(GlassUi.icon(context, "play", Color.BLACK), new LinearLayout.LayoutParams(dp(19), dp(19)));
        TextView action = GlassUi.label(context, label, 16, Color.BLACK, true);
        action.setPaddingRelative(dp(6), 0, 0, 0);
        primary.addView(action);
        primary.setContentDescription(resume ? "Resume at " + DownloadLibrary.duration(position) : "Play in Internal Player");
        actions.addView(primary, new LinearLayout.LayoutParams(0, dp(48), 1));
        if (resume) addAction("reload", "Start from beginning", restart);
        addAction("external", "Play in external player", external);
        addAction("more", "File options", options);
        body.addView(actions, new LinearLayout.LayoutParams(-1, -2));

        long duration = file.fileDurationMs > 0 ? file.fileDurationMs : file.durationMs;
        if (resume) {
            GlassUi.gap(body, 13);
            if (duration > position) {
                ProgressBar progress = Downloads.downloadProgress(context, 0x4affffff);
                progress.setMax(1000);
                progress.setProgress(Math.max(1, (int) (1000d * position / duration)));
                body.addView(progress, new LinearLayout.LayoutParams(-1, dp(3)));
                GlassUi.gap(body, 6);
            }
            LinearLayout times = GlassUi.row(context);
            times.addView(GlassUi.label(context, DownloadLibrary.duration(position), 12, 0xffccccd2, false),
                    new LinearLayout.LayoutParams(0, -2, 1));
            if (duration > position) times.addView(GlassUi.label(context,
                    Downloads.playbackStatus(position, duration), 12, 0xffccccd2, false));
            body.addView(times);
        }
        facts = GlassUi.label(context, "", 14, 0xffeeeeef, true);
        facts.setPadding(0, dp(16), 0, 0);
        body.addView(facts);
        summary = GlassUi.label(context, "", 15, 0xffd8d8dd, false);
        summary.setPadding(0, dp(11), 0, 0);
        summary.setLineSpacing(dp(5), 1);
        body.addView(summary);
        update(file.movie);
        GlassUi.gap(body, 18);
        View divider = new View(context);
        divider.setBackgroundColor(0x25ffffff);
        body.addView(divider, new LinearLayout.LayoutParams(-1, dp(1)));
        GlassUi.gap(body, 14);
        List<String> info = new ArrayList<>();
        if (file.size > 0) info.add(Downloads.size(file.size));
        if (file.media != null) info.add(file.media.extension.toUpperCase(Locale.ROOT));
        if (file.width > 0 && file.height > 0) info.add(file.width + " × " + file.height);
        if (!info.isEmpty()) body.addView(GlassUi.label(context, String.join("  ·  ", info), 13, GlassUi.MUTED, false));
        if (file.filename != null && !file.filename.equals(file.title)) {
            GlassUi.gap(body, 5);
            body.addView(GlassUi.label(context, file.filename, 12, GlassUi.MUTED, false));
        }

        dialog.setContentView(scroll, new FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL));
        Window window = dialog.getWindow();
        window.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
        window.setGravity(Gravity.BOTTOM);
        window.setLayout(WindowManager.LayoutParams.WRAP_CONTENT, WindowManager.LayoutParams.WRAP_CONTENT);
        window.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
        window.setDimAmount(.56f);
        window.setWindowAnimations(R.style.CineJoyDetailsMotion);
    }

    void update(DownloadMetadata movie) {
        show(genres, movie == null ? "" : movie.genres);
        List<String> line = new ArrayList<>();
        if (movie != null && !movie.year.isEmpty()) line.add(movie.year);
        long time = movie != null && movie.durationMs > 0 ? movie.durationMs : entry.fileDurationMs;
        if (time > 0) {
            long minutes = Math.max(1, Math.round(time / 60000d));
            line.add((minutes >= 60 ? minutes / 60 + "h " : "") + minutes % 60 + "m");
        }
        if (!entry.quality().isEmpty()) line.add(entry.quality());
        show(facts, String.join("   ·   ", line));
        show(summary, movie == null ? "" : movie.summary);
    }

    private void show(TextView field, String value) {
        field.setText(value);
        field.setVisibility(value.isEmpty() ? View.GONE : View.VISIBLE);
    }

    private int dp(int n) { return GlassUi.dp(context, n); }

    private GradientDrawable pill(int fill, boolean border) {
        GradientDrawable shape = new GradientDrawable();
        shape.setColor(fill);
        shape.setCornerRadius(dp(32));
        if (border) shape.setStroke(dp(1), 0x31ffffff);
        return shape;
    }

    private View circle(String icon, String description, Runnable action) {
        View button = GlassUi.iconButton(context, icon, description, action);
        button.setBackground(new RippleDrawable(ColorStateList.valueOf(0x35ffffff),
                pill(icon.equals("close") ? 0x8008080a : 0x1cffffff, true), null));
        button.setTooltipText(description);
        return button;
    }

    private void addAction(String icon, String label, Runnable action) {
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(dp(46), dp(46));
        params.setMarginStart(dp(9));
        actions.addView(circle(icon, label, action), params);
    }

    private void addHandle() {
        FrameLayout handle = new FrameLayout(context);
        View line = new View(context);
        line.setBackground(pill(0xaaffffff, false));
        handle.addView(line, new FrameLayout.LayoutParams(dp(42), dp(4), Gravity.CENTER));
        handle.setContentDescription("Dismiss movie details");
        handle.setOnClickListener(v -> dialog.dismiss());
        handle.setOnTouchListener(new View.OnTouchListener() {
            float start;
            @Override public boolean onTouch(View view, MotionEvent event) {
                if (event.getActionMasked() == MotionEvent.ACTION_DOWN) {
                    view.getParent().requestDisallowInterceptTouchEvent(true);
                    start = event.getRawY();
                }
                float distance = event.getRawY() - start;
                switch (event.getActionMasked()) {
                    case MotionEvent.ACTION_MOVE:
                        scroll.setTranslationY(Math.max(0, distance));
                        break;
                    case MotionEvent.ACTION_UP:
                        if (distance > dp(64) || Math.abs(distance) < dp(5)) return view.performClick();
                        // Fall through to settle a short drag.
                    case MotionEvent.ACTION_CANCEL:
                        scroll.animate().translationY(0).setDuration(150).start();
                        break;
                }
                return true;
            }
        });
        hero.addView(handle, new FrameLayout.LayoutParams(dp(140), dp(32), Gravity.TOP | Gravity.CENTER_HORIZONTAL));
    }
}
