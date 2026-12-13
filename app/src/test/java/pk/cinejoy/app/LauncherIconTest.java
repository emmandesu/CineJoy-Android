package pk.cinejoy.app;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.drawable.Drawable;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;

import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk=28, qualifiers="mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public class LauncherIconTest {
    @Test public void faceIsCenteredAndHatFitsRoundLaunchers() {
        Drawable icon = RuntimeEnvironment.getApplication().getDrawable(R.mipmap.ic_launcher);
        Bitmap image = Bitmap.createBitmap(240, 240, Bitmap.Config.ARGB_8888);
        icon.setBounds(0, 0, 240, 240);
        icon.draw(new Canvas(image));
        int left = 240, right = -1;
        boolean hat = false;
        for (int y = 0; y < 240; y++) {
            for (int x = 0; x < 240; x++) {
                int pixel = image.getPixel(x, y);
                if (Color.red(pixel) < 60) continue;
                if (Color.green(pixel) < 100 && Color.red(pixel) > 200) hat = true;
                assertTrue(Math.hypot(x-119.5, y-119.5) < 110);
                if (y == 160 && Color.green(pixel) > 220) {
                    left = Math.min(left, x);
                    right = Math.max(right, x);
                }
            }
        }
        assertTrue(hat);
        assertTrue(right-left > 110);
        assertEquals(119.5, (left+right)/2.0, 1.5);
    }
}
