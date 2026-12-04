package pk.cinejoy.app;

import android.content.Context;
import android.view.MotionEvent;
import android.view.View;
import android.widget.FrameLayout;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import static org.junit.Assert.assertEquals;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28)
public final class DownloadSwipeRowTest {
    @Test public void swipingRevealsDeleteOnlyAfterHorizontalMovement() {
        Context context = RuntimeEnvironment.getApplication();
        AtomicInteger reveals = new AtomicInteger();
        AtomicInteger deletes = new AtomicInteger();
        View card = new View(context);
        card.setMinimumHeight(180);
        card.setOnClickListener(ignored -> { });
        DownloadSwipeRow row = new DownloadSwipeRow(context, card, deletes::incrementAndGet,
                ignored -> reveals.incrementAndGet());
        FrameLayout parent = new FrameLayout(context);
        parent.addView(row);
        row.measure(View.MeasureSpec.makeMeasureSpec(500, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(180, View.MeasureSpec.EXACTLY));
        row.layout(0, 0, 500, 180);
        View delete = row.getChildAt(0);
        assertEquals(View.INVISIBLE, delete.getVisibility());

        touch(row, MotionEvent.ACTION_DOWN, 400, 30);
        touch(row, MotionEvent.ACTION_MOVE, 380, 125);
        touch(row, MotionEvent.ACTION_CANCEL, 380, 125);
        assertEquals(View.INVISIBLE, delete.getVisibility());

        touch(row, MotionEvent.ACTION_DOWN, 400, 45);
        touch(row, MotionEvent.ACTION_MOVE, 315, 47);
        touch(row, MotionEvent.ACTION_UP, 290, 47);
        assertEquals(View.VISIBLE, delete.getVisibility());
        assertEquals(1, reveals.get());
        assertEquals(0, deletes.get());
        delete.performClick();
        assertEquals(1, deletes.get());
    }

    private static void touch(View view, int action, float x, float y) {
        MotionEvent event = MotionEvent.obtain(0, 16, action, x, y, 0);
        view.dispatchTouchEvent(event);
        event.recycle();
    }
}
