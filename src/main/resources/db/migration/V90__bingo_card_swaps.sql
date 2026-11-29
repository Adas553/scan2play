-- V90 — "Bingo muzyczne": a guest may swap a field of their card for another artist of the DJ's list ("⇄ Wymień"). The card is still
-- drawn from the guest's token (BingoService.cellsOf) until the first swap; from then on its nine places are kept here:
--   cells       — the places in party_bingo.artists of the card's nine fields, in the card's order; NULL: as drawn
--   cells_from  — for each field, when it was put there by a swap (NULL element: the field counts as the card does — from the start,
--                 or the card's making when late); a swapped field counts only the songs played from then on, so swapping in an
--                 artist who has just played gives nothing
-- Both NULL together. Only adds columns; no row is moved.
ALTER TABLE public.party_bingo_card
    ADD COLUMN cells      smallint[],
    ADD COLUMN cells_from timestamptz[],
    ADD CONSTRAINT ck_party_bingo_card_cells CHECK (
        (cells IS NULL) = (cells_from IS NULL)
        AND (cells IS NULL OR (cardinality(cells) = 9 AND cardinality(cells_from) = 9)));
