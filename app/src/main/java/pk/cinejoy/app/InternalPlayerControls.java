package pk.cinejoy.app;

import android.annotation.SuppressLint;
import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.InsetDrawable;
import android.graphics.drawable.RippleDrawable;
import android.text.TextUtils;
import android.view.GestureDetector;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.accessibility.AccessibilityManager;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.SeekBar;
import android.widget.TextView;
import java.util.function.IntConsumer;

@SuppressLint("ViewConstructor")
final class InternalPlayerControls extends FrameLayout {
    private static final int SEEK_STEPS = 10_000;
    private static final int SKIP_MS = 10_000;
    private static final long CONTROLS_TIMEOUT_MS = 3500;
    private static final long UNLOCK_TIMEOUT_MS = 3000;
    private final SiteTheme theme;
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
    private final FrameLayout cast;
    private final LinearLayout footer, middle;
    private final TextView skipFeedback;
    private final TextView bufferStatus;
    private final TextView elapsed;
    private final TextView length;
    private final SeekBar timeline;
    private final SeekPreview preview;
    private final Runnable tick = this::update;
    private final Runnable hide = () -> setControlsVisible(false);
    private final Runnable hideUnlock = this::fadeUnlock;
    private final Runnable hideSkipFeedback = () -> showSkipFeedback(0);
    private final Runnable revealBufferStatus = this::showBufferStatus;
    private final IntConsumer captionClearance;
    private Media3InternalPlayer player;
    private boolean awaitingBufferStatus;
    private boolean scrubbing;
    private boolean adjustingBrightness;
    private boolean locked;
    private boolean menuOpen;
    private String playbackIcon;
    private boolean fullscreenOn;
    private boolean wasPlaying;

    InternalPlayerControls(Context context, String title, Runnable back, Runnable toggleFullscreen,
                          Runnable subtitles, Runnable videoFit, Runnable settings, Runnable castScreen,
                          int initialBrightness, IntConsumer changeBrightness,
                          IntConsumer captionClearance) {
        super(context);
        theme = SiteTheme.of(context);
        this.captionClearance = captionClearance;
        touchTarget = new View(context);
        touchTarget.setFocusable(true);
        touchTarget.setOnClickListener(view -> {
            if (locked) showUnlock();
            else setControlsVisible(!overlayVisible());
        });
        GestureDetector taps = new GestureDetector(context, new GestureDetector.SimpleOnGestureListener() {
            @Override public boolean onDown(MotionEvent event) { return true; }

            @Override public boolean onSingleTapConfirmed(MotionEvent event) {
                return touchTarget.performClick();
            }

            @Override public boolean onDoubleTap(MotionEvent event) {
                float position = event.getX() / Math.max(1, touchTarget.getWidth());
                if (locked || (position >= .35f && position <= .65f)) return touchTarget.performClick();
                int offset = position < .35f ? -SKIP_MS : SKIP_MS;
                if (skipBy(offset)) showSkipFeedback(offset);
                return true;
            }
        });
        taps.setIsLongpressEnabled(false);
        touchTarget.setOnTouchListener((view, event) -> taps.onTouchEvent(event));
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
                new LayoutParams(dp(20), dp(20), Gravity.CENTER));
        touchButton(backButton, "Back to downloads", back);
        roundButton(backButton, false, 5);
        header.addView(backButton,
                new LinearLayout.LayoutParams(dp(48), dp(48)));
        TextView name = GlassUi.label(context, title, 16, GlassUi.WHITE, true);
        name.setTypeface(context.getResources().getFont(R.font.inter));
        name.setFontVariationSettings("'wght' 600");
        name.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
        name.setPaddingRelative(dp(8), 0, dp(8), 0);
        name.setMaxLines(1);
        name.setEllipsize(TextUtils.TruncateAt.END);
        header.addView(name, new LinearLayout.LayoutParams(0, -2, 1));
        cast = tool("cast", "Cast screen", castScreen);
        roundButton(cast, false, 5);
        header.addView(cast);
        overlay.addView(header, new LayoutParams(-1, -2, Gravity.TOP));

        middle = GlassUi.row(context);
        FrameLayout rewind = skip("skip-back", "Back 10 seconds", -SKIP_MS);
        rewindSpacing = new LinearLayout.LayoutParams(dp(52), dp(52));
        middle.addView(rewind, rewindSpacing);
        playback = new FrameLayout(context);
        touchButton(playback, "Play", this::togglePlayback);
        roundButton(playback, true, 2);
        playbackSpacing = new LinearLayout.LayoutParams(dp(64), dp(64));
        middle.addView(playback, playbackSpacing);
        FrameLayout forward = skip("skip-forward", "Forward 10 seconds", SKIP_MS);
        forwardSpacing = new LinearLayout.LayoutParams(dp(52), dp(52));
        middle.addView(forward, forwardSpacing);
        overlay.addView(middle, new LayoutParams(-2, -2, Gravity.CENTER));
        updatePlayButton();

        footer = GlassUi.column(context);
        footer.setPadding(dp(18), 0, dp(18), dp(10));
        footer.addOnLayoutChangeListener((view, l, t, r, b, oldL, oldT, oldR, oldB) -> updateCaptionClearance());
        LinearLayout times = GlassUi.row(context);
        elapsed = GlassUi.label(context, "0:00", 13, GlassUi.WHITE, true);
        elapsed.setMinWidth(dp(48));
        elapsed.setFontFeatureSettings("tnum");
        times.addView(elapsed);
        timeline = seekBar(context, "Playback position", SEEK_STEPS);
        LinearLayout.LayoutParams bar = new LinearLayout.LayoutParams(0, dp(44), 1);
        bar.setMargins(dp(8), 0, dp(8), 0);
        times.addView(timeline, bar);
        length = GlassUi.label(context, "0:00", 12, GlassUi.MUTED, false);
        length.setFontFeatureSettings("tnum");
        times.addView(length);
        footer.addView(times, new LinearLayout.LayoutParams(-1, -2));
        LinearLayout buttons = GlassUi.row(context);
        buttons.setGravity(Gravity.CENTER);
        buttons.setBackground(sidePill());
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
        skipFeedback = GlassUi.label(context, "", 13, GlassUi.WHITE, true);
        skipFeedback.setGravity(Gravity.CENTER);
        skipFeedback.setPadding(dp(14), dp(7), dp(14), dp(7));
        skipFeedback.setBackground(sidePill());
        skipFeedback.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        skipFeedback.setVisibility(INVISIBLE);
        LayoutParams feedbackPosition = new LayoutParams(-2, -2, Gravity.TOP | Gravity.CENTER_HORIZONTAL);
        feedbackPosition.topMargin = dp(60);
        addView(skipFeedback, feedbackPosition);
        bufferStatus = GlassUi.label(context, "", 13, GlassUi.WHITE, true);
        bufferStatus.setGravity(Gravity.CENTER);
        bufferStatus.setPadding(dp(14), dp(7), dp(14), dp(7));
        bufferStatus.setVisibility(INVISIBLE);
        touchButton(bufferStatus, "Retry playback", () -> {
            if (player != null && player.stalled() && !locked && !menuOpen) player.retry();
        });
        roundButton(bufferStatus, false, 0);
        addView(bufferStatus, new LayoutParams(feedbackPosition));
        preview = new SeekPreview(context);
        overlay.addView(preview, new LayoutParams(dp(148), dp(84), Gravity.TOP | Gravity.START));
        timeline.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onStartTrackingTouch(SeekBar bar) {
                scrubbing = true;
                middle.setVisibility(INVISIBLE);
                brightnessPanel.setVisibility(INVISIBLE);
                lockButton.setVisibility(INVISIBLE);
                if (canSeek()) preview.show(bar, player.duration() * bar.getProgress() / SEEK_STEPS);
                resetHide();
            }

            @Override public void onProgressChanged(SeekBar bar, int progress, boolean fromUser) {
                if (!fromUser || !canSeek()) return;
                long position = player.duration() * progress / SEEK_STEPS;
                elapsed.setText(DownloadLibrary.duration(position));
                if (scrubbing) preview.show(bar, position);
                else player.seekTo(position);
            }

            @Override public void onStopTrackingTouch(SeekBar bar) {
                scrubbing = false;
                preview.hide();
                middle.setVisibility(VISIBLE);
                brightnessPanel.setVisibility(VISIBLE);
                if (!locked && overlayVisible()) lockButton.setVisibility(VISIBLE);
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
        roundButton(lockButton, false, 5);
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
        bar.setProgressDrawable(context.getDrawable(R.drawable.internal_player_seek_track));
        ColorStateList accent = ColorStateList.valueOf(theme.primary());
        bar.setProgressTintList(accent);
        bar.setProgressBackgroundTintList(null);
        bar.setThumb(context.getDrawable(R.drawable.internal_player_seek_thumb));
        bar.setThumbTintList(accent);
        bar.setThumbOffset(dp(5));
        bar.setPadding(dp(5), 0, dp(5), 0);
        bar.setContentDescription(label);
        return bar;
    }

    private GradientDrawable sidePill() {
        GradientDrawable background = new GradientDrawable();
        background.setColor(theme.surface(0xC0141417));
        background.setCornerRadius(dp(32));
        background.setStroke(dp(1), theme.border(0x24FFFFFF));
        return background;
    }

    private void roundButton(View button, boolean primary, int inset) {
        GradientDrawable background = sidePill();
        if (primary) {
            background.setColor(theme.primary());
            background.setStroke(0, 0);
        }
        button.setBackground(new RippleDrawable(
                ColorStateList.valueOf(primary ? 0x24000000 : 0x38FFFFFF),
                new InsetDrawable(background, dp(inset)), null));
    }

    void setLocked(boolean lock) {
        locked = lock;
        if (locked) showSkipFeedback(0);
        lockButton.removeAllViews();
        lockButton.addView(GlassUi.icon(getContext(), lock ? "lock" : "unlock", lock ? theme.highlight(GlassUi.GREEN) : GlassUi.WHITE),
                new LayoutParams(dp(19), dp(19), Gravity.CENTER));
        lockButton.setContentDescription(lock ? "Unlock controls" : "Lock controls");
        setControlsVisible(!locked);
        updateBufferStatus();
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

    private FrameLayout skip(String icon, String label, int offset) {
        FrameLayout button = new FrameLayout(getContext());
        button.addView(GlassUi.icon(getContext(), icon, GlassUi.WHITE),
                new LayoutParams(dp(27), dp(27), Gravity.CENTER));
        touchButton(button, label, () -> skipBy(offset));
        roundButton(button, false, 4);
        return button;
    }

    private boolean skipBy(int offset) {
        if (!canSeek()) return false;
        player.seekBy(offset);
        update();
        resetHide();
        return true;
    }

    private void showSkipFeedback(int offset) {
        removeCallbacks(hideSkipFeedback);
        if (offset == 0) {
            skipFeedback.setVisibility(INVISIBLE);
            return;
        }
        if (bufferStatus.getVisibility() == VISIBLE) return;
        skipFeedback.setText(offset < 0 ? "−10 s" : "+10 s");
        skipFeedback.setVisibility(VISIBLE);
        postDelayed(hideSkipFeedback, 800);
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
        if (width > height && width >= dp(550)) spacing = dp(24);
        if (playbackSpacing.leftMargin != spacing) playbackSpacing.setMargins(spacing, 0, spacing, 0);
        playbackSpacing.width = dp(narrow ? 56 : 64);
        playbackSpacing.height = playbackSpacing.width;
        rewindSpacing.width = dp(narrow ? 48 : 52);
        rewindSpacing.height = rewindSpacing.width;
        forwardSpacing.width = rewindSpacing.width;
        forwardSpacing.height = rewindSpacing.height;
        int sliderLength = Math.max(dp(52), Math.min(dp(122), height - dp(172)));
        brightness.getLayoutParams().width = sliderLength;
        brightnessPanel.getLayoutParams().height = sliderLength + dp(28);
        super.onMeasure(widthSpec, heightSpec);
    }

    void previewSource(android.net.Uri file) { preview.source(file); }

    void attach(Media3InternalPlayer current) {
        if (current == null) preview.close();
        showSkipFeedback(0);
        player = current;
        updateBufferStatus();
        scrubbing = false;
        middle.setVisibility(VISIBLE);
        brightnessPanel.setVisibility(VISIBLE);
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

    void castStatus(String device, boolean connecting) {
        String description = device == null ? "Cast screen"
                : (connecting ? "Connecting to " : "Casting to ") + device;
        if (description.contentEquals(cast.getContentDescription())) return;
        boolean active = device != null;
        cast.setSelected(active);
        cast.setContentDescription(description);
        cast.setTooltipText(description);
        cast.removeAllViews();
        cast.addView(GlassUi.icon(getContext(), active && !connecting ? "cast-on" : "cast",
                active ? theme.highlight(GlassUi.GREEN) : GlassUi.WHITE),
                new LayoutParams(dp(22), dp(22), Gravity.CENTER));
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
        if (open) showSkipFeedback(0);
        setControlsVisible(!open);
        updateBufferStatus();
    }

    void playbackChanged() {
        updateBufferStatus();
        if (locked || menuOpen) return;
        if (player == null || !player.wantsPlay()) setControlsVisible(true);
        else if (overlayVisible()) update();
    }

    private void updateBufferStatus() {
        if (player == null || !player.buffering() || menuOpen
                || (locked && player.stalled())) {
            removeCallbacks(revealBufferStatus);
            awaitingBufferStatus = false;
            bufferStatus.setVisibility(INVISIBLE);
        } else if (player.stalled() || bufferStatus.getVisibility() == VISIBLE) {
            showBufferStatus();
        } else if (!awaitingBufferStatus) {
            awaitingBufferStatus = true;
            postDelayed(revealBufferStatus, 300);
        }
    }

    private void showBufferStatus() {
        awaitingBufferStatus = false;
        if (player == null || !player.buffering()) return;
        boolean retry = player.stalled();
        String label = retry ? "Retry playback" : player.seeking() ? "Seeking…" : "Loading video…";
        showSkipFeedback(0);
        bufferStatus.setText(label);
        bufferStatus.setContentDescription(retry ? label : null);
        bufferStatus.setMinHeight(retry ? dp(48) : 0);
        bufferStatus.setFocusable(retry);
        bufferStatus.setClickable(retry);
        bufferStatus.setVisibility(VISIBLE);
    }

    private void togglePlayback() {
        if (player == null) return;
        player.togglePlayback();
        updatePlayButton();
        resetHide();
    }

    private void updatePlayButton() {
        boolean replay = player != null && player.ended();
        boolean pause = player != null && player.wantsPlay() && !replay;
        String icon = replay ? "reload" : pause ? "pause-solid" : "play-solid";
        if (icon.equals(playbackIcon)) return;
        playbackIcon = icon;
        playback.removeAllViews();
        playback.addView(GlassUi.icon(getContext(), icon, theme.primaryInk()),
                new LayoutParams(dp(30), dp(30), Gravity.CENTER));
        playback.setContentDescription(replay ? "Replay" : pause ? "Pause" : "Play");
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

    private void updateCaptionClearance() {
        captionClearance.accept(overlayVisible() ? footer.getHeight() + dp(12) : dp(24));
    }

    private void setControlsVisible(boolean visible) {
        boolean show = visible && !locked && !menuOpen;
        if (!show) preview.hide();
        overlay.setVisibility(show ? VISIBLE : INVISIBLE);
        updateCaptionClearance();
        if (!locked) {
            resetUnlockFade();
            lockButton.setVisibility(show && !scrubbing ? VISIBLE : INVISIBLE);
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
        preview.close();
        removeCallbacks(tick);
        removeCallbacks(hide);
        removeCallbacks(revealBufferStatus);
        awaitingBufferStatus = false;
        resetUnlockFade();
        showSkipFeedback(0);
        super.onDetachedFromWindow();
    }
}
