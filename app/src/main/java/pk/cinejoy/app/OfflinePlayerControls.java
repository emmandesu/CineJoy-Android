package pk.cinejoy.app;

import android.annotation.SuppressLint;
import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.InsetDrawable;
import android.graphics.drawable.RippleDrawable;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.accessibility.AccessibilityManager;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.SeekBar;
import android.widget.TextView;
import java.util.function.IntConsumer;

@SuppressLint("ViewConstructor")
final class OfflinePlayerControls extends FrameLayout {
    private static final int SEEK_STEPS = 10_000;
    private static final long CONTROLS_TIMEOUT_MS = 3500;
    private static final long UNLOCK_TIMEOUT_MS = 3000;
    private final FrameLayout overlay;
    private final View touchTarget;
    private final FrameLayout playback;
    private final LinearLayout.LayoutParams playbackSpacing;
    private final LinearLayout.LayoutParams rewindSpacing;
    private final LinearLayout.LayoutParams forwardSpacing;
    private final FrameLayout brightnessPanel;
    private final SeekBar brightness;
    private final FrameLayout lockButton;
    private final FrameLayout fullscreen;
    private final TextView elapsed;
    private final TextView length;
    private final SeekBar timeline;
    private final Runnable tick = this::update;
    private final Runnable hide = () -> setControlsVisible(false);
    private final Runnable hideUnlock = this::fadeUnlock;
    private PlatformVideo player;
    private boolean scrubbing;
    private boolean adjustingBrightness;
    private boolean locked;
    private boolean menuOpen;
    private boolean showingPause;
    private boolean fullscreenOn;
    private boolean wasPlaying;

    OfflinePlayerControls(Context context, String title, Runnable back, Runnable toggleFullscreen,
                          Runnable subtitles, Runnable videoFit, Runnable settings,
                          int initialBrightness, IntConsumer changeBrightness) {
        super(context);
        touchTarget = new View(context);
        touchTarget.setFocusable(true);
        touchTarget.setOnClickListener(view -> {
            if (locked) showUnlock();
            else setControlsVisible(!overlayVisible());
        });
        addView(touchTarget, new LayoutParams(-1, -1));
        overlay = new FrameLayout(context);
        addView(overlay, new LayoutParams(-1, -1));
        overlay.setBackgroundColor(0x18000000);
        shade(Gravity.TOP, 88, 0x99000000, 0x00000000);
        shade(Gravity.BOTTOM, 112, 0x00000000, 0xC0000000);

        LinearLayout header = GlassUi.row(context);
        header.setPadding(dp(18), dp(8), dp(18), 0);
        FrameLayout backButton = new FrameLayout(context);
        backButton.addView(GlassUi.icon(context, "back", GlassUi.WHITE),
                new LayoutParams(dp(22), dp(22), Gravity.CENTER));
        touchButton(backButton, "Back to downloads", back);
        header.addView(backButton,
                new LinearLayout.LayoutParams(dp(48), dp(48)));
        TextView name = GlassUi.label(context, title, 16, GlassUi.WHITE, true);
        name.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
        name.setPaddingRelative(dp(8), 0, dp(8), 0);
        name.setMaxLines(2);
        name.setEllipsize(TextUtils.TruncateAt.END);
        header.addView(name, new LinearLayout.LayoutParams(0, -2, 1));
        overlay.addView(header, new LayoutParams(-1, -2, Gravity.TOP));

        LinearLayout middle = GlassUi.row(context);
        FrameLayout rewind = skip("skip-back", "Back 10 seconds", () -> {
            if (player != null) player.seekBy(-10_000);
        });
        rewindSpacing = new LinearLayout.LayoutParams(dp(60), dp(60));
        middle.addView(rewind, rewindSpacing);
        playback = new FrameLayout(context);
        touchButton(playback, "Play", this::togglePlayback);
        playbackSpacing = new LinearLayout.LayoutParams(dp(76), dp(72));
        middle.addView(playback, playbackSpacing);
        FrameLayout forward = skip("skip-forward", "Forward 10 seconds", () -> {
            if (player != null) player.seekBy(10_000);
        });
        forwardSpacing = new LinearLayout.LayoutParams(dp(60), dp(60));
        middle.addView(forward, forwardSpacing);
        overlay.addView(middle, new LayoutParams(-2, -2, Gravity.CENTER));
        updatePlayButton();

        LinearLayout footer = GlassUi.column(context);
        footer.setPadding(dp(19), 0, dp(19), dp(12));
        LinearLayout times = GlassUi.row(context);
        elapsed = GlassUi.label(context, "0:00", 13, GlassUi.WHITE, true);
        elapsed.setMinWidth(dp(40));
        times.addView(elapsed);
        timeline = seekBar(context, "Playback position", SEEK_STEPS);
        LinearLayout.LayoutParams bar = new LinearLayout.LayoutParams(0, dp(44), 1);
        bar.setMargins(dp(8), 0, dp(8), 0);
        times.addView(timeline, bar);
        length = GlassUi.label(context, "0:00", 12, GlassUi.MUTED, false);
        times.addView(length);
        footer.addView(times, new LinearLayout.LayoutParams(-1, -2));
        LinearLayout buttons = GlassUi.row(context);
        buttons.setGravity(Gravity.CENTER);
        GradientDrawable dock = new GradientDrawable();
        dock.setColor(0x9C15191A);
        dock.setStroke(dp(1), 0x30FFFFFF);
        dock.setCornerRadius(dp(24));
        buttons.setBackground(dock);
        buttons.setPadding(dp(3), 0, dp(3), 0);
        buttons.addView(tool("subtitles", "Subtitles", subtitles));
        buttons.addView(tool("video-fit", "Video fit", videoFit));
        buttons.addView(tool("sliders", "Settings", settings));
        fullscreen = tool("fullscreen", "Fullscreen", toggleFullscreen);
        buttons.addView(fullscreen);
        LinearLayout.LayoutParams dockPosition = new LinearLayout.LayoutParams(-2, -2);
        dockPosition.gravity = Gravity.CENTER_HORIZONTAL;
        footer.addView(buttons, dockPosition);
        overlay.addView(footer, new LayoutParams(-1, -2, Gravity.BOTTOM));
        timeline.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onStartTrackingTouch(SeekBar bar) {
                scrubbing = true;
                resetHide();
            }

            @Override public void onProgressChanged(SeekBar bar, int progress, boolean fromUser) {
                if (!fromUser || !canSeek()) return;
                long position = player.duration() * progress / SEEK_STEPS;
                elapsed.setText(DownloadLibrary.duration(position));
                if (!scrubbing) player.seekTo(position);
            }

            @Override public void onStopTrackingTouch(SeekBar bar) {
                scrubbing = false;
                if (canSeek()) player.seekTo(player.duration() * bar.getProgress() / SEEK_STEPS);
                update();
                resetHide();
            }
        });
        brightnessPanel = new FrameLayout(context);
        brightnessPanel.setBackground(new InsetDrawable(sidePill(), dp(5), 0, dp(5), 0));
        LayoutParams sun = new LayoutParams(dp(17), dp(17), Gravity.TOP | Gravity.CENTER_HORIZONTAL);
        sun.topMargin = dp(7);
        brightnessPanel.addView(GlassUi.icon(context, "brightness", GlassUi.WHITE), sun);
        brightness = seekBar(context, "Screen brightness", 100);
        brightness.setMin(5);
        brightness.setProgress(initialBrightness);
        brightness.setLayoutDirection(LAYOUT_DIRECTION_LTR);
        brightness.setRotation(-90);
        LayoutParams slider = new LayoutParams(dp(122), dp(44), Gravity.CENTER);
        slider.topMargin = dp(12);
        brightnessPanel.addView(brightness, slider);
        LayoutParams left = new LayoutParams(dp(48), dp(150), Gravity.START | Gravity.CENTER_VERTICAL);
        left.setMarginStart(dp(8));
        left.bottomMargin = dp(18);
        overlay.addView(brightnessPanel, left);
        brightness.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onStartTrackingTouch(SeekBar bar) {
                adjustingBrightness = true;
                resetHide();
            }

            @Override public void onProgressChanged(SeekBar bar, int progress, boolean fromUser) {
                if (fromUser && !locked) {
                    changeBrightness.accept(progress);
                    resetHide();
                }
            }

            @Override public void onStopTrackingTouch(SeekBar bar) {
                adjustingBrightness = false;
                resetHide();
            }
        });

        lockButton = new FrameLayout(context);
        touchButton(lockButton, "Lock controls", () -> setLocked(!locked));
        lockButton.setOnFocusChangeListener((view, focused) -> {
            if (!locked || lockButton.getVisibility() != VISIBLE) return;
            if (focused) resetUnlockFade();
            else showUnlock();
        });
        lockButton.setBackground(new RippleDrawable(ColorStateList.valueOf(0x38FFFFFF),
                new InsetDrawable(sidePill(), dp(5)), null));
        LayoutParams right = new LayoutParams(dp(48), dp(48), Gravity.END | Gravity.CENTER_VERTICAL);
        right.setMarginEnd(dp(8));
        right.bottomMargin = dp(18);
        addView(lockButton, right);
        setLocked(false);
    }

    private SeekBar seekBar(Context context, String label, int max) {
        SeekBar bar = new SeekBar(context);
        bar.setMax(max);
        bar.setSplitTrack(false);
        bar.setProgressDrawable(context.getDrawable(R.drawable.offline_seek_track));
        bar.setProgressTintList(null);
        bar.setProgressBackgroundTintList(null);
        bar.setThumbTintList(null);
        bar.setThumb(context.getDrawable(R.drawable.offline_seek_thumb));
        bar.setThumbOffset(dp(5));
        bar.setPadding(dp(5), 0, dp(5), 0);
        bar.setContentDescription(label);
        return bar;
    }

    private GradientDrawable sidePill() {
        GradientDrawable background = new GradientDrawable();
        background.setColor(0xAA15191A);
        background.setCornerRadius(dp(24));
        background.setStroke(dp(1), 0x30FFFFFF);
        return background;
    }

    void setLocked(boolean lock) {
        locked = lock;
        lockButton.removeAllViews();
        lockButton.addView(GlassUi.icon(getContext(), lock ? "lock" : "unlock", lock ? GlassUi.GREEN : GlassUi.WHITE),
                new LayoutParams(dp(19), dp(19), Gravity.CENTER));
        lockButton.setContentDescription(lock ? "Unlock controls" : "Lock controls");
        setControlsVisible(!locked);
        if (locked) showUnlock();
    }

    boolean locked() { return locked; }

    private void showUnlock() {
        resetUnlockFade();
        lockButton.setVisibility(VISIBLE);
        if (!touchExplorationEnabled()) postDelayed(hideUnlock, UNLOCK_TIMEOUT_MS);
    }

    private void fadeUnlock() {
        if (!locked || touchExplorationEnabled() || lockButton.isFocused()) return;
        lockButton.animate().alpha(0).setDuration(180).withEndAction(() -> {
            lockButton.setVisibility(INVISIBLE);
            lockButton.setAlpha(1);
        }).start();
    }

    private void resetUnlockFade() {
        removeCallbacks(hideUnlock);
        lockButton.animate().cancel();
        lockButton.setAlpha(1);
    }

    boolean unlockIfLocked() {
        if (!locked) return false;
        setLocked(false);
        return true;
    }

    private int dp(int value) { return GlassUi.dp(getContext(), value); }

    private void shade(int gravity, int height, int top, int bottom) {
        View shade = new View(getContext());
        shade.setBackground(new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, new int[]{top, bottom}));
        shade.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        overlay.addView(shade, new LayoutParams(-1, dp(height), gravity));
    }

    private void touchButton(View view, String label, Runnable action) {
        GradientDrawable mask = new GradientDrawable();
        mask.setColor(GlassUi.WHITE);
        mask.setCornerRadius(dp(16));
        view.setBackground(new RippleDrawable(ColorStateList.valueOf(0x38FFFFFF), null, mask));
        view.setContentDescription(label);
        view.setFocusable(true);
        view.setOnClickListener(ignored -> action.run());
    }

    private FrameLayout skip(String icon, String label, Runnable action) {
        FrameLayout button = new FrameLayout(getContext());
        button.addView(GlassUi.icon(getContext(), icon, GlassUi.WHITE),
                new LayoutParams(dp(34), dp(34), Gravity.CENTER));
        touchButton(button, label, () -> {
            action.run();
            resetHide();
        });
        return button;
    }

    private FrameLayout tool(String icon, String label, Runnable action) {
        FrameLayout button = new FrameLayout(getContext());
        button.setLayoutParams(new LinearLayout.LayoutParams(dp(48), dp(48)));
        touchButton(button, label, () -> {
            action.run();
            resetHide();
        });
        toolContents(button, icon, label);
        return button;
    }

    private void toolContents(FrameLayout button, String icon, String label) {
        button.removeAllViews();
        button.addView(GlassUi.icon(getContext(), icon, GlassUi.WHITE),
                new LayoutParams(dp(22), dp(22), Gravity.CENTER));
        button.setContentDescription(label);
        button.setTooltipText(label);
    }

    @Override protected void onMeasure(int widthSpec, int heightSpec) {
        int width = MeasureSpec.getSize(widthSpec) - getPaddingLeft() - getPaddingRight();
        int height = MeasureSpec.getSize(heightSpec) - getPaddingTop() - getPaddingBottom();
        boolean narrow = width < dp(332);
        int spacing = dp(narrow ? 4 : 12);
        if (width > height && width >= dp(550)) spacing = dp(37);
        if (playbackSpacing.leftMargin != spacing) playbackSpacing.setMargins(spacing, 0, spacing, 0);
        playbackSpacing.width = dp(narrow ? 64 : 76);
        rewindSpacing.width = dp(narrow ? 48 : 60);
        forwardSpacing.width = rewindSpacing.width;
        int sliderLength = Math.max(dp(52), Math.min(dp(122), height - dp(172)));
        brightness.getLayoutParams().width = sliderLength;
        brightnessPanel.getLayoutParams().height = sliderLength + dp(28);
        super.onMeasure(widthSpec, heightSpec);
    }

    void attach(PlatformVideo current) {
        player = current;
        scrubbing = false;
        adjustingBrightness = false;
        wasPlaying = false;
        setControlsVisible(current != null);
        if (locked) {
            if (current != null) showUnlock();
            else {
                resetUnlockFade();
                lockButton.setVisibility(INVISIBLE);
            }
        }
    }

    void fullscreen(boolean enabled) {
        if (fullscreenOn == enabled) return;
        fullscreenOn = enabled;
        toolContents(fullscreen, enabled ? "fullscreen-exit" : "fullscreen", enabled ? "Exit fullscreen" : "Fullscreen");
        setControlsVisible(true);
    }

    void menuOpen(boolean open) {
        if (menuOpen == open) return;
        menuOpen = open;
        setControlsVisible(!open);
    }

    void playbackChanged() {
        if (locked || menuOpen) return;
        if (player == null || !player.wantsPlay()) setControlsVisible(true);
        else if (overlayVisible()) update();
    }

    private void togglePlayback() {
        if (player == null) return;
        player.togglePlayback();
        updatePlayButton();
        resetHide();
    }

    private void updatePlayButton() {
        boolean pause = player != null && player.wantsPlay() && !player.ended();
        if (playback.getChildCount() > 0 && showingPause == pause) return;
        showingPause = pause;
        playback.removeAllViews();
        playback.addView(GlassUi.icon(getContext(), pause ? "pause-solid" : "play-solid", GlassUi.WHITE),
                new LayoutParams(dp(46), dp(46), Gravity.CENTER));
        playback.setContentDescription(pause ? "Pause" : "Play");
    }

    private boolean canSeek() { return !locked && player != null && player.canSeek(); }

    private void update() {
        removeCallbacks(tick);
        updatePlayButton();
        timeline.setEnabled(canSeek());
        if (player == null || !overlayVisible()) return;
        long duration = player.duration();
        boolean playing = player.isPlaying();
        if (playing != wasPlaying) {
            wasPlaying = playing;
            resetHide();
        }
        length.setText(duration > 0 ? DownloadLibrary.duration(duration) : "0:00");
        if (!scrubbing) {
            long position = player.position();
            timeline.setProgress(duration > 0 ? (int) Math.min(SEEK_STEPS, position * SEEK_STEPS / duration) : 0);
            elapsed.setText(DownloadLibrary.duration(position));
        }
        if (player.wantsPlay()) postDelayed(tick, 300);
    }

    private boolean overlayVisible() { return overlay.getVisibility() == VISIBLE; }

    private void setControlsVisible(boolean visible) {
        boolean show = visible && !locked && !menuOpen;
        overlay.setVisibility(show ? VISIBLE : INVISIBLE);
        if (!locked) {
            resetUnlockFade();
            lockButton.setVisibility(show ? VISIBLE : INVISIBLE);
        }
        touchTarget.setContentDescription(locked ? "Show unlock control"
                : show ? "Hide playback controls" : "Show playback controls");
        if (show) update();
        else removeCallbacks(tick);
        resetHide();
    }

    private void resetHide() {
        removeCallbacks(hide);
        if (overlayVisible() && player != null && player.isPlaying() && !scrubbing
                && !adjustingBrightness && !touchExplorationEnabled()) {
            postDelayed(hide, CONTROLS_TIMEOUT_MS);
        }
    }

    private boolean touchExplorationEnabled() {
        AccessibilityManager accessibility = getContext().getSystemService(AccessibilityManager.class);
        return accessibility != null && accessibility.isTouchExplorationEnabled();
    }

    @Override protected void onDetachedFromWindow() {
        removeCallbacks(tick);
        removeCallbacks(hide);
        resetUnlockFade();
        super.onDetachedFromWindow();
    }
}
