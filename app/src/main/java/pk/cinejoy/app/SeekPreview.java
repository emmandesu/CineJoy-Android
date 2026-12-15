package pk.cinejoy.app;

import android.annotation.SuppressLint;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.media.MediaMetadataRetriever;
import android.net.Uri;
import android.os.Build;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.Looper;
import android.os.ParcelFileDescriptor;
import android.os.Process;
import android.util.LruCache;
import android.view.Gravity;
import android.view.ViewGroup;
import android.graphics.Rect;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.SeekBar;
import android.widget.TextView;
import java.io.IOException;

/** One local decoder, one pending position and a small, per-player thumbnail cache. */
@SuppressLint("ViewConstructor")
final class SeekPreview extends FrameLayout {
    private final Handler main = new Handler(Looper.getMainLooper());
    private final ImageView image;
    private final TextView timestamp;
    private final LruCache<Long, Bitmap> cache = new LruCache<Long, Bitmap>(3 * 1024 * 1024) {
        @Override protected int sizeOf(Long key, Bitmap bitmap) { return bitmap.getAllocationByteCount(); }
    };
    private Uri source;
    private Decoder decoder;
    private long current = -1;
    private final Rect anchor = new Rect();
    private int gesture;

    SeekPreview(Context context) {
        super(context);
        setBackground(GlassUi.surface(context, 12, false));
        setClipToOutline(true);
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
        image = new ImageView(context);
        image.setScaleType(ImageView.ScaleType.FIT_CENTER);
        addView(image, new LayoutParams(-1, -1));
        timestamp = GlassUi.label(context, "", 13, Color.WHITE, true);
        timestamp.setGravity(Gravity.CENTER);
        timestamp.setFontFeatureSettings("tnum");
        timestamp.setBackground(new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                new int[]{0x00000000, 0xe6000000}));
        addView(timestamp, new LayoutParams(-1, GlassUi.dp(context, 30), Gravity.BOTTOM));
        setVisibility(INVISIBLE);
    }

    void source(Uri file) {
        close();
        source = file;
    }

    void show(SeekBar bar, long position) {
        if (source == null || !"content".equals(source.getScheme())) return;
        ViewGroup panel = (ViewGroup) getParent();
        anchor.set(0, 0, bar.getWidth(), bar.getHeight());
        panel.offsetDescendantRectToMyCoords(bar, anchor);
        int inset = GlassUi.dp(getContext(), 8);
        float center = anchor.left + bar.getThumb().getBounds().exactCenterX()
                + bar.getPaddingLeft() - bar.getThumbOffset();
        setX(Math.max(inset, Math.min(panel.getWidth() - getWidth() - inset, center - getWidth() / 2f)));
        setY(Math.max(inset, anchor.top - getHeight()));
        timestamp.setText(DownloadLibrary.duration(position));
        setVisibility(VISIBLE);
        long second = position / 1000;
        if (current == second) return;
        current = second;
        Bitmap cached = cache.get(second);
        if (decoder != null) decoder.handler.removeCallbacksAndMessages(null);
        if (cached != null) {
            image.setImageBitmap(cached);
            return;
        }
        if (decoder == null) decoder = new Decoder(getContext().getApplicationContext(), source);
        Decoder active = decoder;
        int session = gesture;
        active.handler.post(() -> {
            Bitmap frame = active.read(second);
            main.post(() -> {
                if (decoder != active || frame == null) return;
                cache.put(second, frame);
                if (session == gesture && (current == second || cache.get(current) == null)) {
                    image.setImageBitmap(frame);
                }
            });
        });
    }

    void hide() {
        gesture++;
        current = -1;
        setVisibility(INVISIBLE);
        image.setImageDrawable(null);
        if (decoder != null) {
            Decoder active = decoder;
            active.handler.removeCallbacksAndMessages(null);
            active.handler.postDelayed(active::release, 2500);
        }
    }

    void close() {
        hide();
        Decoder active = decoder;
        decoder = null;
        cache.evictAll();
        if (active != null) {
            active.handler.removeCallbacksAndMessages(null);
            active.handler.post(() -> {
                active.release();
                active.thread.quitSafely();
            });
        }
    }

    private static final class Decoder {
        final HandlerThread thread = new HandlerThread("CineJoy previews", Process.THREAD_PRIORITY_BACKGROUND);
        final Handler handler;
        final Uri file;
        final Context context;
        MediaMetadataRetriever retriever;
        boolean unavailable;

        Decoder(Context context, Uri file) {
            this.context = context;
            this.file = file;
            thread.start();
            handler = new Handler(thread.getLooper());
        }

        Bitmap read(long second) {
            if (unavailable) return null;
            try {
                if (retriever == null) {
                    retriever = new MediaMetadataRetriever();
                    try (ParcelFileDescriptor fd = context.getContentResolver().openFileDescriptor(file, "r")) {
                        if (fd == null) throw new IOException("No readable file");
                        retriever.setDataSource(fd.getFileDescriptor());
                    }
                }
                long micros = second * 1_000_000L;
                if (Build.VERSION.SDK_INT >= 27) {
                    return retriever.getScaledFrameAtTime(micros, MediaMetadataRetriever.OPTION_CLOSEST_SYNC, 320, 180);
                }
                // API 26 must decode at full size first. Avoid allocating large frames on this path.
                int w = Integer.parseInt(retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH));
                int h = Integer.parseInt(retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT));
                if (w < 1 || h < 1 || (long) w * h > 2_100_000) return null;
                Bitmap frame = retriever.getFrameAtTime(micros, MediaMetadataRetriever.OPTION_CLOSEST_SYNC);
                if (frame == null) return null;
                float scale = Math.min(320f / frame.getWidth(), 180f / frame.getHeight());
                return Bitmap.createScaledBitmap(frame, Math.max(1, Math.round(frame.getWidth() * scale)),
                        Math.max(1, Math.round(frame.getHeight() * scale)), true);
            } catch (IOException | RuntimeException unsupported) {
                unavailable = true;
                release();
                return null;
            }
        }

        void release() {
            if (retriever == null) return;
            try { retriever.release(); } catch (Exception ignored) { }
            retriever = null;
        }
    }
}
