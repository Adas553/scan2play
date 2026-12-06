-- V91 — "Plan imprezy": whether the DJ's side has seen the hosts' last save. The hosts write the plan on their link whenever they like;
-- the list of events and the panel say "✏️ zmiany gospodarzy" until someone of the party opens the plan's page.
--   wish_event.plan_seen_at — when the DJ's page of the plan was last opened after a hosts' save; null = never. The hosts' save is
--                             new while plan_saved_by = 'hosts' and plan_saved_at is after it (EventPlanService.hostChanges).
-- Only adds: no rows moved (a hosts' save made before shows as new once — the DJ may not have seen it).
ALTER TABLE public.wish_event
    ADD COLUMN plan_seen_at timestamptz;
