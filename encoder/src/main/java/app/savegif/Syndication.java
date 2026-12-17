package app.savegif;

/** Address of X's public post endpoint. The token matches the page embed. */
public final class Syndication {
    private Syndication() {}

    public static String url(String id) {
        return "https://cdn.syndication.twimg.com/tweet-result?id=" + id + "&token=" + token(id);
    }

    public static String token(String id) {
        double value = (Double.parseDouble(id) / 1e15d) * Math.PI;
        long integer = (long) value;
        double fraction = value - integer;
        StringBuilder raw = new StringBuilder(Long.toString(integer, 36));
        raw.append('.');
        for (int i = 0; i < 8; i++) {
            fraction *= 36.0d;
            int digit = (int) (fraction + 1e-8d);
            if (digit < 0) digit = 0;
            if (digit > 35) digit = 35;
            raw.append(Character.forDigit(digit, 36));
            fraction -= digit;
        }
        return raw.toString().replaceAll("0+|\\.", "");
    }
}
