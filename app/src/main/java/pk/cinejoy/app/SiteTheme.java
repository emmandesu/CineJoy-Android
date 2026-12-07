package pk.cinejoy.app;

import android.content.Context;
import android.content.ContextWrapper;
import android.content.SharedPreferences;
import android.graphics.Color;

import androidx.core.graphics.ColorUtils;
import org.json.JSONObject;

/** Resolved website colors for the app's native settings and downloads. */
final class SiteTheme {
    interface Source {
        SiteTheme toolsTheme();
    }

    private static final String PREFS = "cinejoy-appearance";
    private static final int BASE = 0xFF08080A;
    static final SiteTheme DEFAULT = new SiteTheme(BASE, 0, true);

    private final int base;
    private final int accent;
    final boolean glass;

    private SiteTheme(int base, int accent, boolean glass) {
        this.base = base;
        this.accent = accent;
        this.glass = glass;
    }

    static SiteTheme fromWebsite(JSONObject value) {
        if (!(value.opt("themed") instanceof Boolean) || !(value.opt("glass") instanceof Boolean)) return null;
        boolean glass = value.optBoolean("glass");
        if (!value.optBoolean("themed")) return new SiteTheme(BASE, 0, glass);
        int accent = hexColor(value.optString("accent"));
        if (accent == 0) return null;
        int base = hexColor(value.optString("background"));
        return new SiteTheme(base == 0 ? BASE : base, accent, glass);
    }

    private static int hexColor(String value) {
        return value.matches("#[0-9a-fA-F]{6}") ? Color.parseColor(value) : 0;
    }

    static SiteTheme load(Context context) {
        SharedPreferences prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        return new SiteTheme(prefs.getInt("base", BASE), prefs.getInt("accent", 0), prefs.getBoolean("glass", true));
    }

    void save(Context context) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
                .putInt("base", base).putInt("accent", accent).putBoolean("glass", glass).apply();
    }

    boolean sameAs(SiteTheme other) {
        return base == other.base && accent == other.accent && glass == other.glass;
    }

    Context wrap(Context context) {
        return new PaletteContext(context, this);
    }

    static SiteTheme of(Context context) {
        while (context instanceof ContextWrapper) {
            if (context instanceof PaletteContext) return ((PaletteContext) context).palette;
            if (context instanceof Source) return ((Source) context).toolsTheme();
            Context base = ((ContextWrapper) context).getBaseContext();
            if (base == context) break;
            context = base;
        }
        return DEFAULT;
    }

    int surface(int neutral) {
        int color = neutral;
        if (accent != 0) {
            int tint = ColorUtils.blendARGB(base, accent, .24f);
            // Keep white and secondary text readable with bright custom palettes.
            if (Color.luminance(tint) > .07f) tint = ColorUtils.blendARGB(tint, Color.BLACK, .67f);
            color = ColorUtils.blendARGB(neutral | 0xFF000000, tint, .72f);
        }
        return ColorUtils.setAlphaComponent(color, glass ? Color.alpha(neutral) : 255);
    }

    int border(int neutral) {
        if (accent == 0) return neutral;
        int tint = ColorUtils.blendARGB(Color.WHITE, accent, .60f);
        return ColorUtils.setAlphaComponent(tint, Math.max(60, Color.alpha(neutral)));
    }

    int highlight(int fallback) {
        if (accent == 0) return fallback;
        int background = surface(GlassUi.CARD);
        if (ColorUtils.calculateContrast(accent, background) >= 3) return accent;
        return ColorUtils.blendARGB(accent, Color.WHITE, .58f);
    }

    int primary() { return highlight(GlassUi.WHITE); }

    int primaryInk() {
        if (accent == 0) return GlassUi.PAGE;
        int fill = primary();
        return ColorUtils.calculateContrast(Color.BLACK, fill) >= ColorUtils.calculateContrast(Color.WHITE, fill)
                ? Color.BLACK : Color.WHITE;
    }

    private static final class PaletteContext extends ContextWrapper {
        final SiteTheme palette;

        PaletteContext(Context base, SiteTheme palette) {
            super(base);
            this.palette = palette;
        }
    }
}
