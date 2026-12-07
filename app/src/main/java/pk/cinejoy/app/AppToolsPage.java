package pk.cinejoy.app;

import android.animation.ValueAnimator;
import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Rect;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.os.Build;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.animation.AnimationUtils;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;

import java.util.Objects;
import java.util.function.Consumer;
import java.util.function.Supplier;

/** Native tools over the current page. */
final class AppToolsPage extends LinearLayout {
    enum Action {
        DNS, RELOAD, HOME, CONNECTION_DETAILS, CREDITS, PLAYER_COOKIES, SHARE, CLOSE,
        DEBUG_LOGS, WEBSITE_ASSETS, RELEASE_NOTES, OPENING_LINKS, APP_UPDATES
    }

    static final class State {
        final boolean cookies;
        final boolean debug;
        final String dns;

        State(boolean cookies, boolean debug, String dns) {
            this.cookies = cookies;
            this.debug = debug;
            this.dns = dns;
        }
    }

    private static final String[] TABS = {"General", "Connection", "About"};
    private static final String[] TAB_ICONS = {"sliders", "wifi", "info"};

    private final Consumer<Action> command;
    private final Supplier<State> state;
    private final Typeface inter;
    private final LinearLayout content;
    private final LinearLayout tabs;
    private final LinearLayout[] sections = new LinearLayout[TABS.length];
    private final HorizontalScrollView dock;
    private final GradientDrawable dockSurface;
    private final View dockSpace;
    private final ScrollView scroll;
    private TextView dnsStatus;
    private TextView logStatus;
    private Switch cookies;
    private ValueAnimator scrollAnimation;
    private int selected = -1;
    private State rendered;

    AppToolsPage(Context context, Supplier<State> state, Consumer<Action> command, Runnable close) {
        super(context);
        this.state = state;
        this.command = command;
        inter = getResources().getFont(R.font.inter);
        setOrientation(VERTICAL);
        setBackground(GlassBackdrop.pageTint(context, false));
        setClickable(true);
        SiteTheme theme = SiteTheme.of(context);
        if (Build.VERSION.SDK_INT >= 28) setAccessibilityPaneTitle("App tools");

        LinearLayout header = GlassUi.row(context);
        header.setPaddingRelative(dp(8), dp(4), dp(18), dp(3));
        View back = GlassUi.iconButton(context, "back", "Back to CineJoy", close);
        back.setBackground(ripple(Color.TRANSPARENT, 14));
        header.addView(back, new LayoutParams(dp(48), dp(48)));
        header.addView(new View(context), new LayoutParams(0, 1, 1));
        ImageView logo = new ImageView(context);
        logo.setImageResource(R.drawable.site_icon);
        logo.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        header.addView(logo, new LayoutParams(dp(28), dp(28)));
        addView(header, new LayoutParams(-1, -2));

        SwipeArea swipeArea = new SwipeArea(context);
        dock = new HorizontalScrollView(context);
        dock.setFillViewport(true);
        dock.setHorizontalScrollBarEnabled(false);
        dock.setOverScrollMode(OVER_SCROLL_NEVER);
        dock.setElevation(dp(4));
        dockSurface = rounded(theme.surface(0xDC141617), 16);
        dockSurface.setStroke(dp(1), theme.border(0x25FFFFFF));
        dockSurface.setAlpha(0);
        dock.setBackground(dockSurface);
        tabs = GlassUi.row(context);
        tabs.setPaddingRelative(dp(9), 0, dp(9), 0);
        dock.addView(tabs, new HorizontalScrollView.LayoutParams(-2, -2));
        FrameLayout.LayoutParams dockSize = new FrameLayout.LayoutParams(-1, -2, Gravity.TOP);
        dockSize.setMarginStart(dp(18));
        dockSize.setMarginEnd(dp(18));
        swipeArea.addView(dock, dockSize);

        for (int i = 0; i < TABS.length; i++) {
            final int index = i;
            FrameLayout tab = new FrameLayout(context);
            tab.setMinimumHeight(dp(48));
            LinearLayout tabLabel = GlassUi.row(context);
            tabLabel.setGravity(Gravity.CENTER);
            tabLabel.setPaddingRelative(dp(6), dp(9), dp(6), dp(9));
            tabLabel.addView(GlassUi.icon(context, TAB_ICONS[i], GlassUi.WHITE), new LayoutParams(dp(15), dp(15)));
            TextView caption = label(TABS[i], 14, GlassUi.MUTED, 500);
            caption.setSingleLine(true);
            LayoutParams captionSize = new LayoutParams(-2, -2);
            captionSize.setMarginStart(dp(6));
            tabLabel.addView(caption, captionSize);
            tabLabel.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
            tab.addView(tabLabel, new FrameLayout.LayoutParams(-1, -2, Gravity.CENTER));
            View indicator = new View(context);
            indicator.setBackground(rounded(theme.highlight(GlassUi.WHITE), 1));
            FrameLayout.LayoutParams indicatorSize = new FrameLayout.LayoutParams(-1, dp(2), Gravity.BOTTOM);
            indicatorSize.setMarginStart(dp(12));
            indicatorSize.setMarginEnd(dp(12));
            indicatorSize.bottomMargin = dp(3);
            tab.addView(indicator, indicatorSize);
            tab.setContentDescription(TABS[i]);
            tab.setForeground(ripple(Color.TRANSPARENT, 12));
            tab.setFocusable(true);
            tab.setOnClickListener(view -> select(index));
            tabs.addView(tab, new LayoutParams(-2, -2, 1));
        }

        dockSpace = new View(context);
        content = GlassUi.column(context);
        scroll = new ScrollView(context) {
            @Override protected void onMeasure(int width, int height) {
                int dockHeight = dock.getMeasuredHeight();
                if (dockSpace.getMinimumHeight() != dockHeight) dockSpace.setMinimumHeight(dockHeight);
                int viewport = Math.max(0, MeasureSpec.getSize(height) - getPaddingBottom() - dockHeight);
                LinearLayout last = sections[sections.length - 1];
                int lastSectionHeight = viewport * 2 / 3;
                if (last.getMinimumHeight() != lastSectionHeight) last.setMinimumHeight(lastSectionHeight);
                super.onMeasure(width, height);
            }
        };
        scroll.setOverScrollMode(OVER_SCROLL_NEVER);
        scroll.setVerticalScrollBarEnabled(false);
        scroll.setPaddingRelative(dp(18), 0, dp(18), dp(24));
        swipeArea.addView(scroll, new FrameLayout.LayoutParams(-1, -1));
        addView(swipeArea, new LayoutParams(-1, 0, 1));
        scroll.addView(content, new ScrollView.LayoutParams(-1, -2));

        TextView title = label("App tools", 29, GlassUi.WHITE, 650);
        if (Build.VERSION.SDK_INT >= 28) title.setAccessibilityHeading(true);
        title.setPaddingRelative(dp(2), dp(13), dp(2), dp(14));
        content.addView(title, new LayoutParams(-1, -2));
        content.addView(dockSpace, new LayoutParams(-1, -2));
        rendered = state.get();
        showGeneral();
        showConnection();
        showAbout();
        activate(0);
        scroll.setOnScrollChangeListener((view, x, y, oldX, oldY) -> {
            positionDock();
            if (scrollAnimation == null || !scrollAnimation.isRunning()) followScroll();
        });
    }

    private int dp(float value) {
        return GlassUi.dp(getContext(), value);
    }

    private TextView label(String value, int size, int color, int weight) {
        TextView text = GlassUi.label(getContext(), value, size, color, false);
        text.setTypeface(inter);
        text.setFontVariationSettings("'wght' " + weight);
        return text;
    }

    private void positionDock() {
        int offset = Math.max(0, dockSpace.getTop() - scroll.getScrollY());
        dock.setTranslationY(offset);
        int fade = dp(20);
        dockSurface.setAlpha(Math.round(255f * Math.max(0, fade - offset) / fade));
    }

    private int sectionScrollY(int index) {
        if (index == 0) return 0;
        int y = sections[index].getTop() - dock.getHeight() - dp(10);
        int end = content.getHeight() + scroll.getPaddingBottom() - scroll.getHeight();
        return Math.max(0, Math.min(y, end));
    }

    void select(int index) {
        if (index < 0 || index >= sections.length) return;
        if (scrollAnimation != null) scrollAnimation.cancel();
        activate(index);
        int target = sectionScrollY(index);
        if (!scroll.isLaidOut()) return;
        scroll.fling(0);
        scroll.computeScroll();
        if (target == scroll.getScrollY()) return;
        if (!isAttachedToWindow() || !ValueAnimator.areAnimatorsEnabled()) {
            scroll.scrollTo(0, target);
            return;
        }
        scrollAnimation = ValueAnimator.ofInt(scroll.getScrollY(), target);
        scrollAnimation.setInterpolator(AnimationUtils.loadInterpolator(getContext(), android.R.interpolator.fast_out_slow_in));
        scrollAnimation.setDuration(300);
        scrollAnimation.addUpdateListener(animation -> scroll.scrollTo(0, (int) animation.getAnimatedValue()));
        scrollAnimation.start();
    }

    private void followScroll() {
        int top = scroll.getScrollY() + dp(1);
        int index = sections.length - 1;
        while (index > 0 && sectionScrollY(index) > top) index--;
        activate(index);
    }

    private void activate(int index) {
        if (index == selected) return;
        selected = index;
        for (int i = 0; i < TABS.length; i++) {
            FrameLayout tab = (FrameLayout) tabs.getChildAt(i);
            LinearLayout tabLabel = (LinearLayout) tab.getChildAt(0);
            boolean active = i == selected;
            tab.setSelected(active);
            tabLabel.getChildAt(0).setAlpha(active ? 1f : .65f);
            ((TextView) tabLabel.getChildAt(1)).setTextColor(active ? GlassUi.WHITE : GlassUi.MUTED);
            tab.getChildAt(1).setVisibility(active ? VISIBLE : INVISIBLE);
            if (active && tab.isLaidOut()) {
                tab.requestRectangleOnScreen(new Rect(0, 0, tab.getWidth(), tab.getHeight()));
            }
        }
    }

    int selectedTab() {
        return selected;
    }

    void refresh() {
        State current = state.get();
        if (rendered.cookies == current.cookies && rendered.debug == current.debug
                && Objects.equals(rendered.dns, current.dns)) return;
        State previous = rendered;
        rendered = current;
        if (!Objects.equals(previous.dns, current.dns)) dnsStatus.setText(current.dns);
        if (previous.debug != current.debug) logStatus.setText(current.debug ? "Recording on" : "Recording off");
        cookies.setChecked(current.cookies);
    }

    @Override protected void onDetachedFromWindow() {
        if (scrollAnimation != null) scrollAnimation.cancel();
        super.onDetachedFromWindow();
    }

    private void showGeneral() {
        LinearLayout page = card(group(0), TABS[0]);
        addAction(page, "home", "Home", null, Action.HOME);
        addAction(page, "reload", "Reload page", null, Action.RELOAD);
        addAction(page, "share", "Share page", null, Action.SHARE);
        addAction(page, "package-update", "App updates", "Check for a new CineJoy APK",
                Action.APP_UPDATES);
    }

    private void showConnection() {
        LinearLayout group = group(1);
        LinearLayout network = card(group, TABS[1]);
        dnsStatus = addAction(network, "wifi", "DNS & connection", rendered.dns, Action.DNS);
        addAction(network, "link", "Opening links", "Browser sign-in and supported links", Action.OPENING_LINKS);
        LinearLayout cookieRow = row(network, "cookie", "Allow player cookies",
                detail("Required by some external players"));
        cookies = new Switch(getContext());
        GlassUi.styleToggle(cookies);
        cookies.setContentDescription("Allow player cookies");
        cookies.setMinimumWidth(dp(48));
        cookies.setMinimumHeight(dp(48));
        cookies.setChecked(rendered.cookies);
        cookies.setOnCheckedChangeListener((view, enabled) -> {
            if (enabled != rendered.cookies) command.accept(Action.PLAYER_COOKIES);
        });
        cookieRow.addView(cookies, new LayoutParams(-2, -2));
        cookieRow.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        cookieRow.setOnClickListener(view -> cookies.toggle());

        LinearLayout diagnostics = card(group, "Diagnostics");
        addAction(diagnostics, "activity", "Connection details", "Network, WebView and script status",
                Action.CONNECTION_DETAILS);
        logStatus = addAction(diagnostics, "document", "Debug logs", rendered.debug ? "Recording on" : "Recording off",
                Action.DEBUG_LOGS);
        addAction(diagnostics, "layers", "Website assets", "Check, apply or restore updates",
                Action.WEBSITE_ASSETS);
    }

    private void showAbout() {
        LinearLayout actions = card(group(2), TABS[2]);
        TextView credit = detail("CineJoy " + BuildConfig.VERSION_NAME + "\n" + GlassUi.ATTRIBUTION);
        credit.setPaddingRelative(0, 0, 0, dp(10));
        actions.addView(credit, new LayoutParams(-1, -2));
        addAction(actions, "sparkle", "What’s new", null, Action.RELEASE_NOTES);
        addAction(actions, "shield", "Credits & disclaimer", "Licenses and third-party notices", Action.CREDITS);
        addAction(actions, "power", "Close app", null, Action.CLOSE);
    }

    private LinearLayout group(int index) {
        LinearLayout group = GlassUi.column(getContext());
        sections[index] = group;
        LayoutParams space = new LayoutParams(-1, -2);
        space.topMargin = dp(index == 0 ? 10 : 16);
        content.addView(group, space);
        return group;
    }

    private LinearLayout card(LinearLayout group, String title) {
        LinearLayout card = GlassUi.column(getContext());
        card.setPaddingRelative(dp(18), dp(17), dp(18), dp(6));
        card.setBackground(GlassBackdrop.card(getContext(), 18));
        LayoutParams spacing = new LayoutParams(-1, -2);
        if (group.getChildCount() > 0) spacing.topMargin = dp(16);
        group.addView(card, spacing);
        TextView heading = label(title, 18, GlassUi.WHITE, 600);
        if (Build.VERSION.SDK_INT >= 28) heading.setAccessibilityHeading(true);
        heading.setPaddingRelative(0, 0, 0, dp(8));
        card.addView(heading, new LayoutParams(-1, -2));
        return card;
    }

    private TextView addAction(LinearLayout card, String glyph, String title, String summary, Action action) {
        TextView detail = summary == null ? null : detail(summary);
        LinearLayout item = row(card, glyph, title, detail);
        item.addView(GlassUi.icon(getContext(), "chevron", GlassUi.MUTED),
                new LayoutParams(dp(14), dp(14)));
        item.setFocusable(true);
        item.setOnClickListener(view -> command.accept(action));
        return detail;
    }

    private TextView detail(String text) {
        TextView view = label(text, 13, GlassUi.MUTED, 400);
        view.setLineSpacing(dp(2), 1);
        return view;
    }

    private LinearLayout row(LinearLayout card, String glyph, String title, TextView detail) {
        Context context = getContext();
        if (card.getChildCount() > 0 && card.getChildAt(card.getChildCount() - 1) instanceof LinearLayout) {
            View divider = new View(context);
            divider.setBackgroundColor(0x16FFFFFF);
            LayoutParams rule = new LayoutParams(-1, dp(1));
            card.addView(divider, rule);
        }
        LinearLayout item = GlassUi.row(context);
        item.setMinimumHeight(dp(50));
        item.setPaddingRelative(0, dp(11), 0, dp(11));
        item.setBackground(ripple(Color.TRANSPARENT, 10));
        item.addView(GlassUi.icon(context, glyph, GlassUi.MUTED), new LayoutParams(dp(18), dp(18)));

        LinearLayout words = GlassUi.column(context);
        words.addView(label(title, 15, GlassUi.WHITE, 500));
        if (detail != null) {
            GlassUi.gap(words, 3);
            words.addView(detail);
        }
        LayoutParams wordsSize = new LayoutParams(0, -2, 1);
        wordsSize.setMarginStart(dp(12));
        wordsSize.setMarginEnd(dp(8));
        item.addView(words, wordsSize);
        card.addView(item, new LayoutParams(-1, -2));
        return item;
    }

    private GradientDrawable rounded(int color, int radius) {
        GradientDrawable fill = new GradientDrawable();
        fill.setColor(color);
        fill.setCornerRadius(dp(radius));
        return fill;
    }

    private RippleDrawable ripple(int color, int radius) {
        return new RippleDrawable(ColorStateList.valueOf(0x28FFFFFF),
                rounded(color, radius), rounded(Color.WHITE, radius));
    }

    private final class SwipeArea extends FrameLayout {
        private final int slop;
        private float startX;
        private float startY;
        private boolean tracking;

        SwipeArea(Context context) {
            super(context);
            slop = ViewConfiguration.get(context).getScaledTouchSlop();
        }

        @Override protected void onLayout(boolean changed, int left, int top, int right, int bottom) {
            super.onLayout(changed, left, top, right, bottom);
            positionDock();
        }

        @Override protected boolean drawChild(Canvas canvas, View child, long drawingTime) {
            if (child != scroll || dock.getTranslationY() != 0f) return super.drawChild(canvas, child, drawingTime);
            // Clip in viewport coordinates so scrolling rows cannot show through the docked glass.
            int saved = canvas.save();
            canvas.clipRect(0, dock.getHeight(), getWidth(), getHeight());
            boolean animating = super.drawChild(canvas, child, drawingTime);
            canvas.restoreToCount(saved);
            return animating;
        }

        @Override public boolean dispatchTouchEvent(MotionEvent event) {
            if (event.getActionMasked() == MotionEvent.ACTION_DOWN
                    && scrollAnimation != null && scrollAnimation.isRunning()) {
                scrollAnimation.cancel();
                followScroll();
            }
            return super.dispatchTouchEvent(event);
        }

        @Override public boolean onInterceptTouchEvent(MotionEvent event) {
            switch (event.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    startX = event.getX();
                    startY = event.getY();
                    tracking = startY < dock.getY() || startY >= dock.getY() + dock.getHeight();
                    break;
                case MotionEvent.ACTION_MOVE:
                    if (!tracking) break;
                    float horizontal = Math.abs(event.getX() - startX);
                    float vertical = Math.abs(event.getY() - startY);
                    if (vertical > slop && vertical >= horizontal) tracking = false;
                    return horizontal > slop && horizontal > vertical * 1.4f;
                case MotionEvent.ACTION_POINTER_DOWN:
                case MotionEvent.ACTION_CANCEL:
                case MotionEvent.ACTION_UP:
                    tracking = false;
                    break;
            }
            return false;
        }

        @Override public boolean onTouchEvent(MotionEvent event) {
            switch (event.getActionMasked()) {
                case MotionEvent.ACTION_UP:
                    if (tracking) {
                        float dx = event.getX() - startX;
                        float dy = event.getY() - startY;
                        if (Math.abs(dx) >= dp(48) && Math.abs(dx) > Math.abs(dy) * 1.4f) {
                            int direction = dx < 0 ? 1 : -1;
                            if (getLayoutDirection() == LAYOUT_DIRECTION_RTL) direction = -direction;
                            select(selected + direction);
                        } else if (Math.abs(dx) <= slop && Math.abs(dy) <= slop) {
                            performClick();
                        }
                    }
                    tracking = false;
                    break;
                case MotionEvent.ACTION_POINTER_DOWN:
                case MotionEvent.ACTION_CANCEL:
                    tracking = false;
                    break;
            }
            return true;
        }

        @Override public boolean performClick() {
            return super.performClick();
        }
    }
}
