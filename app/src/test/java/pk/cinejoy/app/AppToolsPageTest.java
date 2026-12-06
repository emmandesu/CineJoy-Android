package pk.cinejoy.app;
import android.app.Activity;
import android.graphics.*;
import android.os.Looper;
import android.view.*;
import android.widget.*;
import java.io.*;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.annotation.*;
import static org.junit.Assert.*;
import static org.robolectric.Shadows.shadowOf;
@RunWith(RobolectricTestRunner.class)
@Config(sdk=28,qualifiers="w393dp-h852dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@LooperMode(LooperMode.Mode.PAUSED)
public class AppToolsPageTest {
    Activity a;AppToolsPage page;int command=-1;boolean closed;
    @Before public void setup(){a=Robolectric.buildActivity(Activity.class).setup().get();a.setTheme(R.style.Theme_CineJoy);page=new AppToolsPage(a,()->new AppToolsPage.State(false,true,false,"System DNS"),n->command=n,()->closed=true);a.setContentView(page);layout(393,780);}
    @After public void end(){RuntimeEnvironment.setFontScale(1);a.finish();}
    private void layout(int width,int height){int w=GlassUi.dp(a,width),h=GlassUi.dp(a,height);page.measure(View.MeasureSpec.makeMeasureSpec(w,View.MeasureSpec.EXACTLY),View.MeasureSpec.makeMeasureSpec(h,View.MeasureSpec.EXACTLY));page.layout(0,0,w,h);shadowOf(Looper.getMainLooper()).idle();}
    private View text(View v,String s){if(v instanceof TextView&&s.contentEquals(((TextView)v).getText()))return v;if(v instanceof ViewGroup)for(int i=0;i<((ViewGroup)v).getChildCount();i++){View found=text(((ViewGroup)v).getChildAt(i),s);if(found!=null)return found;}return null;}
    private View description(View v,String s){if(s.contentEquals(v.getContentDescription()==null?"":v.getContentDescription()))return v;if(v instanceof ViewGroup)for(int i=0;i<((ViewGroup)v).getChildCount();i++){View found=description(((ViewGroup)v).getChildAt(i),s);if(found!=null)return found;}return null;}
    private void clickRow(String name){View v=text(page,name);while(v!=null&&!v.isClickable())v=v.getParent() instanceof View?(View)v.getParent():null;assertNotNull(v);v.performClick();}
    @Test public void onlyCurrentTabIsSelectedAndClickSwitchesContent(){assertEquals(0,page.selectedTab());for(String name:new String[]{"Connection","Diagnostics","About"})assertFalse(description(page,name).isSelected());description(page,"Diagnostics").performClick();assertEquals(2,page.selectedTab());assertTrue(description(page,"Diagnostics").isSelected());assertFalse(description(page,"General").isSelected());assertNotNull(text(page,"Debug logs"));assertNull(text(page,"Downloads"));}
    @Test public void expectedCommandsRemainAvailable(){String[][] items={{"Share page","Reload page","Home","Open in browser","Bundled interface"},{"DNS & connection","Opening links","Connection details"},{"Debug logs","Website assets"},{"What’s new","Credits & disclaimer","Close app"}};int[][] commands={{8,2,3,9,4},{1,15,5},{12,13},{14,6,10}};for(int tab=0;tab<items.length;tab++){page.select(tab);for(int n=0;n<items[tab].length;n++){command=-1;clickRow(items[tab][n]);assertEquals(commands[tab][n],command);}}}
    @Test public void closeReturnsToWebsiteAndNoFloatingMenuPreference(){description(page,"Back to CineJoy").performClick();assertTrue(closed);assertEquals(-1,command);for(int i=0;i<4;i++){page.select(i);assertNull(text(page,"Floating menu"));assertNull(text(page,"PiP"));}}
    @Test public void cookieSwitchReflectsStateAndSendsOneCommand(){page.select(1);Switch control=(Switch)description(page,"Allow player cookies");assertTrue(control.isChecked());assertEquals(-1,command);control.performClick();assertEquals(7,command);}
    @Test public void refreshPreservesSelectedTab(){page.select(2);page.refresh();assertEquals(2,page.selectedTab());assertNotNull(text(page,"Debug logs"));}
    @Test public void unchangedStateKeepsTheFocusedControlsInPlace() {
        page.select(1);
        View control = description(page, "Allow player cookies");
        page.refresh();
        page.select(1);
        assertNotNull(control);
        assertSame(control, description(page, "Allow player cookies"));
    }
    @Test public void layoutFitsSmallAndLandscapeScreensWithLargeText()throws Exception{
        for(float font:new float[]{1,1.5f,2}){RuntimeEnvironment.setFontScale(font);page=new AppToolsPage(a,()->new AppToolsPage.State(false,true,false,"AdGuard DNS over HTTPS"),n->{},()->{});a.setContentView(page);for(int[] size:new int[][]{{320,568},{393,780},{780,360}}){for(int tab=0;tab<4;tab++){page.select(tab);layout(size[0],size[1]);checkText(page);}}}
    }
    private void checkText(View v){if(v instanceof TextView){TextView t=(TextView)v;if(t.getLayout()!=null)for(int i=0;i<t.getLineCount();i++)assertTrue(t.getText()+" glyphs fit",t.getLayout().getLineMax(i)<=t.getWidth()-t.getPaddingLeft()-t.getPaddingRight()+1);}if(v instanceof ViewGroup)for(int i=0;i<((ViewGroup)v).getChildCount();i++)checkText(((ViewGroup)v).getChildAt(i));}
    @Test public void renderSettingsTabs()throws Exception{for(int tab=0;tab<4;tab++){page.select(tab);layout(393,780);render(page,"app-tools-"+tab+".png");}}
    private void render(View v,String name)throws Exception{File dir=new File("build/reports/ui-preview");dir.mkdirs();Bitmap bitmap=Bitmap.createBitmap(v.getWidth(),v.getHeight(),Bitmap.Config.ARGB_8888);v.draw(new Canvas(bitmap));try(FileOutputStream out=new FileOutputStream(new File(dir,name))){bitmap.compress(Bitmap.CompressFormat.PNG,100,out);}bitmap.recycle();}
}
