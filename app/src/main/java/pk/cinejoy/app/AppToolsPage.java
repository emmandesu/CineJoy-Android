package pk.cinejoy.app;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.view.*;
import android.widget.*;
import java.util.Objects;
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
    private int selected = -1;
    private State rendered;
    private static final String[] TITLES={"General","Connection","Diagnostics","About"};
    private static final String[] ICONS={"sliders","wifi","activity","info"};
    AppToolsPage(Context c,Supplier<State> state,IntConsumer command,Runnable close){
        super(c);this.state=state;this.command=command;setOrientation(VERTICAL);setBackgroundColor(0xFF080808);setClickable(true);setFocusable(true);
        if(android.os.Build.VERSION.SDK_INT>=28)setAccessibilityPaneTitle("App tools");
        LinearLayout header=GlassUi.row(c);header.setPadding(dp(10),dp(6),dp(15),dp(4));
        FrameLayout back=new FrameLayout(c);back.setContentDescription("Back to CineJoy");back.setFocusable(true);back.setBackground(ripple());back.setOnClickListener(v->close.run());View arrow=GlassUi.icon(c,"chevron",GlassUi.WHITE);arrow.setRotation(180);back.addView(arrow,new FrameLayout.LayoutParams(dp(24),dp(24),Gravity.CENTER));header.addView(back,new LayoutParams(dp(48),dp(48)));
        TextView title=label("App tools",22,0xFFF3F3F3,true);LayoutParams titleSize=new LayoutParams(0,-2,1);titleSize.leftMargin=dp(8);header.addView(title,titleSize);
        ImageView logo=new ImageView(c);logo.setImageResource(R.drawable.site_icon);logo.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);header.addView(logo,new LayoutParams(dp(26),dp(26)));addView(header,new LayoutParams(-1,-2));
        HorizontalScrollView nav=new HorizontalScrollView(c);nav.setHorizontalScrollBarEnabled(false);nav.setOverScrollMode(OVER_SCROLL_NEVER);tabs=GlassUi.row(c);tabs.setPadding(dp(13),0,dp(13),0);nav.addView(tabs,new HorizontalScrollView.LayoutParams(-2,-1));addView(nav,new LayoutParams(-1,-2));
        for(int i=0;i<TITLES.length;i++){
            final int index=i;LinearLayout tab=GlassUi.column(c);tab.setPadding(dp(9),dp(9),dp(9),0);tab.setMinimumHeight(dp(48));tab.setFocusable(true);tab.setContentDescription(TITLES[i]);tab.setOnClickListener(v->{select(index);nav.smoothScrollTo(Math.max(0,tab.getLeft()-dp(20)),0);});
            LinearLayout words=GlassUi.row(c);words.setGravity(Gravity.CENTER);words.addView(GlassUi.icon(c,ICONS[i],0xFFDDDDDD),new LayoutParams(dp(16),dp(16)));TextView text=label(TITLES[i],13,0xFFDDDDDD,true);LayoutParams tp=new LayoutParams(-2,-2);tp.leftMargin=dp(7);words.addView(text,tp);tab.addView(words,new LayoutParams(-2,-2));GlassUi.gap(tab,9);View underline=new View(c);underline.setBackgroundColor(Color.WHITE);tab.addView(underline,new LayoutParams(-1,dp(2)));tabs.addView(tab,new LayoutParams(-2,-2));
        }
        scroll=new ScrollView(c);scroll.setFillViewport(false);scroll.setVerticalScrollBarEnabled(false);scroll.setClipToPadding(false);scroll.setPadding(dp(14),dp(12),dp(14),dp(16));addView(scroll,new LayoutParams(-1,0,1));
        content=GlassUi.column(c);scroll.addView(content,new ScrollView.LayoutParams(-1,-2));select(0);
    }
    private int dp(float n){return GlassUi.dp(getContext(),n);}
    private TextView label(String value,int size,int color,boolean bold){return GlassUi.label(getContext(),value,size,color,bold);}
    private android.graphics.drawable.Drawable ripple(){return new RippleDrawable(ColorStateList.valueOf(0x18FFFFFF),null,null);}
    void select(int index) {
        if (selected == index) return;
        selected = index;
        for (int i = 0; i < tabs.getChildCount(); i++) {
            LinearLayout tab = (LinearLayout) tabs.getChildAt(i);
            boolean current = i == selected;
            tab.setSelected(current);
            tab.getChildAt(0).setAlpha(current ? 1f : .55f);
            tab.getChildAt(tab.getChildCount() - 1).setVisibility(current ? VISIBLE : INVISIBLE);
        }
        render(state.get());
        scroll.scrollTo(0, 0);
    }

    int selectedTab(){return selected;}

    void refresh() {
        State current = state.get();
        if (rendered != null && rendered.live == current.live && rendered.cookies == current.cookies
                && rendered.debug == current.debug && Objects.equals(rendered.dns, current.dns)) return;
        render(current);
    }

    private void render(State s) {
        rendered = s;
        content.removeAllViews();
        switch(selected){
            case 0:{
                LinearLayout card=card("General","Everyday tools for your CineJoy app.");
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
                LinearLayout row=GlassUi.row(getContext());row.setPadding(0,dp(4),0,0);row.addView(label("Allow player cookies",14,0xFFEEEEEE,true),new LayoutParams(0,-2,1));Switch toggle=new Switch(getContext());GlassUi.styleToggle(toggle);toggle.setContentDescription("Allow player cookies");toggle.setChecked(s.cookies);toggle.setThumbTintList(ColorStateList.valueOf(Color.WHITE));toggle.setTrackTintList(new ColorStateList(new int[][]{new int[]{android.R.attr.state_checked},new int[]{}},new int[]{0xFF3F8A1D,0xFF454545}));toggle.setMinimumWidth(dp(48));toggle.setMinimumHeight(dp(48));toggle.setOnCheckedChangeListener((v,on)->command.accept(7));row.addView(toggle,new LayoutParams(-2,-2));playback.addView(row);break;
            }
            case 2:{
                LinearLayout logs=card("Diagnostics","Investigate errors and keep the interface up to date.");row(logs,"activity","Debug logs",s.debug?"Recording on · view, clear or export logs":"Recording off · enable, view or export logs",12);row(logs,"layers","Website assets","Check, apply or restore website updates",13);row(logs,"activity","Connection details","Inspect recent network and script issues",5);break;
            }
            default:{
                LinearLayout card=card("About","CineJoy app · Version "+BuildConfig.VERSION_NAME);
                TextView author=label(GlassUi.ATTRIBUTION,14,0xFFEEEEEE,true);author.setLineSpacing(dp(6),1);author.setPadding(0,dp(10),0,dp(9));card.addView(author);
                row(card,"check","What’s new","Features and fixes in this release",14);row(card,"info","Credits & disclaimer","App authorship, third-party content and licenses",6);row(card,"power","Close app","Close this CineJoy app",10);break;
            }
        }
        TextView footer=label("App created by EMFLO · Not affiliated with CineJoy",11,0xFF858585,false);footer.setGravity(Gravity.CENTER);footer.setPadding(dp(10),dp(8),dp(10),dp(8));content.addView(footer);
    }
    private LinearLayout card(String title,String detail){
        LinearLayout c=GlassUi.column(getContext());c.setPadding(dp(14),dp(13),dp(14),dp(5));GradientDrawable background=new GradientDrawable();background.setColor(0xFF101010);background.setCornerRadius(dp(14));background.setStroke(dp(1),0xFF252525);c.setBackground(background);
        c.addView(label(title,16,0xFFF0F0F0,true));GlassUi.gap(c,4);TextView sub=label(detail,12,0xFFA7A7A7,false);sub.setLineSpacing(dp(2),1);c.addView(sub);GlassUi.gap(c,5);LayoutParams p=new LayoutParams(-1,-2);p.bottomMargin=dp(10);content.addView(c,p);return c;
    }
    private void row(LinearLayout card,String glyph,String title,String detail,int id){
        if(card.getChildCount()>4){View line=new View(getContext());line.setBackgroundColor(0xFF222222);card.addView(line,new LayoutParams(-1,dp(1)));}
        LinearLayout row=GlassUi.row(getContext());row.setPadding(0,dp(8),0,dp(8));row.setMinimumHeight(dp(56));row.setFocusable(true);row.setBackground(ripple());row.setContentDescription(title+". "+detail);row.setOnClickListener(v->command.accept(id));
        row.addView(GlassUi.icon(getContext(),glyph,GlassUi.MUTED),new LayoutParams(dp(18),dp(18)));
        LinearLayout words=GlassUi.column(getContext());words.addView(label(title,14,0xFFEBEBEB,true));GlassUi.gap(words,3);TextView sub=label(detail,12,0xFF999999,false);sub.setLineSpacing(dp(2),1);words.addView(sub);LayoutParams p=new LayoutParams(0,-2,1);p.leftMargin=dp(11);row.addView(words,p);card.addView(row,new LayoutParams(-1,-2));
    }
}
