-- V93 — "Życzenia przed imprezą": how many songs one guest writes to an event is the event's own, picked when it is made and changed on
-- its card — five for every event before.
--   wish_event.per_guest — 1 to 10 (WishService.MAX_PER_GUEST); the events made before keep five.
-- Only adds a column with a default: no row moved, and the version before it goes on beside it (it names the columns it reads).
ALTER TABLE public.wish_event ADD COLUMN per_guest smallint NOT NULL DEFAULT 5;
ALTER TABLE public.wish_event ADD CONSTRAINT wish_event_per_guest_check CHECK (per_guest BETWEEN 1 AND 10);
