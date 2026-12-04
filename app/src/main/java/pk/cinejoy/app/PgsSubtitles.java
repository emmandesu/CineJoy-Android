package pk.cinejoy.app;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Presentation Graphics segments as stored in Matroska subtitle blocks. */
final class PgsSubtitles {
    private static final int MAX_PIXELS = 4 * 1024 * 1024;
    private static final int MAX_OBJECTS = 16;
    private final Map<Integer, int[]> palettes = new HashMap<>();
    private final Map<Integer, Graphic> objects = new HashMap<>();
    private final Map<Integer, PendingGraphic> pending = new HashMap<>();
    private final List<Display> displays = new ArrayList<>();
    private Composition composition;

    private static final class Graphic {
        final int width;
        final int height;
        final byte[] rle;

        Graphic(int width, int height, byte[] rle) {
            this.width = width;
            this.height = height;
            this.rle = rle;
        }
    }
    private static final class Crop {
        final int x;
        final int y;
        final int width;
        final int height;

        Crop(int x, int y, int width, int height) {
            this.x = x;
            this.y = y;
            this.width = width;
            this.height = height;
        }
    }
    private static final class Placement {
        final int id;
        final int x;
        final int y;
        final Crop crop;

        Placement(int id, int x, int y, Crop crop) {
            this.id = id;
            this.x = x;
            this.y = y;
            this.crop = crop;
        }
    }
    private static final class Composition {
        final long time;
        final long end;
        final int width;
        final int height;
        final int palette;
        final List<Placement> placements;

        Composition(long time, long end, int width, int height, int palette, List<Placement> placements) {
            this.time = time;
            this.end = end;
            this.width = width;
            this.height = height;
            this.palette = palette;
            this.placements = placements;
        }
    }
    private static final class Display {
        final long start;
        final long end;
        final Picture picture;

        Display(long start, long end, Picture picture) {
            this.start = start;
            this.end = end;
            this.picture = picture;
        }
    }
    private static final class Layer {
        final Graphic graphic;
        final int x;
        final int y;
        final Crop crop;

        Layer(Graphic graphic, int x, int y, Crop crop) {
            this.graphic = graphic;
            this.x = x;
            this.y = y;
            this.crop = crop;
        }
    }

    static final class Picture {
        final int width;
        final int height;
        private final int[] palette;
        private final List<Layer> layers;

        Picture(int width, int height, int[] palette, List<Layer> layers) {
            this.width = width;
            this.height = height;
            this.palette = palette;
            this.layers = layers;
        }

        List<Pixels> pixels() {
            List<Pixels> result = new ArrayList<>(layers.size());
            for (Layer layer : layers) {
                Graphic graphic = layer.graphic;
                Crop crop = layer.crop;
                int[] pixels = decode(graphic, palette, crop);
                if (pixels != null) result.add(new Pixels(layer.x, layer.y, crop.width, crop.height, pixels));
            }
            return result;
        }
    }

    static final class Pixels {
        final int x;
        final int y;
        final int width;
        final int height;
        final int[] argb;

        Pixels(int x, int y, int width, int height, int[] argb) {
            this.x = x;
            this.y = y;
            this.width = width;
            this.height = height;
            this.argb = argb;
        }
    }

    static final class Timeline {
        private final List<Display> displays;
        private final boolean hasPictures;

        Timeline(List<Display> displays) {
            displays.sort(Comparator.comparingLong(display -> display.start));
            this.displays = displays;
            hasPictures = displays.stream().anyMatch(display -> display.picture != null);
        }

        boolean isEmpty() { return !hasPictures; }

        Picture at(long time) {
            int low = 0, high = displays.size();
            while (low < high) {
                int mid = (low + high) >>> 1;
                if (displays.get(mid).start <= time) low = mid + 1;
                else high = mid;
            }
            if (low == 0) return null;
            Display display = displays.get(low - 1);
            return time < display.end ? display.picture : null;
        }
    }

    private static final class PendingGraphic {
        final int width;
        final int height;
        final byte[] rle;
        int position;

        PendingGraphic(int width, int height, int length) {
            this.width = width;
            this.height = height;
            rle = new byte[length];
        }
    }

    Timeline timeline() { return new Timeline(displays); }

    void accept(long time, long duration, byte[] packet) throws IOException {
        for (int offset = 0; offset < packet.length;) {
            if (packet.length - offset < 3) throw new IOException("Incomplete PGS segment");
            int type = u8(packet, offset);
            int size = u16(packet, offset + 1);
            offset += 3;
            if (size > packet.length - offset) throw new IOException("Incomplete PGS segment");
            switch (type) {
                case 0x14: palette(packet, offset, size); break;
                case 0x15: object(packet, offset, size); break;
                case 0x16: composition(time, duration, packet, offset, size); break;
                case 0x80: display(); break;
                default: break;
            }
            offset += size;
        }
    }

    private void palette(byte[] data, int start, int size) throws IOException {
        if (size < 2 || (size - 2) % 5 != 0) throw new IOException("Invalid PGS palette");
        int id = u8(data, start);
        int[] previous = palettes.get(id);
        int[] colors = previous == null ? new int[256] : previous.clone();
        for (int offset = start + 2; offset < start + size; offset += 5) {
            double y = (u8(data, offset + 1) - 16) * 255d / 219;
            double cr = (u8(data, offset + 2) - 128) * 255d / 224;
            double cb = (u8(data, offset + 3) - 128) * 255d / 224;
            int r = color(y + 1.5748 * cr);
            int g = color(y - 0.1873 * cb - 0.4681 * cr);
            int b = color(y + 1.8556 * cb);
            colors[u8(data, offset)] = (u8(data, offset + 4) << 24) | (r << 16) | (g << 8) | b;
        }
        palettes.put(id, colors);
    }

    private void object(byte[] data, int start, int size) throws IOException {
        if (size < 4) throw new IOException("Incomplete PGS object");
        int id = u16(data, start);
        int flags = u8(data, start + 3);
        int position = start + 4;
        int end = start + size;
        if ((flags & 0x80) != 0) {
            if (end - position < 7) throw new IOException("Incomplete PGS object header");
            int length = ((u8(data, position) << 16) | u16(data, position + 1)) - 4;
            int width = u16(data, position + 3), height = u16(data, position + 5);
            if (length <= 0 || length > 2 * 1024 * 1024 || width <= 0 || height <= 0
                    || width * (long) height > MAX_PIXELS) throw new IOException("Invalid PGS object size");
            if (!pending.containsKey(id) && pending.size() >= MAX_OBJECTS) {
                throw new IOException("Too many pending PGS objects");
            }
            pending.put(id, new PendingGraphic(width, height, length));
            position += 7;
        }
        PendingGraphic graphic = pending.get(id);
        if (graphic == null) throw new IOException("Missing PGS object header");
        int remaining = end - position;
        if (remaining > graphic.rle.length - graphic.position) throw new IOException("Invalid PGS object data");
        System.arraycopy(data, position, graphic.rle, graphic.position, remaining);
        graphic.position += remaining;
        if ((flags & 0x40) != 0) {
            if (graphic.position != graphic.rle.length) throw new IOException("Incomplete PGS object data");
            pending.remove(id);
            objects.put(id, new Graphic(graphic.width, graphic.height, graphic.rle));
        }
    }

    private void composition(long time, long duration, byte[] data, int start, int size) throws IOException {
        if (size < 11) throw new IOException("Incomplete PGS composition");
        if ((u8(data, start + 7) & 0x80) != 0) {
            objects.clear();
            pending.clear();
            palettes.clear();
        }
        int count = u8(data, start + 10);
        int width = u16(data, start), height = u16(data, start + 2);
        if (count > MAX_OBJECTS || width == 0 || height == 0) throw new IOException("Invalid PGS composition");
        List<Placement> placements = new ArrayList<>(count);
        int offset = start + 11;
        for (int i = 0; i < count; i++) {
            if (start + size - offset < 8) throw new IOException("Incomplete PGS composition object");
            int id = u16(data, offset);
            boolean cropped = (u8(data, offset + 3) & 0x80) != 0;
            int x = u16(data, offset + 4), y = u16(data, offset + 6);
            offset += 8;
            Crop crop = null;
            if (cropped) {
                if (start + size - offset < 8) throw new IOException("Incomplete PGS crop");
                crop = new Crop(u16(data, offset), u16(data, offset + 2), u16(data, offset + 4), u16(data, offset + 6));
                offset += 8;
            }
            placements.add(new Placement(id, x, y, crop));
        }
        long end = duration > 0 ? time + Math.min(duration, Long.MAX_VALUE - time) : Long.MAX_VALUE;
        composition = new Composition(time, end, width, height, u8(data, start + 9), placements);
    }

    private void display() throws IOException {
        if (composition == null) return;
        if (displays.size() >= 40_000) throw new IOException("Too many PGS captions");
        List<Layer> layers = new ArrayList<>();
        int[] palette = palettes.get(composition.palette);
        long pixels = 0;
        if (palette != null) {
            for (Placement placement : composition.placements) {
                Graphic graphic = objects.get(placement.id);
                if (graphic == null) continue;
                Crop crop = placement.crop == null ? new Crop(0, 0, graphic.width, graphic.height) : placement.crop;
                if (crop.width <= 0 || crop.height <= 0 || crop.x + crop.width > graphic.width
                        || crop.y + crop.height > graphic.height) continue;
                pixels += (long) crop.width * crop.height;
                if (pixels > MAX_PIXELS) throw new IOException("PGS composition exceeds pixel limit");
                layers.add(new Layer(graphic, placement.x, placement.y, crop));
            }
        }
        Picture picture = layers.isEmpty() ? null : new Picture(composition.width, composition.height, palette, layers);
        displays.add(new Display(composition.time, composition.end, picture));
        composition = null;
    }

    private static int[] decode(Graphic graphic, int[] palette, Crop crop) {
        int[] output = new int[crop.width * crop.height];
        byte[] rle = graphic.rle;
        int x = 0, y = 0;
        for (int offset = 0; offset < rle.length && y < graphic.height;) {
            int index = u8(rle, offset++);
            int run = 1;
            if (index == 0) {
                if (offset == rle.length) return null;
                int control = u8(rle, offset++);
                if (control == 0) {
                    y++;
                    x = 0;
                    continue;
                }
                run = control & 0x3F;
                if ((control & 0x40) != 0) {
                    if (offset == rle.length) return null;
                    run = (run << 8) | u8(rle, offset++);
                }
                if ((control & 0x80) != 0) {
                    if (offset == rle.length) return null;
                    index = u8(rle, offset++);
                }
            }
            if (run > graphic.width - x) return null;
            if (y >= crop.y && y < crop.y + crop.height) {
                int begin = Math.max(x, crop.x);
                int end = Math.min(x + run, crop.x + crop.width);
                if (begin < end) {
                    int row = (y - crop.y) * crop.width - crop.x;
                    Arrays.fill(output, row + begin, row + end, palette[index]);
                }
            }
            x += run;
        }
        return output;
    }

    private static int color(double value) { return (int) Math.round(Math.max(0, Math.min(255, value))); }
    private static int u8(byte[] data, int offset) { return data[offset] & 255; }
    private static int u16(byte[] data, int offset) { return (u8(data, offset) << 8) | u8(data, offset + 1); }
}
