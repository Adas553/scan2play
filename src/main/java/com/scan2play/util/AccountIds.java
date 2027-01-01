package com.scan2play.util;

import com.scan2play.entity.DjAccountEntity;

/**
 * A person's account id as the log writes it. Google's id is the person's own, the same in every service: the log needs only enough of
 * it to tell two accounts apart and to find one in the database by its end.
 */
public final class AccountIds {

    private static final int SHOWN = 4;

    private AccountIds() {
    }

    /** "…4821" of a Google account; a password account's "local:12" whole — it says nothing outside this app. "?" for none. */
    public static String forLog(String userId) {
        if (userId == null || userId.isBlank()) {
            return "?";
        }
        return userId.startsWith(DjAccountEntity.USER_ID_PREFIX) ? userId : "…" + userId.substring(Math.max(0, userId.length() - SHOWN));
    }
}
