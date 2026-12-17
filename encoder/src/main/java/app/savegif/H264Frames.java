package app.savegif;

import java.io.File;
import java.io.IOException;
import org.jcodec.api.FrameGrab;
import org.jcodec.api.JCodecException;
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
        public final int[][] frames;

        public Clip(int width, int height, int[][] frames) {
            this.width = width;
            this.height = height;
            this.frames = frames;
        }
    }

    public static Clip clip(File file, int maxFrames, int maxWidth) throws IOException {
        int want = Math.max(1, maxFrames);
        int limit = Math.max(2, maxWidth);
        SeekableByteChannel channel = NIOUtils.readableChannel(file);
        try {
            int total = count(channel);
            if (total <= 0) return null;
            channel.setPosition(0);
            int keep = Math.min(want, total);
            boolean[] selected = new boolean[total];
            for (int index = 0; index < keep; index++) {
                selected[(int) ((long) index * total / keep)] = true;
            }
            FrameGrab grab = grab(channel);
            int[][] frames = new int[keep][];
            int width = 0;
            int height = 0;
            int stored = 0;
            for (int index = 0; index < total; index++) {
                Picture picture = grab.getNativeFrame();
                if (picture == null) break;
                if (!selected[index]) continue;
                int[] argb = argb(picture, limit);
                if (width == 0) {
                    width = scaledWidth(picture, limit);
                    height = scaledHeight(picture, limit);
                }
                if (argb.length != width * height) {
                    argb = fit(argb, scaledWidth(picture, limit), scaledHeight(picture, limit), width, height);
                }
                frames[stored++] = argb;
            }
            if (stored == 0 || width <= 0 || height <= 0) return null;
            if (stored != frames.length) {
                int[][] trimmed = new int[stored][];
                System.arraycopy(frames, 0, trimmed, 0, stored);
                frames = trimmed;
            }
            return new Clip(width, height, frames);
        } catch (JCodecException error) {
            throw new IOException(error.getMessage(), error);
        } finally {
            NIOUtils.closeQuietly(channel);
        }
    }

    private static int count(SeekableByteChannel channel) throws IOException, JCodecException {
        FrameGrab grab = grab(channel);
        int total = 0;
        while (grab.getNativeFrame() != null) {
            total++;
            if (total >= 600) break;
        }
        return total;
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
