# Session handoff — moved 2027-01-01

From `SESSION_HANDOFF.md`, word for word: the released items of its "Start here" (#384). What is still true — the looks on a phone, the
lines left in "Listy gospodarzy" — is carried, shortened, into the new "Start here".

## Releases (UTC; Railway's deployments and logs read 2027-01-01)

- **#384** ("Wydarzenia", V97), merged 2027-01-01 09:23 as `f30c506`: **SKIPPED** — the checks of `main` were red. The pages write "29.09", and
  "29.09.2026" once that year is over (`Times.day`); the sample data's days are of 2026, so from midnight three render tests failed on every
  commit, on `main` as it was before #384 too. Its own checks had been green on 12-31, before midnight.
- **#385** (tests only: what they expect comes from `Times.day`, in the browser scenarios from `t.day` of `harness.js`), merged 09:50 as
  `d44717c`: SUCCESS, live 10:05 with #384. V97 applied in 0.037 s, started in 11.0 s; no WARN, ERROR, 4xx or 5xx in its first 18 minutes (26 requests). The
  public pages read to their end in Polish, the landing page, the guide and the privacy policy in English too; `/dj/wishes` without a login leads to `/`.
- Nobody played when they were merged (HTTP requests of the hour before); the night's `db-backup` was done at 03:20.

## The checks before the release

- #384 with its review's fixes: 1849 unit tests, 339 database tests (PostgreSQL 16; 18 on GitHub), 677 of 679 browser scenarios;
  `history-line-columns-phone` and `kiosk-full-fits-820x1180` fail in the cloud container on `main` too and pass on GitHub.
- On the running app, on a throwaway database, also with the clock at 0:31: the evening's card, the list after midnight, ★ of a song gone, the panel
  without JavaScript. The version before starts on the database with V97.
- `check.py browser` takes the pages the last `unit` rendered: after a change of the date or of a template run `unit` first.
- Not tried: a real phone, Safari, the phone's window of sharing, the real AI, "Wydarzenia" on production logged in.

## "Start here", the released items as they were

- **2026-12-31 — the state.** `main` = `74bbcc46`; the only open PR is #259 (the guide's videos, old). Every release #363 … #381 and their
  items: `docs/history/session-handoff-2026-12-31.md`.
- **Waits for the owner — a review and a PR: the branch `claude/dreamy-newton-abfq8w`** (the events seen through a DJ's eyes, one commit a
  point): "Wydarzenia" a list first, an event on three pages ("Piosenki gości" · "Plan" · "Ustawienia"), its name and date changed
  later, ★ on the event (V97), its own lists working by themselves on its day, one card "Dziś: …", one name for one thing, four steps for a new DJ
  (`05-1i-wishes.md`). On the way: V97 marks ★ from the party's "⭐ Koniecznie zagrać" and leaves that list as it is — the lines put
  there for one event stay for every party until the DJ takes them out, "Nie grać" too. The privacy policy's wording changed; the terms not.
  PR #384, its review's fixes in it: the card says "Na każdej imprezie: …" of those lists, an event is
  "dziś" until 6:00, a ★ of a song gone says so, "Otwórz plan →" without a script. Not to be merged on an evening with parties.
