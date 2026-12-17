package app.savegif;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** An X or Twitter status link, including an optional photo or video index. */
public final class XLink {
    private static final Pattern STATUS = Pattern.compile(
            "(?:https?://)?(?:www\\.|mobile\\.)?(?:x|twitter)\\.com/([A-Za-z0-9_]{1,15}|i)/status/(\\d{5,22})(?:/(?:photo|video)/(\\d{1,2}))?",
            Pattern.CASE_INSENSITIVE);

    public final String screenName;
    public final String id;
    public final Integer index;
    public final String display;

    private XLink(String screenName, String id, Integer index, String display) {
        this.screenName = screenName;
        this.id = id;
        this.index = index;
        this.display = display;
    }

    public static XLink parse(String input) {
        if (input == null) {
            return null;
        }
        Matcher matcher = STATUS.matcher(input.trim());
        if (!matcher.find()) {
            return null;
        }
        String rawName = matcher.group(1);
        String id = matcher.group(2);
        String indexRaw = matcher.group(3);
        String screenName = rawName.equalsIgnoreCase("i") ? null : rawName;
        Integer index = null;
        if (indexRaw != null) {
            int value = Integer.parseInt(indexRaw);
            if (value < 1 || value > 20) {
                return null;
            }
            index = value;
        }
        String base = screenName == null
                ? "https://x.com/i/status/" + id
                : "https://x.com/" + screenName + "/status/" + id;
        String display = index == null ? base : base + "/photo/" + index;
        return new XLink(screenName, id, index, display);
    }
}
