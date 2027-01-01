> Part of `PROJECT_CONTEXT.md` (the index, at the repo root: what is in each part) — Section 5.1 (cont.). Keep it to what is true now.

**"Wydarzenia"** (V68, Pro, the permission WISHES; for any event, not only weddings): what a DJ prepares before one party — the guests' songs and
the plan. The guests open the event's own link — on the invitation, in an e-mail from HR, in a chat — and write the songs they want to
hear; the DJ sees them counted, marked by the library, and picks ★ the ones for the evening. The guests may see each other's songs and
vote (V94, below). Of the guest nothing is kept but a random number's hash with the songs they chose (V95, "Who a guest is" below).

**The words** (one thing, one name, in every text): "Wydarzenia" the page, "wydarzenie" one of them; "Piosenki gości" what the guests wrote
(the code says wish); "Plan" the moments and the event's two lists; "Listy gospodarzy na to wydarzenie" those two, "Listy gospodarzy" the
party's own in the settings, for every party; ★ the DJ's pick of the guests' songs, ⭐ what the hosts want. A number beside a song is how
many people want it: those who wrote it ("wpisało") and those who gave it a 👍 ("poparło") together; 👍 alone is only what a guest taps.

**An event** (`wish_event`, `WishService.Event`): a party has one code for every event, so the wishes belong to an event of their own —
a name the guests read (≤ 80, `WishService.tidyName`) and the party's date (today … `MAX_DAYS_AHEAD` = 2 × 366 days ahead), its guests'
link `/w/{token}` (128 bits, as the hosts' — "Nowy link" makes the old one dead, the wishes stay), `closed` ("Zakończ zbieranie" /
"Wznów zbieranie", the latter Pro), `wish_count`, `guest_theme` (V69: the look of its guests' page — its own, picked when it is
made, Klasyczny first, and changed in its settings, Pro; never the party's "Motyw dla gości", which a DJ changes during a party),
`per_guest` (V93: how many songs one guest writes, 1 … `MAX_PER_GUEST` = 10; `PER_GUEST` = 5 picked first and for every event made
before; changed in its settings, Pro), `guests_vote` (V94: "Czy goście mają widzieć listę i głosować?", asked when the event is made, no answer
picked first and refused without one — the list may give a surprise away, so the hosts are to be asked; off for the events made before V94,
whose guests were told that only the DJ reads them; the switch in its settings, Pro). The name and the date change in its settings too (`WishService.changeDetails`, in one form with
the look and the limit): the date to any day a new event may have, the links stay, the guests see the change at once. A party has at most `MAX_OPEN_EVENTS` = 5 open at once (not closed, the date today or
later; counted under the party row's lock, by "Utwórz" and by "Wznów zbieranie" alike — `WishService.reopen`) and keeps at most
`MAX_EVENTS` = 20, open, closed or past — every one on its page, where it can be closed or deleted. An event takes wishes while it is open (its day ends at midnight Polish time) and below
`MAX_WISHES` = 2 000 — counted under the lock of the event's row that `WishService.add` takes first, so guests writing at once never
pass it (`WishServiceIT`). Deleted `KEPT_DAYS_AFTER` = 7 days after its date, or two years after it was made (`WishService.purge`, daily
04:50 Polish time), with the party, or by "Usuń wydarzenie" (any plan); its code follows "Zmień kod imprezy" (ON UPDATE CASCADE).

**A wish** (`guest_wish`): one row per song of the event — `wish_key` "title|artists" by `LibraryKey` when it was written "Artist -
Title" (the same song typed two ways, "Wilki – Baśka" and "wilki - baska (Radio Edit)", is one row; a change of `LibraryKey` — V60,
V79 — leaves the keys saved before: a wish written before it and the same after it may be two rows), else `?` and its words
(`SongNames.comparable`): such a line is listed apart, "Bez wykonawcy" — a title alone or a line of the lyrics, the DJ corrects or removes it (below);
`song_name` as the first guest wrote it (≤ 150, `SongNames.tidy`), `wishes` how many wrote it (`INSERT … ON CONFLICT DO UPDATE`), `votes`
how many gave it a 👍 (what the lists go by, the guests read and the queue takes is the two together; `wish_count` and the event's ceiling
count only `wishes`),
`id` what a 👍 names, `visibility` (`WishVisibility`).

**The guests' list and 👍** (V94, `GuestWishService`, `fragments/wish-songs.html`, `guest-party.js`): while the event's guests vote and it
collects, under the field are the others' songs — the most wanted first, the newest first among equal ones, `SHOWN` = 10 and the rest
folded with a search —, songs and numbers only. A 👍 is one a song and a guest, taken back with a second tap, none on the guest's own
song, and takes none of their songs; an address has the party's votes' limit at each event. Who sees a song (`WishVisibility`): `DJ_ONLY` (written while nobody voted, or the AI knew no artist or
refused it), `WAITING` for the AI, `SHOWN`, `HIDDEN` by the DJ ("Ukryj" / "Pokaż gościom" on its row; written again it stays hidden, and
its guest is not told). A song on the event's own "Nie grać" list (`EventPlanService.blockedSongs`) is neither shown nor taken: "Gospodarze
poprosili DJ-a, żeby tej piosenki nie grać".

**Who a guest is** (V95, `WishGuest`, `WishChoices`, `guest_wish_choice`): an event collects for weeks and a session ends after half an hour, so with
the first wish or 👍 the browser gets the cookie `S2P_WISHES_<event id>` (path `/w`, HttpOnly, Secure as the session's by the settings, until the event's day ends): 128 random
bits, another number for each event; the first one is made of the session's id, so two taps at once are one guest's. The table holds its
hash with the songs written and voted for, by the song's id — not its name, which "Popraw" and the AI change: a guest cannot vote on
their own song under its new name, and when two songs are joined (`WishService.joined`) a guest who chose both is counted once, as its
author. A song voted for and then hidden is not taken as a wish too ("już głosujesz"). Always true (`WishServiceIT.assertEachNumberIsGuests`):
`wishes` / `votes` of a song are its rows in the table — but for what was counted before V95. A song the DJ removes keeps its row without a song:
the guest's place stays used. The cookie cleared, or another browser: a new guest. "Nowy link" changes nothing in it. The locks, in this order: the event (`FOR NO KEY UPDATE`; a vote's is `FOR KEY SHARE`, so the two never
wait for each other there — with `FOR UPDATE` they deadlocked), the song or both that are joined, the choices. The plan's changes hold the
event's row the same way (`EventPlanService`). `WishServiceIT` keeps a vote open while each of those changes runs: a stronger lock waits, and fails.

A song typed goes, in this order (`GuestWishService.write`, on `WishController`'s own threads, `wish-N`: a room full of guests must not take
those of a live party's requests): closed or past → said; the guest's number; their own again → said; blocked → said; on the list already →
their 👍 on it, no AI asked (`WishService.wroteListed`, `guest_wish_choice.typed`, V96: to the guest a 👍 as any, to the DJ one more who
wrote it — else nearly every song would read "wpisało: 1", since whoever thinks of it second finds it listed); the event full → said; the AI (`WishCheck`, `SongEvaluationService.askWhatSong` — the party's
prompt with any genre and no notes, so every real song passes) → no song (an insult, a joke, a mood) is not kept and comes back in the
field; else the AI's name of it ("hakuna matata" gets its artist) — unless that is a guess: no artist, none of the guest's words, or lyrics —
is looked up again the same way and kept — without an artist, or refused by the AI, for the DJ alone, and the guest is told so (`wish.added.dj`,
once the DJ adds the artist the others will see it; `wish.added.dj_only` of a song that has one). One at a time a guest
(`sending`): each would cost a question to the AI; how many songs and each once is held by the table, under the event's lock. The AI out of
reach, `WishCheck.AT_ONCE` = 20 asked about at this moment, or past `GuestRequestLimiter.WISH_CHECKS_A_DAY` = 500 questions an event a day or
`WISH_CHECKS_A_DAY_PER_PARTY` = 1 000 all the party's events together (one deleted and made again is a new event; kept in memory):
kept as `WAITING`, the guest told the others will see it later. Those are asked about every 2 minutes, ten at a time
(`WishCheck.checkWaiting`; no song then → `HIDDEN`), as the event's checks of the day too: past them its wishes wait for the next day
(`askLater`). One the AI does not answer about goes behind the others and is asked about after 5, 10, 20 … minutes, ten times in all, then it
is the DJ's (`DJ_ONLY`; `guest_wish.ai_tries`, `ai_after`); two unanswered in a row end the run — the AI is down.
Songs written before the switch are never sent to the AI: "Piosenki, które widzisz tylko Ty: N — Pokaż je gościom" in the event's settings shows them
all (asks first), or their row's "⋯" does. "Popraw" of a line to check shows the song: the words are the DJ's.

**"Bez wykonawcy"** (under the songs, or alone by its filter): each line has "Popraw" and "⋯" with "Usuń". "Popraw" (Pro; `POST …/check/correct`, `WishService.correct`) puts the page's one form
into the line (`js/wishes-list.js`), the guest's words in its field and the suggestions for them open at once; sent, the line goes to the
songs with its votes — added to that song's when the event has it, under that one's name. Without an artist and a title ("Wykonawca -
Tytuł") it is refused. "Usuń" (any plan, asks first; `POST …/check/remove`) deletes the line and takes its votes from `wish_count`, so a
full event has room again. Both touch only a line without an artist, and hold the event's row first, as a guest's wish does — the other
way round they deadlock (`WishServiceIT`). A line that is gone (another tab) is said, not a 404.

**The guests' page** (`WishController`, `wish.html`; public, `noindex`, `no-referrer`; an unknown token, or a party without Pro, a 404):
the DJ's logo or ours, "🎧 Gra: …", the event's name and day ("14 czerwca 2027", `WishController.dateText`), "Jaką piosenkę chcesz
usłyszeć na imprezie?" with the song suggestions of the party page (iTunes, `song-autocomplete.js`; no "✓ DJ ma"), "Wyślij piosenkę",
and after a wish "✓ Zapisane: …" and how many are left; the guests' list under it when they vote (above). Who reads the wishes is said
under the button (`wish.privacy`, `wish.privacy.vote`). Limits: the event's `per_guest` a guest
(lowered, a guest who wrote more writes no more and nothing written goes; raised, the field is back at their next look), each song once —
the same one again, typed another way, another version of it (live, a remix: `LibraryKey`) or with the duet's other artist too
(`WishQueue.sameAmong`), is said with the guest's own wish it is, not counted, and takes none of their songs: the DJ reads the number as so
many guests. One artist of a duet and then the other are one song once another guest wrote both; before that nothing says so, and they are
two rows of the DJ's list —, an address and
an event in the address window (10 min; an office's Wi-Fi is one address) `GuestRequestLimiter.WISHES_PER_ADDRESS` = 30 or six
guests' worth where that is more (`wishesPerAddress`: 60 at ten songs a guest), 2 000 an event;
an empty line goes back unsent. A form left open past the session comes back to the page with "Strona była otwarta za długo…"
(`GuestFormExpiredHandler`); a 👍 on the list goes through at the first tap, as on the party's page (5.2). Closed, past or full: no field, a farewell. The log has the event's id, never the song.

**The way in**: "📅 Wydarzenia" by the QR code in the panel (`#eventsLink`, WISHES and the plan with it), the row "Wydarzenia" on "Ustawienia
imprezy" (its state how many collect songs now), and a new DJ's welcome card ("Zbierz piosenki gości przed imprezą →"). Without Pro the
page is the offer, and an event made before can still be seen and deleted.

**The list of events** (`DjWishesController`, `wishes.html`, `/dj/wishes?party=`): a card for each — the nearest first —: its name, date and "za 16
dni", "zbiera piosenki" / "zbieranie zakończone" / "po imprezie", how many songs, and "✎ zmiany od gospodarzy" when they changed its plan (below); the
whole card leads to its songs. After midnight the event being played is still "dziś" until 6:00, as in the panel, its collecting ended (`WishService.daysTo`).
The past ones are folded under "Minione (1) — znikają 7 dni po dacie". "+ Nowe" (`&new=true`) opens the form: name, date, the look, "Piosenek na
gościa", whether the guests see the list, "Utwórz link dla gości"; refused, it is back as it was filled in, the fields to correct marked;
five open, or 20 kept: no form, what to do instead. With no event yet: four steps say how it goes (`#wishSteps`, texts `wishes.steps.*`),
the form under them.

**An event is three pages under one head** (`WishEventHead`, `fragments/wish-event.html`): its name (✎ leads to the settings), its day, "Wyślij link
gościom" — the phone's own window of sharing, a copy where there is none (`data-share`, `dj-nav.js`) — and "Drukuj", or "Wznów zbieranie"
once it is closed; then "Piosenki gości (30)" · "Plan (6)" · "Ustawienia".

- **"Piosenki gości"** (`wish-event.html`, `&event=`): the songs the most wanted first (at most `LIST_MAX` = 500; the CSV has every one), a low row each: how many want
  it in a badge as the queue's, warm from two; its name; under it "wpisało: 3 · poparło: 12" (`Wish.wrote` / `votes`, once it has a 👍), the
  library's mark and tempo as the queue shows them (Pro, a library uploaded), "⭐ chcą jej gospodarze" when the event's or the party's wish list names
  it (`SongList.matches`: "Akcent" names every song of Akcent) and whether the guests do not see it; ☆; "⋯" with "Ukryj" / "Pokaż gościom".
  Over them, with the script alone (`js/wishes-list.js`): the filters "Wszystkie", "★ Wybrane", "Bez wykonawcy", "Nie masz" (the library) with
  their numbers and, over ten songs, a search. They look through every song of the page, not only through those shown; without either the first
  `DjWishesController.SHOWN` = 10 are shown, "Pokaż więcej (N)" 10 more each time, "Pokaż mniej" back to 10, how many remembered for the tab — the
  page grows, no box scrolls on its own (a scroll in a scroll on a phone). "Pobierz CSV" (`Piosenka;Ile osób;Wpisało;Poparło;W bibliotece`) under them.
- **★** (V97, `guest_wish.starred`, `WishService.setStarred`, POST `/dj/wishes/{id}/star`) is of the event, not of the party: only the event's named
  songs, never another text; a song corrected into a picked one, or a picked one corrected, stays picked; none on an event past. The same
  button gives it and takes it back; the script sends it in place (204; the button turns back and a bar says so when it is refused), without the
  script it is a form and a page load; a song corrected or removed meanwhile is said as gone (404 to the script, which
  then loads the page). "★ Wybierz 10 najczęstszych" (only over ten songs) asks first, naming the songs it picks — the guests
  wrote them and a ★ lets them past the AI —, and sends those songs, not "the ten" counted again at the click; never one hidden from the
  guests or on the event's "Nie grać"; gone when they are all picked. The hosts do not see a ★. The party's "⭐ Koniecznie zagrać" stays for
  what holds at every party.
- **"Plan"**: below. **"Ustawienia"** (`&tab=settings`): name, date, look and limit in one form (`POST …/details`); the switch "Goście widzą listę i
  głosują" (sent as switched); the guests' link with "Kopiuj", "Otwórz" and "Nowy link" (asks first); "Zakończ zbieranie", "Usuń wydarzenie"
  (asks first, saying what goes with it and that it cannot be undone).

Plain forms, a page load each but ★, the page back where the DJ was (`scroll-restore.js`, no anchor: a button never makes it jump; remembered on
`pagehide` too, which is all Safari on an iPhone says), what was done said in a bar at the bottom of the screen (`.s2p-done-toast`, ✕ closes
it, a success goes by itself after 4 s — `data-toast-hide`, `dj-nav.js` —, a refusal stays). "← Ustawienia imprezy" goes back to the settings as they
were left: the scroll (`scroll-restore.js`) and the cards unfolded then (`folds.js`, the tab's session storage).

**The invitation** (`/dj/qr-print?party=&wish=&layout=cards`, `DjDashboardController.qrPrint`): the QR print of the event's link —
the cards by default (eight on a sheet, the size of an invitation's insert), the poster and the tent too; its own heading "Jaką
piosenkę chcesz usłyszeć?" / "Which song do you want to hear?", the event's name and date in the line (≤ 60 as the print's line: a long name cut, `DjDashboardController.invitationLine`), the look of the occasion
"Zaproszenie" (Elegancki, the script; the first of "Wzór na okazję", offered only here), the address `…/w/{token}` printed, no party
code, no tables. The editor shows every change and saves none (`data-preview-only`, `qr-print.js`: no "Zapisz", no language, no "not
saved" note, no question on leaving; scenario `qr-print-invitation-saves-nothing`) — the party's own print stays as the DJ saved it;
the pictures for social media work as on the party's print. Its line "Strona gościa: …" names the event's look and "Zmień" leads to
the event (`QrPrintPageTest`), never the party's "Motyw dla gości", which acts on the party's page tonight.

**"Plan"** (V77, Pro, the permission WISHES; `docs/ideas.md` item 17): the plan of one event's evening, shared by the DJ and the
hosts — its moments in their order (`event_plan_item`: a name ≤ 60, a time or none, a song ≤ 150, a note ≤ 300; at most
`EventPlanService.MAX_MOMENTS` = 30) and the event's own "🚫 Nie grać" / "⭐ Koniecznie zagrać" (`wish_event.plan_blocked` /
`plan_wanted`, tidied as the party's, `SongList`). The DJ opens it from the event (its page "Plan", `/dj/wishes/{id}/plan`,
`DjEventPlanController`, `event-plan.html`); while it has no moments both sides may start from a template (wesele, osiemnastka,
urodziny, impreza firmowa — the names only, `eventplan.template.*` in the page's language). **The hosts' link** of the event
(`wish_event.host_token`, 128 bits; "Utwórz link", "Nowy link" kills the old one, "Wyłącz link"; it works while the event is kept and
the party has Pro): `/h/e/{token}` (`HostController`, `host-plan.html`) — the same form, no account. Its forms carry no CSRF token
(`th:attr` for the action, not `th:action`) and `SecurityConfig` asks none of `/h/e/*`: the link's secret is what lets it write, a plan
is written slowly (a form open past the session must not be refused), and a page that makes no session cannot make one too late
(`EventPlanHostWebTest`). A save is the whole plan, under the event row's lock (two at once leave one plan, `EventPlanIT`), and only
over the version its page was made from (`version`, the last save's moment): a plan saved by someone else since is not overwritten —
the page says who saved and when ("Nic nie zostało zapisane: … (DJ, …)") and shows the form's content again (a flash "draft", the
session is in the database), so "Zapisz plan" then replaces it on purpose. The hosts' link saves at most 30 times in 10 minutes
(`EventPlanService.HOST_SAVES_PER_WINDOW`, in memory: a leaked link cannot rewrite the plan in a loop); a refused save keeps its
content the same way. The page says who saved last and when ("Ostatni zapis: gospodarze, …"). The form's rows are the moments and
three spare empty ones (one, with the script); `plan-form.js` adds, moves and removes rows (the order on the page is the order saved;
scenarios `event-plan-*`) and asks before a page with a change not saved is left (`data-plan-dirty`); an emptied row is not saved, a
row with a time, a song or a note and no name is named "Moment"; the hosts' page says what each field of a moment is ("W każdym
momencie: …"), and the DJ's page has the dark fields of the DJ's other pages; the columns are read with `getParameterValues` (a `List<String>` of one value is split at
its commas by Spring). **On the night** the event's lists and its ★ work by themselves, from 6:00 of its day to 6:00 of the next (`EveningLists`, made of the party's
lists and `EventPlanService.tonight`; with Pro): beside the party's own, which hold at every party — also the lines the version before V97
copied there from an event ("Użyj list na imprezie"), until the DJ takes them out: the evening's card says they are on. "Nie grać" of the event refuses a request
at once, as the party's; its "Koniecznie zagrać" wins over the party's "nie grać" (the hosts of this evening know better), its "nie grać" over both and over a ★;
a ★ song the AI turned down comes to the DJ anyway ("★ Wybrana" in the queue), as one the hosts want. Nothing is copied to the party's lists, so two events
of one party never overwrite each other. Of two events on one day only the chosen one's lists work (`EventPlanService.choose`). "🖨 Drukuj plan" (`/dj/wishes/{id}/plan/print`, `event-plan-print.html`): one A4, black on white, the times
big, on a phone nothing sideways; printed: A4 with 12 mm margins, the lists small in two columns under headings without 🚫 ⭐ (black
on white) — a wedding's plan is one or two
pages. "Wyczyść plan" (`…/plan/clear`, the DJ's page only, asks first, shown while the plan has something): the moments, both lists and
the last save gone — the templates come back —, the hosts' link kept (its own "Wyłącz link"); a page opened before saves nothing over
it (`EventPlanIT`). Without Pro the DJ's page shows the plan read only (a disabled fieldset) and the hosts' link is a 404. Nothing of the plan goes
to the guests, the TV or the AI (a guest who wishes a song of its "Nie grać" hears that the hosts do not want it, V94); it is deleted with the event (7 days after its date) — the privacy policy says so. The event's head says
how many moments it has ("Plan (6)", `EventPlanService.momentCounts`, one query).

**The hosts' changes the DJ has not seen** (V91, `wish_event.plan_seen_at`): a hosts' save (`plan_saved_by` 'hosts') other than
the one the DJ's side last saw on the plan's page is new (`plan_seen_at` keeps that save's `plan_saved_at`, not the clock: a save
whose transaction started before the page was opened stays new) — only events of this evening on (`EventPlanService.hostChanges`,
one query, `idx_wish_event_party_date`), with Pro and WISHES. Said as "✎ zmiany od gospodarzy" on the event's card on the list of
events (a link to its plan), "✎" beside "Wydarzenia" in the party's settings, and above the queue in the panel
(`#planHostChanges`, at most `EventPlanService.MAX_HOST_CHANGES` = 3, the latest first: "✎ Gospodarze zmienili plan „…” · 05.12
21:14" with "Zobacz plan →"); tonight's event not as a line but on its card (`#planCardHostsChanged`). Opening the
plan's page (`DjEventPlanController.page`, anyone of the party with WISHES — one "seen" for the party, the organiser and the staff
alike) marks it seen (`markSeen`: one `UPDATE`, written only while it was new) and says it once at the top: "✎ Nowe zmiany
gospodarzy, …" (`#planHostsNew`); not over a refused save's draft (`planDraft`: the form shows what the DJ typed, not the hosts'
plan). The DJ's own save is nothing to see. The panel says it at the page's load, not by the queue's poll (tonight's plan has its
own "Plan na dziś się zmienił"); no e-mail, no push.

**This evening's event in the panel** (Pro, whoever has WISHES — the plan's notes hold names): one card above the queue for the plan and
the guests' songs, "Dziś: Sylwester w Klubie Fala" (`dashboard.html` `[data-evening-card]`, `EveningCard`), for an event of the evening with moments, lists,
★ or songs (`EventPlanService.tonight`: the event dated `EveningSummaryService.eveningOf(now)` — until 6:00 the night is the day before's —;
two on one day: the one started last, its first time at most an hour from now, else the first to start, else one with moments, one with a list,
the first made — `EventPlanService.choose`; the other events of the day have a card with their songs alone). The plan's part (`js/dashboard/plan-card.js`):
the next moment — the first not ticked off — with its time and "za 12 min" / "za 1 h 05 min" / "teraz", counted to
`data-at`, the moment worked out by the server in Polish time (a time before 6:00 on the night after the evening's day; a device in
another zone counts right), every 30 s; under it the event's lists ("Na dziś: 🚫 nie grać 2 ⭐ koniecznie 1 ★ wybrane 3") and the party's own, on tonight as well
("Na każdej imprezie: 🚫 nie grać 2 · Zmień →", `[data-evening-always]`; the link for whoever has HOST_LISTS); the whole evening folded under the button
"Plan (N)", a ✓ for each moment, "Otwórz plan →" (without a script that link alone, in a `noscript`). The ticks are this
device's (localStorage `s2p-plan-done-<event>`, by the moment's name and time — a moment added or removed does not move them):
nothing is sent. `tonight` is kept 30 s by party (the queue's poll asks every 3 s), a save forgets it. The card is drawn with
the page: every answer of the poll, a 204 too, carries tonight's plan's version (`X-Plan-Tonight`, `DjDashboardController.planVersion`;
"-" for none), and one other than the page's (`#planTonightVersion`) shows "📋 Plan na dziś się zmienił. Odśwież" above the card —
not a reload by itself, the DJ may be typing (scenario `plan-card-changed-notice`). A request for a song of tonight's plan is marked "📋 z planu" in the
queue (`EventPlanService.tonightSongs`, matched as the hosts' lists, `SongList`); the poll's version carries the songs' hash and the lists' and the ★ (`EveningLists.version`; the ★ alone are no change of the plan), so a plan
saved during the party marks the queue as it was (`DjDashboardControllerQueueCacheTest`). Scenario `plan-card-next-and-ticks`.

**The guests' songs on that card** (V92, Pro, whoever has WISHES and QUEUE; `DjWishQueueController`, `WishPickList`,
`fragments/wishes-queue.html`, `js/dashboard/wishes-card.js`): for an event with songs named "Artist - Title" — closed or
not, with a plan or not (`WishService.tonight`, dated `EveningSummaryService.eveningOf(now)`) — the button "Piosenki gości (38)": how many
may still be added, counted the same way with the page, with the list and after some were added. The list comes when the DJ unfolds it (GET), as it
stands against the queue then: each song once (`WishQueue.oneOfEachSong`: "Kygo - …" and "Kygo & Selena Gomez - …" are one, with the votes of
both), "★ Wybrane w domu" on top and ticked, "Pozostałe" under them, the most wished first in both, nothing of them ticked. With no ★ at the event: one list, `TICKED` = 20 ticked, each wished by at least `TICKED_FROM` = 2 guests — a text one
person wrote waits for the DJ's own tick. One that waits with fewer votes than wishes may be ticked (its votes go up), one that waits with
as many, or was played or skipped this evening, may not; one on the hosts' "nie grać" (`EveningLists`: the event's own or the party's), or played this evening by the DJ's program without a
request (`DeckSetService.playedSince`: "dziś już grane z programu DJ-a"), or hidden by the DJ from the event's guests ("🙈 Ukryta przed gośćmi"), is not ticked, but may be. "Zaznacz wszystkie" (the most wished
first, up to 50) and Shift + click (every song from the one clicked last, ticked or unticked as the one clicked; said beside the buttons
where there is a mouse; in a row up to the 50, never the far one past a gap) leave those three kinds to their own box too
(`Row.goesWithTheRest`); "Odznacz wszystkie" unticks every one. Under the list the card says, and a screen reader reads, how many are
ticked after each of the three and how many were left out. While they are sent the ticks stay as they were. The songs "Bez wykonawcy" are left
out (`WishService.namedWishes`). No "add all" without the list: the AI looked at most at whether a wish is a song, and the queue is on the guests' phones and the TV —
the card says so above its button.

"Dodaj do kolejki (3)" (POST, at most `WISHES_AT_ONCE` = 50, said when reached; only the event's own wishes, with the votes the server counted,
found by the song — `WishQueue.named`: guests writing meanwhile may have given a song of two names its other one) →
`SongRequestCommandService.addWishes`: under the party's requests' lock, each a row with `added_by_dj` and `from_wishes`, the party's next
number and as many votes as wishes, a microsecond apart; a song that waits gets its votes raised to that number, never added to — a second
click changes nothing. "Wyczyść kolejkę" takes the same lock (`DjService.clearQueue`): both write the waiting rows, and the two at once were
a deadlock. Refused or cut off, the page's notice says to send again — the ticks stay (`showRefused('again')`). The answer counts every ticked song: added, raised, there already, without room (the queue reads its 400 oldest). The
form's traps: the server takes 50 parts of a multipart form, so `partyCode` goes in the address, and 32 KB of its names and values
(`server.tomcat.max-http-form-post-size`: 50 names of 150 characters, in any alphabet); Spring splits a single value of a
`List<String>` at its commas ("Earth, Wind & Fire - September"), so `song` is read from the whole form — in "★" and
`/p/{code}/library/has` too (`SongsWithACommaWebTest`).

What the wishes are compared with is one object, `WishQueue`: the songs that wait, were played or skipped since 6:00 — by that moment, not by
when they were asked for —, or are wishes put into the queue since then and cleared with it (one of the evening before stays that evening's), kept by name and by title. The same song is the same name (`SongNames`) or
the same title with an artist in common (`LibraryKey`: "(Radio Edit)", "feat."). It is read by one statement (`findForWishes`): read apart, a
song played in between was in neither part and came back. A map, not every wish against every request: that took 6 s at 500 wishes and 2400
songs, under the lock the guests' requests wait for (0.2 s now). A cleared wish added again takes its old row back (`takeBackCleared`), and
what the summary keeps after a cleared history gives the votes back: a cleared wish is forgotten there (`forgetClearedWishes`), a played
or skipped one stays without them (`takeTheirVotesFromTheKept`): the same guests' votes count once.

The queue and the history mark it "📝 Życzenie" (💌 is a dedication). The summary counts all its votes, says "z życzeń przed imprezą: N", and
leaves the click out of the half-hours, the waits (the CSV's too) and the first request; the morning e-mail, its threshold of 5 and the
owner's report count it among the guests' requests. The nightly
clearing (a party quiet for 48 h, Section 4.1) counts the click as a request; an event within 30 days keeps what was asked for since the last "Zagrane". While the list is unfolded the queue's keys do nothing on the card (`queue-keys.js`; its button and
words too), Enter on a box sends nothing, and the button that sends only says it waits (`aria-disabled`): disabled it lost the focus, and
a second Enter was the queue's "Zagrane". Read out: the line of what was done, and the one under the list. `WishQueueIT` (two clicks and guests at once, "Zagrane"
or "Wyczyść kolejkę" in the middle, 6:00, a full queue, cleared and added again), `WishQueueTest`, `DjWishQueueControllerTest`; scenarios `wishes-card-*`, `day-theme-reads-dashboard-wishes-list`.
