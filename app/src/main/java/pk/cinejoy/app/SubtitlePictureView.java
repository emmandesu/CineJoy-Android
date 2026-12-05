package pk.cinejoy.app;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.view.View;
import java.util.ArrayList;
import java.util.List;

/** Positions PGS layers over the actual, potentially letterboxed video. */
final class SubtitlePictureView extends View {
    private final View video;
    private final Paint paint = new Paint(Paint.FILTER_BITMAP_FLAG);
    private final RectF destination = new RectF();
    private final List<Layer> layers = new ArrayList<>();
    private PgsSubtitles.Picture picture;

    private static final class Layer {
        final int x;
        final int y;
        final Bitmap bitmap;

        Layer(PgsSubtitles.Pixels pixels) {
            x = pixels.x;
            y = pixels.y;
            bitmap = Bitmap.createBitmap(pixels.argb, pixels.width, pixels.height, Bitmap.Config.ARGB_8888);
        }
    }

    SubtitlePictureView(View video) {
        super(video.getContext());
        this.video = video;
        video.addOnLayoutChangeListener((view, l, t, r, b, oldLeft, oldTop, oldRight, oldBottom) -> invalidate());
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
    }

    void show(PgsSubtitles.Picture next) {
        if (picture == next) return;
        picture = next;
        layers.clear();
        if (next != null) {
            for (PgsSubtitles.Pixels pixels : next.pixels()) layers.add(new Layer(pixels));
        }
        invalidate();
    }

    @Override protected void onDraw(Canvas canvas) {
        if (picture == null || layers.isEmpty()) return;
        float scaleX = video.getWidth() / (float) picture.width;
        float scaleY = video.getHeight() / (float) picture.height;
        // The overlay and VideoView are siblings, with the same parent padding.
        float left = video.getLeft() - getLeft();
        float top = video.getTop() - getTop();
        int save = canvas.save();
        canvas.clipRect(0, 0, getWidth(), getHeight());
        canvas.clipRect(left, top, left + video.getWidth(), top + video.getHeight());
        for (Layer layer : layers) {
            float x = left + layer.x * scaleX, y = top + layer.y * scaleY;
            destination.set(x, y, x + layer.bitmap.getWidth() * scaleX, y + layer.bitmap.getHeight() * scaleY);
            canvas.drawBitmap(layer.bitmap, null, destination, paint);
        }
        canvas.restoreToCount(save);
    }
}
