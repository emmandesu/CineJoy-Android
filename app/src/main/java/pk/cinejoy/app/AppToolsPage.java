package pk.cinejoy.app;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.view.*;
import android.widget.*;
import java.util.function.IntConsumer;
import java.util.function.Supplier;

/** Settings-style native page; opening it never replaces or reloads the live WebView. */
final class AppToolsPage extends LinearLayout {
    static final class State {
        final boolean live,cookies,debug;final String dns;
        State(boolean live,boolean cookies,boolean debug,String dns){this.live=live;this.cookies=cookies;this.debug=debug;this.dns=dns;}
    }
    private final IntConsumer command;
    private final Supplier<State> state;
    private final LinearLayout content,tabs;
    private final ScrollView scroll;
    private int selected;
    private static final String[] TITLES={"General","Connection","Diagnostics","About"};
    private static final String[] ICONS={"sliders","wifi","activity","info"};
    AppToolsPage(Context c,Supplier<State> state,IntConsumer command,Runnable close){
        super(c);this.state=state;this.command=command;setOrientation(VERTICAL);setBackgroundColor(0xFF080808);setClickable(true);setFocusable(true);
        if(android.os.Build.VERSION.SDK_INT>=28)setAccessibilityPaneTitle("App tools");
        LinearLayout header=GlassUi.row(c);header.setPadding(dp(12),dp(16),dp(20),dp(12));
        FrameLayout back=new FrameLayout(c);back.setContentDescription("Back to CineJoy");back.setFocusable(true);back.setBackground(ripple());back.setOnClickListener(v->close.run());View arrow=GlassUi.icon(c,"chevron",GlassUi.WHITE);arrow.setRotation(180);back.addView(arrow,new FrameLayout.LayoutParams(dp(24),dp(24),Gravity.CENTER));header.addView(back,new LayoutParams(dp(48),dp(48)));
        TextView title=label("App tools",28,0xFFF3F3F3,true);LayoutParams titleSize=new LayoutParams(0,-2,1);titleSize.leftMargin=dp(8);header.addView(title,titleSize);
        ImageView logo=new ImageView(c);logo.setImageResource(R.drawable.site_icon);logo.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);header.addView(logo,new LayoutParams(dp(36),dp(36)));addView(header,new LayoutParams(-1,-2));
        HorizontalScrollView nav=new HorizontalScrollView(c);nav.setHorizontalScrollBarEnabled(false);nav.setOverScrollMode(OVER_SCROLL_NEVER);tabs=GlassUi.row(c);tabs.setPadding(dp(20),0,dp(20),0);nav.addView(tabs,new HorizontalScrollView.LayoutParams(-2,-1));addView(nav,new LayoutParams(-1,-2));
        for(int i=0;i<TITLES.length;i++){
            final int index=i;LinearLayout tab=GlassUi.column(c);tab.setPadding(dp(10),dp(12),dp(10),0);tab.setMinimumHeight(dp(56));tab.setFocusable(true);tab.setContentDescription(TITLES[i]);tab.setOnClickListener(v->{select(index);nav.smoothScrollTo(Math.max(0,tab.getLeft()-dp(20)),0);});
            LinearLayout words=GlassUi.row(c);words.setGravity(Gravity.CENTER);words.addView(GlassUi.icon(c,ICONS[i],0xFFDDDDDD),new LayoutParams(dp(19),dp(19)));TextView text=label(TITLES[i],14,0xFFDDDDDD,true);LayoutParams tp=new LayoutParams(-2,-2);tp.leftMargin=dp(9);words.addView(text,tp);tab.addView(words,new LayoutParams(-2,-2));GlassUi.gap(tab,14);View underline=new View(c);underline.setBackgroundColor(Color.WHITE);tab.addView(underline,new LayoutParams(-1,dp(2)));tabs.addView(tab,new LayoutParams(-2,-2));
        }
        scroll=new ScrollView(c);scroll.setFillViewport(false);scroll.setVerticalScrollBarEnabled(false);scroll.setClipToPadding(false);scroll.setPadding(dp(20),dp(22),dp(20),dp(24));addView(scroll,new LayoutParams(-1,0,1));
        content=GlassUi.column(c);scroll.addView(content,new ScrollView.LayoutParams(-1,-2));select(0);
    }
    private int dp(float n){return GlassUi.dp(getContext(),n);}
    private TextView label(String value,int size,int color,boolean bold){return GlassUi.label(getContext(),value,size,color,bold);}
    private android.graphics.drawable.Drawable ripple(){return new RippleDrawable(ColorStateList.valueOf(0x18FFFFFF),null,null);}
    void select(int index){selected=index;refresh();scroll.post(()->scroll.scrollTo(0,0));}
    int selectedTab(){return selected;}
    void refresh(){
        int y=scroll.getScrollY();content.removeAllViews();
        for(int i=0;i<tabs.getChildCount();i++){LinearLayout tab=(LinearLayout)tabs.getChildAt(i);tab.setSelected(i==selected);tab.getChildAt(0).setAlpha(i==selected?1:.55f);tab.getChildAt(tab.getChildCount()-1).setVisibility(i==selected?VISIBLE:INVISIBLE);}
        State s=state.get();
        switch(selected){
            case 0:{
                LinearLayout card=card("General","Everyday tools for your CineJoy app.");
                row(card,"download","Downloads","View downloaded files and download progress",0);
                row(card,"share","Share page","Send a link to the page you’re viewing",8);
                row(card,"reload","Reload page","Refresh the current website page",2);
                row(card,"home","Home","Return to CineJoy’s home page",3);
                row(card,"external","Open in browser","Open the current page in your browser",9);
                row(card,"reload","App updates","Check GitHub for a new CineJoy APK",16);
                LinearLayout ui=card("Interface","Choose how the website is loaded.");row(ui,"layers",s.live?"Live website":"Bundled interface",s.live?"Tap to use the app’s stored website assets":"Tap to load the website directly",4);break;
            }
            case 1:{
                LinearLayout card=card("Connection","Manage how the app connects and opens links.");row(card,"wifi","DNS & connection",s.dns,1);row(card,"external","Opening links","Browser sign-in and supported addresses",15);row(card,"activity","Connection details","View the current network and WebView status",5);
                LinearLayout playback=card("Player cookies","Some external players need cookies to work.");
                LinearLayout row=GlassUi.row(getContext());row.setPadding(0,dp(18),0,dp(4));row.addView(label("Allow player cookies",15,0xFFEEEEEE,true),new LayoutParams(0,-2,1));Switch toggle=new Switch(getContext());GlassUi.styleToggle(toggle);toggle.setContentDescription("Allow player cookies");toggle.setChecked(s.cookies);toggle.setThumbTintList(ColorStateList.valueOf(Color.WHITE));toggle.setTrackTintList(new ColorStateList(new int[][]{new int[]{android.R.attr.state_checked},new int[]{}},new int[]{0xFF3F8A1D,0xFF454545}));toggle.setMinimumWidth(dp(48));toggle.setMinimumHeight(dp(48));toggle.setOnCheckedChangeListener((v,on)->command.accept(7));row.addView(toggle,new LayoutParams(-2,-2));playback.addView(row);break;
            }
            case 2:{
                LinearLayout logs=card("Diagnostics","Investigate errors and keep the interface up to date.");row(logs,"activity","Debug logs",s.debug?"Recording on · view, clear or export logs":"Recording off · enable, view or export logs",12);row(logs,"layers","Website assets","Check, apply or restore website updates",13);row(logs,"activity","Connection details","Inspect recent network and script issues",5);break;
            }
            default:{
                LinearLayout card=card("About","CineJoy app · Version "+BuildConfig.VERSION_NAME);
                TextView author=label(GlassUi.ATTRIBUTION,15,0xFFEEEEEE,true);author.setLineSpacing(dp(6),1);author.setPadding(0,dp(22),0,dp(18));card.addView(author);
                row(card,"check","What’s new","Features and fixes in this release",14);row(card,"info","Credits & disclaimer","App authorship, third-party content and licenses",6);row(card,"power","Close app","Close this CineJoy app",10);break;
            }
        }
        TextView footer=label("App created by EMFLO · Not affiliated with CineJoy",11,0xFF858585,false);footer.setGravity(Gravity.CENTER);footer.setPadding(dp(10),dp(8),dp(10),dp(8));content.addView(footer);scroll.post(()->scroll.scrollTo(0,y));
    }
    private LinearLayout card(String title,String detail){
        LinearLayout c=GlassUi.column(getContext());c.setPadding(dp(20),dp(22),dp(20),dp(10));GradientDrawable background=new GradientDrawable();background.setColor(0xFF101010);background.setCornerRadius(dp(20));background.setStroke(dp(1),0xFF252525);c.setBackground(background);
        c.addView(label(title,18,0xFFF0F0F0,true));GlassUi.gap(c,7);TextView sub=label(detail,13,0xFFA7A7A7,false);sub.setLineSpacing(dp(4),1);c.addView(sub);GlassUi.gap(c,14);LayoutParams p=new LayoutParams(-1,-2);p.bottomMargin=dp(18);content.addView(c,p);return c;
    }
    private void row(LinearLayout card,String glyph,String title,String detail,int id){
        if(card.getChildCount()>4){View line=new View(getContext());line.setBackgroundColor(0xFF222222);card.addView(line,new LayoutParams(-1,dp(1)));}
        LinearLayout row=GlassUi.row(getContext());row.setPadding(0,dp(16),0,dp(16));row.setMinimumHeight(dp(76));row.setFocusable(true);row.setBackground(ripple());row.setContentDescription(title+". "+detail);row.setOnClickListener(v->command.accept(id));
        FrameLayout circle=new FrameLayout(getContext());GradientDrawable bg=new GradientDrawable();bg.setColor(0xFF1C1C1C);bg.setShape(GradientDrawable.OVAL);circle.setBackground(bg);circle.addView(GlassUi.icon(getContext(),glyph,0xFFD2D2D2),new FrameLayout.LayoutParams(dp(21),dp(21),Gravity.CENTER));row.addView(circle,new LayoutParams(dp(38),dp(38)));
        LinearLayout words=GlassUi.column(getContext());words.addView(label(title,15,0xFFEBEBEB,true));GlassUi.gap(words,5);TextView sub=label(detail,13,0xFF999999,false);sub.setLineSpacing(dp(3),1);words.addView(sub);LayoutParams p=new LayoutParams(0,-2,1);p.leftMargin=dp(14);row.addView(words,p);card.addView(row,new LayoutParams(-1,-2));
    }
}
