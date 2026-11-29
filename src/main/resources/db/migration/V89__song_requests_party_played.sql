-- V89 — "Bingo muzyczne" (V88) ticks a field by a guest's request marked "Zagrane": BingoService.plays reads one party's requests
-- played since the game started, for every game a room looks at, every 10 s. No index had played_at, so the planner took all the
-- party's requests (idx_party_decision_time) and filtered them — 4–30 ms for a party of 2 000 … 60 000 requests, measured on 2 million
-- rows; with this index 0.1 ms (docs/history/review-2026-11-29-guest-games.md, P4). Only the played ones: most requests never are.
-- Only adds an index; no row is moved. Not CONCURRENTLY: Flyway runs a migration in a transaction.
CREATE INDEX idx_song_requests_party_played ON public.song_requests (party_code, played_at) WHERE played_at IS NOT NULL;
