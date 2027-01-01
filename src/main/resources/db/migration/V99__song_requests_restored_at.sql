-- V99 — when the DJ put a request back into the queue ("↩ Przywróć", "Cofnij", "✓ Przyjmij"). The nightly cleanup
-- (SongRequestRetentionService.clearOldWaitingRequests) clears a party quiet for two days: a request put back is an old one, and without
-- this moment the next night would take it away again.
--   song_requests.restored_at — null: never put back.
-- Only adds a nullable column: the version before it goes on beside it.
ALTER TABLE public.song_requests ADD COLUMN restored_at timestamp with time zone;
