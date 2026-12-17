package app.savegif;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.charset.StandardCharsets;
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
    void writesAGifHeaderAndPlaysTwoFrames() {
        int[] red = fill(8, 8, 0x00ff0000);
        int[] blue = fill(8, 8, 0x000000ff);
        byte[] gif = GifEncoder.encode(8, 8, new int[][] {red, blue}, 10, 16);
        String header = new String(gif, 0, 6, StandardCharsets.US_ASCII);
        assertEquals("GIF89a", header);
        assertTrue(gif[gif.length - 1] == 0x3b);
        assertTrue(gif.length > 32);
    }

    private static int[] fill(int width, int height, int rgb) {
        int[] pixels = new int[width * height];
        for (int i = 0; i < pixels.length; i++) {
            pixels[i] = rgb;
        }
        return pixels;
    }
}
