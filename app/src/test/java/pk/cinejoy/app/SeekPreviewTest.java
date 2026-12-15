package pk.cinejoy.app;

import android.content.Context;
import android.graphics.Bitmap;
import android.net.Uri;
import android.util.LruCache;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.SeekBar;
import android.widget.TextView;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.util.ReflectionHelpers;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28)
public final class SeekPreviewTest {
    @Test public void thumbnailFollowsThumbAndHidesOnRelease() {
        Context c = RuntimeEnvironment.getApplication();
        FrameLayout panel = new FrameLayout(c);
        SeekBar bar = new SeekBar(c);
        bar.setMax(1000);
        FrameLayout.LayoutParams barSize = new FrameLayout.LayoutParams(480, 48);
        barSize.topMargin = 240;
        barSize.leftMargin = 10;
        panel.addView(bar, barSize);
        SeekPreview preview = new SeekPreview(c);
        panel.addView(preview, new FrameLayout.LayoutParams(144, 84));
        panel.measure(View.MeasureSpec.makeMeasureSpec(500, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(320, View.MeasureSpec.EXACTLY));
        panel.layout(0,0,500,320);
        preview.source(Uri.parse("https://example.org/movie.mp4"));
        preview.show(bar, 5000);
        assertEquals(View.INVISIBLE, preview.getVisibility());
        preview.source(Uri.parse("content://test/movie.mp4"));
        LruCache<Long, Bitmap> cache = ReflectionHelpers.getField(preview, "cache");
        cache.put(5L, Bitmap.createBitmap(100,56, Bitmap.Config.ARGB_8888));
        bar.setProgress(10);
        preview.show(bar, 5000);
        assertEquals(View.VISIBLE, preview.getVisibility());
        assertNotNull(((ImageView)preview.getChildAt(0)).getDrawable());
        assertEquals("0:05", ((TextView)preview.getChildAt(1)).getText().toString());
        assertTrue(preview.getY() + preview.getHeight() <= bar.getTop());
        float left = preview.getX();
        bar.setProgress(990);
        preview.show(bar, 5000);
        assertTrue(preview.getX() > left);
        assertTrue(preview.getX() + preview.getWidth() <= panel.getWidth());
        preview.hide();
        assertEquals(View.INVISIBLE, preview.getVisibility());
        assertNull(((ImageView)preview.getChildAt(0)).getDrawable());
        preview.close();
        assertEquals(0, cache.size());
    }
}
