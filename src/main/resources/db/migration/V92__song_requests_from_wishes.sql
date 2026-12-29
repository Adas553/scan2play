-- V92 — the guests' wishes ("Życzenia przed imprezą") put into the queue on the event's evening. Such a row is one the DJ added
-- (added_by_dj: it is no guest's request of the evening, so the limits, "Już leciało" and the reports leave it out), but its votes are
-- the guests' own, the first one too, and it came with up to fifty others at the moment of one click. This column tells the two apart:
-- the queue and the history mark the song "Życzenie", and the evening summary counts all its votes and leaves it out of the requests'
-- half-hours. On evening_song too: the summary reads the same after the request is deleted.
-- A column with a constant default: no row is rewritten.
ALTER TABLE public.song_requests ADD COLUMN from_wishes boolean NOT NULL DEFAULT false;
ALTER TABLE public.evening_song ADD COLUMN from_wishes boolean NOT NULL DEFAULT false;
