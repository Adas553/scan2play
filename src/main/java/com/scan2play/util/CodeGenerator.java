package com.scan2play.util;

import java.security.SecureRandom;
import java.util.Base64;
import java.util.Random;

public final class CodeGenerator {

    /**
     * The characters a party code may hold (36 — one fits in 6 bits: {@code SongRequestCommandService.lockKey} packs a code so). The
     * codes given before {@link #NEW_CODE_CHARACTERS} hold any of them and stay valid.
     */
    public static final String CHARACTERS = "ABCDEFGHIJKLMNOPQRSTUVWXYZ0123456789";
    /**
     * The characters of a new code: {@link #CHARACTERS} without O, I, 0 and 1, which a guest copying a code written by hand (a
     * marker on a sheet, a chalkboard) cannot tell apart — 32 of them, 32^5 ≈ 33.5 million codes.
     */
    public static final String NEW_CODE_CHARACTERS = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789";
    public static final int CODE_LENGTH = 5;
    private static final Random RANDOM = new SecureRandom();

    private CodeGenerator() {
        // Private constructor to prevent instantiation
    }

    /**
     * A new party's code: 5 random characters of {@link #NEW_CODE_CHARACTERS}, e.g. "X7B9Q" (whether it is free is the caller's:
     * {@code PartyCodeService.freshCode}).
     */
    public static String generatePartyCode() {
        StringBuilder sb = new StringBuilder(CODE_LENGTH);
        for (int i = 0; i < CODE_LENGTH; i++) {
            sb.append(NEW_CODE_CHARACTERS.charAt(RANDOM.nextInt(NEW_CODE_CHARACTERS.length())));
        }
        return sb.toString();
    }

    /**
     * A secret for a link that opens without an account — the hosts' lists (V29, {@code /h/{token}}): 128 random bits as 22
     * characters of base64url, no one guesses it.
     */
    public static String generateSecret() {
        byte[] bytes = new byte[16];
        RANDOM.nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }
}
