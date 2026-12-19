package pk.cinejoy.app;

import android.app.Activity;
import android.app.Dialog;
import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.*;
import android.graphics.drawable.ColorDrawable;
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
    static Drawable surface(Context context, int radius, boolean primary) {
        SiteTheme theme = SiteTheme.of(context);
        GradientDrawable background = new GradientDrawable();
        background.setColor(primary ? theme.primary() : theme.surface(CARD));
        background.setCornerRadius(dp(context, radius));
        background.setStroke(dp(context, 1), primary ? theme.primary() : theme.border(BORDER));
        return background;
    }
    static Drawable backdrop(){return new android.graphics.drawable.ColorDrawable(PAGE);}
    static Drawable backdrop(Context context) {
        return new ColorDrawable(SiteTheme.of(context).surface(PAGE));
    }
    static void tappable(View v,int radius,boolean accent){
        tappable(v, radius, surface(v.getContext(), radius, accent));
    }
    static void tappable(View v, int radius, Drawable background) {
        Context c=v.getContext();GradientDrawable mask=new GradientDrawable();mask.setColor(Color.WHITE);mask.setCornerRadius(dp(c,radius));
        v.setBackground(new RippleDrawable(ColorStateList.valueOf(0x28FFFFFF),background,mask));
        v.setClickable(true);v.setFocusable(true);
    }
    static View icon(Context c,String name,int color){return new LineIcon(c,name,color);}
    static View iconButton(Context c,String icon,String description,Runnable action){
        FrameLayout b=new FrameLayout(c);tappable(b,10,false);View glyph=icon(c,icon,WHITE);
        FrameLayout.LayoutParams p=new FrameLayout.LayoutParams(dp(c,18),dp(c,18),Gravity.CENTER);b.addView(glyph,p);
        b.setContentDescription(description);b.setOnClickListener(v->action.run());return b;
    }
    static View action(Context c,String glyph,String title,boolean primary,Runnable action){
        LinearLayout b=row(c);b.setGravity(Gravity.CENTER);b.setPadding(dp(c,12),dp(c,9),dp(c,12),dp(c,9));b.setMinimumHeight(dp(c,48));tappable(b,10,primary);
        int color=primary?SiteTheme.of(c).primaryInk():WHITE;View i=icon(c,glyph,color);b.addView(i,new LinearLayout.LayoutParams(dp(c,17),dp(c,17)));
        TextView t=label(c,title,14,color,true);LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-2,-2);lp.setMarginStart(dp(c,8));b.addView(t,lp);
        b.setContentDescription(title);b.setOnClickListener(v->action.run());return b;
    }
    static View pillAction(Context c,String glyph,String title,boolean primary,Runnable action){
        View button=action(c,glyph,title,primary,action);
        tappable(button,14,primary);
        return button;
    }
    static View menuItem(Context context, String glyph, String title, boolean selected, Runnable action) {
        LinearLayout item = row(context);
        item.setPaddingRelative(dp(context, 8), dp(context, 8), dp(context, 8), dp(context, 8));
        item.setMinimumHeight(dp(context, 48));
        item.setSelected(selected);
        item.setFocusable(true);
        item.setContentDescription(title);
        int accent = SiteTheme.of(context).highlight(GREEN);
        int tint = selected ? accent : MUTED;
        item.addView(icon(context, glyph, tint), new LinearLayout.LayoutParams(dp(context, 17), dp(context, 17)));
        TextView text = label(context, title, 14, WHITE, selected);
        LinearLayout.LayoutParams titleSize = new LinearLayout.LayoutParams(0, -2, 1);
        titleSize.setMarginStart(dp(context, 10));
        titleSize.setMarginEnd(dp(context, 8));
        item.addView(text, titleSize);
        if (selected) {
            item.addView(icon(context, "check", accent), new LinearLayout.LayoutParams(dp(context, 16), dp(context, 16)));
        }
        GradientDrawable background = new GradientDrawable();
        background.setColor(selected ? (0x20000000 | (accent & 0x00FFFFFF)) : Color.TRANSPARENT);
        background.setCornerRadius(dp(context, 8));
        GradientDrawable mask = new GradientDrawable();
        mask.setColor(Color.WHITE);
        mask.setCornerRadius(dp(context, 8));
        item.setBackground(new RippleDrawable(ColorStateList.valueOf(0x26FFFFFF), background, mask));
        item.setOnClickListener(view -> action.run());
        return item;
    }
    static Dialog fullPage(Context activity, View content) {
        return fullPage(activity, content, false);
    }

    static Dialog translucentPage(Context activity, View content) {
        return fullPage(activity, content, true);
    }

    private static Dialog fullPage(Context activity, View content, boolean translucent) {
        Dialog dialog = new Dialog(activity, R.style.Theme_CineJoy_GlassDialog);
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);
        dialog.setContentView(content);
        Window window = dialog.getWindow();
        if (translucent) GlassBackdrop.page(window);
        else window.setBackgroundDrawable(backdrop(activity));
        window.clearFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
        window.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT);
        window.setWindowAnimations(R.style.CineJoyPageMotion);
        return dialog;
    }
    static Dialog dropdown(Context activity, View anchor, View content, int maxWidthDp) {
        Dialog dialog = new Dialog(activity, R.style.Theme_CineJoy_GlassDialog);
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);
        dialog.setCanceledOnTouchOutside(true);
        ScrollView scroll = new ScrollView(activity);
        scroll.addView(content, new ScrollView.LayoutParams(-1, -2));
        dialog.setContentView(scroll);

        Rect frame = new Rect();
        anchor.getWindowVisibleDisplayFrame(frame);
        int[] location = new int[2];
        anchor.getLocationOnScreen(location);
        Rect button = new Rect(location[0], location[1],
                location[0] + anchor.getWidth(), location[1] + anchor.getHeight());
        int margin = dp(activity, 12);
        int width = Math.max(1, Math.min(dp(activity, maxWidthDp), frame.width() - 2 * margin));
        scroll.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(frame.height(), View.MeasureSpec.AT_MOST));
        boolean rtl = anchor.getLayoutDirection() == View.LAYOUT_DIRECTION_RTL;
        Rect bounds = dropdownBounds(frame, button, width, scroll.getMeasuredHeight(), margin,
                dp(activity, 6), rtl);

        Window window = dialog.getWindow();
        WindowManager.LayoutParams params = window.getAttributes();
        params.gravity = Gravity.TOP | Gravity.START;
        params.x = rtl ? frame.right - bounds.right : bounds.left - frame.left;
        params.y = bounds.top - frame.top;
        params.width = bounds.width();
        params.height = bounds.height();
        window.setAttributes(params);
        window.clearFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
        window.setWindowAnimations(R.style.CineJoyPageMotion);
        GlassBackdrop.menu(window);
        return dialog;
    }

    static Rect dropdownBounds(Rect frame, Rect button, int width, int height, int margin, int gap,
                               boolean rtl) {
        int left = rtl ? button.left : button.right - width;
        left = Math.max(frame.left + margin, Math.min(left, frame.right - margin - width));
        int below = button.bottom + gap;
        int belowSpace = frame.bottom - margin - below;
        int aboveSpace = button.top - gap - frame.top - margin;
        boolean opensAbove = height > belowSpace && aboveSpace > belowSpace;
        int fittingHeight = Math.max(1, Math.min(height, opensAbove ? aboveSpace : belowSpace));
        int top = opensAbove ? button.top - gap - fittingHeight : below;
        return new Rect(left, top, left + width, top + fittingHeight);
    }

    static LinearLayout pageHeader(Context c,String title,String icon,Runnable close){
        return pageHeader(c,title,icon,close,null);
    }
    static LinearLayout pageHeader(Context context, String title, String symbol, Runnable close, View trailing) {
        LinearLayout header = row(context);
        header.setPaddingRelative(dp(context, 12), dp(context, 7), dp(context, 12), dp(context, 7));
        header.addView(iconButton(context, "back", "Back to CineJoy", close),
                new LinearLayout.LayoutParams(dp(context, 48), dp(context, 48)));
        LinearLayout.LayoutParams iconSize = new LinearLayout.LayoutParams(dp(context, 19), dp(context, 19));
        iconSize.setMarginStart(dp(context, 10));
        header.addView(icon(context, symbol, MUTED), iconSize);
        TextView heading = label(context, title, 21, WHITE, true);
        if (Build.VERSION.SDK_INT >= 28) heading.setAccessibilityHeading(true);
        LinearLayout.LayoutParams titleSize = new LinearLayout.LayoutParams(0, -2, 1);
        titleSize.setMarginStart(dp(context, 8));
        titleSize.setMarginEnd(dp(context, 8));
        header.addView(heading, titleSize);
        if (trailing != null) header.addView(trailing, new LinearLayout.LayoutParams(dp(context, 48), dp(context, 48)));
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
        LinearLayout card=column(a);card.setGravity(Gravity.CENTER_HORIZONTAL);card.setPadding(dp(a,16),dp(a,18),dp(a,16),dp(a,16));card.setBackground(surface(a,18,false));
        int max=dp(a,350),width=a.getResources().getDisplayMetrics().widthPixels-dp(a,44);stack.addView(card,new LinearLayout.LayoutParams(Math.min(max,width),-2));
        FrameLayout orb=new FrameLayout(a);orb.setBackground(surface(a,14,false));orb.addView(icon(a,online?"reload":"wifi-off",GREEN),new FrameLayout.LayoutParams(dp(a,23),dp(a,23),Gravity.CENTER));card.addView(orb,new LinearLayout.LayoutParams(dp(a,44),dp(a,44)));
        gap(card,12);TextView status=label(a,online?"CONNECTION INTERRUPTED":"OFFLINE",10,GREEN,true);status.setLetterSpacing(.17f);card.addView(status);
        gap(card,8);TextView heading=label(a,online?title:"You’re offline",23,WHITE,true);heading.setGravity(Gravity.CENTER);heading.setLineSpacing(dp(a,3),1);card.addView(heading,new LinearLayout.LayoutParams(-1,-2));
        gap(card,12);TextView copy=label(a,online?detail:"Connect to Wi-Fi or mobile data.\nYou can still open your downloads.",14,MUTED,false);copy.setGravity(Gravity.CENTER);copy.setLineSpacing(dp(a,5),1);card.addView(copy,new LinearLayout.LayoutParams(-1,-2));
        gap(card,16);card.addView(action(a,"reload","Try again",true,retry),new LinearLayout.LayoutParams(-1,-2));
        gap(card,10);card.addView(action(a,"download","My downloads",false,downloads),new LinearLayout.LayoutParams(-1,-2));
        gap(stack,18);LinearLayout shortcuts=row(a);View connection=action(a,"wifi","Network",false,network),settings=action(a,"sliders","App tools",false,tools);
        shortcuts.addView(connection,new LinearLayout.LayoutParams(0,-2,1));LinearLayout.LayoutParams second=new LinearLayout.LayoutParams(0,-2,1);second.leftMargin=dp(a,10);shortcuts.addView(settings,second);stack.addView(shortcuts,new LinearLayout.LayoutParams(Math.min(max,width),-2));
        View bottom=new View(a);stack.addView(bottom,new LinearLayout.LayoutParams(1,dp(a,32),1));
        TextView creator=label(a,"App created by EMFLO",12,0xFFC5CEC8,true);creator.setGravity(Gravity.CENTER);stack.addView(creator);
        gap(stack,7);TextView note=label(a,"Not affiliated with CineJoy",11,MUTED,false);note.setGravity(Gravity.CENTER);stack.addView(note);
        TextView legal=label(a,"Copyright & media disclaimer  ›",11,0xFF9AAEA0,false);legal.setGravity(Gravity.CENTER);legal.setPadding(dp(a,16),dp(a,14),dp(a,16),dp(a,14));legal.setMinimumHeight(dp(a,44));legal.setOnClickListener(v->about.run());legal.setFocusable(true);stack.addView(legal);return screen;
    }
    static Dialog sheet(Context activity, String title, String subtitle) {
        Dialog dialog = new Dialog(activity, R.style.Theme_CineJoy_GlassDialog);
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);
        LinearLayout panel = column(activity);
        panel.setPadding(dp(activity, 14), dp(activity, 10), dp(activity, 14), dp(activity, 20));
        View grip = new View(activity);
        GradientDrawable handle = new GradientDrawable();
        handle.setColor(0x47FFFFFF);
        handle.setCornerRadius(dp(activity, 2));
        grip.setBackground(handle);
        LinearLayout.LayoutParams gripSize = new LinearLayout.LayoutParams(dp(activity, 40), dp(activity, 4));
        gripSize.gravity = Gravity.CENTER_HORIZONTAL;
        gripSize.bottomMargin = dp(activity, 6);
        panel.addView(grip, gripSize);
        Typeface inter = activity.getResources().getFont(R.font.inter);

        LinearLayout header = row(activity);
        LinearLayout words = column(activity);
        words.setPaddingRelative(dp(activity, 6), dp(activity, 8), dp(activity, 6), dp(activity, 8));
        TextView heading = label(activity, title, 18, WHITE, true);
        heading.setTypeface(Build.VERSION.SDK_INT >= 28 ? Typeface.create(inter, 600, false)
                : Typeface.create(inter, Typeface.BOLD));
        if (Build.VERSION.SDK_INT >= 28) heading.setAccessibilityHeading(true);
        words.addView(heading);
        if (subtitle != null) {
            gap(words, 3);
            TextView detail = label(activity, subtitle, 13, MUTED, false);
            detail.setTypeface(inter);
            detail.setMaxLines(2);
            detail.setEllipsize(android.text.TextUtils.TruncateAt.END);
            words.addView(detail);
        }
        header.addView(words, new LinearLayout.LayoutParams(0, -2, 1));
        FrameLayout close = new FrameLayout(activity);
        close.addView(icon(activity, "close", MUTED),
                new FrameLayout.LayoutParams(dp(activity, 18), dp(activity, 18), Gravity.CENTER));
        close.setContentDescription("Close");
        close.setFocusable(true);
        close.setBackground(new RippleDrawable(ColorStateList.valueOf(0x26FFFFFF), null, null));
        close.setOnClickListener(view -> dialog.dismiss());
        header.addView(close, new LinearLayout.LayoutParams(dp(activity, 48), dp(activity, 48)));
        panel.addView(header, new LinearLayout.LayoutParams(-1, -2));
        gap(panel, 10);
        panel.setOnTouchListener(new View.OnTouchListener() {
            private float startY;
            @Override public boolean onTouch(View view, MotionEvent event) {
                if (event.getActionMasked() == MotionEvent.ACTION_DOWN) {
                    if (event.getY() > header.getBottom()) return false;
                    startY = event.getRawY();
                }
                if (event.getActionMasked() == MotionEvent.ACTION_UP
                        && event.getRawY() - startY > dp(activity, 64)) dialog.cancel();
                return true;
            }
        });

        // Only the options scroll, so a refresh or long track list cannot remove the title or close icon.
        LimitedScroll scroll = new LimitedScroll(activity);
        scroll.setFillViewport(false);
        LinearLayout content = column(activity);
        content.setPadding(dp(activity, 6), 0, dp(activity, 6), 0);
        scroll.addView(content, new ScrollView.LayoutParams(-1, -2));
        panel.addView(scroll, new LinearLayout.LayoutParams(-1, -2));
        dialog.setContentView(panel);
        dialog.setCanceledOnTouchOutside(true);
        // WindowManager needs the final bounds before attaching the first frame.
        Window window = dialog.getWindow();
        int available = activity.getResources().getDisplayMetrics().widthPixels;
        GlassBackdrop.sheet(window);
        WindowManager.LayoutParams params = window.getAttributes();
        params.width = Math.min(available, dp(activity, 640));
        params.height = ViewGroup.LayoutParams.WRAP_CONTENT;
        params.gravity = Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL;
        params.y = 0;
        window.setAttributes(params);
        window.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
        window.setWindowAnimations(R.style.CineJoySheetMotion);
        window.getDecorView().setTag(content);
        return dialog;
    }
    static LinearLayout content(Dialog dialog){return (LinearLayout)dialog.getWindow().getDecorView().getTag();}
    static Dialog message(Activity a,String title,String subtitle,String text,String positive,Runnable run){
        Dialog dialog=sheet(a,title,subtitle);LinearLayout c=content(dialog);TextView body=label(a,text,14,MUTED,false);body.setLineSpacing(dp(a,3),1);body.setTextIsSelectable(true);c.addView(body,new LinearLayout.LayoutParams(-1,-2));gap(c,12);c.addView(action(a,run==null?"check":"copy",positive,true,()->{dialog.dismiss();if(run!=null)run.run();}),new LinearLayout.LayoutParams(-1,-2));return dialog;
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
        @Override protected void onMeasure(int width, int height) {
            int maxBody = Math.round(getResources().getDisplayMetrics().heightPixels * .67f);
            int available = MeasureSpec.getMode(height) == MeasureSpec.UNSPECIFIED
                    ? maxBody : Math.min(maxBody, MeasureSpec.getSize(height));
            super.onMeasure(width, MeasureSpec.makeMeasureSpec(available, MeasureSpec.AT_MOST));
        }
    }
    static void styleToggle(Switch toggle){
        toggle.setTextSize(14);toggle.setTextColor(WHITE);toggle.setTypeface(Typeface.create("sans-serif",Typeface.NORMAL));
        toggle.setThumbTintList(ColorStateList.valueOf(Color.WHITE));
        int checked = SiteTheme.of(toggle.getContext()).highlight(0xFF3F8A1D);
        toggle.setTrackTintList(new ColorStateList(new int[][]{new int[]{android.R.attr.state_checked},new int[]{}},new int[]{checked,0xFF454545}));
        toggle.setMinimumHeight(dp(toggle.getContext(),48));
    }
    static void styleChoice(CompoundButton choice){
        choice.setTextSize(14);choice.setTextColor(WHITE);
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
                case "package-update":
                    c.drawRoundRect(4,10,20,22,2,2,p);path(c,4,14,8,14);path(c,16,14,20,14);
                    line(c,12,2,12,15);path(c,8,11,12,15,16,11);break;
                case "link":
                    c.save();c.rotate(-45,12,12);c.drawRoundRect(2,8,11,16,4,4,p);
                    c.drawRoundRect(13,8,22,16,4,4,p);line(c,8,12,16,12);c.restore();break;
                case "cookie":
                    c.drawCircle(12,12,9,p);c.drawCircle(9,8,.55f,p);c.drawCircle(15,10,.55f,p);
                    c.drawCircle(8,14,.55f,p);c.drawCircle(14,16,.55f,p);break;
                case "document":
                    path(c,6,3,14,3,19,8,19,21,6,21,6,3);path(c,14,3,14,8,19,8);
                    line(c,9,12,16,12);line(c,9,16,15,16);break;
                case "sparkle":
                    path(c,12,3,14.5f,9.5f,21,12,14.5f,14.5f,12,21,9.5f,14.5f,3,12,9.5f,9.5f,12,3);break;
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
                case "search":c.drawCircle(10,10,6.5f,p);line(c,15,15,21,21);break;
                case "sort":line(c,4,6,20,6);line(c,4,12,15,12);line(c,4,18,10,18);break;
                case "list":line(c,8,5,21,5);line(c,8,12,21,12);line(c,8,19,21,19);for(int y=5;y<=19;y+=7)c.drawCircle(3,y,.65f,p);break;
                case "grid":for(int x=3;x<=14;x+=11)for(int y=3;y<=14;y+=11)c.drawRoundRect(x,y,x+7,y+7,1,1,p);break;
                case "pause":line(c,9,5,9,19);line(c,15,5,15,19);break;
                case "play":path(c,8,4,20,12,8,20,8,4);break;
                case "play-solid":p.setStyle(Paint.Style.FILL);path(c,7,3,21,12,7,21,7,3);p.setStyle(Paint.Style.STROKE);break;
                case "pause-solid":p.setStyle(Paint.Style.FILL);c.drawRoundRect(6,3,10,21,1,1,p);c.drawRoundRect(14,3,18,21,1,1,p);p.setStyle(Paint.Style.STROKE);break;
                case "skip-back":drawSkip(c,false);break;
                case "skip-forward":drawSkip(c,true);break;
                case "cast":
                case "cast-on":
                    path(c,2,8,2,4,22,4,22,20,14,20);
                    c.drawArc(-7,11,11,29,270,90,false,p);
                    c.drawArc(-3,15,7,25,270,90,false,p);
                    p.setStyle(Paint.Style.FILL);
                    c.drawCircle(2.5f,19.5f,1.4f,p);
                    if ("cast-on".equals(name)) path(c,5,7,19,7,19,17,14,17,13,14,10,10,5,8);
                    p.setStyle(Paint.Style.STROKE);
                    break;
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
