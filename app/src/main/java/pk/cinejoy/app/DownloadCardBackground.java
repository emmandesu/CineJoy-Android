package pk.cinejoy.app;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapShader;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.ColorFilter;
import android.graphics.LinearGradient;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.drawable.Drawable;
import android.view.View;
import androidx.core.graphics.ColorUtils;

/** Blend a saved title's artwork into its own row, keeping the text over a dark surface. */
final class DownloadCardBackground extends Drawable {
    private final Bitmap image;
    private final Paint artwork = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    private final Paint fade = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint border = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF frame = new RectF();
    private final int radius;
    private final int textStart;
    private final int surface;

    DownloadCardBackground(Context context, Bitmap image) {
        this.image = image;
        radius = GlassUi.dp(context, 18);
        textStart = GlassUi.dp(context, 98);
        SiteTheme theme = SiteTheme.of(context);
        int tint = image.getPixel(image.getWidth() / 2, image.getHeight() / 2);
        surface = ColorUtils.blendARGB(theme.surface(0xff141417), tint | Color.BLACK, .12f);
        artwork.setShader(new BitmapShader(image, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP));
        border.setColor(theme.border(0x24ffffff));
        border.setStyle(Paint.Style.STROKE);
        border.setStrokeWidth(GlassUi.dp(context, 1));
    }

    @Override protected void onBoundsChange(Rect bounds) {
        frame.set(bounds);
        if (bounds.isEmpty()) return;
        float inset = border.getStrokeWidth() / 2;
        frame.inset(inset, inset);
        float scale = Math.max((float) bounds.height() / image.getHeight(),
                (float) textStart / image.getWidth());
        float width = image.getWidth() * scale;
        boolean rtl = getLayoutDirection() == View.LAYOUT_DIRECTION_RTL;
        Matrix transform = new Matrix();
        transform.setScale(scale, scale);
        float visibleWidth = Math.min(width, textStart * 1.55f);
        transform.postTranslate(rtl ? bounds.right - visibleWidth : bounds.left + visibleWidth - width,
                bounds.exactCenterY() - image.getHeight() * scale / 2);
        artwork.getShader().setLocalMatrix(transform);
        float start = rtl ? bounds.right : bounds.left;
        float end = visibleWidth;
        fade.setShader(new LinearGradient(start, 0, start + (rtl ? -end : end), 0,
                new int[]{ColorUtils.setAlphaComponent(surface, 8), ColorUtils.setAlphaComponent(surface, 16),
                        ColorUtils.setAlphaComponent(surface, 215), surface},
                new float[]{0, textStart * .5f / end, textStart * .99f / end, 1}, Shader.TileMode.CLAMP));
    }

    @Override public void draw(Canvas canvas) {
        canvas.drawRoundRect(frame, radius, radius, artwork);
        canvas.drawRoundRect(frame, radius, radius, fade);
        canvas.drawRoundRect(frame, radius, radius, border);
    }

    @Override public void setAlpha(int alpha) {
        artwork.setAlpha(alpha);
        fade.setAlpha(alpha);
        invalidateSelf();
    }

    @Override public void setColorFilter(ColorFilter filter) {
        artwork.setColorFilter(filter);
        invalidateSelf();
    }

    @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
}
