package pk.cinejoy.app;

import android.animation.ValueAnimator;
import android.app.Activity;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.os.SystemClock;
import android.view.View;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;
import org.robolectric.util.ReflectionHelpers;

import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk=28, qualifiers="w390dp-h840dp-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public class HolidayBackdropTest {
    private final Bitmap frame = Bitmap.createBitmap(390, 840, Bitmap.Config.ARGB_8888);

    private int litPixels(View backdrop, int frames) {
        Canvas canvas = new Canvas(frame);
        for (int i = 0; i < frames; i++) {
            SystemClock.sleep(50);
            frame.eraseColor(0xff080808);
            backdrop.draw(canvas);
        }
        int count = 0;
        for (int y = 0; y < 64; y++) {
            for (int x = 0; x < frame.getWidth(); x++) {
                switch (frame.getPixel(x, y)) {
                    case 0xffff3d57: case 0xffffc93c: case 0xff4fe07f: case 0xff45a8ff: count++;
                }
            }
        }
        return count;
    }

    @Test public void strandReplacesTheLabelBelowTheLogo() {
        Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
        StartupSplash splash = new StartupSplash(activity, () -> {}, () -> {});
        splash.reset();
        splash.measure(View.MeasureSpec.makeMeasureSpec(390, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(840, View.MeasureSpec.EXACTLY));
        splash.layout(0, 0, 390, 840);
        splash.progress(100);
        assertEquals(0, litPixels(splash, 25));
        int red = 0;
        for (int y = 460; y < 550; y++)
            for (int x = 0; x < 390; x++)
                if (frame.getPixel(x, y) == 0xffff3d57) red++;
        assertTrue(red > 0);
        java.util.ArrayList<View> labels = new java.util.ArrayList<>();
        splash.findViewsWithText(labels, "Opening CineJoy", View.FIND_VIEWS_WITH_TEXT);
        assertTrue(labels.isEmpty());
        splash.dispose();
        activity.finish();
    }

    @Test public void lightsWaitForRenderedFrameAndResetOnRetry() {
        Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
        HolidayLights backdrop = new HolidayLights(activity);
        backdrop.layout(0, 0, 240, 48);
        backdrop.reset();
        assertEquals(0, litPixels(backdrop, 1));
        backdrop.progress(100);
        int partial = litPixels(backdrop, 18);
        assertTrue(partial > 0);
        int loaded = litPixels(backdrop, 30);
        assertTrue(loaded > partial);
        backdrop.progress(10);
        assertEquals(loaded, litPixels(backdrop, 8));
        backdrop.rendering();
        backdrop.complete();
        assertTrue(litPixels(backdrop, 4) > loaded);
        int beforeGlow = frame.getPixel(10, 24) >> 16 & 255;
        litPixels(backdrop, 4);
        int afterGlow = frame.getPixel(10, 24) >> 16 & 255;
        assertTrue(afterGlow > beforeGlow + 30);
        backdrop.reset();
        assertEquals(0, litPixels(backdrop, 1));
        backdrop.stop();
        assertEquals(0, litPixels(backdrop, 1));
        activity.finish();
    }

    @Test public void disabledAnimationsKeepSnowStillAndDismissImmediately() {
        Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
        ReflectionHelpers.callStaticMethod(ValueAnimator.class, "setDurationScale",
                ReflectionHelpers.ClassParameter.from(float.class, 0f));
        try {
            HolidayBackdrop backdrop = new HolidayBackdrop(activity);
            backdrop.layout(0, 0, 390, 840);
            backdrop.reset();
            litPixels(backdrop, 1);
            Bitmap original = frame.copy(Bitmap.Config.ARGB_8888, false);
            litPixels(backdrop, 5);
            assertTrue(original.sameAs(frame));
            StartupSplash splash = new StartupSplash(activity, () -> {}, () -> {});
            splash.reset();
            int[] calls = {0};
            splash.finish(() -> calls[0]++);
            assertEquals(View.GONE, splash.getVisibility());
            assertEquals(1, calls[0]);
        } finally {
            ReflectionHelpers.callStaticMethod(ValueAnimator.class, "setDurationScale",
                    ReflectionHelpers.ClassParameter.from(float.class, 1f));
            activity.finish();
        }
    }
}
