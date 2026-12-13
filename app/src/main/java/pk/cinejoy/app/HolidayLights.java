package pk.cinejoy.app;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RadialGradient;
import android.graphics.Shader;
import android.os.Build;
import android.os.SystemClock;
import android.view.View;

/** The strand sits in the layout below the logo, including when the user scrolls. */
final class HolidayLights extends View {
    private static final int SWEEP_MS = 200;
    private static final int GLOW_MS = 150;
    static final int FINAL_LIGHTS_MS = SWEEP_MS + GLOW_MS + 100;
    private static final int COUNT = 10;
    private static final int[] BULBS = {0xffff3d57, 0xffffc93c, 0xff4fe07f, 0xff45a8ff};
    private static final int[] DIM = {0xff8f1d33, 0xff9a6512, 0xff1d6b3e, 0xff1c4f94};
    private static final int[] SHINE = {0xffffb3bd, 0xfffff1b8, 0xffc8ffd9, 0xffc9e6ff};
    private final Paint ink = new Paint();
    private final Paint[] halos = new Paint[BULBS.length];
    private final Path wire = new Path();
    private final int[] sockets = new int[COUNT * 2];
    private float target, shown, finalFrom;
    private long lastFrame, finishAt;
    private boolean running;

    HolidayLights(Context context) {
        super(context);
        setContentDescription("Loading CineJoy");
        // The wire and bulbs share a 120 x 24 pixel grid. Leave room for the bloom.
        for (int x = 0; x < 120; x++) {
            int y = sag(x);
            wire.addRect(x, y, x+1, y+1, Path.Direction.CW);
        }
        for (int i = 0; i < COUNT; i++) {
            int x = 10 + i * 11 + (i & 1);
            sockets[2*i] = x;
            sockets[2*i+1] = sag(x);
        }
        for (int i = 0; i < BULBS.length; i++) {
            int rgb = BULBS[i] & 0x00ffffff;
            halos[i] = new Paint();
            halos[i].setShader(new RadialGradient(0, 0, 10,
                    new int[]{BULBS[i], 0xab000000 | rgb, 0x40000000 | rgb, rgb},
                    new float[]{0, .3f, .6f, 1}, Shader.TileMode.CLAMP));
        }
    }

    private static int sag(int x) {
        return 7 + Math.round(3 * (float) Math.abs(Math.sin(Math.PI * (x - 5) / 22)));
    }

    void reset() {
        target = .1f;
        shown = 0;
        finishAt = lastFrame = 0;
        running = true;
        invalidate();
    }

    void progress(int percent) {
        // A WebView can reach 100% while CineJoy is still showing placeholders.
        advance(.1f + .65f * Math.min(100, Math.max(0, percent)) / 100f);
    }

    void rendering() { advance(.87f); }

    private void advance(float next) {
        if (running && next > target) {
            target = next;
            invalidate();
        }
    }

    void complete() {
        finalFrom = shown;
        finishAt = SystemClock.uptimeMillis();
        target = 1;
        invalidate();
    }

    void stop() { running = false; }

    @Override public void onVisibilityAggregated(boolean visible) {
        super.onVisibilityAggregated(visible);
        lastFrame = 0;
        if (visible && running) invalidate();
    }

    @Override protected void onDraw(Canvas canvas) {
        if (!running) return;
        boolean motion = ValueAnimator.areAnimatorsEnabled();
        long now = SystemClock.uptimeMillis();
        float dt = lastFrame == 0 ? 0 : Math.min(64, now - lastFrame) / 1000f;
        lastFrame = now;
        float glow = 0;
        if (!motion) {
            shown = target;
            glow = target == 1 ? 1 : 0;
        } else if (finishAt != 0) {
            // Match the system's animation speed so the glow precedes the splash fade.
            float scale = Build.VERSION.SDK_INT >= 33 ? ValueAnimator.getDurationScale() : 1f;
            float elapsed = (now - finishAt) / Math.max(.01f, scale);
            float t = Math.min(1, elapsed / SWEEP_MS);
            shown = finalFrom + (1 - finalFrom) * t * (2 - t);
            glow = Math.min(1, Math.max(0, (elapsed - SWEEP_MS) / GLOW_MS));
        } else {
            shown = Math.min(target, shown + dt * .44f);
        }

        int saved = canvas.save();
        canvas.scale(getWidth() / 120f, getHeight() / 24f);
        ink.setColor(0xff2f5a43);
        canvas.drawPath(wire, ink);
        for (int i = 0; i < COUNT; i++) {
            float light = Math.max(0, Math.min(1, shown * COUNT - i));
            drawBulb(canvas, sockets[2*i], sockets[2*i+1], i % BULBS.length, light, glow);
        }
        canvas.restoreToCount(saved);
        if (motion && isShown() && getWindowVisibility() == VISIBLE &&
                (shown < target || (finishAt != 0 && glow < 1))) postInvalidateOnAnimation();
    }

    private void drawBulb(Canvas c, int x, int y, int color, float light, float glow) {
        if (light > 0) {
            Paint halo = halos[color];
            halo.setAlpha(Math.round(light * (42 + 213 * glow)));
            c.save();
            c.translate(x, y+3);
            c.drawCircle(0, 0, 10, halo);
            c.restore();
        }
        ink.setColor(0xff14101c);
        c.drawRect(x-3, y+1, x+3, y+5, ink);
        c.drawRect(x-1, y, x+1, y+6, ink);
        ink.setColor(0xff467257);
        c.drawRect(x-1, y, x+1, y+1, ink);
        ink.setColor(DIM[color]);
        bulb(c, x, y);
        if (light <= 0) return;
        ink.setColor(BULBS[color]);
        ink.setAlpha(Math.round((71 + 110 * glow) * light));
        c.drawRect(x-4, y+1, x-3, y+4, ink);
        c.drawRect(x+3, y+1, x+4, y+4, ink);
        c.drawRect(x-3, y+4, x-2, y+5, ink);
        c.drawRect(x+2, y+4, x+3, y+5, ink);
        c.drawRect(x-2, y+5, x+2, y+6, ink);
        ink.setAlpha(Math.round(255 * light));
        bulb(c, x, y);
        if (glow > 0) {
            ink.setColor(SHINE[color]);
            ink.setAlpha(Math.round(170 * glow));
            c.drawRect(x-1, y+1, x+1, y+3, ink);
        }
        ink.setColor(SHINE[color]);
        ink.setAlpha(Math.round(255 * light));
        c.drawRect(x-2, y+1, x-1, y+2, ink);
    }

    private void bulb(Canvas c, int x, int y) {
        c.drawRect(x-2, y+1, x+2, y+4, ink);
        c.drawRect(x-1, y+4, x+1, y+5, ink);
    }
}
