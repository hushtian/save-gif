package app.savegif;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Comparator;
import org.jcodec.api.FrameGrab;
import org.jcodec.api.JCodecException;
import org.jcodec.api.PictureWithMetadata;
import org.jcodec.common.io.NIOUtils;
import org.jcodec.common.io.SeekableByteChannel;
import org.jcodec.common.model.ColorSpace;
import org.jcodec.common.model.Picture;
import org.jcodec.scale.Yuv420jToRgb;
import org.jcodec.scale.Yuv420pToRgb;

/**
 * Decodes an H.264 MP4 inside the app. Phone decoders often return no picture
 * for the short videos X uses as GIFs.
 */
public final class H264Frames {
    private H264Frames() {}

    public static final class Clip {
        public final int width;
        public final int height;
        public final int delayCs;
        public final int[][] frames;

        public Clip(int width, int height, int delayCs, int[][] frames) {
            this.width = width;
            this.height = height;
            this.delayCs = delayCs;
            this.frames = frames;
        }
    }

    private static final class Mark {
        final double timestamp;
        final double duration;

        Mark(double timestamp, double duration) {
            this.timestamp = timestamp;
            this.duration = duration;
        }
    }

    public static Clip clip(File file, int maxFrames, int maxWidth) throws IOException {
        int want = Math.max(1, maxFrames);
        int limit = Math.max(2, maxWidth);
        SeekableByteChannel channel = NIOUtils.readableChannel(file);
        try {
            ArrayList<Mark> marks = marks(channel);
            if (marks.isEmpty()) return null;
            int[] slots = slots(marks, want);
            int keep = 0;
            for (int slot : slots) if (slot >= 0) keep++;
            if (keep == 0) return null;
            channel.setPosition(0);
            FrameGrab grab = grab(channel);
            int[][] frames = new int[keep][];
            int width = 0;
            int height = 0;
            int seen = 0;
            int stored = 0;
            PictureWithMetadata next;
            while (stored < keep && (next = grab.getNativeFrameWithMetadata()) != null) {
                int slot = seen < slots.length ? slots[seen] : -1;
                if (slot >= 0) {
                    int[] argb = argb(next.getPicture(), limit);
                    if (width == 0) {
                        width = scaledWidth(next.getPicture(), limit);
                        height = scaledHeight(next.getPicture(), limit);
                    }
                    if (argb.length != width * height) {
                        argb = fit(
                                argb,
                                scaledWidth(next.getPicture(), limit),
                                scaledHeight(next.getPicture(), limit),
                                width,
                                height);
                    }
                    frames[slot] = argb;
                    stored++;
                }
                seen++;
                if (seen >= 600) break;
            }
            if (stored == 0 || width <= 0 || height <= 0) return null;
            if (stored != frames.length) {
                int[][] trimmed = new int[stored][];
                int count = 0;
                for (int[] frame : frames) {
                    if (frame != null) trimmed[count++] = frame;
                }
                if (count == 0) return null;
                frames = count == trimmed.length ? trimmed : java.util.Arrays.copyOf(trimmed, count);
            }
            return new Clip(width, height, delayCs(marks, frames.length), frames);
        } catch (JCodecException error) {
            throw new IOException(error.getMessage(), error);
        } finally {
            NIOUtils.closeQuietly(channel);
        }
    }

    private static ArrayList<Mark> marks(SeekableByteChannel channel) throws IOException, JCodecException {
        FrameGrab grab = grab(channel);
        ArrayList<Mark> marks = new ArrayList<>();
        PictureWithMetadata frame;
        while ((frame = grab.getNativeFrameWithMetadata()) != null && marks.size() < 600) {
            marks.add(new Mark(frame.getTimestamp(), frame.getDuration()));
        }
        return marks;
    }

    /** Output position for each decode index, or -1 when that frame is dropped. */
    private static int[] slots(ArrayList<Mark> marks, int want) {
        Integer[] order = new Integer[marks.size()];
        for (int i = 0; i < order.length; i++) order[i] = i;
        java.util.Arrays.sort(order, Comparator.comparingDouble(index -> marks.get(index).timestamp));
        int keep = Math.min(want, order.length);
        int[] slots = new int[marks.size()];
        java.util.Arrays.fill(slots, -1);
        int previous = -1;
        int stored = 0;
        for (int i = 0; i < keep; i++) {
            int index = (int) ((long) i * order.length / keep);
            if (index <= previous) index = previous + 1;
            if (index >= order.length) break;
            previous = index;
            slots[order[index]] = stored++;
        }
        return slots;
    }

    private static int delayCs(ArrayList<Mark> marks, int kept) {
        double start = Double.POSITIVE_INFINITY;
        double end = 0;
        for (Mark mark : marks) {
            if (mark.timestamp < start) start = mark.timestamp;
            double stop = mark.timestamp + Math.max(0, mark.duration);
            if (stop > end) end = stop;
        }
        double span = end - start;
        if (span < 0.02) span = kept * 0.06;
        int delay = (int) Math.round(span / Math.max(1, kept) * 100.0);
        if (delay < 2) return 2;
        if (delay > 50) return 50;
        return delay;
    }

    private static FrameGrab grab(SeekableByteChannel channel) throws IOException, JCodecException {
        return FrameGrab.createFrameGrab(channel);
    }

    private static int[] argb(Picture picture, int maxWidth) {
        Picture cropped = picture.cropped();
        int sourceWidth = Math.max(1, cropped.getWidth());
        int sourceHeight = Math.max(1, cropped.getHeight());
        Picture rgb = Picture.create(sourceWidth, sourceHeight, ColorSpace.RGB);
        if (cropped.getColor() == ColorSpace.YUV420J) {
            new Yuv420jToRgb().transform(cropped, rgb);
        } else {
            new Yuv420pToRgb().transform(cropped, rgb);
        }
        byte[] packed = rgb.getPlaneData(0);
        int stride = sourceWidth * 3;
        int width = Math.max(1, Math.min(sourceWidth, maxWidth));
        int height = Math.max(1, sourceHeight * width / sourceWidth);
        int[] pixels = new int[width * height];
        for (int y = 0; y < height; y++) {
            int yStart = y * sourceHeight / height;
            int yEnd = Math.max(yStart + 1, (y + 1) * sourceHeight / height);
            for (int x = 0; x < width; x++) {
                int xStart = x * sourceWidth / width;
                int xEnd = Math.max(xStart + 1, (x + 1) * sourceWidth / width);
                long red = 0;
                long green = 0;
                long blue = 0;
                int count = 0;
                for (int sy = yStart; sy < yEnd; sy++) {
                    int row = sy * stride;
                    for (int sx = xStart; sx < xEnd; sx++) {
                        int offset = row + sx * 3;
                        red += (packed[offset] + 128) & 0xff;
                        green += (packed[offset + 1] + 128) & 0xff;
                        blue += (packed[offset + 2] + 128) & 0xff;
                        count++;
                    }
                }
                int r = (int) (red / count);
                int g = (int) (green / count);
                int b = (int) (blue / count);
                pixels[y * width + x] = 0xff000000 | (r << 16) | (g << 8) | b;
            }
        }
        return pixels;
    }

    private static int scaledWidth(Picture picture, int maxWidth) {
        int source = Math.max(1, picture.getCroppedWidth());
        return Math.max(1, Math.min(source, maxWidth));
    }

    private static int scaledHeight(Picture picture, int maxWidth) {
        int sourceWidth = Math.max(1, picture.getCroppedWidth());
        int sourceHeight = Math.max(1, picture.getCroppedHeight());
        int width = scaledWidth(picture, maxWidth);
        return Math.max(1, sourceHeight * width / sourceWidth);
    }

    private static int[] fit(int[] source, int sourceWidth, int sourceHeight, int width, int height) {
        int[] pixels = new int[width * height];
        for (int y = 0; y < height; y++) {
            int sy = Math.min(sourceHeight - 1, y * sourceHeight / height);
            for (int x = 0; x < width; x++) {
                int sx = Math.min(sourceWidth - 1, x * sourceWidth / width);
                pixels[y * width + x] = source[sy * sourceWidth + sx];
            }
        }
        return pixels;
    }

}
