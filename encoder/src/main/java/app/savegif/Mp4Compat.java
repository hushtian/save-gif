package app.savegif;

import java.nio.charset.StandardCharsets;

public final class Mp4Compat {
    private Mp4Compat() {}

    /**
     * Some Android builds refuse an MP4 whose major brand is iso5 or iso6, which is what X uses
     * for GIF videos. Rewriting that brand to isom lets the phone decoder open the same file.
     * Returns true when the header bytes were changed.
     */
    public static boolean normalizeBrand(byte[] header) {
        if (header == null || header.length < 12) {
            return false;
        }
        if (header[4] != 'f' || header[5] != 't' || header[6] != 'y' || header[7] != 'p') {
            return false;
        }
        String brand = new String(header, 8, 4, StandardCharsets.US_ASCII);
        if (!brand.equals("iso4") && !brand.equals("iso5") && !brand.equals("iso6")
                && !brand.equals("iso8") && !brand.equals("iso9")
                && !brand.equals("dash") && !brand.equals("msdh") && !brand.equals("msix")) {
            return false;
        }
        header[8] = 'i';
        header[9] = 's';
        header[10] = 'o';
        header[11] = 'm';
        return true;
    }
}
