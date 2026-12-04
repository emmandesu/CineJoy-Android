package pk.cinejoy.app;

import android.app.*;
import android.graphics.Color;
import android.net.Uri;
import android.net.http.SslError;
import android.os.*;
import android.view.*;
import android.webkit.*;
import android.widget.*;
import java.util.*;
import java.util.function.Consumer;

/** Provider-owned login pages, without native JS bridges or credential/form/console capture. */
final class AuthWindow {
    private final Activity activity;
    private final String provider;
    private final Consumer<String> callback;
    private final Runnable browser,cancel;
    private final DebugLog logs;
    private final Handler handler=new Handler(Looper.getMainLooper());
    private final List<WebView> popups=new ArrayList<>();
    private Dialog dialog;
    private WebView web;
    private TextView origin,hint;
    private ProgressBar progress;
    private boolean disposed,returnQueued;
    AuthWindow(Activity a,String p,Consumer<String> onReturn,Runnable useBrowser,Runnable onCancel,DebugLog log){activity=a;provider=p;callback=onReturn;browser=useBrowser;cancel=onCancel;logs=log;}
    void show(String url){
        dialog=new Dialog(activity,R.style.Theme_CineJoy_GlassDialog);dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);
        LinearLayout all=GlassUi.column(activity);all.setBackground(GlassUi.backdrop());all.setPadding(GlassUi.dp(activity,12),GlassUi.dp(activity,12),GlassUi.dp(activity,12),GlassUi.dp(activity,12));
        LinearLayout heading=GlassUi.row(activity),words=GlassUi.column(activity);
        words.addView(GlassUi.label(activity,"Connect "+("trakt".equals(provider)?"Trakt":"Simkl"),21,GlassUi.WHITE,true));
        origin=GlassUi.label(activity,"",12,GlassUi.GREEN,false);words.addView(origin);heading.addView(words,new LinearLayout.LayoutParams(0,-2,1));
        heading.addView(GlassUi.iconButton(activity,"close","Cancel sign-in",()->dialog.dismiss()),new LinearLayout.LayoutParams(GlassUi.dp(activity,48),GlassUi.dp(activity,48)));all.addView(heading);
        hint=GlassUi.label(activity,"Sign in with your provider account. The app will return here automatically after approval.",12,GlassUi.MUTED,false);hint.setPadding(0,GlassUi.dp(activity,8),0,GlassUi.dp(activity,10));all.addView(hint);
        progress=new ProgressBar(activity,null,android.R.attr.progressBarStyleHorizontal);progress.setMax(100);all.addView(progress,new LinearLayout.LayoutParams(-1,GlassUi.dp(activity,3)));
        web=new WebView(activity);web.setBackgroundColor(Color.WHITE);web.setSaveEnabled(false);web.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO_EXCLUDE_DESCENDANTS);
        WebSettings s=web.getSettings();s.setJavaScriptEnabled(true);s.setDomStorageEnabled(true);s.setAllowFileAccess(false);s.setAllowContentAccess(false);s.setMixedContentMode(WebSettings.MIXED_CONTENT_NEVER_ALLOW);s.setSafeBrowsingEnabled(true);s.setSupportMultipleWindows(true);s.setJavaScriptCanOpenWindowsAutomatically(false);
        CookieManager.getInstance().setAcceptCookie(true);CookieManager.getInstance().setAcceptThirdPartyCookies(web,false);
        web.setWebViewClient(new WebViewClient(){
            @Override public boolean shouldOverrideUrlLoading(WebView v,WebResourceRequest r){
                if(!r.isForMainFrame())return !NavigationPolicy.https(r.getUrl().toString())||AuthPolicy.browserIdentity(r.getUrl().toString())||AuthPolicy.callbackProvider(r.getUrl().toString())!=null;
                return route(r.getUrl().toString());
            }
            @Override public WebResourceResponse shouldInterceptRequest(WebView v,WebResourceRequest r){
                if(!AuthPolicy.browserIdentity(r.getUrl().toString()))return null;
                handler.post(()->problem("Google / Apple sign-in requires your browser. Tap Use browser instead.","Browser-only identity request blocked in sign-in window"));
                return new WebResourceResponse("text/plain","UTF-8",403,"Browser required",Collections.emptyMap(),new java.io.ByteArrayInputStream("Use your browser for this sign-in.".getBytes(java.nio.charset.StandardCharsets.UTF_8)));
            }
            @Override public void onPageStarted(WebView v,String url,android.graphics.Bitmap icon){
                // Backup guard for navigations which did not call shouldOverrideUrlLoading.
                if(route(url)){v.stopLoading();return;}
                origin.setText("HTTPS · "+Uri.parse(url).getHost());progress.setVisibility(View.VISIBLE);
            }
            @Override public void onPageFinished(WebView v,String url){if(!disposed){progress.setVisibility(View.GONE);CookieManager.getInstance().flush();}}
            @Override public void onReceivedError(WebView v,WebResourceRequest r,WebResourceError e){if(r.isForMainFrame())problem("Sign-in could not load. Retry Connect, or use your browser.","Provider page error "+e.getErrorCode());}
            @Override public void onReceivedHttpError(WebView v,WebResourceRequest r,WebResourceResponse response){if(r.isForMainFrame())problem("The provider returned an error. Retry Connect, or use your browser.","Provider HTTP "+response.getStatusCode());}
            @Override public void onReceivedSslError(WebView v,SslErrorHandler h,SslError e){h.cancel();problem("The secure connection could not be verified. Try again later.","Provider TLS rejected");}
            @Override public boolean onRenderProcessGone(WebView v,RenderProcessGoneDetail d){dispose();cancel.run();return true;}
        });
        web.setWebChromeClient(new WebChromeClient(){
            @Override public void onProgressChanged(WebView v,int value){if(!disposed)progress.setProgress(value);}
            @Override public boolean onConsoleMessage(ConsoleMessage ignored){return true;}
            @Override public void onPermissionRequest(PermissionRequest request){request.deny();}
            @Override public boolean onCreateWindow(WebView view,boolean isDialog,boolean gesture,Message result){
                if(!gesture)return false;
                WebView child=new WebView(activity);popups.add(child);child.getSettings().setAllowContentAccess(false);child.getSettings().setAllowFileAccess(false);
                child.setWebViewClient(new WebViewClient(){boolean handled;private void visit(String value){if(handled||"about:blank".equals(value))return;handled=true;if(!route(value)&&!disposed)web.loadUrl(value);handler.post(()->destroyPopup(child));}
                    @Override public boolean shouldOverrideUrlLoading(WebView v,WebResourceRequest r){visit(r.getUrl().toString());return true;}
                    @Override public void onPageStarted(WebView v,String value,android.graphics.Bitmap icon){visit(value);}
                });
                ((WebView.WebViewTransport)result.obj).setWebView(child);result.sendToTarget();handler.postDelayed(()->destroyPopup(child),10000);return true;
            }
        });
        all.addView(web,new LinearLayout.LayoutParams(-1,0,1));GlassUi.gap(all,10);
        all.addView(GlassUi.action(activity,"external","Use browser instead",false,browser));
        TextView note=GlassUi.label(activity,"Google / Apple sign-in requires your browser.",11,GlassUi.MUTED,false);note.setPadding(0,GlassUi.dp(activity,7),0,0);all.addView(note);
        dialog.setContentView(all);dialog.setCanceledOnTouchOutside(false);
        dialog.setOnKeyListener((d,key,event)->{if(key==KeyEvent.KEYCODE_BACK&&event.getAction()==KeyEvent.ACTION_UP&&web!=null&&web.canGoBack()){web.goBack();return true;}return false;});
        dialog.setOnDismissListener(d->{if(!disposed){dispose();cancel.run();}});
        dialog.show();Window w=dialog.getWindow();if(w!=null){w.setBackgroundDrawable(GlassUi.surface(activity,24,false));w.setLayout(-1,-1);w.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);}
        origin.setText("HTTPS · "+Uri.parse(url).getHost());web.loadUrl(url);
    }
    private boolean route(String url){
        if(disposed)return true;
        if(AuthPolicy.callbackProvider(url)!=null){
            if(!returnQueued){returnQueued=true;web.stopLoading();handler.post(()->{if(!disposed)callback.accept(url);});}
            return true;
        }
        if(AuthPolicy.providerPage(provider,url))return false;
        // Never impersonate a browser or load Google/Apple credentials into this WebView.
        problem("This sign-in step needs a browser. Tap Use browser instead, or use your provider’s email and password.","External identity/navigation deferred to browser");return true;
    }
    void rejected(){returnQueued=false;problem("This return could not be matched. Close this window and start Connect again.","Provider return rejected");}
    private void problem(String message,String event){if(disposed)return;hint.setText(message);progress.setVisibility(View.GONE);logs.record("WARN","auth",event);}
    private void destroyPopup(WebView child){if(popups.remove(child)){child.stopLoading();child.destroy();}}
    void dispose(){
        if(disposed)return;disposed=true;handler.removeCallbacksAndMessages(null);for(WebView p:new ArrayList<>(popups))destroyPopup(p);
        if(dialog!=null)dialog.dismiss();if(web!=null){web.stopLoading();if(web.getParent() instanceof android.view.ViewGroup)((android.view.ViewGroup)web.getParent()).removeView(web);web.destroy();web=null;}
    }
}
