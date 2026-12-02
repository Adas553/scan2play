package com.scan2play.util;

import org.junit.jupiter.api.RepeatedTest;
import org.junit.jupiter.api.Test;

import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Tests for {@link CodeGenerator} party code generation.
 * Party codes are the core identifier for every event — must be reliable.
 */
class CodeGeneratorTest {

    @Test
    void generatePartyCode_shouldReturn5Characters() {
        String code = CodeGenerator.generatePartyCode();

        assertThat(code).hasSize(5);
    }

    @RepeatedTest(20)
    void generatePartyCode_shouldContainOnlyUppercaseAlphanumeric() {
        String code = CodeGenerator.generatePartyCode();

        assertThat(code).matches("^[A-Z0-9]{5}$");
    }

    /** A code written by hand is copied by eye: no O / 0 nor I / 1 to mix up — and every character still one lockKey can pack. */
    @Test
    void aNewCode_hasNoCharacterThatLooksLikeAnother() {
        String many = IntStream.range(0, 2_000).mapToObj(i -> CodeGenerator.generatePartyCode()).collect(Collectors.joining());

        assertThat(many).doesNotContain("O", "I", "0", "1");
        assertThat(many.chars().distinct().count()).as("every character of the alphabet in use").isEqualTo(32);
        assertThat(CodeGenerator.NEW_CODE_CHARACTERS.chars()).allMatch(c -> CodeGenerator.CHARACTERS.indexOf(c) >= 0);
    }

    @Test
    void generatePartyCode_shouldProduceUniqueCodesWithHighProbability() {
        Set<String> codes = IntStream.range(0, 100)
                .mapToObj(i -> CodeGenerator.generatePartyCode())
                .collect(Collectors.toSet());

        // With 32^5 ≈ 33.5M combinations two of 100 codes are the same about once in 6,700 runs (it happened on CI, 2026-10-08):
        // one such pair is chance, more than one a broken generator (a fixed or a short-cycled one gives far fewer)
        assertThat(codes).hasSizeGreaterThanOrEqualTo(99);
    }
}

