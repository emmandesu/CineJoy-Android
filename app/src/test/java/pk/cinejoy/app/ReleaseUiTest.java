package pk.cinejoy.app;

import android.app.Activity;
import android.app.Dialog;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.os.Looper;
import android.view.*;
import android.widget.*;
import java.io.*;
import java.time.Duration;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.annotation.*;
import org.robolectric.shadows.ShadowDialog;
import static org.junit.Assert.*;
import static org.robolectric.Shadows.shadowOf;

@RunWith(RobolectricTestRunner.class)
@Config(sdk=28,qualifiers="w393dp-h852dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@LooperMode(LooperMode.Mode.PAUSED)
public class ReleaseUiTest {
    private Activity activity;
    private ReleaseAnnouncement announcement;
    @Before public void start(){activity=Robolectric.buildActivity(Activity.class).setup().get();activity.setTheme(R.style.Theme_CineJoy);activity.getSharedPreferences("release-announcements",Context.MODE_PRIVATE).edit().clear().commit();announcement=new ReleaseAnnouncement(activity);}
    @After public void stop(){announcement.close();Dialog latest=ShadowDialog.getLatestDialog();if(latest!=null)latest.dismiss();activity.finish();}
    private TextView text(View view,String value){if(view instanceof TextView&&value.contentEquals(((TextView)view).getText()))return (TextView)view;if(view instanceof ViewGroup){ViewGroup group=(ViewGroup)view;for(int i=0;i<group.getChildCount();i++){TextView found=text(group.getChildAt(i),value);if(found!=null)return found;}}return null;}
    private View content(){return ShadowDialog.getLatestDialog().getWindow().getDecorView();}
    private void show(){announcement.foreground(true);announcement.maybeShow(true,false);shadowOf(Looper.getMainLooper()).idle();}
    @Test public void changelogWaitsForReadyForegroundAndUnblockedState() {
        announcement.maybeShow(true, false);
        assertFalse(announcement.isShowing());
        announcement.foreground(true);
        announcement.maybeShow(false, false);
        assertFalse(announcement.isShowing());
        announcement.maybeShow(true, true);
        assertFalse(announcement.isShowing());
        show();
        assertTrue(announcement.isShowing());
        Dialog first = ShadowDialog.getLatestDialog();
        show();
        assertSame(first, ShadowDialog.getLatestDialog());
    }

    @Test public void changelogDismissAndColdStartDoNotRepeatButAboutWorks() {
        show();
        assertTrue(announcement.isShowing());
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(20));
        assertTrue(announcement.isShowing());
        ShadowDialog.getLatestDialog().onBackPressed();
        show();
        assertFalse(announcement.isShowing());
        announcement.close();
        announcement = new ReleaseAnnouncement(activity);
        show();
        assertFalse(announcement.isShowing());
        announcement.openNotes();
        assertTrue(announcement.isShowing());
        announcement.dismissForPlayback();
        assertFalse(announcement.isShowing());
        show();
        assertFalse(announcement.isShowing());
    }

    @Test public void changelogUpgradeIgnoresOldOptOutAndRecordsNewInstallation() {
        android.content.SharedPreferences prefs = activity.getSharedPreferences("release-announcements", Context.MODE_PRIVATE);
        prefs.edit().putString("seen-install", "1.1.0:3:1").putBoolean("hide-1.1.3-account-menu", true).commit();
        show();
        assertTrue(announcement.isShowing());
        String stamp = prefs.getString("seen-install", "");
        assertTrue(stamp.startsWith(BuildConfig.VERSION_NAME + ":" + BuildConfig.VERSION_CODE + ":"));
        announcement.close();
        prefs.edit().putString("seen-install", BuildConfig.VERSION_NAME + ":" + BuildConfig.VERSION_CODE + ":-1").commit();
        announcement = new ReleaseAnnouncement(activity);
        show();
        assertTrue(announcement.isShowing());
        assertEquals(stamp, prefs.getString("seen-install", ""));
    }

    @Test public void changelogLinksPublishedVersionsOnGitHub() {
        show();
        text(content(), "Full list of changes · v1.1.0...v1.1.3").performClick();
        assertEquals(GitHubUpdates.REPOSITORY + "/compare/v1.1.0...v1.1.3",
                shadowOf(activity).getNextStartedActivity().getDataString());
        text(content(), "View release on GitHub").performClick();
        assertEquals(GitHubUpdates.RELEASES + "/tag/v1.0.0", shadowOf(activity).getNextStartedActivity().getDataString());
    }

    @Test public void changelogRendersBundledNotesAndScrolls() throws Exception {
        show();
        View decor = content();
        for (String value : new String[]{"Changelog", "New", "Improve", "Fix", "v1.1.3 (6)",
                "14 December 2026", "v1.0.0 (1)", GlassUi.ATTRIBUTION}) {
            assertNotNull(value, text(decor, value));
        }
        int width = GlassUi.dp(activity, 393), height = GlassUi.dp(activity, 820);
        decor.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY));
        decor.layout(0, 0, width, height);
        render(decor, "changelog.png");
        ViewParent ancestor = text(decor, "Fix").getParent();
        while (ancestor != null && !(ancestor instanceof ScrollView)) ancestor = ancestor.getParent();
        assertNotNull(ancestor);
        ScrollView scroll = (ScrollView) ancestor;
        assertTrue(scroll.canScrollVertically(1));
        int[] before = new int[2], after = new int[2];
        text(decor, "Changelog").getLocationInWindow(before);
        scroll.scrollTo(0, scroll.getChildAt(0).getHeight());
        assertTrue(scroll.getScrollY() > 0);
        text(decor, "Changelog").getLocationInWindow(after);
        assertArrayEquals(before, after);
        java.util.ArrayList<View> controls = new java.util.ArrayList<>();
        decor.findViewsWithText(controls, "Close changelog", View.FIND_VIEWS_WITH_CONTENT_DESCRIPTION);
        assertEquals(1, controls.size());
        controls.get(0).performClick();
        assertFalse(announcement.isShowing());
    }

    @Test public void dnsControlsRenderWithoutPip()throws Exception{
        Dialog d=NetworkUi.create(activity,AppNetwork.get(activity),()->{});d.show();LinearLayout all=GlassUi.content(d);
        assertNotNull(text(d.getWindow().getDecorView(),"DNS & connection"));assertNotNull(text(all,"Google DNS over HTTPS"));assertNotNull(text(all,"Apply DNS & reload"));
        RadioButton adguard=(RadioButton)text(all,"AdGuard DNS over HTTPS");assertNotNull(adguard);adguard.performClick();
        assertNotNull(text(all,"Filters ads and trackers."));
        RadioButton controlD=(RadioButton)text(all,"Control D DNS over HTTPS");controlD.performClick();assertFalse(adguard.isChecked());
        assertTrue(controlD.isChecked());assertFalse(((RadioButton)text(all,"System DNS")).isChecked());
        assertNotNull(text(all,"Ads & Tracking preset (P2)."));
        assertNotNull(text(all,"Quad9 DNS over HTTPS"));
        for(int i=0;i<((ViewGroup)controlD.getParent()).getChildCount();i++)((ViewGroup)controlD.getParent()).getChildAt(i).jumpDrawablesToCurrentState();
        int width=GlassUi.dp(activity,373);all.measure(View.MeasureSpec.makeMeasureSpec(width,View.MeasureSpec.EXACTLY),View.MeasureSpec.makeMeasureSpec(8000,View.MeasureSpec.AT_MOST));all.layout(0,0,width,all.getMeasuredHeight());render(all,"dns-settings.png");d.dismiss();

    }
    private void render(View view,String name)throws IOException{
        File dir=new File("build/reports/ui-preview");dir.mkdirs();Bitmap bitmap=Bitmap.createBitmap(view.getWidth(),view.getHeight(),Bitmap.Config.ARGB_8888);Canvas canvas=new Canvas(bitmap);canvas.drawColor(0xff14221b);view.draw(canvas);try(FileOutputStream out=new FileOutputStream(new File(dir,name))){bitmap.compress(Bitmap.CompressFormat.PNG,100,out);}bitmap.recycle();
    }
}
