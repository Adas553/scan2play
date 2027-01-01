-- V97 — "Życzenia przed imprezą": the songs the DJ picks from the guests' ones ("★ Wybrane").
--   guest_wish.starred — picked for this event. With the event's own "nie grać" and "koniecznie zagrać" (wish_event.plan_*) it works by
--     itself on the event's evening (EventPlanService.tonight), and on no other: the party's lists (party_settings.host_*) are for every
--     evening, and a song picked for one wedding does not belong to the next one.
-- The songs picked before went to party_settings.host_wanted: a named song of an event to come that stands there word for word is picked
-- here too. The party's list stays as it is — the DJ or the hosts may have written the line themselves.
-- Only adds a column with a default: the version before it goes on beside it.
ALTER TABLE public.guest_wish ADD COLUMN starred boolean NOT NULL DEFAULT false;
UPDATE public.guest_wish w SET starred = true
  FROM public.wish_event e JOIN public.party_settings p ON p.party_code = e.party_code
 WHERE w.event_id = e.id AND e.event_date >= (now() AT TIME ZONE 'Europe/Warsaw')::date - 1
   AND left(w.wish_key, 1) <> '?' AND w.song_name = ANY (string_to_array(p.host_wanted, E'\n'));
