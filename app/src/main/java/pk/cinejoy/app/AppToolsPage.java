package pk.cinejoy.app;

import android.animation.ValueAnimator;
import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Rect;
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
    private final LinearLayout content;
    private final LinearLayout tabs;
    private final LinearLayout[] sections = new LinearLayout[TABS.length];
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
        setOrientation(VERTICAL);
        setBackground(GlassBackdrop.pageTint(false));
        setClickable(true);
        if (Build.VERSION.SDK_INT >= 28) setAccessibilityPaneTitle("App tools");

        LinearLayout header = GlassUi.row(context);
        header.setPaddingRelative(dp(8), dp(4), dp(18), dp(3));
        View back = GlassUi.iconButton(context, "back", "Back to CineJoy", close);
        back.setBackground(ripple(Color.TRANSPARENT, 14));
        header.addView(back, new LayoutParams(dp(48), dp(48)));
        TextView title = label("App tools", 23, GlassUi.WHITE, true);
        if (Build.VERSION.SDK_INT >= 28) title.setAccessibilityHeading(true);
        LayoutParams titleSize = new LayoutParams(0, -2, 1);
        titleSize.setMarginStart(dp(6));
        header.addView(title, titleSize);
        ImageView logo = new ImageView(context);
        logo.setImageResource(R.drawable.site_icon);
        logo.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        header.addView(logo, new LayoutParams(dp(28), dp(28)));
        addView(header, new LayoutParams(-1, -2));

        HorizontalScrollView nav = new HorizontalScrollView(context);
        nav.setFillViewport(true);
        nav.setHorizontalScrollBarEnabled(false);
        nav.setOverScrollMode(OVER_SCROLL_NEVER);
        tabs = GlassUi.row(context);
        tabs.setPaddingRelative(dp(3), 0, dp(3), 0);
        nav.addView(tabs, new HorizontalScrollView.LayoutParams(-2, -2));
        LayoutParams navSize = new LayoutParams(-1, -2);
        navSize.setMarginStart(dp(12));
        navSize.setMarginEnd(dp(12));
        addView(nav, navSize);

        for (int i = 0; i < TABS.length; i++) {
            final int index = i;
            FrameLayout tab = new FrameLayout(context);
            tab.setMinimumHeight(dp(48));
            tab.setPaddingRelative(dp(2), dp(5), dp(2), dp(5));
            LinearLayout chip = GlassUi.row(context);
            chip.setGravity(Gravity.CENTER);
            chip.setPaddingRelative(dp(10), dp(6), dp(10), dp(6));
            chip.setMinimumHeight(dp(36));
            chip.addView(GlassUi.icon(context, TAB_ICONS[i], GlassUi.WHITE), new LayoutParams(dp(15), dp(15)));
            TextView caption = label(TABS[i], 13, GlassUi.MUTED, true);
            caption.setSingleLine(true);
            LayoutParams captionSize = new LayoutParams(-2, -2);
            captionSize.setMarginStart(dp(6));
            chip.addView(caption, captionSize);
            chip.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
            tab.addView(chip, new FrameLayout.LayoutParams(-1, -2, Gravity.CENTER));
            tab.setContentDescription(TABS[i]);
            tab.setForeground(ripple(Color.TRANSPARENT, 12));
            tab.setFocusable(true);
            tab.setOnClickListener(view -> select(index));
            tabs.addView(tab, new LayoutParams(-2, -2, 1));
        }

        View divider = new View(context);
        divider.setBackgroundColor(0x1AFFFFFF);
        addView(divider, new LayoutParams(-1, dp(1)));

        SwipeArea swipeArea = new SwipeArea(context);
        scroll = new ScrollView(context) {
            @Override protected void onMeasure(int width, int height) {
                // Leave room for the last section to reach the same top position as the others.
                int viewport = Math.max(0, MeasureSpec.getSize(height) - getPaddingTop() - getPaddingBottom());
                LinearLayout last = sections[sections.length - 1];
                if (last.getMinimumHeight() != viewport) last.setMinimumHeight(viewport);
                super.onMeasure(width, height);
            }
        };
        scroll.setOverScrollMode(OVER_SCROLL_NEVER);
        scroll.setPaddingRelative(dp(16), dp(12), dp(16), dp(20));
        swipeArea.addView(scroll, new FrameLayout.LayoutParams(-1, -1));
        addView(swipeArea, new LayoutParams(-1, 0, 1));
        content = GlassUi.column(context);
        scroll.addView(content, new ScrollView.LayoutParams(-1, -2));
        rendered = state.get();
        showGeneral();
        showConnection();
        showAbout();
        activate(0);
        scroll.setOnScrollChangeListener((view, x, y, oldX, oldY) -> {
            if (scrollAnimation == null || !scrollAnimation.isRunning()) followScroll();
        });
    }

    private int dp(float value) {
        return GlassUi.dp(getContext(), value);
    }

    private TextView label(String value, int size, int color, boolean bold) {
        return GlassUi.label(getContext(), value, size, color, bold);
    }

    void select(int index) {
        if (index < 0 || index >= sections.length) return;
        if (scrollAnimation != null) scrollAnimation.cancel();
        activate(index);
        int target = sections[index].getTop();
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
        while (index > 0 && sections[index].getTop() > top) index--;
        activate(index);
    }

    private void activate(int index) {
        if (index == selected) return;
        selected = index;
        for (int i = 0; i < TABS.length; i++) {
            FrameLayout tab = (FrameLayout) tabs.getChildAt(i);
            LinearLayout chip = (LinearLayout) tab.getChildAt(0);
            boolean active = i == selected;
            tab.setSelected(active);
            chip.getChildAt(0).setAlpha(active ? 1f : .65f);
            ((TextView) chip.getChildAt(1)).setTextColor(active ? GlassUi.WHITE : GlassUi.MUTED);
            chip.setBackground(active ? rounded(0x3095FF50, 12) : null);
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
        LinearLayout group = group(0);
        LinearLayout page = card(group, "Current page");
        addAction(page, "home", "Home", null, Action.HOME);
        addAction(page, "reload", "Reload page", null, Action.RELOAD);
        addAction(page, "share", "Share page", null, Action.SHARE);
        addAction(card(group, null), "package-update", "App updates", "Check for a new CineJoy APK",
                Action.APP_UPDATES);
    }

    private void showConnection() {
        LinearLayout group = group(1);
        LinearLayout network = card(group, "Network & links");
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
        LinearLayout group = group(2);
        LinearLayout identity = card(group, "CineJoy " + BuildConfig.VERSION_NAME);
        TextView credit = label(GlassUi.ATTRIBUTION, 13, GlassUi.MUTED, false);
        credit.setPaddingRelative(dp(14), 0, dp(14), dp(10));
        credit.setLineSpacing(dp(3), 1);
        identity.addView(credit, new LayoutParams(-1, -2));
        LinearLayout actions = card(group, null);
        addAction(actions, "sparkle", "What’s new", null, Action.RELEASE_NOTES);
        addAction(actions, "shield", "Credits & disclaimer", "Licenses and third-party notices", Action.CREDITS);
        addAction(actions, "power", "Close app", null, Action.CLOSE);
    }

    private LinearLayout group(int index) {
        LinearLayout group = GlassUi.column(getContext());
        sections[index] = group;
        LayoutParams space = new LayoutParams(-1, -2);
        if (index > 0) space.topMargin = dp(12);
        content.addView(group, space);
        TextView heading = label(TABS[index], 19, GlassUi.WHITE, true);
        if (Build.VERSION.SDK_INT >= 28) heading.setAccessibilityHeading(true);
        heading.setPaddingRelative(dp(2), 0, dp(2), dp(10));
        group.addView(heading, new LayoutParams(-1, -2));
        return group;
    }

    private LinearLayout card(LinearLayout group, String title) {
        LinearLayout card = GlassUi.column(getContext());
        card.setPadding(0, dp(3), 0, dp(3));
        card.setBackground(GlassBackdrop.card(getContext(), 16));
        LayoutParams spacing = new LayoutParams(-1, -2);
        spacing.bottomMargin = dp(8);
        group.addView(card, spacing);
        if (title != null) {
            TextView heading = label(title, 14, GlassUi.WHITE, true);
            if (Build.VERSION.SDK_INT >= 28) heading.setAccessibilityHeading(true);
            heading.setPaddingRelative(dp(14), dp(11), dp(14), dp(7));
            card.addView(heading, new LayoutParams(-1, -2));
        }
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
        TextView view = label(text, 13, GlassUi.MUTED, false);
        view.setLineSpacing(dp(3), 1);
        return view;
    }

    private LinearLayout row(LinearLayout card, String glyph, String title, TextView detail) {
        Context context = getContext();
        if (card.getChildCount() > 0 && card.getChildAt(card.getChildCount() - 1) instanceof LinearLayout) {
            View divider = new View(context);
            divider.setBackgroundColor(0x16FFFFFF);
            LayoutParams rule = new LayoutParams(-1, dp(1));
            rule.setMarginStart(dp(44));
            rule.setMarginEnd(dp(14));
            card.addView(divider, rule);
        }
        LinearLayout item = GlassUi.row(context);
        item.setMinimumHeight(dp(48));
        item.setPaddingRelative(dp(14), dp(8), dp(14), dp(8));
        item.setBackground(ripple(Color.TRANSPARENT, 10));
        item.addView(GlassUi.icon(context, glyph, GlassUi.MUTED), new LayoutParams(dp(18), dp(18)));

        LinearLayout words = GlassUi.column(context);
        words.addView(label(title, 15, GlassUi.WHITE, false));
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
                    tracking = true;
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
