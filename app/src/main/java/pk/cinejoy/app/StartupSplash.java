package pk.cinejoy.app;

import android.content.Context;
import android.view.*;
import android.widget.*;

/** A quiet, scroll-safe launch cover; no timer ever dismisses it. */
final class StartupSplash extends FrameLayout {
    private final HolidayBackdrop weather;
    private final HolidayLights lights;
    private final LinearLayout recovery;
    private final WinkingLogoView logo;
    StartupSplash(Context c,Runnable retry,Runnable tools){
        super(c);setBackgroundColor(0xFF080808);setClickable(true);setFocusable(true);
        weather=new HolidayBackdrop(c);addView(weather,new LayoutParams(-1,-1));
        ScrollView scroll=new ScrollView(c);scroll.setFillViewport(true);scroll.setVerticalScrollBarEnabled(false);addView(scroll,new LayoutParams(-1,-1));
        LinearLayout page=GlassUi.column(c);page.setGravity(Gravity.CENTER_HORIZONTAL);page.setPadding(dp(28),dp(24),dp(28),dp(22));scroll.addView(page,new ScrollView.LayoutParams(-1,-2));
        View top=new View(c);page.addView(top,new LinearLayout.LayoutParams(1,dp(20),1));
        LinearLayout center=GlassUi.column(c);center.setGravity(Gravity.CENTER_HORIZONTAL);
        logo=new WinkingLogoView(c,R.drawable.splash_holiday_logo);center.addView(logo,new LinearLayout.LayoutParams(dp(186),dp(200)));
        GlassUi.gap(center,4);
        lights=new HolidayLights(c);
        center.addView(lights,new LinearLayout.LayoutParams(dp(240),dp(48)));
        recovery=GlassUi.column(c);recovery.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);GlassUi.gap(recovery,10);TextView hint=GlassUi.label(c,"Taking a little longer. You can wait, retry or check your connection.",12,GlassUi.MUTED,false);hint.setGravity(Gravity.CENTER);hint.setLineSpacing(dp(3),1);recovery.addView(hint);
        GlassUi.gap(recovery,16);recovery.addView(GlassUi.action(c,"reload","Try again",false,retry),new LinearLayout.LayoutParams(-1,-2));GlassUi.gap(recovery,8);recovery.addView(GlassUi.action(c,"sliders","App tools",false,tools),new LinearLayout.LayoutParams(-1,-2));recovery.setVisibility(GONE);center.addView(recovery,new LinearLayout.LayoutParams(-1,-2));
        page.addView(center,new LinearLayout.LayoutParams(-1,-2));page.addView(new View(c),new LinearLayout.LayoutParams(1,dp(36),1));
        TextView maker=GlassUi.label(c,"App created by EMFLO",12,0xFFD4DDD7,true);maker.setGravity(Gravity.CENTER);page.addView(maker);GlassUi.gap(page,7);TextView note=GlassUi.label(c,"Not affiliated with CineJoy",11,0xFF91A198,false);note.setGravity(Gravity.CENTER);page.addView(note);
    }
    private int dp(float n){return GlassUi.dp(getContext(),n);}
    void reset(){animate().cancel();setAlpha(1);setVisibility(VISIBLE);recovery.setVisibility(GONE);lights.reset();weather.reset();logo.syncAnimation();}
    void progress(int percent){lights.progress(percent);}
    void slow(){recovery.setVisibility(VISIBLE);}
    void rendering(){lights.rendering();}
    void finish(Runnable done){
        animate().cancel();
        if(!android.animation.ValueAnimator.areAnimatorsEnabled()){
            dismiss(done);
            return;
        }
        lights.complete();
        animate().alpha(0).setStartDelay(HolidayLights.FINAL_LIGHTS_MS).setDuration(220)
                .setInterpolator(new android.view.animation.DecelerateInterpolator())
                .withEndAction(()->dismiss(done)).start();
    }
    private void dismiss(Runnable done){
        lights.stop();weather.stop();
        logo.stopAnimation();
        setVisibility(GONE);
        setAlpha(1);
        done.run();
    }
    void dispose(){animate().cancel();lights.stop();weather.stop();logo.stopAnimation();}
}
