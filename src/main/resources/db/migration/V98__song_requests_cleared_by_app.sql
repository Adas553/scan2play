-- V98 — the history says who cleared a request from the queue: the DJ ("Wyczyść kolejkę") or the app's own cleanup
-- (SongRequestRetentionService.clearOldWaitingRequests: a party gone quiet, a list grown too long). Both set cleared_at alone, and the
-- history named the DJ for both.
--   song_requests.cleared_by_app — true: the cleanup cleared it. The rows cleared before stay false: nothing in them tells the two apart.
-- Only adds a column with a default: the version before it goes on beside it.
ALTER TABLE public.song_requests ADD COLUMN cleared_by_app boolean NOT NULL DEFAULT false;
