package pk.cinejoy.app;

import android.app.Activity;
import android.app.Dialog;
import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.*;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.os.Build;
import android.view.*;
import android.widget.*;
import java.util.function.IntConsumer;

/** Shared CineJoy settings surfaces and controls. */
final class GlassUi {
    static final int WHITE=0xFFF0F0F0, MUTED=0xFFA7A7A7, GREEN=0xFF95FF50;
    static final int PAGE=0xFF080808, CARD=0xFF101010, BORDER=0xFF252525;
    static final String ATTRIBUTION="App created by EMFLO\nNot affiliated with CineJoy";
    private GlassUi(){}
    static int dp(Context c,float n){return Math.round(n*c.getResources().getDisplayMetrics().density);}
    static TextView label(Context c,String value,int size,int color,boolean bold){
        TextView v=new TextView(c);v.setText(value);v.setTextSize(size);v.setTextColor(color);v.setIncludeFontPadding(false);
        v.setTypeface(Typeface.create(bold?"sans-serif-medium":"sans-serif",Typeface.NORMAL));
        return v;
    }
    static LinearLayout column(Context c){LinearLayout v=new LinearLayout(c);v.setOrientation(LinearLayout.VERTICAL);return v;}
    static LinearLayout row(Context c){LinearLayout v=new LinearLayout(c);v.setOrientation(LinearLayout.HORIZONTAL);v.setGravity(Gravity.CENTER_VERTICAL);return v;}
    static void gap(LinearLayout parent,int height){View v=new View(parent.getContext());parent.addView(v,new LinearLayout.LayoutParams(1,dp(parent.getContext(),height)));}
    static Drawable surface(Context c,int radius,boolean accent){GradientDrawable background=new GradientDrawable();background.setColor(accent?WHITE:CARD);background.setCornerRadius(dp(c,radius));background.setStroke(dp(c,1),accent?WHITE:BORDER);return background;}
    static Drawable backdrop(){return new android.graphics.drawable.ColorDrawable(PAGE);}
    static void tappable(View v,int radius,boolean accent){
        Context c=v.getContext();GradientDrawable mask=new GradientDrawable();mask.setColor(Color.WHITE);mask.setCornerRadius(dp(c,radius));
        v.setBackground(new RippleDrawable(ColorStateList.valueOf(0x28FFFFFF),surface(c,radius,accent),mask));
        v.setClickable(true);v.setFocusable(true);
    }
    static View icon(Context c,String name,int color){return new LineIcon(c,name,color);}
    static View iconButton(Context c,String icon,String description,Runnable action){
        FrameLayout b=new FrameLayout(c);tappable(b,12,false);View glyph=icon(c,icon,WHITE);
        FrameLayout.LayoutParams p=new FrameLayout.LayoutParams(dp(c,21),dp(c,21),Gravity.CENTER);b.addView(glyph,p);
        b.setContentDescription(description);b.setOnClickListener(v->action.run());return b;
    }
    static View action(Context c,String glyph,String title,boolean primary,Runnable action){
        LinearLayout b=row(c);b.setGravity(Gravity.CENTER);b.setPadding(dp(c,14),dp(c,14),dp(c,14),dp(c,14));b.setMinimumHeight(dp(c,48));tappable(b,12,primary);
        int color=primary?PAGE:WHITE;View i=icon(c,glyph,color);b.addView(i,new LinearLayout.LayoutParams(dp(c,20),dp(c,20)));
        TextView t=label(c,title,15,color,true);LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-2,-2);lp.leftMargin=dp(c,10);b.addView(t,lp);
        b.setContentDescription(title);b.setOnClickListener(v->action.run());return b;
    }
    static View pillAction(Context c,String glyph,String title,boolean primary,Runnable action){
        View button=action(c,glyph,title,primary,action);
        tappable(button,28,primary);
        return button;
    }
    static Dialog fullPage(Activity activity, View content){
        Dialog dialog=new Dialog(activity,R.style.Theme_CineJoy_GlassDialog);
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);
        dialog.setContentView(content);
        dialog.setOnShowListener(ignored->{
            Window window=dialog.getWindow();
            window.setBackgroundDrawable(backdrop());
            window.clearFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
            window.setLayout(-1,-1);
        });
        return dialog;
    }
    static LinearLayout pageHeader(Context c,String title,String icon,Runnable close){
        return pageHeader(c,title,icon,close,null);
    }
    static LinearLayout pageHeader(Context c,String title,String icon,Runnable close,View trailing){
        LinearLayout header=column(c);
        header.setPadding(dp(c,20),dp(c,14),dp(c,20),dp(c,16));
        LinearLayout brand=row(c);
        brand.addView(iconButton(c,"back","Back to CineJoy",close),new LinearLayout.LayoutParams(dp(c,44),dp(c,44)));
        ImageView logo=new ImageView(c);
        logo.setImageResource(R.drawable.winking_logo);
        logo.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        LinearLayout.LayoutParams mark=new LinearLayout.LayoutParams(dp(c,33),dp(c,36));
        mark.leftMargin=dp(c,10);
        brand.addView(logo,mark);
        if(trailing!=null){
            brand.addView(new View(c),new LinearLayout.LayoutParams(0,1,1));
            brand.addView(trailing,new LinearLayout.LayoutParams(dp(c,44),dp(c,44)));
        }
        header.addView(brand);
        gap(header,14);
        LinearLayout titleRow=row(c);
        titleRow.addView(icon(c,icon,WHITE),new LinearLayout.LayoutParams(dp(c,27),dp(c,27)));
        LinearLayout.LayoutParams words=new LinearLayout.LayoutParams(-2,-2);
        words.leftMargin=dp(c,11);
        TextView heading=label(c,title,28,WHITE,true);
        if(Build.VERSION.SDK_INT>=28)heading.setAccessibilityHeading(true);
        titleRow.addView(heading,words);
        header.addView(titleRow);
        return header;
    }
    static View actionTile(Context c,String glyph,String title,int colour,Runnable action){
        LinearLayout b=column(c);b.setGravity(Gravity.CENTER);b.setPadding(dp(c,12),dp(c,14),dp(c,12),dp(c,14));b.setMinimumHeight(dp(c,76));tappable(b,22,false);
        LinearLayout.LayoutParams iconSize=new LinearLayout.LayoutParams(dp(c,20),dp(c,20));iconSize.gravity=Gravity.CENTER_HORIZONTAL;b.addView(icon(c,glyph,colour),iconSize);gap(b,8);
        // A vertical LinearLayout defaults child labels to MATCH_PARENT: centre their text too.
        TextView text=label(c,title,12,WHITE,false);text.setGravity(Gravity.CENTER);text.setTextAlignment(View.TEXT_ALIGNMENT_CENTER);
        b.addView(text,new LinearLayout.LayoutParams(-1,-2));b.setContentDescription(title);b.setOnClickListener(v->action.run());return b;
    }
    static LinearLayout brand(Context c,boolean subtitle){
        LinearLayout header=row(c);ImageView mark=new ImageView(c);mark.setImageResource(R.drawable.site_icon);header.addView(mark,new LinearLayout.LayoutParams(dp(c,36),dp(c,36)));
        LinearLayout words=column(c);LinearLayout.LayoutParams text=new LinearLayout.LayoutParams(-2,-2);text.leftMargin=dp(c,12);header.addView(words,text);
        words.addView(label(c,"CineJoy",22,WHITE,true));if(subtitle){gap(words,5);TextView sub=label(c,"YOUR NEXT GREAT WATCH",9,MUTED,false);sub.setLetterSpacing(.12f);words.addView(sub);}
        return header;
    }
    static View offline(Activity a,String title,String detail,boolean online,Runnable retry,Runnable downloads,Runnable network,Runnable tools,Runnable about){
        FrameLayout screen=new FrameLayout(a);screen.setBackground(backdrop());screen.setTag("connection-error");
        ScrollView scroll=new ScrollView(a);scroll.setFillViewport(true);scroll.setClipToPadding(false);scroll.setVerticalScrollBarEnabled(false);screen.addView(scroll,new FrameLayout.LayoutParams(-1,-1));
        LinearLayout stack=column(a);stack.setGravity(Gravity.CENTER_HORIZONTAL);stack.setPadding(dp(a,22),dp(a,22),dp(a,22),dp(a,20));scroll.addView(stack,new ScrollView.LayoutParams(-1,-2));
        LinearLayout header=row(a);header.addView(brand(a,true),new LinearLayout.LayoutParams(0,-2,1));header.addView(iconButton(a,"more","App tools",tools),new LinearLayout.LayoutParams(dp(a,44),dp(a,44)));stack.addView(header,new LinearLayout.LayoutParams(-1,-2));
        View top=new View(a);stack.addView(top,new LinearLayout.LayoutParams(1,dp(a,34),1));
        LinearLayout card=column(a);card.setGravity(Gravity.CENTER_HORIZONTAL);card.setPadding(dp(a,24),dp(a,28),dp(a,24),dp(a,24));card.setBackground(surface(a,34,false));card.setElevation(dp(a,5));
        int max=dp(a,440),width=a.getResources().getDisplayMetrics().widthPixels-dp(a,44);stack.addView(card,new LinearLayout.LayoutParams(Math.min(max,width),-2));
        FrameLayout orb=new FrameLayout(a);orb.setBackground(surface(a,32,false));orb.addView(icon(a,online?"reload":"wifi-off",GREEN),new FrameLayout.LayoutParams(dp(a,30),dp(a,30),Gravity.CENTER));card.addView(orb,new LinearLayout.LayoutParams(dp(a,64),dp(a,64)));
        gap(card,22);TextView status=label(a,online?"CONNECTION INTERRUPTED":"OFFLINE",10,GREEN,true);status.setLetterSpacing(.17f);card.addView(status);
        gap(card,12);TextView heading=label(a,online?title:"You’re offline",30,WHITE,true);heading.setGravity(Gravity.CENTER);heading.setLineSpacing(dp(a,3),1);card.addView(heading,new LinearLayout.LayoutParams(-1,-2));
        gap(card,12);TextView copy=label(a,online?detail:"Connect to Wi-Fi or mobile data.\nYou can still open your downloads.",14,MUTED,false);copy.setGravity(Gravity.CENTER);copy.setLineSpacing(dp(a,5),1);card.addView(copy,new LinearLayout.LayoutParams(-1,-2));
        gap(card,25);card.addView(action(a,"reload","Try again",true,retry),new LinearLayout.LayoutParams(-1,-2));
        gap(card,10);card.addView(action(a,"download","My downloads",false,downloads),new LinearLayout.LayoutParams(-1,-2));
        gap(stack,18);LinearLayout shortcuts=row(a);View connection=action(a,"wifi","Network",false,network),settings=action(a,"sliders","App tools",false,tools);
        shortcuts.addView(connection,new LinearLayout.LayoutParams(0,-2,1));LinearLayout.LayoutParams second=new LinearLayout.LayoutParams(0,-2,1);second.leftMargin=dp(a,10);shortcuts.addView(settings,second);stack.addView(shortcuts,new LinearLayout.LayoutParams(Math.min(max,width),-2));
        View bottom=new View(a);stack.addView(bottom,new LinearLayout.LayoutParams(1,dp(a,32),1));
        TextView creator=label(a,"App created by EMFLO",12,0xFFC5CEC8,true);creator.setGravity(Gravity.CENTER);stack.addView(creator);
        gap(stack,7);TextView note=label(a,"Not affiliated with CineJoy",11,MUTED,false);note.setGravity(Gravity.CENTER);stack.addView(note);
        TextView legal=label(a,"Copyright & media disclaimer  ›",11,0xFF9AAEA0,false);legal.setGravity(Gravity.CENTER);legal.setPadding(dp(a,16),dp(a,14),dp(a,16),dp(a,14));legal.setMinimumHeight(dp(a,44));legal.setOnClickListener(v->about.run());legal.setFocusable(true);stack.addView(legal);return screen;
    }
    static Dialog sheet(Activity a,String title,String subtitle){
        Dialog d=new Dialog(a,R.style.Theme_CineJoy_GlassDialog);d.requestWindowFeature(Window.FEATURE_NO_TITLE);
        LimitedScroll scroll=new LimitedScroll(a);scroll.setVerticalScrollBarEnabled(false);scroll.setFillViewport(false);
        LinearLayout content=column(a);content.setPadding(dp(a,20),dp(a,12),dp(a,20),dp(a,20));scroll.addView(content,new ScrollView.LayoutParams(-1,-2));
        View handle=new View(a);GradientDrawable pill=new GradientDrawable();pill.setColor(0x55FFFFFF);pill.setCornerRadius(dp(a,3));handle.setBackground(pill);LinearLayout.LayoutParams hp=new LinearLayout.LayoutParams(dp(a,34),dp(a,4));hp.gravity=Gravity.CENTER_HORIZONTAL;hp.bottomMargin=dp(a,21);content.addView(handle,hp);
        LinearLayout heading=row(a);LinearLayout words=column(a);words.addView(label(a,title,22,WHITE,true));if(subtitle!=null){gap(words,6);words.addView(label(a,subtitle,12,MUTED,false));}heading.addView(words,new LinearLayout.LayoutParams(0,-2,1));heading.addView(iconButton(a,"close","Close",d::dismiss),new LinearLayout.LayoutParams(dp(a,44),dp(a,44)));content.addView(heading);gap(content,22);
        d.setContentView(scroll);d.setCanceledOnTouchOutside(true);d.setOnShowListener(ignored->{
            Window w=d.getWindow();if(w==null)return;
            int width=Math.min(a.getResources().getDisplayMetrics().widthPixels-dp(a,20),dp(a,480));
            w.setBackgroundDrawable(surface(a,24,false));w.setLayout(width,-2);w.setGravity(Gravity.BOTTOM|Gravity.CENTER_HORIZONTAL);
            WindowManager.LayoutParams p=w.getAttributes();p.dimAmount=.6f;p.y=dp(a,10);w.setAttributes(p);w.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);

        });
        d.getWindow().getDecorView().setTag(content);return d;
    }
    static LinearLayout content(Dialog dialog){return (LinearLayout)dialog.getWindow().getDecorView().getTag();}
    static Dialog message(Activity a,String title,String subtitle,String text,String positive,Runnable run){
        Dialog dialog=sheet(a,title,subtitle);LinearLayout c=content(dialog);TextView body=label(a,text,14,MUTED,false);body.setLineSpacing(dp(a,6),1);body.setTextIsSelectable(true);c.addView(body,new LinearLayout.LayoutParams(-1,-2));gap(c,22);c.addView(action(a,run==null?"check":"copy",positive,true,()->{dialog.dismiss();if(run!=null)run.run();}),new LinearLayout.LayoutParams(-1,-2));return dialog;
    }
    private static View setting(Context c,String symbol,String title,String value,Runnable action){
        LinearLayout row=row(c);row.setPadding(dp(c,15),dp(c,17),dp(c,14),dp(c,17));row.setMinimumHeight(dp(c,60));
        row.addView(icon(c,symbol,GREEN),new LinearLayout.LayoutParams(dp(c,21),dp(c,21)));
        LinearLayout words=column(c);words.addView(label(c,title,14,WHITE,true));if(value!=null){gap(words,5);words.addView(label(c,value,11,MUTED,false));}LinearLayout.LayoutParams wp=new LinearLayout.LayoutParams(0,-2,1);wp.leftMargin=dp(c,13);row.addView(words,wp);row.addView(icon(c,"chevron",0xFF8C9B92),new LinearLayout.LayoutParams(dp(c,17),dp(c,17)));
        row.setContentDescription(title+(value==null?"":", "+value));row.setOnClickListener(v->action.run());row.setFocusable(true);row.setBackground(new RippleDrawable(ColorStateList.valueOf(0x18FFFFFF),null,null));return row;
    }
    private static void divider(LinearLayout parent){View v=new View(parent.getContext());v.setBackgroundColor(0x12FFFFFF);LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(-1,dp(parent.getContext(),1));p.leftMargin=dp(parent.getContext(),48);p.rightMargin=dp(parent.getContext(),16);parent.addView(v,p);}
    private static final class LimitedScroll extends ScrollView{
        LimitedScroll(Context c){super(c);}
        @Override protected void onMeasure(int width,int height){int available=Math.round(getResources().getDisplayMetrics().heightPixels*.84f);super.onMeasure(width,MeasureSpec.makeMeasureSpec(Math.min(available,MeasureSpec.getSize(height)>0?MeasureSpec.getSize(height):available),MeasureSpec.AT_MOST));}
    }
    static void styleToggle(Switch toggle){
        toggle.setTextSize(15);toggle.setTextColor(WHITE);toggle.setTypeface(Typeface.create("sans-serif",Typeface.NORMAL));
        toggle.setThumbTintList(ColorStateList.valueOf(Color.WHITE));
        toggle.setTrackTintList(new ColorStateList(new int[][]{new int[]{android.R.attr.state_checked},new int[]{}},new int[]{0xFF3F8A1D,0xFF454545}));
        toggle.setMinimumHeight(dp(toggle.getContext(),48));
    }
    static void styleChoice(CompoundButton choice){
        choice.setTextSize(15);choice.setTextColor(WHITE);
        choice.setButtonTintList(new ColorStateList(new int[][]{new int[]{android.R.attr.state_checked},new int[]{}},new int[]{WHITE,0xFF858585}));
        choice.setMinimumHeight(dp(choice.getContext(),48));
    }
    /** Consistent 24-unit stroke icons: no emoji/font-dependent symbols. */
    private static final class LineIcon extends View{
        private final String name;private final Paint p=new Paint(Paint.ANTI_ALIAS_FLAG);
        LineIcon(Context c,String name,int color){super(c);this.name=name;p.setColor(color);p.setStyle(Paint.Style.STROKE);p.setStrokeWidth(1.65f);p.setStrokeCap(Paint.Cap.ROUND);p.setStrokeJoin(Paint.Join.ROUND);setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);}
        private void line(Canvas c,float a,float b,float x,float y){c.drawLine(a,b,x,y,p);}
        private void path(Canvas c,float...points){Path s=new Path();s.moveTo(points[0],points[1]);for(int i=2;i<points.length;i+=2)s.lineTo(points[i],points[i+1]);c.drawPath(s,p);}
        private void drawSkip(Canvas canvas, boolean forward) {
            int saved = canvas.save();
            if (forward) canvas.scale(-1, 1, 12, 12);
            canvas.drawArc(3.5f, 3.5f, 20.5f, 20.5f, 216, 303, false, p);
            path(canvas, 4.7f, 3.4f, 5.13f, 7, 8.75f, 6.3f);
            canvas.restoreToCount(saved);
            p.setStyle(Paint.Style.FILL);
            p.setTypeface(Typeface.DEFAULT_BOLD);
            p.setTextAlign(Paint.Align.CENTER);
            p.setTextSize(8);
            canvas.drawText("10", 12, 12 - (p.ascent() + p.descent()) / 2, p);
            p.setStyle(Paint.Style.STROKE);
        }
        @Override protected void onDraw(Canvas c){super.onDraw(c);int save=c.save();c.scale(getWidth()/24f,getHeight()/24f);
            switch(name){
                case "download":line(c,12,3,12,15);path(c,7,10,12,15,17,10);path(c,4,15,4,20,20,20,20,15);break;
                case "reload":c.drawArc(4,4,20,20,40,295,false,p);path(c,20,3,20,8,15,8);break;
                case "wifi":case "wifi-off":c.drawArc(2,5,22,23,225,90,false,p);c.drawArc(6,10,18,22,225,90,false,p);c.drawCircle(12,19,1,p);if(name.equals("wifi-off"))line(c,3,3,21,21);break;
                case "pip":c.drawRoundRect(2,4,22,20,2,2,p);c.drawRoundRect(12,11,19,17,1,1,p);break;
                case "home":path(c,3,10,12,3,21,10);path(c,5,9,5,21,10,21,10,14,14,14,14,21,19,21,19,9);break;
                case "close":line(c,6,6,18,18);line(c,18,6,6,18);break;
                case "minimise":line(c,6,12,18,12);break;
                case "move":c.drawCircle(8,5,0.7f,p);c.drawCircle(16,5,0.7f,p);c.drawCircle(8,12,0.7f,p);c.drawCircle(16,12,0.7f,p);c.drawCircle(8,19,0.7f,p);c.drawCircle(16,19,0.7f,p);break;
                case "hide":c.drawOval(3,7,21,17,p);c.drawCircle(12,12,3,p);line(c,3,3,21,21);break;
                case "more":c.drawCircle(5,12,1,p);c.drawCircle(12,12,1,p);c.drawCircle(19,12,1,p);break;
                case "chevron":path(c,9,6,15,12,9,18);break;
                case "back":path(c,14,5,7,12,14,19);line(c,7,12,21,12);break;
                case "trash":path(c,5,6,19,6);path(c,8,6,9,3,15,3,16,6);path(c,6,6,7,21,17,21,18,6);line(c,10,10,10,17);line(c,14,10,14,17);break;
                case "list":line(c,8,5,21,5);line(c,8,12,21,12);line(c,8,19,21,19);for(int y=5;y<=19;y+=7)c.drawCircle(3,y,.65f,p);break;
                case "grid":for(int x=3;x<=14;x+=11)for(int y=3;y<=14;y+=11)c.drawRoundRect(x,y,x+7,y+7,1,1,p);break;
                case "pause":line(c,9,5,9,19);line(c,15,5,15,19);break;
                case "play":path(c,8,4,20,12,8,20,8,4);break;
                case "play-solid":p.setStyle(Paint.Style.FILL);path(c,7,3,21,12,7,21,7,3);p.setStyle(Paint.Style.STROKE);break;
                case "pause-solid":p.setStyle(Paint.Style.FILL);c.drawRoundRect(6,3,10,21,1,1,p);c.drawRoundRect(14,3,18,21,1,1,p);p.setStyle(Paint.Style.STROKE);break;
                case "skip-back":drawSkip(c,false);break;
                case "skip-forward":drawSkip(c,true);break;
                case "video-fit":
                    c.drawRoundRect(3,5,21,19,2,2,p);
                    path(c,6.5f,12,6.5f,8.5f,10,8.5f);
                    path(c,14,15.5f,17.5f,15.5f,17.5f,12);
                    break;
                case "fullscreen":path(c,3,9,3,3,9,3);path(c,15,3,21,3,21,9);path(c,3,15,3,21,9,21);path(c,15,21,21,21,21,15);break;
                case "fullscreen-exit":path(c,3,8,8,8,8,3);path(c,16,3,16,8,21,8);path(c,8,21,8,16,3,16);path(c,16,21,16,16,21,16);break;
                case "brightness":c.drawCircle(12,12,4,p);for(int ray=0;ray<8;ray++){line(c,12,2,12,5);c.rotate(45,12,12);}break;
                case "lock":case "unlock":
                    c.drawRoundRect(5,10,19,21,2,2,p);line(c,12,14,12,17);
                    if(name.equals("lock")){c.drawArc(8,3,16,11,180,180,false,p);line(c,8,7,8,10);line(c,16,7,16,10);}
                    else{c.drawArc(8,3,16,11,180,180,false,p);line(c,8,7,8,10);}
                    break;
                case "subtitles":c.drawRoundRect(3,5,21,19,2,2,p);line(c,6,10,10,10);line(c,13,10,18,10);line(c,6,14,13,14);line(c,16,14,18,14);break;
                case "menu":line(c,4,6,20,6);line(c,4,12,20,12);line(c,4,18,20,18);break;
                case "info":c.drawCircle(12,12,9,p);line(c,12,11,12,17);c.drawCircle(12,7,0.4f,p);break;
                case "activity":path(c,2,12,7,12,10,5,14,19,17,12,22,12);break;
                case "layers":path(c,3,8,12,3,21,8,12,13,3,8);path(c,3,12,12,17,21,12);path(c,3,16,12,21,21,16);break;
                case "shield":path(c,12,2,21,6,20,14,17,19,12,22,7,19,4,14,3,6,12,2);path(c,8,12,11,15,16,9);break;
                case "external":path(c,13,3,21,3,21,11);line(c,21,3,10,14);path(c,10,4,4,4,4,20,20,20,20,14);break;
                case "share":line(c,12,15,12,3);path(c,7,8,12,3,17,8);path(c,5,12,5,21,19,21,19,12);break;
                case "power":line(c,12,2,12,12);c.drawArc(3,3,21,21,-45,270,false,p);break;
                case "copy":c.drawRoundRect(8,8,21,21,2,2,p);path(c,16,5,16,3,3,3,3,16,5,16);break;
                case "check":path(c,4,12,9,17,20,6);break;
                default:line(c,4,6,20,6);line(c,4,12,20,12);line(c,4,18,20,18);c.drawCircle(8,6,2,p);c.drawCircle(16,12,2,p);c.drawCircle(9,18,2,p);
            }c.restoreToCount(save);
        }
    }
}
