-- V88 — "Bingo muzyczne" (Pro): the DJ starts a game with a list of 12 … 60 artists they will play tonight; each guest gets a 3 × 3
-- card of nine of them on the party page, and a field is ticked when the DJ plays that artist — the night's set (V83 deck_play), a
-- guest's request marked "Zagrane", or the DJ's own "✔" on the game's list. A full card wins: a code of three characters the guest
-- shows the DJ, on the TV too. Nothing of the guest is kept but a token of their session (as the polls' votes) and, if they won, the
-- code. The card itself is not kept: it is drawn from the token and the game.
--   party_bingo       — one game of a party. ended_at NULL = running (one at a time, the partial unique index; a game running longer
--                       than 12 h counts as ended, BingoService.RUNS_FOR). card_count: every card, raised under the row's lock.
--   party_bingo_card  — a guest's card: seen_at (when they first saw it: a card made later than 15 minutes after the start counts only
--                       the songs from then on — a new cookie is no full card at once), code / won_at once it is full, given_at when
--                       the DJ handed the prize over.
--   party_bingo_mark  — the DJ's "✔" on an artist of the list (cell = its place in artists), when the program does not send the set.
-- Deleted by the DJ, with the party (and follow its code: ON UPDATE CASCADE), and 90 days after the game started (BingoService.purge).
CREATE TABLE public.party_bingo (
    id          bigserial              NOT NULL,
    party_code  character varying(5)   NOT NULL,
    artists     character varying(60)[] NOT NULL,
    started_at  timestamptz            NOT NULL DEFAULT now(),
    ended_at    timestamptz,
    card_count  integer                NOT NULL DEFAULT 0,
    CONSTRAINT party_bingo_pkey PRIMARY KEY (id),
    CONSTRAINT ck_party_bingo_artists CHECK (cardinality(artists) BETWEEN 12 AND 60),
    CONSTRAINT fk_party_bingo_party FOREIGN KEY (party_code) REFERENCES public.party_settings (party_code)
        ON DELETE CASCADE ON UPDATE CASCADE
);
-- a party's games, the newest first: the DJ's page, the count a party keeps
CREATE INDEX idx_party_bingo_party ON public.party_bingo (party_code, id);
-- the game running now: one a party at most
CREATE UNIQUE INDEX uk_party_bingo_running ON public.party_bingo (party_code) WHERE ended_at IS NULL;
-- the nightly purge
CREATE INDEX idx_party_bingo_started ON public.party_bingo (started_at);

CREATE TABLE public.party_bingo_card (
    bingo_id  bigint                NOT NULL,
    voter     character varying(32) NOT NULL,
    seen_at   timestamptz           NOT NULL DEFAULT now(),
    code      character varying(3),
    won_at    timestamptz,
    given_at  timestamptz,
    CONSTRAINT party_bingo_card_pkey PRIMARY KEY (bingo_id, voter),
    CONSTRAINT ck_party_bingo_card_won CHECK ((code IS NULL) = (won_at IS NULL) AND (given_at IS NULL OR code IS NOT NULL)),
    CONSTRAINT fk_party_bingo_card_bingo FOREIGN KEY (bingo_id) REFERENCES public.party_bingo (id) ON DELETE CASCADE
);
-- a game's codes are each one card's: the DJ finds the card by the code the guest shows
CREATE UNIQUE INDEX uk_party_bingo_card_code ON public.party_bingo_card (bingo_id, code) WHERE code IS NOT NULL;

CREATE TABLE public.party_bingo_mark (
    bingo_id   bigint      NOT NULL,
    cell       smallint    NOT NULL,
    marked_at  timestamptz NOT NULL DEFAULT now(),
    CONSTRAINT party_bingo_mark_pkey PRIMARY KEY (bingo_id, cell),
    CONSTRAINT ck_party_bingo_mark_cell CHECK (cell BETWEEN 0 AND 59),
    CONSTRAINT fk_party_bingo_mark_bingo FOREIGN KEY (bingo_id) REFERENCES public.party_bingo (id) ON DELETE CASCADE
);
