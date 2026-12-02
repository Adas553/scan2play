package com.scan2play.util;

import java.util.ArrayList;
import java.util.List;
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
    /**
     * Kept apart by a person, not by the code: spaces of any kind (a messenger pastes a no-break space), dashes ("7K2 XB", "7K2-XB"),
     * and a sentence's full stop after it ("7K2XB.").
     */
    private static final Pattern SEPARATORS = Pattern.compile("[\\s\\p{Z}\\-.]+");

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
     * The other readings of a code with O / 0 or I / 1 in it — characters a guest may have read for one another (the codes given
     * before {@link CodeGenerator#NEW_CODE_CHARACTERS} may hold them): each of those as itself or as its lookalike, the code
     * itself left out: at most 2^5 - 1 = 31, one query's worth. Empty for a code longer than {@link CodeGenerator#CODE_LENGTH}: the
     * parties' codes are that long.
     */
    public static List<String> lookalikeReadings(String code) {
        if (code == null || code.length() > CodeGenerator.CODE_LENGTH) {
            return List.of();
        }
        List<String> readings = new ArrayList<>(List.of(""));
        for (char c : code.toCharArray()) {
            char other = switch (c) {
                case 'O' -> '0';
                case '0' -> 'O';
                case 'I' -> '1';
                case '1' -> 'I';
                default -> c;
            };
            List<String> next = new ArrayList<>(readings.size() * (other == c ? 1 : 2));
            for (String start : readings) {
                next.add(start + c);
                if (other != c) {
                    next.add(start + other);
                }
            }
            readings = next;
        }
        readings.remove(code);
        return readings;
    }
}
