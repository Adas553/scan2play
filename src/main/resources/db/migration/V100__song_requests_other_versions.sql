-- V100 — the other versions guests asked for of a song that waits: a request for its remix, live or karaoke version is a vote on it
-- (SongIndex), and the DJ reads in the queue which one was meant.
--   song_requests.other_versions — at most three names, one a line (SongRequestCommandService.noteVersion); null: none.
-- Deleted with the request. Only adds a nullable column: the version before it goes on beside it.
ALTER TABLE public.song_requests ADD COLUMN other_versions character varying(800);
