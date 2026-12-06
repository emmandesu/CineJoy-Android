package pk.cinejoy.app;

import android.app.Activity;
import android.app.Dialog;
import android.view.Gravity;
import android.view.ViewGroup;
import android.view.WindowManager;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28, qualifiers = "w393dp-h852dp-xhdpi")
public class NativeDialogTest {
    @Test public void downloadsUsesFullBoundsBeforeTheFirstFrame() {
        Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
        Dialog page = GlassUi.fullPage(activity, GlassUi.column(activity));
        WindowManager.LayoutParams bounds = page.getWindow().getAttributes();

        assertFalse(page.isShowing());
        assertEquals(ViewGroup.LayoutParams.MATCH_PARENT, bounds.width);
        assertEquals(ViewGroup.LayoutParams.MATCH_PARENT, bounds.height);
        assertEquals(0, bounds.flags & WindowManager.LayoutParams.FLAG_DIM_BEHIND);
        assertEquals(R.style.CineJoyPageMotion, bounds.windowAnimations);
    }

    @Test public void detailsUsesBottomAlignedBoundsBeforeTheFirstFrame() {
        Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
        Dialog sheet = GlassUi.sheet(activity, "Download details", null);
        WindowManager.LayoutParams bounds = sheet.getWindow().getAttributes();

        assertFalse(sheet.isShowing());
        assertEquals(GlassUi.dp(activity, 350), bounds.width);
        assertEquals(ViewGroup.LayoutParams.WRAP_CONTENT, bounds.height);
        assertEquals(Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL, bounds.gravity);
        assertEquals(R.style.CineJoySheetMotion, bounds.windowAnimations);
    }
}
