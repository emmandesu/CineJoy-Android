package pk.cinejoy.app;

import android.app.Activity;
import android.app.Dialog;
import android.content.*;
import android.content.pm.*;
import android.content.pm.verify.domain.*;
import android.net.Uri;
import android.os.Build;
import android.provider.Settings;
import android.text.InputFilter;
import android.text.InputType;
import android.view.View;
import android.view.inputmethod.EditorInfo;
import android.widget.*;
import java.util.*;
import java.util.function.Predicate;

/** Provider sign-in captures its return in-app; external browser returns also support explicit sharing. */
final class BrowserLinks {
    private final Activity activity;
    private final AuthSession session;
    private final DebugLog logs;
    private final Predicate<String> returnHandler;
    private Dialog dialog;
    private AuthWindow authWindow;
    private String currentAuthorization;
    private boolean returningFromSettings,recoveryShown;
    BrowserLinks(Activity a,DebugLog log,Predicate<String> onReturn){activity=a;logs=log;returnHandler=onReturn;session=new AuthSession(a.getSharedPreferences("browser-authorization",Context.MODE_PRIVATE));}
    boolean authorize(String url) {
        String provider=AuthPolicy.provider(url);if(provider==null)return false;
        String auth=session.begin(url,System.currentTimeMillis());
        if(auth==null){Toast.makeText(activity,"Could not start sign-in. Please try again.",Toast.LENGTH_LONG).show();return true;}
        session.external(false);currentAuthorization=url;recoveryShown=false;
        if(authWindow!=null)authWindow.dispose();
        if(dialog!=null)dialog.dismiss();
        logs.record("INFO","auth","Opening "+provider+" provider sign-in inside app");
        authWindow=new AuthWindow(activity,provider,callback->{
            if(!returnHandler.test(callback)&&authWindow!=null)authWindow.rejected();
        },this::launchInBrowser,()->{session.cancel();authWindow=null;currentAuthorization=null;},logs);
        authWindow.show(auth);return true;
    }
    String consume(String url){
        String result=session.consume(url,System.currentTimeMillis());
        if(result!=null){if(authWindow!=null){authWindow.dispose();authWindow=null;}if(dialog!=null)dialog.dismiss();currentAuthorization=null;}
        return result;
    }
    void launchInBrowser(){
        if(currentAuthorization==null)return;
        String auth=session.begin(currentAuthorization,System.currentTimeMillis());if(auth==null)return;
        session.external(true);recoveryShown=false;
        if(authWindow!=null){authWindow.dispose();authWindow=null;}
        logs.record("INFO","auth","Opening provider in external browser; share/paste return available");
        if(!openBrowser(auth)){session.cancel();return;}
        Toast.makeText(activity,"If the browser stays open after approval, use Share → CineJoy.",Toast.LENGTH_LONG).show();
    }
    void show(){
        if(dialog!=null)dialog.dismiss();
        dialog=GlassUi.sheet(activity,"Opening links","CineJoy links & account sync");
        Dialog d=dialog;LinearLayout c=GlassUi.content(d);
        addText(c,"Connect Trakt and Simkl now opens a dedicated sign-in window and returns directly to CineJoy. Supported links are optional for this flow.",15,GlassUi.WHITE);
        GlassUi.gap(c,16);c.addView(GlassUi.action(activity,"check","Finish browser sign-in",true,()->{d.dismiss();recovery();}));GlassUi.gap(c,20);
        for(String host:new String[]{"cinejoy.pk","www.cinejoy.pk"}){
            LinearLayout row=GlassUi.column(activity);row.setPadding(GlassUi.dp(activity,16),GlassUi.dp(activity,14),GlassUi.dp(activity,16),GlassUi.dp(activity,14));row.setBackground(GlassUi.surface(activity,22,false));
            addText(row,host,16,GlassUi.WHITE);GlassUi.gap(row,5);addText(row,status(host),12,approved(host)?GlassUi.GREEN:GlassUi.MUTED);c.addView(row);GlassUi.gap(c,10);
        }
        addText(c,"For links opened from other apps, enable Open supported links in Android settings and select both CineJoy addresses. Browser redirects may still stay in the browser.",14,GlassUi.MUTED);
        GlassUi.gap(c,14);addText(c,"Verified links require approval published by the website owner. You can enable supported links yourself here.",12,GlassUi.MUTED);
        GlassUi.gap(c,20);c.addView(GlassUi.action(activity,"external","Open link settings",false,()->{returningFromSettings=true;openSettings();}));d.show();
    }
    void recovery(){
        if(dialog!=null)dialog.dismiss();recoveryShown=true;
        dialog=GlassUi.sheet(activity,"Finish sign-in","Return from your browser");Dialog d=dialog;LinearLayout c=GlassUi.content(d);
        addText(c,"After approval, use your browser’s Share menu and choose CineJoy. You can also paste the complete CineJoy return address below.",14,GlassUi.WHITE);
        GlassUi.gap(c,12);addText(c,"The link must match a recent sign-in started in this app. If the browser already used its code, start Connect again and use the in-app window with your provider’s email and password.",12,GlassUi.MUTED);
        GlassUi.gap(c,16);EditText input=new EditText(activity);input.setHint("Paste the return link here");input.setHintTextColor(GlassUi.MUTED);input.setTextColor(GlassUi.WHITE);input.setTextSize(14);input.setSingleLine(true);
        input.setInputType(InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_VARIATION_URI|InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);input.setImeOptions(EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING|EditorInfo.IME_ACTION_DONE);input.setSaveEnabled(false);input.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO_EXCLUDE_DESCENDANTS);input.setFilters(new InputFilter[]{new InputFilter.LengthFilter(12288)});input.setPadding(GlassUi.dp(activity,16),GlassUi.dp(activity,16),GlassUi.dp(activity,16),GlassUi.dp(activity,16));input.setBackground(GlassUi.surface(activity,22,false));c.addView(input,new LinearLayout.LayoutParams(-1,-2));
        GlassUi.gap(c,14);c.addView(GlassUi.action(activity,"check","Complete sign-in",true,()->{
            String value=AuthPolicy.sharedLink(input.getText());input.setText("");
            if(value==null||AuthPolicy.callbackProvider(value)==null){Toast.makeText(activity,"Paste a CineJoy sign-in return link.",Toast.LENGTH_LONG).show();return;}
            d.dismiss();returnHandler.test(value);
        }));
        GlassUi.gap(c,10);c.addView(GlassUi.action(activity,"home","Open Account",false,()->{d.dismiss();session.cancel();returnHandler.test("https://cinejoy.pk/settings");}));
        d.setOnDismissListener(ignored->input.setText(""));d.show();
    }
    private void addText(LinearLayout c,String value,int size,int colour){TextView t=GlassUi.label(activity,value,size,colour,false);t.setLineSpacing(GlassUi.dp(activity,4),1);c.addView(t,new LinearLayout.LayoutParams(-1,-2));}
    private void openSettings(){
        Intent intent=new Intent(Build.VERSION.SDK_INT>=31?Settings.ACTION_APP_OPEN_BY_DEFAULT_SETTINGS:Settings.ACTION_APPLICATION_DETAILS_SETTINGS,Uri.parse("package:"+activity.getPackageName()));
        try{activity.startActivity(intent);}catch(ActivityNotFoundException e){returningFromSettings=false;Toast.makeText(activity,"Open App info → Open by default in Android settings.",Toast.LENGTH_LONG).show();}
    }
    void resumed(){
        if(returningFromSettings){returningFromSettings=false;show();return;}
        if(authWindow==null&&!recoveryShown&&session.pendingExternal(System.currentTimeMillis()))recovery();
    }
    boolean approved(String host){return "Enabled by you".equals(status(host))||"Verified by Android".equals(status(host));}
    String status(String host){
        if(Build.VERSION.SDK_INT>=31){
            try{
                DomainVerificationManager manager=activity.getSystemService(DomainVerificationManager.class);
                DomainVerificationUserState state=manager==null?null:manager.getDomainVerificationUserState(activity.getPackageName());
                if(state!=null&&state.isLinkHandlingAllowed()){
                    Integer value=state.getHostToStateMap().get(host);
                    if(value!=null&&value==DomainVerificationUserState.DOMAIN_STATE_VERIFIED)return "Verified by Android";
                    if(value!=null&&value==DomainVerificationUserState.DOMAIN_STATE_SELECTED)return "Enabled by you";
                }
            }catch(PackageManager.NameNotFoundException|RuntimeException ignored){}
        }else{
            ResolveInfo match=activity.getPackageManager().resolveActivity(new Intent(Intent.ACTION_VIEW,Uri.parse("https://"+host+"/settings")).addCategory(Intent.CATEGORY_BROWSABLE),PackageManager.MATCH_DEFAULT_ONLY);
            if(match!=null&&match.activityInfo!=null&&activity.getPackageName().equals(match.activityInfo.packageName))return "Enabled by you";
        }
        return "Not enabled";
    }
    boolean openBrowser(String url){
        if(!NavigationPolicy.https(url))return false;
        // Resolve a general web browser, not this app's newly registered CineJoy link handler.
        PackageManager pm=activity.getPackageManager();
        Intent probe=new Intent(Intent.ACTION_VIEW,Uri.parse("https://example.com/")).addCategory(Intent.CATEGORY_BROWSABLE);
        List<ResolveInfo> candidates=pm.queryIntentActivities(probe,PackageManager.MATCH_DEFAULT_ONLY);
        ResolveInfo defaultBrowser=pm.resolveActivity(probe,PackageManager.MATCH_DEFAULT_ONLY);
        List<Intent> intents=new ArrayList<>();Set<String> seen=new HashSet<>();
        for(ResolveInfo r:candidates){
            if(r.activityInfo==null||activity.getPackageName().equals(r.activityInfo.packageName)||!seen.add(r.activityInfo.packageName))continue;
            Intent i=new Intent(Intent.ACTION_VIEW,Uri.parse(url)).addCategory(Intent.CATEGORY_BROWSABLE).setPackage(r.activityInfo.packageName);
            if(defaultBrowser!=null&&defaultBrowser.activityInfo!=null&&r.activityInfo.packageName.equals(defaultBrowser.activityInfo.packageName))intents.add(0,i);else intents.add(i);
        }
        if(intents.isEmpty()){Toast.makeText(activity,"No web browser available. Install or enable a browser first.",Toast.LENGTH_LONG).show();return false;}
        Intent chosen=intents.get(0);
        boolean hasDefault=defaultBrowser!=null&&defaultBrowser.activityInfo!=null&&chosen.getPackage().equals(defaultBrowser.activityInfo.packageName);
        if(!hasDefault&&intents.size()>1){chosen=Intent.createChooser(chosen,"Open in browser");chosen.putExtra(Intent.EXTRA_INITIAL_INTENTS,intents.subList(1,intents.size()).toArray(new Intent[0]));}
        try{activity.startActivity(chosen);return true;}catch(ActivityNotFoundException e){Toast.makeText(activity,"Could not open your browser.",Toast.LENGTH_LONG).show();return false;}
    }
    void close(){returningFromSettings=false;currentAuthorization=null;if(authWindow!=null){authWindow.dispose();authWindow=null;}if(dialog!=null)dialog.dismiss();}
}
