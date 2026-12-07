-- V91 — "Plan imprezy": whether the DJ's side has seen the hosts' last save. The hosts write the plan on their link whenever they like;
-- the list of events, the panel and the party's settings say "✏️ nowe od gospodarzy" until someone of the party opens the plan's page.
--   wish_event.plan_seen_at — which hosts' save the DJ's page of the plan last showed: its plan_saved_at, copied when the page is
--                             opened (EventPlanService.markSeen); null = none. The hosts' save is new while plan_saved_by = 'hosts'
--                             and plan_saved_at is not this (EventPlanService.hostChanges) — a save, not a clock, so a save whose
--                             transaction started before the page was opened is still new.
-- Only adds: no rows moved (a hosts' save made before shows as new once — the DJ may not have seen it).
ALTER TABLE public.wish_event
    ADD COLUMN plan_seen_at timestamptz;
