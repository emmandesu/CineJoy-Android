package pk.cinejoy.app;

import android.app.Activity;
import android.app.Dialog;
import android.content.Context;
import android.content.SharedPreferences;
import android.content.res.ColorStateList;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.view.Gravity;
import android.view.View;
import android.widget.*;

/** Local release notes, shown only after the frontend is ready. No network or player changes. */
final class ReleaseAnnouncement {
    static final String RELEASE="3.0.10-download-library";
    static final String HIDDEN="hide-"+RELEASE;
    private final Activity activity;
    private final SharedPreferences prefs;
    private final Handler handler=new Handler(Looper.getMainLooper());
    private Dialog dialog;
    private TextView countdown;
    private ProgressBar progress;
    private View keepOpen;
    private boolean shown,foreground,destroyed,ticking,automatic;
    private long remaining,deadline;
    ReleaseAnnouncement(Activity activity,boolean alreadyShown){
        this.activity=activity;shown=alreadyShown;prefs=activity.getSharedPreferences("release-announcements",Context.MODE_PRIVATE);
    }
    boolean shown(){return shown;}
    boolean isShowing(){return dialog!=null&&dialog.isShowing();}
    void maybeShow(boolean ready,boolean blocked){
        if(destroyed||shown||!ready||blocked||!foreground||prefs.getBoolean(HIDDEN,false))return;
        show(true);
    }
    void openNotes(){if(!destroyed)show(false);}
    void foreground(boolean value){
        foreground=value;
        if(!value)pauseClock();else resumeClock();
    }
    void dismissForPlayback(){if(dialog!=null)dialog.dismiss();}
    void close(){destroyed=true;pauseClock();handler.removeCallbacksAndMessages(null);if(dialog!=null)dialog.dismiss();}
    private void pauseClock(){if(ticking){remaining=Math.max(0,deadline-SystemClock.elapsedRealtime());ticking=false;}handler.removeCallbacks(tick);}
    private void resumeClock(){if(!destroyed&&foreground&&automatic&&isShowing()&&!ticking){deadline=SystemClock.elapsedRealtime()+remaining;ticking=true;handler.post(tick);}}
    private final Runnable tick=new Runnable(){public void run(){
        if(!ticking||destroyed||!isShowing())return;
        remaining=Math.max(0,deadline-SystemClock.elapsedRealtime());renderClock();
        if(remaining==0){dialog.dismiss();return;}handler.postDelayed(this,200);
    }};
    private void renderClock(){
        countdown.setText(automatic?"Closes in "+((remaining+999)/1000)+"s":"Take your time");
        progress.setProgress((int)remaining);progress.setVisibility(automatic?View.VISIBLE:View.GONE);keepOpen.setVisibility(automatic?View.VISIBLE:View.GONE);
    }
    private void show(boolean autoClose){
        if(isShowing())dialog.dismiss();shown=true;automatic=autoClose;remaining=10000;
        Dialog d=GlassUi.sheet(activity,"CineJoy "+BuildConfig.VERSION_NAME,"WHAT’S NEW");dialog=d;LinearLayout c=GlassUi.content(d);
        LinearLayout author=GlassUi.row(activity);ImageView logo=new ImageView(activity);logo.setImageResource(R.drawable.site_icon);author.addView(logo,new LinearLayout.LayoutParams(GlassUi.dp(activity,38),GlassUi.dp(activity,38)));
        TextView credit=GlassUi.label(activity,GlassUi.ATTRIBUTION,13,GlassUi.WHITE,true);credit.setLineSpacing(GlassUi.dp(activity,5),1);LinearLayout.LayoutParams authorText=new LinearLayout.LayoutParams(0,-2,1);authorText.leftMargin=GlassUi.dp(activity,13);author.addView(credit,authorText);c.addView(author,new LinearLayout.LayoutParams(-1,-2));GlassUi.gap(c,12);
        LinearLayout timer=GlassUi.row(activity);countdown=GlassUi.label(activity,"",12,GlassUi.MUTED,false);timer.addView(countdown,new LinearLayout.LayoutParams(0,-2,1));
        TextView stay=GlassUi.label(activity,"Keep open",13,GlassUi.GREEN,true);stay.setGravity(Gravity.CENTER);stay.setPadding(GlassUi.dp(activity,14),0,GlassUi.dp(activity,14),0);stay.setMinHeight(GlassUi.dp(activity,44));GlassUi.tappable(stay,22,false);keepOpen=stay;
        stay.setOnClickListener(v->{pauseClock();automatic=false;renderClock();});timer.addView(stay,new LinearLayout.LayoutParams(-2,-2));c.addView(timer,new LinearLayout.LayoutParams(-1,-2));GlassUi.gap(c,7);
        progress=new ProgressBar(activity,null,android.R.attr.progressBarStyleHorizontal);progress.setMax(10000);progress.setProgressTintList(ColorStateList.valueOf(GlassUi.GREEN));c.addView(progress,new LinearLayout.LayoutParams(-1,GlassUi.dp(activity,5)));GlassUi.gap(c,18);
        CheckBox hide=new CheckBox(activity);hide.setText("Don’t show this announcement again");hide.setTextSize(13);hide.setTextColor(GlassUi.WHITE);GlassUi.styleChoice(hide);hide.setMinHeight(GlassUi.dp(activity,48));hide.setChecked(prefs.getBoolean(HIDDEN,false));
        hide.setOnCheckedChangeListener((button,checked)->prefs.edit().putBoolean(HIDDEN,checked).apply());c.addView(hide,new LinearLayout.LayoutParams(-1,-2));GlassUi.gap(c,10);
        LinearLayout features=GlassUi.column(activity);features.setPadding(GlassUi.dp(activity,16),GlassUi.dp(activity,16),GlassUi.dp(activity,16),GlassUi.dp(activity,16));features.setBackground(GlassUi.surface(activity,24,false));
        feature(features,"download","Downloads","Open Downloads from the gear menu beside Settings and App tools.");
        feature(features,"layers","Movie details","New movie downloads use the full title for the filename and show the poster, runtime and synopsis.");
        feature(features,"external","Download provider","The provider browser and cancel prompt use CineJoy’s styling. The winking clapperboard animates while pages load.");
        c.addView(features,new LinearLayout.LayoutParams(-1,-2));GlassUi.gap(c,18);
        c.addView(GlassUi.label(activity,"© EMFLO. All rights reserved for this app’s original code and design. This app does not host media. Third-party content belongs to its respective owners.",11,GlassUi.MUTED,false));GlassUi.gap(c,12);
        c.addView(GlassUi.action(activity,"check","Close announcement",true,d::dismiss),new LinearLayout.LayoutParams(-1,-2));
        d.setOnDismissListener(ignored->{pauseClock();if(dialog==d)dialog=null;});d.show();renderClock();resumeClock();
    }
    private void feature(LinearLayout parent,String glyph,String title,String detail){
        if(parent.getChildCount()>0)GlassUi.gap(parent,12);
        LinearLayout row=GlassUi.row(activity);row.setGravity(Gravity.TOP);LinearLayout.LayoutParams ip=new LinearLayout.LayoutParams(GlassUi.dp(activity,20),GlassUi.dp(activity,20));ip.topMargin=GlassUi.dp(activity,2);row.addView(GlassUi.icon(activity,glyph,GlassUi.GREEN),ip);
        LinearLayout words=GlassUi.column(activity);words.addView(GlassUi.label(activity,title,14,GlassUi.WHITE,true));GlassUi.gap(words,4);TextView description=GlassUi.label(activity,detail,12,GlassUi.MUTED,false);description.setLineSpacing(GlassUi.dp(activity,2),1);words.addView(description);
        LinearLayout.LayoutParams wp=new LinearLayout.LayoutParams(0,-2,1);wp.leftMargin=GlassUi.dp(activity,12);row.addView(words,wp);parent.addView(row,new LinearLayout.LayoutParams(-1,-2));
    }
}
