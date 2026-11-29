package com.scan2play.model;

/**
 * A feature of the Pro plan (V35, the owner 2026-10-14): what a party of an organiser without Pro does not have once the plans are
 * enforced ({@code scan2play.plans.enforce}). The core of a party — the QR code, the AI, the queue, the votes, the history, the vibe —
 * is everyone's and is not here. {@code PlanService} decides; the staff work an organiser's party with the organiser's plan.
 */
public enum PlanFeature {
    /** The hosts' lists and their link (V29): without Pro they are kept but not applied, and the link is a 404. */
    HOST_LISTS,
    /** The DJ's profiles on the guest page and the print (V24). */
    PROFILES,
    /** The tip link (V27) and counting tips (💸, V28). */
    TIPS,
    /** The AI's comment styles but "Klasyczne" (V22). */
    COMMENT_STYLES,
    /** The guests' limits set by the DJ; without Pro every party has the defaults (2 requests, 3 min, no repeats of the last 15). */
    GUEST_LIMITS,
    /** "Podsumowanie wieczoru" and its CSV. */
    SUMMARY,
    /**
     * The DJ's library (V41): the queue marks each request "✓", "?" or "✗" by the DJ's own collection. Without Pro the uploaded library
     * is kept but marks nothing; deleting it needs no plan.
     */
    LIBRARY,
    /**
     * The DJ's logo (V45) on the guest pages, the TV screen, the print and the summary. Without Pro the uploaded logo is kept but not
     * shown; deleting it needs no plan.
     */
    LOGO,
    /**
     * The venue's kiosk (V56): a tablet where guests without a phone ask for a song and vote. Without Pro the link opens nothing (a
     * 404) and the card offers Pro; a link made before is kept, and taking it away needs no plan.
     */
    KIOSK,
    /**
     * "Życzenia przed imprezą" (V68): the guests write the songs they want before the event. Without Pro the guests' links open
     * nothing (a 404) and no event is made; the wishes are kept until they are purged, and an event may be deleted on any plan.
     */
    WISHES,
    /**
     * "Pytanie do gości" (V74): the DJ asks the guests a question of their own and sees the answers live. Without Pro no question is
     * made or asked and the guests' page and the TV show none; the questions are kept, and ending or deleting one needs no plan.
     */
    POLLS,
    /**
     * "Zagrane samo" (docs/ideas.md items 18, 19, V78): VirtualDJ's or Serato's play history — read by the panel or by the program on
     * the DJ's computer — marks the queue's requests played. Without Pro the panel shows no "🎧 Z programu DJ-a" (no offer in the queue:
     * /pro names it), no code is made, and a paired program's songs are refused ({@code 403 {"error": "plan"}}); the computers stay
     * paired, and "Odłącz" needs no plan.
     */
    DECK,
    /**
     * "Bingo muzyczne" (V88): the guests' cards of the DJ's artists, ticked by what plays. Without Pro no game is started and the
     * guests' page and the TV show none; the games are kept, and ending or deleting one needs no plan.
     */
    BINGO
}
