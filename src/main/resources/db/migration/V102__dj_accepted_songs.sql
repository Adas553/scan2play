-- V102 — when the DJ took a request the AI had rejected ("✓ Przyjmij" in the history). The AI rejects the song again with the next guest who
-- asks for it; while the taken one waits that is a vote on it, and once it has played or the night has cleared it, this moment says that
-- the DJ wants the song (SongEvaluationService, SongRequestRepository.findAcceptedByTheDj).
--   song_requests.dj_accepted_at — null: the AI let it through, or the DJ has not taken it. The requests taken before stay null.
-- No index: read only when the AI rejects a request, over the party's own rows (idx_party_decision_time).
-- Only adds a nullable column: the version before it goes on beside it.
ALTER TABLE public.song_requests ADD COLUMN dj_accepted_at timestamp with time zone;
