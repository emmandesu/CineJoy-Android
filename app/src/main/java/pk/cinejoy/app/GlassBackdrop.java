package pk.cinejoy.app;

import android.annotation.TargetApi;
import android.content.Context;
import android.graphics.RenderEffect;
import android.graphics.Shader;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.view.View;
import android.view.Window;
import android.view.WindowManager;

import java.util.function.Consumer;

/** Tints the graphic behind a native page or window while keeping its controls sharp. */
final class GlassBackdrop {
    private static final int PAGE_TINT = 0xC008080A;
    private static final int PAGE_FALLBACK = 0xED08080A;

    private GlassBackdrop() {}

    static boolean blurView(View backdrop, boolean enabled) {
        if (Build.VERSION.SDK_INT < 31 || !backdrop.isHardwareAccelerated()) return false;
        float radius = GlassUi.dp(backdrop.getContext(), 20);
        backdrop.setRenderEffect(enabled
                ? RenderEffect.createBlurEffect(radius, radius, Shader.TileMode.CLAMP) : null);
        return enabled;
    }

    static ColorDrawable pageTint(Context context, boolean blurred) {
        return new ColorDrawable(SiteTheme.of(context).surface(blurred ? PAGE_TINT : PAGE_FALLBACK));
    }

    static GradientDrawable card(Context context, int radius) {
        return roundedTint(context, radius, 0x95141417);
    }

    private static GradientDrawable roundedTint(Context context, int radius, int color) {
        GradientDrawable background = new GradientDrawable();
        SiteTheme theme = SiteTheme.of(context);
        background.setCornerRadius(GlassUi.dp(context, radius));
        background.setColor(theme.surface(color));
        background.setStroke(GlassUi.dp(context, 1), theme.border(0x24FFFFFF));
        return background;
    }

    static void page(Window window) {
        decorate(window, 0, 20, 0);
    }

    static void sheet(Window window) {
        decorate(window, 24, 22, 12);
    }

    static void menu(Window window) {
        decorate(window, 17, 26, 0);
    }

    private static void decorate(Window window, int corners, int backdropRadius, int behindRadius) {
        Context context = window.getContext();
        SiteTheme theme = SiteTheme.of(context);
        boolean sheet = behindRadius != 0;
        Drawable background;
        Consumer<Boolean> tint;
        if (corners == 0) {
            ColorDrawable layer = pageTint(context, false);
            background = layer;
            tint = blurred -> layer.setColor(theme.surface(blurred ? PAGE_TINT : PAGE_FALLBACK));
        } else {
            GradientDrawable layer = roundedTint(context, corners, 0xEB141417);
            if (sheet) {
                float radius = GlassUi.dp(context, corners);
                layer.setCornerRadii(new float[]{radius, radius, radius, radius, 0, 0, 0, 0});
            }
            background = layer;
            tint = blurred -> {
                layer.setColor(theme.surface(blurred ? 0xA6141417 : 0xEB141417));
                if (sheet) {
                    float dim = blurred ? .34f : .54f;
                    if (window.getAttributes().dimAmount != dim) window.setDimAmount(dim);
                }
            };
        }
        window.setBackgroundDrawable(background);
        if (Build.VERSION.SDK_INT >= 31 && theme.glass) {
            configureBlur(window, GlassUi.dp(context, backdropRadius), GlassUi.dp(context, behindRadius), tint);
        } else {
            tint.accept(false);
        }
    }

    @TargetApi(31)
    private static void configureBlur(Window window, int backdropRadius, int behindRadius,
                                      Consumer<Boolean> tint) {
        WindowManager manager = window.getWindowManager();
        window.setBackgroundBlurRadius(backdropRadius);
        if (behindRadius > 0) {
            WindowManager.LayoutParams attributes = window.getAttributes();
            attributes.setBlurBehindRadius(behindRadius);
            attributes.flags |= WindowManager.LayoutParams.FLAG_BLUR_BEHIND;
            window.setAttributes(attributes);
        }
        tint.accept(manager.isCrossWindowBlurEnabled());
        window.getDecorView().addOnAttachStateChangeListener(new View.OnAttachStateChangeListener() {
            @Override public void onViewAttachedToWindow(View view) {
                manager.addCrossWindowBlurEnabledListener(tint);
            }

            @Override public void onViewDetachedFromWindow(View view) {
                manager.removeCrossWindowBlurEnabledListener(tint);
            }
        });
    }
}
