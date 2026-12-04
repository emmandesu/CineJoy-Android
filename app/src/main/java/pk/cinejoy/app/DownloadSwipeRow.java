package pk.cinejoy.app;

import android.annotation.SuppressLint;
import android.content.Context;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.widget.FrameLayout;
import java.util.function.Consumer;

/** Reveal a separate action behind a saved card without intercepting vertical scrolling. */
@SuppressLint("ViewConstructor")
final class DownloadSwipeRow extends FrameLayout {
    private final View card;
    private final View action;
    private final int slop;
    private final int actionWidth;
    private final Consumer<DownloadSwipeRow> onReveal;
    private float downX;
    private float downY;
    private boolean moving;
    private boolean revealed;

    @SuppressLint("RtlHardcoded") // A physical left swipe exposes the right edge in any locale.
    DownloadSwipeRow(Context context, View card, Runnable delete, Consumer<DownloadSwipeRow> onReveal) {
        super(context);
        this.card = card;
        this.onReveal = onReveal;
        slop = ViewConfiguration.get(context).getScaledTouchSlop();
        actionWidth = GlassUi.dp(context, 64);
        setBackground(GlassUi.surface(context, 23, false));
        setClipToOutline(true);
        action = GlassUi.iconButton(context, "trash", "Delete or remove download", delete);
        action.setBackgroundTintList(android.content.res.ColorStateList.valueOf(0xFF7E2929));
        addView(action, new LayoutParams(actionWidth, -1, Gravity.RIGHT));
        action.setVisibility(INVISIBLE);
        addView(card, new LayoutParams(-1, -2));
    }

    boolean closeIfRevealed() {
        if (!revealed) return false;
        settle(false);
        return true;
    }

    @Override public boolean onInterceptTouchEvent(MotionEvent event) {
        if (event.getActionMasked() == MotionEvent.ACTION_DOWN) {
            downX = event.getX();
            downY = event.getY();
        } else if (event.getActionMasked() == MotionEvent.ACTION_MOVE) {
            float dx = event.getX() - downX;
            if (Math.abs(dx) > slop && Math.abs(dx) > Math.abs(event.getY() - downY) && (dx < 0 || revealed)) {
                moving = true;
                card.animate().cancel();
                action.setVisibility(VISIBLE);
                getParent().requestDisallowInterceptTouchEvent(true);
                return true;
            }
        }
        return false;
    }

    @SuppressLint("ClickableViewAccessibility") // The card and delete button handle clicks and long presses.
    @Override public boolean onTouchEvent(MotionEvent event) {
        if (!moving) return super.onTouchEvent(event);
        float translation = (revealed ? -actionWidth : 0) + event.getX() - downX;
        switch (event.getActionMasked()) {
            case MotionEvent.ACTION_MOVE:
                card.setTranslationX(Math.max(-actionWidth, Math.min(0, translation)));
                break;
            case MotionEvent.ACTION_UP:
                moving = false;
                settle(translation <= -actionWidth / 2f);
                break;
            case MotionEvent.ACTION_CANCEL:
                moving = false;
                settle(revealed);
                break;
        }
        return true;
    }

    private void settle(boolean open) {
        card.animate().cancel();
        revealed = open;
        if (open) onReveal.accept(this);
        card.animate().translationX(open ? -actionWidth : 0).setDuration(160).withEndAction(() -> {
            if (!revealed && !moving) action.setVisibility(INVISIBLE);
        }).start();
    }
}
