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
    @Before public void start(){activity=Robolectric.buildActivity(Activity.class).setup().get();activity.setTheme(R.style.Theme_CineJoy);activity.getSharedPreferences("release-announcements",Context.MODE_PRIVATE).edit().clear().commit();announcement=new ReleaseAnnouncement(activity,false);}
    @After public void stop(){announcement.close();Dialog latest=ShadowDialog.getLatestDialog();if(latest!=null)latest.dismiss();activity.finish();}
    private TextView text(View view,String value){if(view instanceof TextView&&value.contentEquals(((TextView)view).getText()))return (TextView)view;if(view instanceof ViewGroup){ViewGroup group=(ViewGroup)view;for(int i=0;i<group.getChildCount();i++){TextView found=text(group.getChildAt(i),value);if(found!=null)return found;}}return null;}
    private View content(){return ShadowDialog.getLatestDialog().getWindow().getDecorView();}
    private void show(){announcement.foreground(true);announcement.maybeShow(true,false);shadowOf(Looper.getMainLooper()).idle();}
    @Test public void waitsForReadyForegroundAndUnblockedState(){announcement.maybeShow(true,false);assertFalse(announcement.isShowing());announcement.foreground(true);announcement.maybeShow(false,false);assertFalse(announcement.isShowing());announcement.maybeShow(true,true);assertFalse(announcement.isShowing());announcement.maybeShow(true,false);assertTrue(announcement.isShowing());}
    @Test public void countsTenSecondsAndDoesNotRepeatOnNavigation(){show();assertNotNull(text(content(),"Closes in 10s"));shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(9));assertTrue(announcement.isShowing());assertNotNull(text(content(),"Closes in 1s"));shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(1));assertFalse(announcement.isShowing());announcement.maybeShow(true,false);assertFalse(announcement.isShowing());}
    @Test public void closeWorksImmediately(){show();text(content(),"Close announcement").getParent();((View)text(content(),"Close announcement").getParent()).performClick();assertFalse(announcement.isShowing());}
    @Test public void keepOpenStopsAutoClose(){show();text(content(),"Keep open").performClick();shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(20));assertTrue(announcement.isShowing());assertNotNull(text(content(),"Take your time"));}
    @Test public void countdownPausesInBackground(){show();shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(4));announcement.foreground(false);shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMinutes(1));assertTrue(announcement.isShowing());announcement.foreground(true);shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(5));assertTrue(announcement.isShowing());shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(1));assertFalse(announcement.isShowing());}
    @Test public void suppressionPersistsButNotesCanBeOpenedManually(){show();((CheckBox)text(content(),"Don’t show this announcement again")).setChecked(true);announcement.close();announcement=new ReleaseAnnouncement(activity,false);announcement.foreground(true);announcement.maybeShow(true,false);assertFalse(announcement.isShowing());announcement.openNotes();assertTrue(announcement.isShowing());assertTrue(((CheckBox)text(content(),"Don’t show this announcement again")).isChecked());shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(20));assertTrue(announcement.isShowing());}
    @Test public void restoredLaunchDoesNotRepeatAndPlaybackDismisses(){announcement.close();announcement=new ReleaseAnnouncement(activity,true);announcement.foreground(true);announcement.maybeShow(true,false);assertFalse(announcement.isShowing());announcement.openNotes();announcement.dismissForPlayback();assertFalse(announcement.isShowing());}
    @Test public void announcementCanRenderAndContainsCredits()throws Exception{show();assertNotNull(text(content(),GlassUi.ATTRIBUTION));Dialog d=ShadowDialog.getLatestDialog();LinearLayout all=GlassUi.content(d);int width=GlassUi.dp(activity,373);all.measure(View.MeasureSpec.makeMeasureSpec(width,View.MeasureSpec.EXACTLY),View.MeasureSpec.makeMeasureSpec(6000,View.MeasureSpec.AT_MOST));all.layout(0,0,width,all.getMeasuredHeight());render(all,"release-announcement.png");}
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
