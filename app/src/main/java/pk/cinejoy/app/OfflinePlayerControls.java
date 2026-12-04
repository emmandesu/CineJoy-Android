package pk.cinejoy.app;

import android.annotation.SuppressLint;
import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.accessibility.AccessibilityManager;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;
import androidx.annotation.OptIn;
import androidx.media3.common.C;
import androidx.media3.common.Player;
import androidx.media3.common.util.UnstableApi;
import androidx.media3.ui.DefaultTimeBar;
import androidx.media3.ui.TimeBar;

@OptIn(markerClass = UnstableApi.class)
@SuppressLint("ViewConstructor")
final class OfflinePlayerControls extends FrameLayout implements Player.Listener {
    private final FrameLayout overlay;
    private final View touchTarget;
    private final FrameLayout playback;
    private final LinearLayout.LayoutParams playbackSpacing;
    private final LinearLayout fullscreen;
    private final TextView elapsed;
    private final TextView length;
    private final DefaultTimeBar timeline;
    private final Runnable tick = this::update;
    private final Runnable hide = () -> setControlsVisible(false);
    private Player player;
    private boolean scrubbing;
    private boolean menuOpen;
    private boolean showingPause;
    private boolean fullscreenOn;

    OfflinePlayerControls(Context context, String title, Runnable back, Runnable toggleFullscreen,
                          Runnable subtitles, Runnable settings) {
        super(context);
        touchTarget = new View(context);
        touchTarget.setFocusable(true);
        touchTarget.setOnClickListener(view -> setControlsVisible(!overlayVisible()));
        addView(touchTarget, new LayoutParams(-1, -1));
        overlay = new FrameLayout(context);
        addView(overlay, new LayoutParams(-1, -1));
        overlay.setBackgroundColor(0x21000000);
        shade(Gravity.TOP, 104, 0xA9000000, 0x00000000);
        shade(Gravity.BOTTOM, 132, 0x00000000, 0xD0000000);

        LinearLayout header = GlassUi.row(context);
        header.setPadding(dp(18), dp(8), dp(18), 0);
        FrameLayout backButton = new FrameLayout(context);
        backButton.addView(GlassUi.icon(context, "back", GlassUi.WHITE),
                new LayoutParams(dp(27), dp(27), Gravity.CENTER));
        touchButton(backButton, "Back to downloads", back);
        header.addView(backButton,
                new LinearLayout.LayoutParams(dp(44), dp(44)));
        TextView name = GlassUi.label(context, title, 19, GlassUi.WHITE, true);
        name.setGravity(Gravity.CENTER);
        name.setPadding(dp(8), 0, dp(8), 0);
        name.setMaxLines(2);
        name.setEllipsize(TextUtils.TruncateAt.END);
        header.addView(name, new LinearLayout.LayoutParams(0, -2, 1));
        header.addView(new View(context), new LinearLayout.LayoutParams(dp(44), 1));
        overlay.addView(header, new LayoutParams(-1, -2, Gravity.TOP));

        LinearLayout middle = GlassUi.row(context);
        FrameLayout rewind = skip("skip-back", "Back 10 seconds", () -> {
            if (player != null) player.seekBack();
        });
        middle.addView(rewind, new LinearLayout.LayoutParams(dp(60), dp(60)));
        playback = new FrameLayout(context);
        touchButton(playback, "Play", this::togglePlayback);
        playbackSpacing = new LinearLayout.LayoutParams(dp(76), dp(72));
        middle.addView(playback, playbackSpacing);
        FrameLayout forward = skip("skip-forward", "Forward 10 seconds", () -> {
            if (player != null) player.seekForward();
        });
        middle.addView(forward, new LinearLayout.LayoutParams(dp(60), dp(60)));
        overlay.addView(middle, new LayoutParams(-2, -2, Gravity.CENTER));
        updatePlayButton();

        LinearLayout footer = GlassUi.column(context);
        footer.setPadding(dp(19), 0, dp(19), dp(10));
        LinearLayout times = GlassUi.row(context);
        elapsed = GlassUi.label(context, "0:00", 13, GlassUi.WHITE, true);
        times.addView(elapsed);
        timeline = new DefaultTimeBar(context, null, 0, null, R.style.CineJoy_OfflineTimeBar);
        timeline.setPlayedColor(GlassUi.GREEN);
        timeline.setScrubberColor(GlassUi.GREEN);
        timeline.setBufferedColor(0x66FFFFFF);
        timeline.setUnplayedColor(0x44FFFFFF);
        LinearLayout.LayoutParams bar = new LinearLayout.LayoutParams(0, dp(44), 1);
        bar.setMargins(dp(8), 0, dp(8), 0);
        times.addView(timeline, bar);
        length = GlassUi.label(context, "0:00", 12, GlassUi.MUTED, false);
        times.addView(length);
        footer.addView(times, new LinearLayout.LayoutParams(-1, -2));
        LinearLayout buttons = GlassUi.row(context);
        buttons.setGravity(Gravity.CENTER);
        buttons.addView(tool("subtitles", "Subtitles", subtitles));
        buttons.addView(tool("sliders", "Settings", settings));
        fullscreen = tool("fullscreen", "Fullscreen", toggleFullscreen);
        buttons.addView(fullscreen);
        footer.addView(buttons, new LinearLayout.LayoutParams(-1, -2));
        overlay.addView(footer, new LayoutParams(-1, -2, Gravity.BOTTOM));
        timeline.addListener(new TimeBar.OnScrubListener() {
            @Override public void onScrubStart(TimeBar bar, long position) {
                scrubbing = true;
                resetHide();
                elapsed.setText(DownloadLibrary.duration(position));
            }

            @Override public void onScrubMove(TimeBar bar, long position) {
                elapsed.setText(DownloadLibrary.duration(position));
            }

            @Override public void onScrubStop(TimeBar bar, long position, boolean canceled) {
                scrubbing = false;
                if (!canceled && canSeek()) player.seekTo(position);
                update();
                resetHide();
            }
        });
        setControlsVisible(true);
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
                new LayoutParams(dp(40), dp(40), Gravity.CENTER));
        TextView seconds = GlassUi.label(getContext(), "10", 12, GlassUi.WHITE, true);
        seconds.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        LayoutParams counter = new LayoutParams(-2, -2, Gravity.CENTER);
        counter.topMargin = dp(6);
        button.addView(seconds, counter);
        touchButton(button, label, () -> {
            action.run();
            resetHide();
        });
        return button;
    }

    private LinearLayout tool(String icon, String label, Runnable action) {
        LinearLayout button = GlassUi.row(getContext());
        button.setGravity(Gravity.CENTER);
        button.setMinimumHeight(dp(44));
        button.setPadding(dp(8), 0, dp(8), 0);
        touchButton(button, label, () -> {
            action.run();
            resetHide();
        });
        toolContents(button, icon, label);
        return button;
    }

    private void toolContents(LinearLayout button, String icon, String label) {
        button.removeAllViews();
        button.addView(GlassUi.icon(getContext(), icon, GlassUi.WHITE), new LinearLayout.LayoutParams(dp(19), dp(19)));
        TextView text = GlassUi.label(getContext(), label, 13, GlassUi.WHITE, true);
        text.setMaxLines(2);
        text.setEllipsize(TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams caption = new LinearLayout.LayoutParams(-2, -2);
        caption.leftMargin = dp(5);
        button.addView(text, caption);
        button.setContentDescription(label);
    }

    @Override protected void onMeasure(int widthSpec, int heightSpec) {
        int width = MeasureSpec.getSize(widthSpec);
        int height = MeasureSpec.getSize(heightSpec);
        int spacing = dp(width > height && width >= dp(550) ? 37 : 12);
        if (playbackSpacing.leftMargin != spacing) playbackSpacing.setMargins(spacing, 0, spacing, 0);
        super.onMeasure(widthSpec, heightSpec);
    }

    void attach(Player current) {
        if (player != null) player.removeListener(this);
        player = current;
        if (player != null) player.addListener(this);
        scrubbing = false;
        setControlsVisible(true);
    }

    void fullscreen(boolean enabled) {
        if (fullscreenOn == enabled) return;
        fullscreenOn = enabled;
        toolContents(fullscreen, enabled ? "fullscreen-exit" : "fullscreen", enabled ? "Exit fullscreen" : "Fullscreen");
        setControlsVisible(true);
    }

    void menuOpen(boolean open) {
        menuOpen = open;
        resetHide();
    }

    @Override public void onEvents(Player current, Player.Events events) {
        if (!current.isPlaying()) setControlsVisible(true);
        else if (events.contains(Player.EVENT_IS_PLAYING_CHANGED)) resetHide();
        if (overlayVisible()) update();
    }

    private void togglePlayback() {
        if (player == null) return;
        if (player.getPlaybackState() == Player.STATE_ENDED) {
            player.seekToDefaultPosition();
            player.play();
        } else {
            player.setPlayWhenReady(!player.getPlayWhenReady());
        }
        updatePlayButton();
        resetHide();
    }

    private void updatePlayButton() {
        boolean pause = player != null && player.getPlayWhenReady() && player.getPlaybackState() != Player.STATE_ENDED;
        if (playback.getChildCount() > 0 && showingPause == pause) return;
        showingPause = pause;
        playback.removeAllViews();
        playback.addView(GlassUi.icon(getContext(), pause ? "pause-solid" : "play-solid", GlassUi.WHITE),
                new LayoutParams(dp(52), dp(52), Gravity.CENTER));
        playback.setContentDescription(pause ? "Pause" : "Play");
    }

    private boolean canSeek() { return player != null && player.isCommandAvailable(Player.COMMAND_SEEK_IN_CURRENT_MEDIA_ITEM); }

    private void update() {
        removeCallbacks(tick);
        updatePlayButton();
        timeline.setEnabled(canSeek());
        if (player == null || !overlayVisible()) return;
        long duration = player.getDuration();
        timeline.setDuration(duration == C.TIME_UNSET ? 0 : duration);
        timeline.setBufferedPosition(player.getBufferedPosition());
        length.setText(duration > 0 ? DownloadLibrary.duration(duration) : "0:00");
        if (!scrubbing) {
            long position = player.getCurrentPosition();
            timeline.setPosition(position);
            elapsed.setText(DownloadLibrary.duration(position));
        }
        if (player.isPlaying()) postDelayed(tick, 250);
    }

    private boolean overlayVisible() { return overlay.getVisibility() == VISIBLE; }

    private void setControlsVisible(boolean visible) {
        overlay.setVisibility(visible ? VISIBLE : INVISIBLE);
        touchTarget.setContentDescription(visible ? "Hide playback controls" : "Show playback controls");
        if (visible) update();
        else removeCallbacks(tick);
        resetHide();
    }

    private void resetHide() {
        removeCallbacks(hide);
        AccessibilityManager accessibility = getContext().getSystemService(AccessibilityManager.class);
        boolean exploring = accessibility != null && accessibility.isTouchExplorationEnabled();
        if (overlayVisible() && player != null && player.isPlaying() && !scrubbing && !menuOpen && !exploring) {
            postDelayed(hide, 3500);
        }
    }

    @Override protected void onDetachedFromWindow() {
        removeCallbacks(tick);
        removeCallbacks(hide);
        super.onDetachedFromWindow();
    }
}
