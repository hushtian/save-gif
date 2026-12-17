package app.savegif;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.util.HashSet;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;

class EncoderTest {
    @Test
    void parsesStatusLinksFromSurroundingText() {
        XLink link = XLink.parse(
                "看看 https://x.com/Jan21_27/status/2133054748484112821/photo/1 这个");
        assertNotNull(link);
        assertEquals("Jan21_27", link.screenName);
        assertEquals("2133054748484112821", link.id);
        assertEquals(Integer.valueOf(1), link.index);
        assertEquals("https://x.com/Jan21_27/status/2133054748484112821/photo/1", link.display);
    }

    @Test
    void rejectsUnrelatedText() {
        assertEquals(null, XLink.parse("https://example.com/not-a-post"));
    }

    @Test
    void rewritesTwitterGifBrandSoAndroidCanOpenIt() {
        byte[] header = new byte[] {
            0, 0, 0, 24,
            'f', 't', 'y', 'p',
            'i', 's', 'o', '5',
            0, 0, 2, 0,
            'i', 's', 'o', '6',
            'm', 'p', '4', '1'
        };
        assertTrue(Mp4Compat.normalizeBrand(header));
        assertEquals("isom", new String(header, 8, 4, StandardCharsets.US_ASCII));
        assertEquals("mp41", new String(header, 20, 4, StandardCharsets.US_ASCII));
        assertTrue(!Mp4Compat.normalizeBrand(header));
    }

    @Test
    void buildsTheSameSyndicationTokenAsTheXEmbed() {
        assertEquals("5656t3xn9si", Syndication.token("2133054748484112821"));
        assertTrue(Syndication.url("2133054748484112821").startsWith("https://cdn.syndication.twimg.com/tweet-result?id="));
    }

    @Test
    void writesAGifHeaderAndPlaysTwoFrames() {
        int[] red = fill(8, 8, 0x00ff0000);
        int[] blue = fill(8, 8, 0x000000ff);
        byte[] gif = GifEncoder.encode(8, 8, new int[][] {red, blue}, 10, 16);
        String header = new String(gif, 0, 6, StandardCharsets.US_ASCII);
        assertEquals("GIF89a", header);
        assertTrue(gif[gif.length - 1] == 0x3b);
        assertTrue(gif.length > 32);
    }

    @Test
    void decodesAnXGifVideoWhenTheSampleIsPresent() throws Exception {
        File sample = new File("/tmp/jcodec-test/sample.mp4");
        Assumptions.assumeTrue(sample.isFile());
        H264Frames.Clip clip = H264Frames.clip(sample, 90, 160);
        assertNotNull(clip);
        assertEquals(65, clip.frames.length);
        assertEquals(6, clip.delayCs);
        assertTrue(clip.width <= 360 && clip.width >= 2);
        assertTrue(clip.height >= 2);
        HashSet<Integer> colors = new HashSet<>();
        for (int i = 0; i < clip.frames[1].length; i += 17) {
            colors.add(clip.frames[1][i]);
        }
        assertTrue(colors.size() > 8);
        byte[] gif = GifEncoder.encode(clip.width, clip.height, clip.frames, 12, 128);
        assertEquals("GIF89a", new String(gif, 0, 6, StandardCharsets.US_ASCII));
    }

    private static int[] fill(int width, int height, int rgb) {
        int[] pixels = new int[width * height];
        for (int i = 0; i < pixels.length; i++) {
            pixels[i] = rgb;
        }
        return pixels;
    }
}
