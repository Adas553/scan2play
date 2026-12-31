-- V96 — "Życzenia przed imprezą": the DJ reads apart how many guests wrote a song and how many only gave it a 👍 on the list.
--   guest_wish_choice.typed — a 👍 given by writing the song, which the list had already (WishService.wroteListed): their own idea, though
--     it takes no place among their songs and is taken back as any 👍. False for a tap on the list, and for a wish (wrote).
--   The index: these 👍 of an event, and of a party's events together, are counted each time the DJ opens the page; they are few among
--     the choices of every event.
-- Only adds a column with a default and an index: the version before it goes on beside it, its 👍 counted as taps.
ALTER TABLE public.guest_wish_choice ADD COLUMN typed boolean NOT NULL DEFAULT false;
CREATE INDEX idx_guest_wish_choice_typed ON public.guest_wish_choice (event_id, wish_id) WHERE typed;
