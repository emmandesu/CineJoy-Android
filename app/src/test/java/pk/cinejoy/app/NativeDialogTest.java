package pk.cinejoy.app;

import android.app.Activity;
import android.app.Dialog;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Rect;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.ProgressBar;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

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
        assertEquals(activity.getResources().getDisplayMetrics().widthPixels, bounds.width);
        assertEquals(0, bounds.y);
        assertEquals(ViewGroup.LayoutParams.WRAP_CONTENT, bounds.height);
        assertEquals(Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL, bounds.gravity);
        assertEquals(R.style.CineJoySheetMotion, bounds.windowAnimations);
    }

    @Test @Config(qualifiers = "w960dp-h540dp-xhdpi")
    public void sheetsStayCenteredAndBoundedInLandscape() {
        Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
        Dialog sheet = GlassUi.sheet(activity, "Download details", null);
        WindowManager.LayoutParams bounds = sheet.getWindow().getAttributes();
        assertEquals(GlassUi.dp(activity, 640), bounds.width);
        assertEquals(Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL, bounds.gravity);
    }

    @Test public void glassPageRetainsTheFullPageAnimationAndReadableFallback() {
        Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
        Dialog page = GlassUi.translucentPage(activity, GlassUi.column(activity));
        WindowManager.LayoutParams params = page.getWindow().getAttributes();

        assertEquals(ViewGroup.LayoutParams.MATCH_PARENT, params.width);
        assertEquals(ViewGroup.LayoutParams.MATCH_PARENT, params.height);
        assertEquals(R.style.CineJoyPageMotion, params.windowAnimations);
        assertEquals(0, params.flags & WindowManager.LayoutParams.FLAG_DIM_BEHIND);
        int fallbackAlpha = GlassBackdrop.pageTint(activity, false).getAlpha();
        assertTrue(fallbackAlpha > GlassBackdrop.pageTint(activity, true).getAlpha());
        assertTrue(fallbackAlpha < 255);
    }

    @Test @Config(sdk = 35)
    public void modernSheetsConfigureBlurBeforeOpening() {
        Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
        Dialog sheet = GlassUi.sheet(activity, "Download details", null);
        WindowManager.LayoutParams params = sheet.getWindow().getAttributes();

        assertFalse(sheet.isShowing());
        assertTrue((params.flags & WindowManager.LayoutParams.FLAG_BLUR_BEHIND) != 0);
        assertEquals(GlassUi.dp(activity, 12), params.getBlurBehindRadius());
        assertEquals(Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL, params.gravity);
    }

    @Test @GraphicsMode(GraphicsMode.Mode.NATIVE)
    public void downloadProgressDrawsWhiteOnlyAcrossTheCompletedPortion() {
        Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
        int track = 0xFF36363A;
        ProgressBar bar = Downloads.downloadProgress(activity, track);
        bar.setProgress(25);
        bar.measure(View.MeasureSpec.makeMeasureSpec(200, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(8, View.MeasureSpec.EXACTLY));
        bar.layout(0, 0, 200, 8);
        Bitmap preview = Bitmap.createBitmap(200, 8, Bitmap.Config.ARGB_8888);
        bar.draw(new Canvas(preview));

        assertEquals(GlassUi.WHITE, preview.getPixel(25, 4));
        assertEquals(track, preview.getPixel(100, 4));
        preview.recycle();
    }

    @Test @GraphicsMode(GraphicsMode.Mode.NATIVE)
    public void downloadsUseTheSavedPaletteForThePageAndProgress() throws Exception {
        Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
        SiteTheme blue = SiteTheme.fromWebsite(new org.json.JSONObject(
                "{\"themed\":true,\"glass\":false,\"accent\":\"#80bcff\",\"background\":\"#0f2037\"}"));
        blue.save(activity);
        SiteTheme restored = SiteTheme.load(activity);
        assertTrue(blue.sameAs(restored));
        android.content.Context themed = restored.wrap(activity);
        Dialog downloads = GlassUi.translucentPage(themed, GlassUi.column(themed));
        assertEquals(255, downloads.getWindow().getDecorView().getBackground().getAlpha());
        assertFalse((downloads.getWindow().getAttributes().flags & WindowManager.LayoutParams.FLAG_BLUR_BEHIND) != 0);
        assertEquals(0xFF80BCFF, Downloads.downloadProgress(themed, 0xFF36363A)
                .getProgressTintList().getDefaultColor());
        assertEquals(GlassUi.WHITE, Downloads.downloadProgress(activity, 0xFF36363A)
                .getProgressTintList().getDefaultColor());
    }

    @Test public void overflowFollowsTheAnchorAndFitsAboveWhenSpaceRunsOut() {
        Rect viewport = new Rect(30, 60, 430, 680);
        assertEquals(new Rect(150, 126, 410, 290), GlassUi.dropdownBounds(
                viewport, new Rect(362, 72, 410, 120), 260, 164, 12, 6, false));
        assertEquals(new Rect(50, 126, 310, 290), GlassUi.dropdownBounds(
                viewport, new Rect(50, 72, 98, 120), 260, 164, 12, 6, true));
        assertEquals(new Rect(150, 428, 410, 592), GlassUi.dropdownBounds(
                viewport, new Rect(362, 598, 410, 646), 260, 164, 12, 6, false));
        assertEquals(new Rect(42, 126, 302, 290), GlassUi.dropdownBounds(
                viewport, new Rect(30, 72, 78, 120), 260, 164, 12, 6, true));
    }
}
