package pk.cinejoy.app;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.os.SystemClock;
import android.view.View;

import java.util.Random;

/** Pixel snow on the same two-dp grid as CineJoy's mobile header. */
final class HolidayBackdrop extends View {
    private static final int[] STAR = {0x08, 0x2a, 0x1c, 0x7f, 0x1c, 0x2a, 0x08};
    private final Paint ink = new Paint();
    private final float pixel;
    private int columns, rows;
    private Flake[] flakes = new Flake[0];
    private long lastFrame;
    private boolean running;

    HolidayBackdrop(Context context) {
        super(context);
        pixel = 2 * getResources().getDisplayMetrics().density;
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
    }

    void reset() {
        lastFrame = 0;
        running = true;
        invalidate();
    }

    void stop() { running = false; }

    @Override public void onVisibilityAggregated(boolean visible) {
        super.onVisibilityAggregated(visible);
        lastFrame = 0;
        if (visible && running) invalidate();
    }

    @Override protected void onSizeChanged(int w, int h, int oldWidth, int oldHeight) {
        columns = Math.max(1, Math.round(w / pixel));
        rows = Math.max(1, Math.round(h / pixel));
        Random random = new Random(1225);
        flakes = new Flake[Math.min(70, Math.max(14, columns * rows / 4400))];
        for (int i = 0; i < flakes.length; i++) flakes[i] = new Flake(random, i, columns, rows);
    }

    @Override protected void onDraw(Canvas canvas) {
        if (!running) return;
        boolean motion = ValueAnimator.areAnimatorsEnabled();
        long now = SystemClock.uptimeMillis();
        float dt = lastFrame == 0 ? 0 : Math.min(64, now - lastFrame) / 1000f;
        lastFrame = now;
        int saved = canvas.save();
        canvas.scale((float) getWidth() / columns, (float) getHeight() / rows);
        for (Flake flake : flakes) {
            if (motion) flake.fall(dt, rows);
            drawSnow(canvas, flake);
        }
        canvas.restoreToCount(saved);
        if (motion && isShown() && getWindowVisibility() == VISIBLE) postInvalidateDelayed(32);
    }

    private static final class Flake {
        final int kind;
        final float origin, speed;
        float y, phase;

        Flake(Random random, int index, int width, int height) {
            kind = index % 20 == 0 ? 3 : index % 7 == 0 ? 2 : index % 3 == 0 ? 1 : 0;
            origin = random.nextFloat() * width;
            y = random.nextFloat() * height;
            speed = 11 + random.nextFloat() * 8 + kind * 4;
            phase = random.nextFloat() * 6.28f;
        }

        void fall(float seconds, int height) {
            y += speed * seconds;
            phase += .7f * seconds;
            if (y > height + 4) y -= height + 8;
        }
    }

    private void drawSnow(Canvas c, Flake f) {
        int x = Math.round(f.origin + 6 * (float) Math.sin(f.phase));
        int y = Math.round(f.y);
        // Leave the logo, lights and recovery controls clear as flakes drift by.
        float edge = Math.max(Math.abs(x - columns * .5f) / 65, Math.abs(y - rows * .47f) / 80);
        float opacity = Math.min(1, Math.max(0, (edge - .74f) * 3)) * Math.min(1, (rows - y) / 45f);
        if (opacity <= 0 || y < -4) return;
        ink.setColor(0xffffffff);
        ink.setAlpha(Math.round(opacity * (f.kind == 0 ? 140 : f.kind == 1 ? 204 : 242)));
        if (f.kind < 2) {
            int size = f.kind + 1;
            c.drawRect(x, y, x+size, y+size, ink);
        } else if (f.kind == 2) {
            c.drawRect(x-1, y, x+2, y+1, ink);
            c.drawRect(x, y-1, x+1, y+2, ink);
        } else {
            for (int row = 0; row < STAR.length; row++)
                for (int col = 0; col < 7; col++)
                    if ((STAR[row] & (1 << col)) != 0)
                        c.drawRect(x+col-3, y+row-3, x+col-2, y+row-2, ink);
        }
    }
}
