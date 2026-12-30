package com.scan2play.model;

/**
 * Who sees a song wished for an event (V94, {@code guest_wish.visibility}). The guests' list has the {@link #SHOWN} ones, and only while
 * the event lets its guests vote.
 */
public enum WishVisibility {
    /** The DJ alone: written while the guests had no list, or words the AI made no song of. */
    DJ_ONLY,
    /** The DJ alone for now: the AI could not be asked, and will be ({@code WishCheck}). */
    WAITING,
    /** The guests too: the AI took it for a song, or the DJ showed it. */
    SHOWN,
    /** The DJ alone, however many guests write it: the DJ hid it, or the AI found later that it is no song. */
    HIDDEN
}
