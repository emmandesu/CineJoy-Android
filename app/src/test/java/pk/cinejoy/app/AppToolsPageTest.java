package pk.cinejoy.app;

import android.app.Activity;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.os.Looper;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;

import java.io.File;
import java.io.FileOutputStream;
import java.util.concurrent.TimeUnit;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;
import org.robolectric.annotation.LooperMode;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28, qualifiers = "w393dp-h852dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@LooperMode(LooperMode.Mode.PAUSED)
public class AppToolsPageTest {
    private Activity activity;
    private AppToolsPage page;
    private AppToolsPage.Action action;
    private boolean closed;
    private AppToolsPage.State state;

    @Before public void setup() {
        activity = Robolectric.buildActivity(Activity.class).setup().get();
        activity.setTheme(R.style.Theme_CineJoy);
        state = new AppToolsPage.State(true, false, "System DNS");
        page = new AppToolsPage(activity, () -> state,
                value -> action = value, () -> closed = true);
        activity.setContentView(page);
        layout(393, 780);
    }

    @After public void end() {
        RuntimeEnvironment.setFontScale(1);
        activity.finish();
    }

    @Test public void tappingATabShowsConnectionAndDiagnosticsTogether() {
        assertEquals(0, page.selectedTab());
        assertFalse(description(page, "Connection").isSelected());
        description(page, "Connection").performClick();
        assertEquals(1, page.selectedTab());
        assertTrue(description(page, "Connection").isSelected());
        assertFalse(description(page, "General").isSelected());
        assertNotNull(text(page, "Debug logs"));
        assertNotNull(text(page, "DNS & connection"));
        assertNotNull(text(page, "Diagnostics"));
        assertNull(description(page, "Diagnostics"));
        assertEquals(1, textCount(page, "Connection details"));
        finishScroll();
        assertEquals(sectionTop(1), scroll().getScrollY());
        assertEquals(1, page.selectedTab());
    }

    @Test public void scrollingDocksTheTabsAndRestoresTheirPositionAtTheTop() {
        View tab = description(page, "Connection");
        float initialTop = dock().getY();
        assertTrue(initialTop > 0);
        assertEquals(0, dock().getBackground().getAlpha());
        scroll().scrollTo(0, (int) (initialTop / 2));
        assertTrue(dock().getY() < initialTop);
        scroll().scrollTo(0, sectionTop(1));
        assertEquals(0f, dock().getY(), 0f);
        assertEquals(255, dock().getBackground().getAlpha());
        assertTrue(tab.isSelected());
        scroll().scrollTo(0, sectionTop(2));
        assertEquals(sectionTop(2), scroll().getScrollY());
        assertEquals(0f, dock().getY(), 0f);
        assertTrue(description(page, "About").isSelected());
        scroll().scrollTo(0, sectionTop(1));
        assertTrue(tab.isSelected());
        scroll().scrollTo(0, 0);
        assertTrue(description(page, "General").isSelected());
        assertEquals(initialTop, dock().getY(), 0f);
    }

    @Test public void eachActionOpensItsExistingTool() {
        String[][] labels = {
                {"Home", "Reload page", "Share page", "App updates"},
                {"DNS & connection", "Opening links", "Connection details", "Debug logs", "Website assets"},
                {"What’s new", "Credits & disclaimer", "Close app"}
        };
        AppToolsPage.Action[][] expected = {
                {AppToolsPage.Action.HOME, AppToolsPage.Action.RELOAD, AppToolsPage.Action.SHARE,
                        AppToolsPage.Action.APP_UPDATES},
                {AppToolsPage.Action.DNS, AppToolsPage.Action.OPENING_LINKS, AppToolsPage.Action.CONNECTION_DETAILS,
                        AppToolsPage.Action.DEBUG_LOGS, AppToolsPage.Action.WEBSITE_ASSETS},
                {AppToolsPage.Action.RELEASE_NOTES, AppToolsPage.Action.CREDITS, AppToolsPage.Action.CLOSE}
        };
        for (int tab = 0; tab < labels.length; tab++) {
            page.select(tab);
            for (int i = 0; i < labels[tab].length; i++) {
                View item = text(page, labels[tab][i]);
                while (item != null && !item.isClickable()) {
                    item = item.getParent() instanceof View ? (View) item.getParent() : null;
                }
                assertNotNull(labels[tab][i], item);
                action = null;
                item.performClick();
                assertEquals(expected[tab][i], action);
            }
        }
    }

    @Test public void swipeSwitchesTabsWithoutActivatingARow() {
        swipe(282, 192, 73, 198);
        assertEquals(1, page.selectedTab());
        swipe(280, 194, 74, 196);
        assertEquals(2, page.selectedTab());
        swipe(280, 194, 74, 196);
        assertEquals(2, page.selectedTab());
        swipe(68, 215, 290, 220);
        assertEquals(1, page.selectedTab());
        assertNull(action);
    }

    @Test public void verticalScrollAndShortHorizontalMovementKeepTheTab() {
        page.select(1);
        layout(320, 360);
        finishScroll();
        swipe(157, 224, 165, 137);
        assertEquals(1, page.selectedTab());
        swipe(180, 188, 155, 190);
        assertEquals(1, page.selectedTab());
        assertNull(action);
    }

    @Test public void swipeRespectsRightToLeftOrdering() {
        page.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        layout(393, 780);
        swipe(68, 180, 280, 180);
        assertEquals(1, page.selectedTab());
        swipe(280, 180, 68, 180);
        assertEquals(0, page.selectedTab());
    }

    @Test public void interfaceAndDirectWebsiteActionsAreGone() {
        for (int i = 0; i < 3; i++) {
            page.select(i);
            for (String label : new String[]{"Interface", "Bundled interface", "Live website", "Open in browser"}) {
                assertNull(label, text(page, label));
            }
        }
        description(page, "Back to CineJoy").performClick();
        assertTrue(closed);
    }

    @Test public void playerCookiesRemainsAWorkingToggle() {
        page.select(1);
        Switch toggle = (Switch) description(page, "Allow player cookies");
        assertTrue(toggle.isChecked());
        toggle.performClick();
        assertEquals(AppToolsPage.Action.PLAYER_COOKIES, action);
    }

    @Test public void appToolsUsesTheSelectedAccentForTabsAndToggles() throws Exception {
        SiteTheme teal = SiteTheme.fromWebsite(new org.json.JSONObject(
                "{\"themed\":true,\"glass\":true,\"accent\":\"#56d6bf\",\"background\":\"#102b28\"}"));
        page = new AppToolsPage(teal.wrap(activity), () -> state, value -> action = value, () -> closed = true);
        activity.setContentView(page);
        layout(393, 780);

        ViewGroup tab = (ViewGroup) description(page, "General");
        GradientDrawable underline = (GradientDrawable) tab.getChildAt(1).getBackground();
        assertEquals(0xFF56D6BF, underline.getColor().getDefaultColor());
        Switch toggle = (Switch) description(page, "Allow player cookies");
        assertEquals(0xFF56D6BF, toggle.getTrackTintList()
                .getColorForState(new int[]{android.R.attr.state_checked}, 0));
    }

    @Test public void refreshingStatusKeepsTheControlsAndScrollPosition() {
        page.select(1);
        finishScroll();
        int currentScroll = scroll().getScrollY();
        Switch control = (Switch) description(page, "Allow player cookies");
        state = new AppToolsPage.State(false, true, "Cloudflare DNS over HTTPS");
        page.refresh();
        assertEquals(currentScroll, scroll().getScrollY());
        assertEquals(1, page.selectedTab());
        assertSame(control, description(page, "Allow player cookies"));
        assertFalse(control.isChecked());
        assertNotNull(text(page, "Cloudflare DNS over HTTPS"));
        assertNotNull(text(page, "Recording on"));
        assertNull(action);
    }

    @Test public void layoutFitsSmallAndLandscapeScreensWithLargeText() {
        for (float font : new float[]{1, 1.5f, 2}) {
            RuntimeEnvironment.setFontScale(font);
            page = new AppToolsPage(activity, () -> new AppToolsPage.State(true, false, "AdGuard DNS over HTTPS"),
                    value -> {}, () -> {});
            activity.setContentView(page);
            for (int[] size : new int[][]{{320, 568}, {393, 780}, {780, 360}}) {
                for (int tab = 0; tab < 3; tab++) {
                    page.select(tab);
                    layout(size[0], size[1]);
                    checkText(page);
                }
            }
        }
    }

    @Test public void renderSettingsTabs() throws Exception {
        for (int tab = 0; tab < 3; tab++) {
            page.select(tab);
            layout(393, 780);
            finishScroll();
            assertEquals(sectionTop(tab), scroll().getScrollY());
            File dir = new File("build/reports/ui-preview");
            dir.mkdirs();
            Bitmap bitmap = Bitmap.createBitmap(page.getWidth(), page.getHeight(), Bitmap.Config.ARGB_8888);
            page.draw(new Canvas(bitmap));
            assertEquals(sectionTop(tab), scroll().getScrollY());
            int x = GlassUi.dp(activity, 320);
            int cardY = viewport().getTop() + groupTop(tab) + GlassUi.dp(activity, 24) - scroll().getScrollY();
            assertTrue("Selected section is visible below the tabs",
                    Color.red(bitmap.getPixel(x, cardY)) > Color.red(bitmap.getPixel(x, GlassUi.dp(activity, 25))));
            try (FileOutputStream out = new FileOutputStream(new File(dir, "app-tools-" + tab + ".png"))) {
                bitmap.compress(Bitmap.CompressFormat.PNG, 100, out);
            }
            bitmap.recycle();
        }
    }

    private void layout(int width, int height) {
        int w = GlassUi.dp(activity, width);
        int h = GlassUi.dp(activity, height);
        page.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY));
        page.layout(0, 0, w, h);
        shadowOf(Looper.getMainLooper()).idle();
    }

    private ScrollView scroll() {
        return (ScrollView) viewport().getChildAt(1);
    }

    private View dock() {
        return viewport().getChildAt(0);
    }

    private ViewGroup viewport() {
        return (ViewGroup) page.getChildAt(1);
    }

    private int sectionTop(int index) {
        if (index == 0) return 0;
        ViewGroup groups = (ViewGroup) scroll().getChildAt(0);
        int top = groupTop(index) - dock().getHeight() - GlassUi.dp(activity, 10);
        int end = groups.getHeight() + scroll().getPaddingBottom() - scroll().getHeight();
        return Math.min(top, end);
    }

    private int groupTop(int index) {
        return ((ViewGroup) scroll().getChildAt(0)).getChildAt(index + 2).getTop();
    }

    private void finishScroll() {
        shadowOf(Looper.getMainLooper()).idleFor(350, TimeUnit.MILLISECONDS);
    }

    private void swipe(float startX, float startY, float endX, float endY) {
        touch(0, MotionEvent.ACTION_DOWN, startX, startY);
        touch(80, MotionEvent.ACTION_MOVE, (startX + endX) / 2, (startY + endY) / 2);
        touch(140, MotionEvent.ACTION_MOVE, endX, endY);
        touch(180, MotionEvent.ACTION_UP, endX, endY);
        finishScroll();
    }

    private void touch(long time, int kind, float x, float y) {
        MotionEvent event = MotionEvent.obtain(0, time, kind, GlassUi.dp(activity, x),
                GlassUi.dp(activity, y), 0);
        page.dispatchTouchEvent(event);
        event.recycle();
    }

    private int textCount(View view, String value) {
        int count = view instanceof TextView && value.contentEquals(((TextView) view).getText()) ? 1 : 0;
        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            for (int i = 0; i < group.getChildCount(); i++) count += textCount(group.getChildAt(i), value);
        }
        return count;
    }

    private View text(View view, String value) {
        if (view instanceof TextView && value.contentEquals(((TextView) view).getText())) return view;
        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            for (int i = 0; i < group.getChildCount(); i++) {
                View match = text(group.getChildAt(i), value);
                if (match != null) return match;
            }
        }
        return null;
    }

    private View description(View view, String value) {
        if (view.getContentDescription() != null && value.contentEquals(view.getContentDescription())) return view;
        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            for (int i = 0; i < group.getChildCount(); i++) {
                View match = description(group.getChildAt(i), value);
                if (match != null) return match;
            }
        }
        return null;
    }

    private void checkText(View view) {
        if (view instanceof TextView) {
            TextView text = (TextView) view;
            if (text.getLayout() != null) {
                for (int i = 0; i < text.getLineCount(); i++) {
                    assertTrue(text.getText() + " glyphs fit", text.getLayout().getLineMax(i)
                            <= text.getWidth() - text.getPaddingLeft() - text.getPaddingRight() + 1);
                }
            }
        }
        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            for (int i = 0; i < group.getChildCount(); i++) checkText(group.getChildAt(i));
        }
    }
}
