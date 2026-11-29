-- V90 — "Bingo muzyczne": a guest may swap a field of their card for another artist of the DJ's list ("⇄ Wymień"). The card is still
-- drawn from the guest's token (BingoService.cellsOf) until the first swap; from then on its nine places are kept here:
--   cells       — the places in party_bingo.artists of the card's nine fields, in the card's order; NULL: as drawn
--   cells_from  — for each field, when it was put there by a swap (NULL element: the field counts as the card does — from the start,
--                 or the card's making when late); a swapped field counts only the songs played BingoService.SWAP_GRACE (5 min)
--                 after it, so swapping in the artist playing now or who has just played gives nothing
--   swaps       — how many swaps the card has had: at most BingoService.MAX_SWAPS (3) a card, so a guest cannot keep the card
--                 following the queue of requests
-- The win is written only for the card as it was found full (BingoService.win: AND swaps = …).
-- cells and cells_from NULL together, cells with no NULL place. Only adds columns; no row is moved.
ALTER TABLE public.party_bingo_card
    ADD COLUMN cells      smallint[],
    ADD COLUMN cells_from timestamptz[],
    ADD COLUMN swaps      smallint NOT NULL DEFAULT 0,
    ADD CONSTRAINT ck_party_bingo_card_swaps CHECK (swaps >= 0),
    ADD CONSTRAINT ck_party_bingo_card_cells CHECK (
        (cells IS NULL) = (cells_from IS NULL)
        AND (cells IS NULL OR (cardinality(cells) = 9 AND cardinality(cells_from) = 9 AND array_position(cells, NULL) IS NULL)));
