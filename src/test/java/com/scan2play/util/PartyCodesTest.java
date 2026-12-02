package com.scan2play.util;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/** A party's code as a guest types it: from a sheet, a TV, a phone's keyboard, or the whole link pasted. */
class PartyCodesTest {

    @Test
    void theCode_inCapitals_whateverTheKeyboard() {
        assertThat(PartyCodes.typed("7k2xb")).isEqualTo("7K2XB");
        assertThat(PartyCodes.typed("  7K2XB \n")).isEqualTo("7K2XB");
        assertThat(PartyCodes.typed("demo")).as("the demo's code, four letters").isEqualTo("DEMO");
    }

    @Test
    void aCodeCopiedInParts_isOneCode() {
        assertThat(PartyCodes.typed("7K2 XB")).isEqualTo("7K2XB");
        assertThat(PartyCodes.typed("7k2-xb")).isEqualTo("7K2XB");
        assertThat(PartyCodes.typed("7K2\u00A0XB")).as("a messenger's no-break space").isEqualTo("7K2XB");
        assertThat(PartyCodes.typed("7K2XB.")).as("a sentence's full stop").isEqualTo("7K2XB");
    }

    @Test
    void theGuestsLinkPasted_givesItsCode() {
        assertThat(PartyCodes.typed("https://www.scan2play.com.pl/p/7K2XB")).isEqualTo("7K2XB");
        assertThat(PartyCodes.typed("scan2play.com.pl/p/7k2xb?lang=en#top")).isEqualTo("7K2XB");
        assertThat(PartyCodes.typed("www.scan2play.com.pl/P/7K2XB/")).isEqualTo("7K2XB");
    }

    /** Nothing but letters and digits, at most ten, ever comes out: what follows "/p/" in a redirect stays ours. */
    @Test
    void whatCannotBeACode_isNone() {
        for (String typed : new String[] {null, "", "   ", "7K2X!", "<b>7K2XB</b>", "//evil.example", "7K2XB\\evil",
                "ABCDEFGHIJK", "kod: 7K2XB", "https://evil.example/x"}) {
            assertThat(PartyCodes.typed(typed)).as(String.valueOf(typed)).isEmpty();
        }
    }

    /** O / 0 and I / 1 read the other way round: every other reading of the code, never the code itself, never a longer word. */
    @Test
    void theReadingsALookMixesUp_areEveryOtherOne() {
        assertThat(PartyCodes.lookalikeReadings("7K2XB")).isEmpty();
        assertThat(PartyCodes.lookalikeReadings("7KOXB")).containsExactly("7K0XB");
        assertThat(PartyCodes.lookalikeReadings("1O")).containsExactlyInAnyOrder("10", "IO", "I0");
        assertThat(PartyCodes.lookalikeReadings("O0I1O")).hasSize(31).doesNotContain("O0I1O").doesNotHaveDuplicates()
                .allMatch(code -> code.matches("[O0I1]{5}"));
        assertThat(PartyCodes.lookalikeReadings("O0I1OO")).as("longer than a party's code").isEmpty();
        assertThat(PartyCodes.lookalikeReadings(null)).isEmpty();
    }
}
