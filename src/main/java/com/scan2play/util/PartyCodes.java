package com.scan2play.util;

import java.util.Locale;
import java.util.regex.Pattern;

/**
 * A party's code as a guest types it — copied from a poster, a sheet written with a marker, a TV, or pasted as the whole link: the
 * code alone, upper case (the codes are; a phone's keyboard types lower case), or empty when it cannot be one.
 */
public final class PartyCodes {

    /** What may follow {@code /p/} — the codes of {@link CodeGenerator}, the demo's {@code DEMO}; never more, so a redirect to it stays ours. */
    private static final Pattern CODE = Pattern.compile("[A-Z0-9]{1,10}");
    /** The guests' link inside what was pasted: the code after the last {@code /p/}. */
    private static final Pattern LINK = Pattern.compile("(?i).*/p/([^/?#]*).*");
    /** Kept apart by a person, not by the code: spaces and dashes ("7K2 XB", "7K2-XB"). */
    private static final Pattern SEPARATORS = Pattern.compile("[\\s\\-]+");

    private PartyCodes() {
    }

    /** The code in what a guest typed or pasted, upper case; empty when there is none. */
    public static String typed(String raw) {
        if (raw == null) {
            return "";
        }
        String text = raw.strip();
        var link = LINK.matcher(text);
        if (link.matches()) {
            text = link.group(1);
        }
        String code = SEPARATORS.matcher(text).replaceAll("").toUpperCase(Locale.ROOT);
        return CODE.matcher(code).matches() ? code : "";
    }

    /**
     * Whether a code holds a character a guest may have read for another — O and 0, I and 1: the codes given before
     * {@link CodeGenerator#NEW_CODE_CHARACTERS} may hold them.
     */
    public static boolean hasLookalikes(String code) {
        return code != null && code.chars().anyMatch(c -> c == 'O' || c == '0' || c == 'I' || c == '1');
    }
}
