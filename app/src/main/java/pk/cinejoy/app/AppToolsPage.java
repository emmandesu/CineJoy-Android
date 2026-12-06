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
import android.view.animation.DecelerateInterpolator;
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

    private final Consumer<Action> command;
    private final Supplier<State> state;
    private final LinearLayout content;
    private final LinearLayout tabs;
    private final ScrollView scroll;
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
        header.setPaddingRelative(dp(16), dp(8), dp(16), dp(8));
        header.addView(GlassUi.iconButton(context, "back", "Back to CineJoy", close),
                new LayoutParams(dp(48), dp(48)));
        TextView title = label("App tools", 24, GlassUi.WHITE, true);
        if (Build.VERSION.SDK_INT >= 28) title.setAccessibilityHeading(true);
        LayoutParams titleSize = new LayoutParams(0, -2, 1);
        titleSize.setMarginStart(dp(14));
        header.addView(title, titleSize);
        ImageView logo = new ImageView(context);
        logo.setImageResource(R.drawable.site_icon);
        logo.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        header.addView(logo, new LayoutParams(dp(32), dp(32)));
        addView(header, new LayoutParams(-1, -2));

        HorizontalScrollView nav = new HorizontalScrollView(context);
        nav.setFillViewport(true);
        nav.setHorizontalScrollBarEnabled(false);
        nav.setOverScrollMode(OVER_SCROLL_NEVER);
        tabs = GlassUi.row(context);
        tabs.setPadding(dp(4), dp(4), dp(4), dp(4));
        nav.addView(tabs, new HorizontalScrollView.LayoutParams(-2, -2));
        nav.setBackground(GlassBackdrop.card(context, 18));
        LayoutParams navSize = new LayoutParams(-1, -2);
        navSize.setMarginStart(dp(16));
        navSize.setMarginEnd(dp(16));
        navSize.topMargin = dp(4);
        navSize.bottomMargin = dp(6);
        addView(nav, navSize);

        for (int i = 0; i < TABS.length; i++) {
            final int index = i;
            TextView tab = label(TABS[i], 14, GlassUi.MUTED, true);
            tab.setGravity(Gravity.CENTER);
            tab.setPaddingRelative(dp(12), dp(8), dp(12), dp(8));
            tab.setMinimumHeight(dp(48));
            tab.setContentDescription(TABS[i]);
            tab.setFocusable(true);
            tab.setOnClickListener(view -> select(index));
            tabs.addView(tab, new LayoutParams(-2, -1, 1));
        }

        SwipeArea swipeArea = new SwipeArea(context);
        scroll = new ScrollView(context);
        scroll.setClipToPadding(false);
        scroll.setPadding(dp(16), dp(8), dp(16), dp(20));
        swipeArea.addView(scroll, new FrameLayout.LayoutParams(-1, -1));
        addView(swipeArea, new LayoutParams(-1, 0, 1));
        content = GlassUi.column(context);
        scroll.addView(content, new ScrollView.LayoutParams(-1, -2));
        select(0);
    }

    private int dp(float value) {
        return GlassUi.dp(getContext(), value);
    }

    private TextView label(String value, int size, int color, boolean bold) {
        return GlassUi.label(getContext(), value, size, color, bold);
    }

    void select(int index) {
        if (selected == index || index < 0 || index >= TABS.length) return;
        int previous = selected;
        selected = index;
        for (int i = 0; i < TABS.length; i++) {
            TextView tab = (TextView) tabs.getChildAt(i);
            boolean active = i == selected;
            tab.setSelected(active);
            tab.setTextColor(active ? GlassUi.PAGE : GlassUi.MUTED);
            tab.setBackground(ripple(active ? GlassUi.WHITE : Color.TRANSPARENT, 14));
            if (active && tab.isLaidOut()) {
                tab.requestRectangleOnScreen(new Rect(0, 0, tab.getWidth(), tab.getHeight()));
            }
        }
        content.animate().cancel();
        render(state.get());
        scroll.scrollTo(0, 0);
        if (previous >= 0 && isAttachedToWindow() && ValueAnimator.areAnimatorsEnabled()) {
            int direction = selected > previous ? 1 : -1;
            if (getLayoutDirection() == LAYOUT_DIRECTION_RTL) direction = -direction;
            content.setTranslationX(direction * dp(16));
            content.setAlpha(.6f);
            content.animate().translationX(0).alpha(1).setDuration(160)
                    .setInterpolator(new DecelerateInterpolator()).start();
        } else {
            content.setTranslationX(0);
            content.setAlpha(1);
        }
    }

    int selectedTab() {
        return selected;
    }

    void refresh() {
        State current = state.get();
        if (rendered.cookies == current.cookies && rendered.debug == current.debug
                && Objects.equals(rendered.dns, current.dns)) return;
        render(current);
    }

    private void render(State current) {
        rendered = current;
        content.removeAllViews();
        switch (selected) {
            case 0:
                showGeneral();
                break;
            case 1:
                showConnection(current);
                break;
            case 2:
                showAbout();
                break;
        }
    }

    private void showGeneral() {
        LinearLayout page = section("Current page");
        addAction(page, "home", "Home", null, Action.HOME);
        addAction(page, "reload", "Reload page", null, Action.RELOAD);
        addAction(page, "share", "Share page", null, Action.SHARE);
        addAction(section(null), "package-update", "App updates", "Check for a new CineJoy APK",
                Action.APP_UPDATES, true);
    }

    private void showConnection(State current) {
        LinearLayout network = section("Network & links");
        addAction(network, "wifi", "DNS & connection", current.dns, Action.DNS);
        addAction(network, "link", "Opening links", "Browser sign-in and supported links", Action.OPENING_LINKS);
        LinearLayout cookieRow = row(network, "cookie", "Allow player cookies",
                "Required by some external players", false);
        Switch toggle = new Switch(getContext());
        GlassUi.styleToggle(toggle);
        toggle.setContentDescription("Allow player cookies");
        toggle.setMinimumWidth(dp(48));
        toggle.setChecked(current.cookies);
        toggle.setOnCheckedChangeListener((view, enabled) -> command.accept(Action.PLAYER_COOKIES));
        cookieRow.addView(toggle, new LayoutParams(-2, -2));
        cookieRow.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        cookieRow.setOnClickListener(view -> toggle.toggle());

        LinearLayout diagnostics = section("Diagnostics");
        addAction(diagnostics, "activity", "Connection details", "Network, WebView and script status",
                Action.CONNECTION_DETAILS);
        addAction(diagnostics, "document", "Debug logs", current.debug ? "Recording on" : "Recording off",
                Action.DEBUG_LOGS);
        addAction(diagnostics, "layers", "Website assets", "Check, apply or restore updates",
                Action.WEBSITE_ASSETS);
    }

    private void showAbout() {
        LinearLayout identity = section("CineJoy " + BuildConfig.VERSION_NAME);
        TextView credit = label(GlassUi.ATTRIBUTION, 13, GlassUi.MUTED, false);
        credit.setPaddingRelative(dp(12), 0, dp(12), dp(10));
        credit.setLineSpacing(dp(3), 1);
        identity.addView(credit, new LayoutParams(-1, -2));
        LinearLayout actions = section(null);
        addAction(actions, "sparkle", "What’s new", null, Action.RELEASE_NOTES);
        addAction(actions, "shield", "Credits & disclaimer", "Licenses and third-party notices", Action.CREDITS);
        addAction(actions, "power", "Close app", null, Action.CLOSE);
    }

    private LinearLayout section(String title) {
        LinearLayout card = GlassUi.column(getContext());
        card.setPadding(dp(4), dp(4), dp(4), dp(4));
        card.setBackground(GlassBackdrop.card(getContext(), 20));
        LayoutParams spacing = new LayoutParams(-1, -2);
        spacing.bottomMargin = dp(12);
        content.addView(card, spacing);
        if (title != null) {
            TextView heading = label(title, 13, GlassUi.WHITE, true);
            if (Build.VERSION.SDK_INT >= 28) heading.setAccessibilityHeading(true);
            heading.setPaddingRelative(dp(12), dp(12), dp(12), dp(6));
            card.addView(heading, new LayoutParams(-1, -2));
        }
        return card;
    }

    private void addAction(LinearLayout card, String glyph, String title, String detail, Action action) {
        addAction(card, glyph, title, detail, action, false);
    }

    private void addAction(LinearLayout card, String glyph, String title, String detail,
                           Action action, boolean accent) {
        LinearLayout item = row(card, glyph, title, detail, accent);
        item.addView(GlassUi.icon(getContext(), "chevron", GlassUi.MUTED),
                new LayoutParams(dp(16), dp(16)));
        item.setContentDescription(detail == null ? title : title + ", " + detail);
        item.setFocusable(true);
        item.setOnClickListener(view -> command.accept(action));
    }

    private LinearLayout row(LinearLayout card, String glyph, String title, String detail,
                             boolean accent) {
        Context context = getContext();
        LinearLayout item = GlassUi.row(context);
        item.setMinimumHeight(dp(56));
        item.setPaddingRelative(dp(10), dp(8), dp(10), dp(8));
        item.setBackground(ripple(Color.TRANSPARENT, 14));
        FrameLayout badge = new FrameLayout(context);
        badge.setBackground(rounded(accent ? 0x2095FF50 : 0x15FFFFFF, 11));
        badge.addView(GlassUi.icon(context, glyph, accent ? GlassUi.GREEN : GlassUi.WHITE),
                new FrameLayout.LayoutParams(dp(18), dp(18), Gravity.CENTER));
        item.addView(badge, new LayoutParams(dp(36), dp(36)));

        LinearLayout words = GlassUi.column(context);
        words.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
        words.addView(label(title, 15, GlassUi.WHITE, true));
        if (detail != null) {
            GlassUi.gap(words, 4);
            TextView sub = label(detail, 13, GlassUi.MUTED, false);
            sub.setLineSpacing(dp(2), 1);
            words.addView(sub);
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
