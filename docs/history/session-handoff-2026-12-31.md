# Session handoff — moved 2026-12-31

From `SESSION_HANDOFF.md`, word for word: the released items of its "Start here" (#363 … #381). Every branch they name is merged
(checked 2026-12-31: `main` = `e0d629e4`, `dev` = `9880472c`, the same code; the only open PR is #259). What is still true — the looks
on a phone — is carried, shortened, into the new "Start here".

## Releases since 2026-12-12 (Railway, read 2026-12-31)

Each from `main`, the hour (UTC) of its merge: #363 `dd875d5` 12-12 13:51 (documents) · #366 `bb4372f` 12-13 15:18 **SKIPPED** (why was
not looked at), live only since 12-25 10:25 (the AI's "already played" list reads the last 12 h only, `findRecentlyPlayed`) · #368
`48b6e02` 12-29 17:57 (V92) · #370 `8fcf311` 12-29 21:28 (V93) · #372 `059797b` 12-30 10:14 · #374 `21b093f` 12-30 21:13 · #376 `f3e8f58`
12-30 21:13 (V94, V95; live 21:28) · #379 `d4d173c` 12-31 10:05 (V96; live 10:20) · #381 `e0d629e` 12-31 12:06 (live 12:20: started in
11.4 s, "up to date", 0 requests cleared, 0 × 4xx / 5xx in its first minutes, `/login` asked 144 times during the change, always 200).
But for #366's first, every one a SUCCESS; none FAILED or CRASHED.

#379 and #381 went out on New Year's Eve, by day, on the owner's word ("scalmy wszystko jeszcze przed sylwestrem, jak co to
naprawimy"). The owner's phone then showed "American id" with American Idiot last: #381, the same day.

## "Start here", the released items as they were

- **2026-12-12 — the state.** `main` = `51cfe89` (#362: the guide, `/pro` and the legal pages in the DJ's day theme), `dev` = `205fcc4`
  (#361); every PR up to #362 merged, the only open one is #259 (the guide's videos, old). The deploy: 2026-12-10 16:33 UTC
  SUCCESS, Flyway at v91, started in 8.7 s, 0 WARN, 0 × 5xx in 48 h. Every release #321 … #362 and the old "Start here":
  `docs/history/session-handoff-2026-12-12.md`. Next: the owner's pick (below, `docs/ideas.md`).
- **2026-12-29 — the wishes, merged to `dev` and `main`** (#367 … #372; `05-1i-wishes.md`): "Dodaj życzenia do kolejki" (V92), "Piosenek na
  gościa" (V93), the review's eleven points (`docs/history/review-2026-12-29-wishes-queue-per-guest.md`), the card's "Zaznacz / Odznacz
  wszystkie" and Shift + click. The deploys not looked at yet; waits for a look on a phone.
- **2026-12-30 — the wishes, released** (#374, #376; `main` = `f3e8f580`): "Do sprawdzenia" with "Popraw" and "Usuń", the guests see each
  other's wishes and vote 👍 (V94, V95; events made before have it off). The deploy 21:28 UTC SUCCESS, Flyway at v95, no error in the
  log. No deploy on New Year's Eve (a restart also clears what waits over 24 h). Not tried: a real phone, the real AI.
- **2026-12-31 — released** (#377 and #378 to `dev`, #379; `main` = `d4d173c5`): whether the guests see the list of wishes is asked when
  an event is made, "wpisało: 3 · 👍 12" (V96, `05-1i-wishes.md`); the songs iTunes's search hides, and a line that any song may be typed
  (`docs/ideas.md`, item 14). The deploy 10:20 UTC SUCCESS, Flyway at v96, no error in the log. Tried on the owner's phone: the
  suggestions. Not tried: a screen reader, a venue's Wi-Fi, a new event of wishes on production.
- **The song iTunes hides comes sooner** — `claude/late-song-sooner`, its PR to `dev`: on the owner's phone it came 2.5–3 s after the list,
  so at its end once the list was scrolled; now an artist's first 50 songs are asked for (~0.8 s), all 200 only when it is not there. And
  the browser tests no longer fill Windows's table of global atoms (no program could copy a picture until a restart) or the temp folder.

## Two of them before their release (until 2026-12-31 noon)

- **On `dev` only** (#377, `dev` = `0145572b`): whether the guests see the list is asked when an event is made; "wpisało: 3 · 👍 12"
  (V96, `05-1i-wishes.md`); an independent review's nine points. Not tried: a real phone.
- **The song suggestions: the songs iTunes's search hides, and a line that any song may be typed** — `claude/explicit-suggestions`, from
  `dev`, its PR #378 to `dev` (`docs/ideas.md`, item 14). An independent review's seven points fixed (2026-12-31: a cover hid the
  song, `feat.`, a screen reader, the privacy policy's line on Apple), and iTunes's real refusal, which
  the page could not read, now stops the asking for a minute. Not tried: a real phone or screen reader, a venue's Wi-Fi.
