package pk.cinejoy.app;

import android.content.Context;
import android.widget.VideoView;

/** Lays out the display surface while Android keeps the buffer at the video's native size. */
final class OfflineVideoView extends VideoView {
    enum Fit {
        FIT("Fit"),
        CROP("Crop to fill"),
        STRETCH("Stretch to fill"),
        ORIGINAL("Original size");

        final String label;

        Fit(String label) { this.label = label; }

        static Fit fromPreference(String value) {
            for (Fit fit : values()) {
                if (fit.name().equals(value)) return fit;
            }
            return FIT;
        }
    }

    private Fit fit = Fit.FIT;

    OfflineVideoView(Context context) { super(context); }

    Fit fit() { return fit; }

    void fit(Fit value) {
        if (fit == value) return;
        fit = value;
        requestLayout();
    }

    @Override protected void onMeasure(int widthSpec, int heightSpec) {
        if (fit == Fit.FIT || MeasureSpec.getMode(widthSpec) != MeasureSpec.EXACTLY
                || MeasureSpec.getMode(heightSpec) != MeasureSpec.EXACTLY) {
            super.onMeasure(widthSpec, heightSpec);
            return;
        }

        int width = MeasureSpec.getSize(widthSpec);
        int height = MeasureSpec.getSize(heightSpec);
        if (fit == Fit.STRETCH || width == 0 || height == 0) {
            setMeasuredDimension(width, height);
            return;
        }

        // With no constraints, VideoView measures at the decoder's current display dimensions.
        super.onMeasure(0, 0);
        int videoWidth = getMeasuredWidth();
        int videoHeight = getMeasuredHeight();
        if (videoWidth <= 0 || videoHeight <= 0) {
            setMeasuredDimension(width, height);
            return;
        }

        double scaleX = width / (double) videoWidth;
        double scaleY = height / (double) videoHeight;
        // Crop centers an oversized surface behind the parent's clipped viewport.
        double scale = fit == Fit.CROP ? Math.max(scaleX, scaleY) : Math.min(1, Math.min(scaleX, scaleY));
        setMeasuredDimension(scaledSize(videoWidth, scale), scaledSize(videoHeight, scale));
    }

    private static int scaledSize(int size, double scale) {
        return (int) Math.max(1L, Math.min(MEASURED_SIZE_MASK, Math.round(size * scale)));
    }
}
