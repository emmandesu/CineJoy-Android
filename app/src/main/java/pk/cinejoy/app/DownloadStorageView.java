package pk.cinejoy.app;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.view.View;

final class DownloadStorageView extends LinearLayout {
    private static final int OTHER_USED = 0xFF626262;
    private static final int FREE = 0xFF2C2C2C;
    private final TextView free;
    private final TextView cineJoy;
    private final View bar;
    private DownloadLibrary.Storage storage;

    DownloadStorageView(Context context) {
        super(context);
        setOrientation(VERTICAL);
        int accent = SiteTheme.of(context).highlight(GlassUi.WHITE);
        int horizontal = GlassUi.dp(context, 14);
        int vertical = GlassUi.dp(context, 11);
        setPadding(horizontal, vertical, horizontal, vertical);
        setBackground(GlassBackdrop.card(context, 19));

        LinearLayout heading = GlassUi.row(context);
        heading.addView(GlassUi.label(context, "Storage", 14, GlassUi.WHITE, true),
                new LayoutParams(0, -2, 1));
        free = GlassUi.label(context, "Checking…", 13, GlassUi.MUTED, false);
        heading.addView(free);
        addView(heading);
        GlassUi.gap(this, 9);
        bar = new View(context) {
            private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
            private final Path bounds = new Path();

            @Override protected void onSizeChanged(int width, int height, int oldWidth, int oldHeight) {
                bounds.reset();
                bounds.addRoundRect(0, 0, width, height, height / 2f, height / 2f, Path.Direction.CW);
            }

            @Override protected void onDraw(Canvas canvas) {
                canvas.save();
                canvas.clipPath(bounds);
                canvas.drawColor(FREE);
                if (storage != null && storage.total > 0) {
                    float usedWidth = getWidth() * (1f - (float) storage.free / storage.total);
                    float cineJoyWidth = getWidth() * ((float) storage.cineJoy / storage.total);
                    paint.setColor(OTHER_USED);
                    canvas.drawRect(0, 0, usedWidth, getHeight(), paint);
                    paint.setColor(accent);
                    canvas.drawRect(0, 0, cineJoyWidth, getHeight(), paint);
                }
                canvas.restore();
            }
        };
        bar.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        addView(bar, new LayoutParams(-1, GlassUi.dp(context, 6)));
        GlassUi.gap(this, 8);
        LinearLayout legend = GlassUi.row(context);
        cineJoy = GlassUi.label(context, "CineJoy", 12, GlassUi.MUTED, false);
        legend.addView(key(context, accent, cineJoy), new LayoutParams(0, -2, 1));
        legend.addView(key(context, OTHER_USED, GlassUi.label(context, "Other used", 12, GlassUi.MUTED, false)));
        addView(legend);
    }

    void update(DownloadLibrary.Storage value) {
        if (storage != null && storage.total == value.total && storage.free == value.free
                && storage.cineJoy == value.cineJoy) return;
        storage = value;
        free.setText(value.total == 0 ? "Unavailable" : Downloads.size(value.free) + " free");
        cineJoy.setText(value.total == 0 ? "CineJoy" : "CineJoy " + Downloads.size(value.cineJoy));
        bar.invalidate();
    }

    private LinearLayout key(Context context, int color, TextView text) {
        LinearLayout item = GlassUi.row(context);
        android.graphics.drawable.GradientDrawable fill = new android.graphics.drawable.GradientDrawable();
        fill.setShape(android.graphics.drawable.GradientDrawable.OVAL);
        fill.setColor(color);
        View dot = new View(context);
        dot.setBackground(fill);
        int diameter = GlassUi.dp(context, 7);
        LayoutParams params = new LayoutParams(diameter, diameter);
        params.rightMargin = GlassUi.dp(context, 5);
        item.addView(dot, params);
        item.addView(text);
        return item;
    }
}
