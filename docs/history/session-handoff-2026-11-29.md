# Session handoff — moved 2026-11-29

From `SESSION_HANDOFF.md`, word for word: the "Start here" items of the release of #319 / #320 ("🎶 Teraz: …" on the TV and the kiosk,
the night's set kept, V83–V86, with the two reviews' fixes) and the previous state item. Both pull requests are merged (checked
2026-11-29: `main` = `4beb2e1`, `dev` = `815035b`).

## "Start here", as it was

- **2026-11-27 — the state.** `main` = `693813f` (#317, the second deck watch review's fixes), `dev` = `8ab6f2e` (#318); every PR up to
  #318 merged. The deploy of #315: 2026-11-27 14:34 UTC, SUCCESS, Flyway at v82 (#317 needs no migration). The history of #272 … #318:
  `docs/history/session-handoff-2026-11-27.md`.
- **2026-11-27 — `claude/optimistic-hopper-20ct09` (from `main` = `693813f`), PRs #319 (`main`) and #320 (`dev`), V83, V84:** "🎶 Teraz: …" on the
  TV and the kiosk (a switch in the program's card); the night's set kept ("Już leciało o 21:30" before the AI, "Cały set" in the summary, "Co to było?" for the guests;
  "Zapisuj set wieczoru" on by default, 30 days). Review `docs/history/review-2026-11-27-now-playing-and-set.md`. Waits for the owner:
  the merge, then Flyway at v83 in the deploy's log; a look on a phone and a TV. The program unchanged (no "Run workflow").
- **2026-11-28 — `claude/intelligent-faraday-q6k10d` (that branch merged in, V85):** the second review
  (`docs/history/review-2026-11-27-now-playing-and-set-2.md`) and its fixes: "Już leciało" fast for a busy party (V85, memory), "off"
  of the set asked first, the starts exact in the hour the clocks go back, 🙋 on the right play, the TV's bar on two lines, the guide,
  `/pro`, tests of the locks and Pro; the owner's picks: "JUŻ GRAŁO" in amber instead of "NIE", "Wyczyść historię" starts
  "Już leciało" again (V86). Waits for the owner: which branch goes to #319 / #320; Flyway at v86.

## The release (2026-11-28)

- #319 merged into `main` (`4beb2e1`) at 10:19 UTC. The first "Unit tests" run failed before any test: Maven Central answered
  `429 Too Many Requests` for `spring-boot-starter-parent:4.1.2`; Railway (`checkSuites`: waits for GitHub's checks) marked the
  deployment `afe75b6a` SKIPPED, and green re-runs (Unit tests 10:25, Browser tests 10:35 UTC) made **no** new deployment by
  themselves — `redeploy` cannot either (a SKIPPED deployment has no build). The owner clicked "Deploy Latest Commit" (Ctrl+K in the
  service) at 11:01 UTC.
- Deployment `c47af23e`, SUCCESS: Flyway from v82 — V83 "deck set", V84 "now playing shown", V85 "song requests guest time", V86
  "history cleared at" — "Successfully applied 4 migrations to schema "public", now at version v86 (execution time 00:00.071s)", no
  WARN; "Started Scan2playApplication in 6.04 seconds"; the only ERROR line the JVM's own "Picked up JAVA_TOOL_OPTIONS"; HTTP in the
  first ~25 min: 28 requests, 0 4xx, 0 5xx. `/`, `/privacy`, `/how-it-works`, `/pro` curled without cookies to `</html>`: 200; the
  guide's "Teraz leci i set" and the policy's "Zapisuj set wieczoru" there (`/pro`'s DECK line shows only to a logged-in DJ: the
  public page has the free card alone).
- The owner's picks after the second review (2026-11-28): P10 "chyba lepszy łagodniejszy" (→ "JUŻ GRAŁO" in amber); P12, switching
  the set off by the staff, P6 — "jak uważasz" (→ the hosts see the whole set; the staff with QUEUE may switch it off, after the
  question; "Wyczyść historię" starts "Już leciało" again, V86).
