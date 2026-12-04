package pk.cinejoy.app;

import android.app.*;
import android.content.*;
import android.graphics.Typeface;
import android.os.*;
import android.widget.*;

/** Native log viewer/exporter and update controls, available even while the website is down. */
final class DiagnosticsUi {
    static final int EXPORT=73;
    private final Activity activity;private final DebugLog log;private final SiteBundle bundle;private final Runnable debugChanged,reload,networkSettings;
    private final Handler handler=new Handler(Looper.getMainLooper());private Dialog debugSheet,assetSheet;private boolean closed;
    DiagnosticsUi(Activity a,DebugLog l,SiteBundle b,Runnable changed,Runnable reload,Runnable networkSettings){activity=a;log=l;bundle=b;debugChanged=changed;this.reload=reload;this.networkSettings=networkSettings;}
    void debug(){
        if(debugSheet!=null)debugSheet.dismiss();debugSheet=GlassUi.sheet(activity,"Debug logs","Errors, warnings & information");Dialog d=debugSheet;LinearLayout c=GlassUi.content(d);
        Switch toggle=new Switch(activity);GlassUi.styleToggle(toggle);toggle.setText("Record debug logs");toggle.setTextColor(GlassUi.WHITE);toggle.setPadding(0,12,0,12);toggle.setMinHeight(GlassUi.dp(activity,48));toggle.setChecked(log.enabled());toggle.setOnCheckedChangeListener((v,checked)->{log.setEnabled(checked);debugChanged.run();});c.addView(toggle,new LinearLayout.LayoutParams(-1,-2));
        GlassUi.gap(c,12);c.addView(GlassUi.label(activity,"Stored privately on this device. Export a ZIP to a folder you choose. Recording is off by default; switching it off keeps existing logs.",13,GlassUi.MUTED,false));
        GlassUi.gap(c,14);c.addView(GlassUi.action(activity,"share","Export logs",true,this::export),new LinearLayout.LayoutParams(-1,-2));GlassUi.gap(c,8);
        c.addView(GlassUi.action(activity,"close","Clear recorded logs",false,()->new AlertDialog.Builder(activity).setTitle("Clear debug logs?").setMessage("This removes recorded logs on this device. Exported copies remain.").setPositiveButton("Clear",(x,w)->log.clear()).setNegativeButton("Cancel",null).show()),new LinearLayout.LayoutParams(-1,-2));
        GlassUi.gap(c,14);c.addView(GlassUi.label(activity,"Recent events · newest at the bottom",12,GlassUi.MUTED,true));GlassUi.gap(c,8);
        TextView text=GlassUi.label(activity,log.recent(),11,GlassUi.WHITE,false);text.setTypeface(Typeface.MONOSPACE);text.setTextIsSelectable(true);text.setPadding(GlassUi.dp(activity,12),GlassUi.dp(activity,12),GlassUi.dp(activity,12),GlassUi.dp(activity,12));text.setBackground(GlassUi.surface(activity,12,false));c.addView(text,new LinearLayout.LayoutParams(-1,-2));
        Runnable refresh=new Runnable(){public void run(){if(closed||!d.isShowing())return;text.setText(log.recent());handler.postDelayed(this,1800);}};
        d.setOnDismissListener(x->handler.removeCallbacks(refresh));d.show();handler.post(refresh);
    }
    private void export(){
        Intent pick=new Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("application/zip").putExtra(Intent.EXTRA_TITLE,"CineJoy-logs-"+System.currentTimeMillis()+".zip");
        try{activity.startActivityForResult(pick,EXPORT);}catch(ActivityNotFoundException e){Toast.makeText(activity,"No Android save dialog is available.",Toast.LENGTH_LONG).show();}
    }
    void result(int request,int result,Intent data){if(request!=EXPORT||result!=Activity.RESULT_OK||data==null||data.getData()==null)return;
        Toast.makeText(activity,"Exporting logs…",Toast.LENGTH_SHORT).show();log.export(data.getData(),bundle.status(),bundle.liveLog(),error->handler.post(()->{if(!closed)Toast.makeText(activity,error==null?"Debug logs exported":error,Toast.LENGTH_LONG).show();}));
    }
    void assets(){
        if(assetSheet!=null)assetSheet.dismiss();assetSheet=GlassUi.sheet(activity,"Website assets","Live update activity");Dialog d=assetSheet;LinearLayout c=GlassUi.content(d);
        TextView state=GlassUi.label(activity,bundle.status(),14,GlassUi.WHITE,false);c.addView(state);GlassUi.gap(c,13);
        LinearLayout transfer=GlassUi.column(activity);transfer.setPadding(GlassUi.dp(activity,14),GlassUi.dp(activity,14),GlassUi.dp(activity,14),GlassUi.dp(activity,14));transfer.setBackground(GlassUi.surface(activity,22,false));
        TextView current=GlassUi.label(activity,"",12,GlassUi.WHITE,false);current.setTypeface(Typeface.MONOSPACE);current.setTextIsSelectable(true);transfer.addView(current);
        ProgressBar bar=new ProgressBar(activity,null,android.R.attr.progressBarStyleHorizontal);bar.setMax(100);bar.setProgressTintList(android.content.res.ColorStateList.valueOf(GlassUi.GREEN));bar.setIndeterminateTintList(android.content.res.ColorStateList.valueOf(GlassUi.GREEN));transfer.addView(bar,new LinearLayout.LayoutParams(-1,GlassUi.dp(activity,18)));c.addView(transfer,new LinearLayout.LayoutParams(-1,-2));GlassUi.gap(c,10);
        android.view.View cancel=GlassUi.action(activity,"close","Cancel update",false,bundle::cancel);c.addView(cancel,new LinearLayout.LayoutParams(-1,-2));GlassUi.gap(c,10);
        Runnable checkNow=()->bundle.checkManually(message->handler.post(()->{if(!closed){state.setText(bundle.status());if(!d.isShowing())Toast.makeText(activity,"Update check finished. See Website assets for details.",Toast.LENGTH_SHORT).show();}}));
        android.view.View check=GlassUi.action(activity,"reload","Check for updates",false,checkNow);
        android.view.View apply=GlassUi.action(activity,"download","Apply update & reload",true,()->{if(bundle.apply()){d.dismiss();reload.run();}else{state.setText(bundle.status());Toast.makeText(activity,"No ready update could be applied.",Toast.LENGTH_LONG).show();}});GlassUi.gap(c,7);
        TextView heading=GlassUi.label(activity,"Live update log",15,GlassUi.WHITE,true);c.addView(heading);GlassUi.gap(c,5);c.addView(GlassUi.label(activity,"INFO · WARN · ERROR — available even when debug recording is off.",11,GlassUi.MUTED,false));
        CheckBox follow=new CheckBox(activity);GlassUi.styleChoice(follow);follow.setText("Follow latest events");follow.setTextColor(GlassUi.MUTED);follow.setChecked(true);follow.setMinHeight(GlassUi.dp(activity,44));c.addView(follow);
        ScrollView stream=new ScrollView(activity);stream.setNestedScrollingEnabled(true);stream.setBackground(GlassUi.surface(activity,18,false));stream.setPadding(GlassUi.dp(activity,12),GlassUi.dp(activity,12),GlassUi.dp(activity,12),GlassUi.dp(activity,12));
        TextView feed=GlassUi.label(activity,"No events yet. Start an update check.",11,GlassUi.WHITE,false);feed.setTypeface(Typeface.MONOSPACE);feed.setTextIsSelectable(true);stream.addView(feed,new ScrollView.LayoutParams(-1,-2));c.addView(stream,new LinearLayout.LayoutParams(-1,GlassUi.dp(activity,185)));GlassUi.gap(c,9);
        c.addView(GlassUi.action(activity,"share","Export update log",false,this::export),new LinearLayout.LayoutParams(-1,-2));GlassUi.gap(c,12);
        c.addView(check,new LinearLayout.LayoutParams(-1,-2));GlassUi.gap(c,9);c.addView(apply,new LinearLayout.LayoutParams(-1,-2));GlassUi.gap(c,18);
        Switch auto=new Switch(activity);GlassUi.styleToggle(auto);auto.setText("Automatic update checks");auto.setTextColor(GlassUi.WHITE);auto.setMinHeight(GlassUi.dp(activity,48));auto.setChecked(bundle.auto());auto.setOnCheckedChangeListener((v,checked)->bundle.auto(checked));c.addView(auto,new LinearLayout.LayoutParams(-1,-2));
        GlassUi.gap(c,8);c.addView(GlassUi.label(activity,"Checks daily on an unmetered connection when you open the app. Updates wait until you apply them or launch the app again.",12,GlassUi.MUTED,false));GlassUi.gap(c,12);
        c.addView(GlassUi.action(activity,"wifi","DNS & connection",false,()->{d.dismiss();networkSettings.run();}),new LinearLayout.LayoutParams(-1,-2));GlassUi.gap(c,9);
        android.view.View restore=GlassUi.action(activity,"home","Restore original app assets",false,()->new AlertDialog.Builder(activity).setTitle("Restore bundled assets?").setMessage("This reloads the page using the original assets included in the APK. Account data and downloads are kept.").setPositiveButton("Restore",(x,w)->{bundle.restorePackaged();d.dismiss();reload.run();}).setNegativeButton("Cancel",null).show());c.addView(restore,new LinearLayout.LayoutParams(-1,-2));
        Runnable refresh=new Runnable(){long revision=-1;public void run(){
            if(closed||!d.isShowing())return;boolean busy=bundle.busy();UpdateProgress.State live=bundle.live();state.setText(bundle.status());current.setText(live.detail());transfer.setVisibility(live.file.isEmpty()&&!busy?android.view.View.GONE:android.view.View.VISIBLE);
            int percent=live.percent();bar.setIndeterminate(busy&&percent<0);bar.setProgress(Math.max(0,percent));bar.setVisibility(busy?android.view.View.VISIBLE:android.view.View.GONE);
            cancel.setVisibility(busy?android.view.View.VISIBLE:android.view.View.GONE);cancel.setEnabled(!bundle.cancelling());cancel.setAlpha(bundle.cancelling()?.45f:1);
            apply.setEnabled(bundle.pending()&&!busy);apply.setAlpha(apply.isEnabled()?1:.45f);check.setEnabled(!busy);check.setAlpha(check.isEnabled()?1:.45f);restore.setEnabled(!busy);restore.setAlpha(busy?.45f:1);
            if(revision!=live.revision){revision=live.revision;android.text.SpannableStringBuilder text=new android.text.SpannableStringBuilder();for(UpdateProgress.Event event:live.events){int start=text.length();text.append(event.time).append(" ").append(event.level).append("  ").append(event.text).append("\n\n");int colour="ERROR".equals(event.level)?0xFFFFA0A0:"WARN".equals(event.level)?0xFFFFD28C:GlassUi.MUTED;text.setSpan(new android.text.style.ForegroundColorSpan(colour),start,text.length(),android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);}feed.setText(text.length()==0?"No events yet. Start an update check.":text);if(follow.isChecked())stream.post(()->stream.scrollTo(0,feed.getHeight()));}
            handler.postDelayed(this,500);
        }};
        d.setOnDismissListener(x->handler.removeCallbacks(refresh));d.show();handler.post(refresh);
    }
    void close(){closed=true;handler.removeCallbacksAndMessages(null);if(debugSheet!=null)debugSheet.dismiss();if(assetSheet!=null)assetSheet.dismiss();}
}
