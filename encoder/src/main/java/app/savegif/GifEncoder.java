package app.savegif;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.Arrays;

/**
 * Encodes ARGB frames into an animated GIF. Color count must be a power of two
 * from 2 through 256. Frames are row-major 0xAARRGGBB pixels.
 */
public final class GifEncoder {
    private GifEncoder() {}

    public static byte[] encode(int width, int height, int[][] frames, int delayCs, int colorCount) {
        if (width <= 0 || height <= 0 || frames == null || frames.length == 0) {
            throw new IllegalArgumentException("empty frames");
        }
        if (colorCount < 2 || colorCount > 256 || Integer.bitCount(colorCount) != 1) {
            throw new IllegalArgumentException("color count");
        }
        int delay = Math.max(2, delayCs);
        int[] palette = palette(frames, width, height, colorCount);
        int[] nearest = nearestTable(palette);
        int sizeField = Integer.numberOfTrailingZeros(colorCount) - 1;
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try {
            out.write(new byte[] {'G', 'I', 'F', '8', '9', 'a'});
            writeShort(out, width);
            writeShort(out, height);
            out.write(0x80 | (7 << 4) | sizeField);
            out.write(0);
            out.write(0);
            writePalette(out, palette, colorCount);
            out.write(new byte[] {
                    0x21, (byte) 0xff, 0x0b,
                    'N', 'E', 'T', 'S', 'C', 'A', 'P', 'E', '2', '.', '0',
                    0x03, 0x01, 0x00, 0x00, 0x00
            });
            int minCodeSize = Math.max(2, Integer.numberOfTrailingZeros(colorCount));
            byte[] indices = new byte[width * height];
            for (int[] frame : frames) {
                if (frame.length < width * height) {
                    throw new IllegalArgumentException("short frame");
                }
                mapFrame(frame, width, height, palette, nearest, indices);
                out.write(0x21);
                out.write(0xf9);
                out.write(0x04);
                out.write(0x04);
                writeShort(out, delay);
                out.write(0);
                out.write(0);
                out.write(0x2c);
                writeShort(out, 0);
                writeShort(out, 0);
                writeShort(out, width);
                writeShort(out, height);
                out.write(0);
                byte[] lzw = lzw(indices, minCodeSize);
                out.write(minCodeSize);
                int offset = 0;
                while (offset < lzw.length) {
                    int n = Math.min(255, lzw.length - offset);
                    out.write(n);
                    out.write(lzw, offset, n);
                    offset += n;
                }
                out.write(0);
            }
            out.write(0x3b);
        } catch (IOException error) {
            throw new IllegalStateException(error);
        }
        return out.toByteArray();
    }

    private static void mapFrame(
            int[] frame, int width, int height, int[] palette, int[] nearest, byte[] indices) {
        int[] errorR = new int[width + 2];
        int[] errorG = new int[width + 2];
        int[] errorB = new int[width + 2];
        int[] nextR = new int[width + 2];
        int[] nextG = new int[width + 2];
        int[] nextB = new int[width + 2];
        for (int y = 0; y < height; y++) {
            for (int x = 0; x < width; x++) {
                int rgb = frame[y * width + x];
                int r = clamp(((rgb >> 16) & 0xff) + errorR[x + 1] / 16);
                int g = clamp(((rgb >> 8) & 0xff) + errorG[x + 1] / 16);
                int b = clamp((rgb & 0xff) + errorB[x + 1] / 16);
                int bucket = ((r >> 3) << 10) | ((g >> 3) << 5) | (b >> 3);
                int index = nearest[bucket];
                indices[y * width + x] = (byte) index;
                int chosen = palette[index];
                int errR = r - ((chosen >> 16) & 0xff);
                int errG = g - ((chosen >> 8) & 0xff);
                int errB = b - (chosen & 0xff);
                addError(errorR, errorG, errorB, x + 2, errR, errG, errB, 7);
                addError(nextR, nextG, nextB, x, errR, errG, errB, 3);
                addError(nextR, nextG, nextB, x + 1, errR, errG, errB, 5);
                addError(nextR, nextG, nextB, x + 2, errR, errG, errB, 1);
            }
            int[] swapR = errorR;
            errorR = nextR;
            nextR = swapR;
            int[] swapG = errorG;
            errorG = nextG;
            nextG = swapG;
            int[] swapB = errorB;
            errorB = nextB;
            nextB = swapB;
            java.util.Arrays.fill(nextR, 0);
            java.util.Arrays.fill(nextG, 0);
            java.util.Arrays.fill(nextB, 0);
        }
    }

    private static void addError(int[] r, int[] g, int[] b, int x, int errR, int errG, int errB, int weight) {
        r[x] += errR * weight;
        g[x] += errG * weight;
        b[x] += errB * weight;
    }

    private static int clamp(int value) {
        if (value < 0) {
            return 0;
        }
        if (value > 255) {
            return 255;
        }
        return value;
    }

    private static int[] palette(int[][] frames, int width, int height, int colorCount) {
        int pixels = width * height;
        int sampleCap = 24_000;
        int step = Math.max(1, (pixels * frames.length) / sampleCap);
        int[] samples = new int[Math.max(1, (pixels * frames.length + step - 1) / step)];
        int n = 0;
        int seen = 0;
        for (int[] frame : frames) {
            int limit = Math.min(frame.length, pixels);
            for (int i = 0; i < limit; i++) {
                if (seen % step == 0) {
                    samples[n++] = frame[i] & 0x00ffffff;
                }
                seen++;
            }
        }
        samples = Arrays.copyOf(samples, Math.max(1, n));
        return medianCut(samples, colorCount);
    }

    private static int[] medianCut(int[] samples, int colorCount) {
        int[][] boxes = new int[colorCount][];
        int[] ranges = new int[colorCount];
        boxes[0] = samples;
        ranges[0] = channelRange(samples);
        int boxCount = 1;
        while (boxCount < colorCount) {
            int splitAt = -1;
            int widest = 0;
            for (int i = 0; i < boxCount; i++) {
                if (boxes[i].length > 1 && ranges[i] > widest) {
                    widest = ranges[i];
                    splitAt = i;
                }
            }
            if (splitAt < 0) {
                break;
            }
            int[] box = boxes[splitAt];
            int channel = widestChannel(box);
            sortByChannel(box, channel);
            int mid = box.length / 2;
            int[] left = Arrays.copyOfRange(box, 0, mid);
            int[] right = Arrays.copyOfRange(box, mid, box.length);
            boxes[splitAt] = left;
            ranges[splitAt] = channelRange(left);
            boxes[boxCount] = right;
            ranges[boxCount] = channelRange(right);
            boxCount++;
        }
        int[] palette = new int[colorCount];
        for (int i = 0; i < colorCount; i++) {
            int[] box = i < boxCount ? boxes[i] : boxes[boxCount - 1];
            long r = 0;
            long g = 0;
            long b = 0;
            for (int color : box) {
                r += (color >> 16) & 0xff;
                g += (color >> 8) & 0xff;
                b += color & 0xff;
            }
            int size = Math.max(1, box.length);
            palette[i] = (int) (((r / size) << 16) | ((g / size) << 8) | (b / size));
        }
        return palette;
    }

    private static int channelRange(int[] colors) {
        return range(colors, 16) + range(colors, 8) + range(colors, 0);
    }

    private static int widestChannel(int[] colors) {
        int red = range(colors, 16);
        int green = range(colors, 8);
        int blue = range(colors, 0);
        if (red >= green && red >= blue) {
            return 16;
        }
        if (green >= blue) {
            return 8;
        }
        return 0;
    }

    private static int range(int[] colors, int shift) {
        int min = 255;
        int max = 0;
        for (int color : colors) {
            int value = (color >> shift) & 0xff;
            if (value < min) {
                min = value;
            }
            if (value > max) {
                max = value;
            }
        }
        return max - min;
    }

    private static void sortByChannel(int[] colors, int shift) {
        int[] keys = new int[colors.length];
        for (int i = 0; i < colors.length; i++) {
            keys[i] = ((colors[i] >> shift) & 0xff) * colors.length + i;
        }
        Arrays.sort(keys);
        int[] sorted = new int[colors.length];
        for (int i = 0; i < colors.length; i++) {
            sorted[i] = colors[keys[i] % colors.length];
        }
        System.arraycopy(sorted, 0, colors, 0, colors.length);
    }

    private static int[] nearestTable(int[] palette) {
        int[] table = new int[32 * 32 * 32];
        for (int r = 0; r < 32; r++) {
            for (int g = 0; g < 32; g++) {
                for (int b = 0; b < 32; b++) {
                    int rgb = (r << 19) | (g << 11) | (b << 3);
                    table[(r << 10) | (g << 5) | b] = nearest(palette, rgb);
                }
            }
        }
        return table;
    }

    private static int nearest(int[] palette, int rgb) {
        int best = 0;
        int bestDist = Integer.MAX_VALUE;
        int r = (rgb >> 16) & 0xff;
        int g = (rgb >> 8) & 0xff;
        int b = rgb & 0xff;
        for (int i = 0; i < palette.length; i++) {
            int color = palette[i];
            int dr = r - ((color >> 16) & 0xff);
            int dg = g - ((color >> 8) & 0xff);
            int db = b - (color & 0xff);
            int dist = dr * dr + dg * dg + db * db;
            if (dist < bestDist) {
                bestDist = dist;
                best = i;
            }
        }
        return best;
    }

    private static void writePalette(ByteArrayOutputStream out, int[] palette, int colorCount) {
        for (int i = 0; i < colorCount; i++) {
            int color = palette[i];
            out.write((color >> 16) & 0xff);
            out.write((color >> 8) & 0xff);
            out.write(color & 0xff);
        }
    }

    private static byte[] lzw(byte[] indices, int minCodeSize) {
        int clear = 1 << minCodeSize;
        int eoi = clear + 1;
        int[] codeSize = {minCodeSize + 1};
        int[] maxCode = {(1 << codeSize[0]) - 1};
        int[] nextCode = {eoi + 1};
        boolean[] clearing = {false};
        IntMap dict = new IntMap();
        BitPacker bits = new BitPacker();
        emit(bits, clear, codeSize, maxCode, nextCode, clearing, eoi);
        int prefix = indices[0] & 0xff;
        for (int i = 1; i < indices.length; i++) {
            int suffix = indices[i] & 0xff;
            int found = dict.get(prefix, suffix);
            if (found >= 0) {
                prefix = found;
                continue;
            }
            emit(bits, prefix, codeSize, maxCode, nextCode, clearing, eoi);
            if (nextCode[0] < 4096) {
                dict.put(prefix, suffix, nextCode[0]);
                nextCode[0]++;
            } else {
                clearing[0] = true;
                dict.clear();
                nextCode[0] = eoi + 1;
                emit(bits, clear, codeSize, maxCode, nextCode, clearing, eoi);
            }
            prefix = suffix;
        }
        emit(bits, prefix, codeSize, maxCode, nextCode, clearing, eoi);
        emit(bits, eoi, codeSize, maxCode, nextCode, clearing, eoi);
        return bits.toByteArray();
    }

    private static void emit(
            BitPacker bits,
            int code,
            int[] codeSize,
            int[] maxCode,
            int[] nextCode,
            boolean[] clearing,
            int eoi) {
        bits.write(code, codeSize[0]);
        if (nextCode[0] > maxCode[0] || clearing[0]) {
            if (clearing[0]) {
                codeSize[0] = Integer.numberOfTrailingZeros(Integer.highestOneBit(eoi - 1)) + 1;
                maxCode[0] = (1 << codeSize[0]) - 1;
                clearing[0] = false;
            } else {
                codeSize[0]++;
                maxCode[0] = codeSize[0] == 12 ? 4096 : (1 << codeSize[0]) - 1;
            }
        }
        if (code == eoi) {
            bits.flush();
        }
    }

    private static void writeShort(ByteArrayOutputStream out, int value) {
        out.write(value & 0xff);
        out.write((value >> 8) & 0xff);
    }

    private static final class BitPacker {
        private int acc;
        private int bits;
        private final ByteArrayOutputStream raw = new ByteArrayOutputStream();

        void write(int code, int size) {
            acc |= code << bits;
            bits += size;
            while (bits >= 8) {
                raw.write(acc & 0xff);
                acc >>>= 8;
                bits -= 8;
            }
        }

        void flush() {
            if (bits > 0) {
                raw.write(acc & 0xff);
            }
        }

        byte[] toByteArray() {
            return raw.toByteArray();
        }
    }

    /** Open-address map from (prefix, suffix) to a GIF code. */
    private static final class IntMap {
        private int[] keys = new int[1024];
        private int[] values = new int[1024];
        private int mask = keys.length - 1;

        IntMap() {
            Arrays.fill(keys, -1);
        }

        int get(int prefix, int suffix) {
            int key = (prefix << 8) | suffix;
            int slot = key & mask;
            while (true) {
                int found = keys[slot];
                if (found == key) {
                    return values[slot];
                }
                if (found < 0) {
                    return -1;
                }
                slot = (slot + 1) & mask;
            }
        }

        void put(int prefix, int suffix, int code) {
            if (size() * 2 > keys.length) {
                grow();
            }
            insert(keys, values, mask, (prefix << 8) | suffix, code);
        }

        void clear() {
            Arrays.fill(keys, -1);
        }

        private int size() {
            int count = 0;
            for (int key : keys) {
                if (key >= 0) {
                    count++;
                }
            }
            return count;
        }

        private void grow() {
            int[] nextKeys = new int[keys.length * 2];
            int[] nextValues = new int[values.length * 2];
            Arrays.fill(nextKeys, -1);
            int nextMask = nextKeys.length - 1;
            for (int i = 0; i < keys.length; i++) {
                if (keys[i] >= 0) {
                    insert(nextKeys, nextValues, nextMask, keys[i], values[i]);
                }
            }
            keys = nextKeys;
            values = nextValues;
            mask = nextMask;
        }

        private static void insert(int[] keys, int[] values, int mask, int key, int code) {
            int slot = key & mask;
            while (keys[slot] >= 0) {
                slot = (slot + 1) & mask;
            }
            keys[slot] = key;
            values[slot] = code;
        }
    }
}
