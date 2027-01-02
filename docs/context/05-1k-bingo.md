> Part of `PROJECT_CONTEXT.md` (the index, at the repo root: what is in each part) — Section 5.1 (cont.). Keep it to what is true now.

**"Bingo muzyczne"** (V88, Pro — `PlanFeature.BINGO`; the permission POLLS, "Pytanie do gości i bingo muzyczne"; `docs/ideas.md` item 22,
the analysis https://claude.ai/artifact/PzPHeW2asRMd5shLEgDo3w): the DJ starts a game with a list of 12 … 60 artists they will surely play
tonight; each guest gets a 3 × 3 card of nine of them on the party page; a field is ticked when that artist plays; a full card wins a
code of three characters the guest shows the DJ, and the TV shows it too. No names, no points: only the full card wins, the lines are
progress ("Linie: 2 z 8"; a line comes after 4–6 songs of the list, too soon and too many at once for a prize).

**A game** (`party_bingo`, `BingoService.Game`): `artists` (`varchar(60)[]`, 12 … 60, `BingoService.tidyArtists`: one a line or split at
";", one line each, repeats by the queue's artist keys left out — "The Beatles" is "beatles"), `started_at`, `ended_at` (NULL = running;
one running a party, the partial unique index `uk_party_bingo_running`; "Zacznij grę" ends the one before under the party row's lock;
running longer than `RUNS_FOR` = 12 h counts as ended — `endOf`, `ENDS` in the SQL), `card_count`. A party keeps `MAX_GAMES` = 30;
deleted by "Usuń", with the party (its code followed, ON UPDATE CASCADE) and 90 days after the start (`BingoService.purge`, 04:56).

**The fields** (`BingoService.plays`): each artist of the list with its last play since the start (until the end) and its source —
🎧 the night's set (`deck_play`, V83: the program; `idx_deck_play_party_started`), 🙋 a request marked "Zagrane" (`song_requests.played_at`,
V89 `idx_song_requests_party_played`),
✔ the DJ's own tick (`party_bingo_mark`, "✔ Zagrane" / "Cofnij" on the DJ's page: a DJ without the program, or a song it missed). An
artist matches by any artist in common, as the queue compares them (`LibraryKey`: "Kygo & Selena Gomez" is ticked by Selena Gomez); a guest in the title is one of the song's artists too
(`LibraryKey.guestsIn` / `guestsOf`: "The Weeknd - I Feel It Coming (feat. Daft Punk)" ticks Daft Punk, as "The Weeknd feat. Daft Punk - …"
does — the queue's keys cut it from the title, so a library's title still matches); the DJ's list says "🙋 22:14 · feat." then, the song in
the marker's `title` (`Play.song` / `guest`; the guests never see it). Three
bounded reads (`LIMIT 1000`), kept `PLAYS_FRESH` = 10 s in memory per game (a DJ's tick reads them again at once): a room of phones reads
them once. The warm-up before "Zacznij grę" counts for nothing. A game that did not start leaves its reason in the log ("bingo not started — 3
different artist(s) in the list, 12 to 60 needed", or the party's 30 games; `DjBingoController.start`), never the artists' names.

**A card** (`party_bingo_card`, PK `(bingo_id, voter)`): `voter` is the guest's token (`PollService.voterOf`, the first 128 bits of the
SHA-256 of the session's id); the card's nine places are not kept — drawn from `SHA-256(game id : voter)` (`cellsOf`, a partial
Fisher–Yates), the same at every look — until the guest swaps a field. **"⇄ Wymień"** (V90, `BingoService.swap`, `POST /p/{code}/bingo/swap`):
while the game runs and the card has not won, a field not ticked gets another artist of the list, one the card has not; from then on the
nine places are kept (`cells` smallint[9], no NULL place) with, for each field, the moment of its swap (`cells_from`, NULL elements for the
fields as drawn). A swapped field counts only the songs played **`SWAP_GRACE` = 5 min after the swap** (the field says "⇄ liczy od
22:15"): a request's "Zagrane" and the DJ's "✔" carry the moment of the click, during the song or after it — without the margin a guest
would swap in the artist the room hears and get the ✅ when the DJ clicks (a known limit: a click later than 5 min after the swap —
several requests marked at once, a song longer than 5 min — still ticks it; the DJ's help says to click when the song starts). A field ticked now is refused (`TICKED`, the plays read fresh
under the lock): the guest's screen may be older than the card, and the swap would take a tick or a full card's win. At most
`MAX_SWAPS` = 3 a card (`swaps`; one field twice counts twice): a few make the card the guest's own, more would let it follow the
queue of requests on the guests' page and win ahead of a guest who only looks. Under the card row's lock, the game's end read again under
it, one `UPDATE` (a second one of the row in the transaction would take a share lock of the game's row for the foreign key and deadlock
with the DJ's "Usuń grę"). A code is written only for the card as it was found full (`win` … `AND swaps = …` — the count only grows),
so a swap a moment before gives no win of the old fields. An address's limit apart (`tryAcquireBingoSwap`, 300 / 10 min). Made at the guest's first look while the game runs (`seen_at`), under the game row's lock, at most
`MAX_CARDS` = 5 000 a game; a new card spends the address's limit (`GuestRequestLimiter.tryAcquireBingoCard`, as the 👍, counted apart:
300 cards / 10 min — a hall behind one address must get its cards, so a script keeping its cookies may hold many cards from the start;
the DJ looks at the winner's phone before the prize).
**A card made more than `LATE_AFTER` = 15 min after the start counts only the songs from its making**: a guest who drops the cookie late
gets a fresh card, not a full one. A full card wins at the guest's look (`win`) — while the game runs, or up to `SHOWN_AFTER_END` after its
end if it was full at the end (the fields of an ended game count only up to its end; "Zakończ grę" right after the deciding song takes
the prize from no one who did not look in time): a free code of `CODE_CHARS` (no 0/O,
1/I), written `WHERE code IS NULL` (two looks at once give one code), the unique index `uk_party_bingo_card_code` (two winners drawing one
code at once: the second draws again; `BingoServiceIT`). "✔ Wydane" (`given_at`) takes the code off the TV.

**The guest's page** (`BingoView`, `fragments/guest-bingo.html`, `js/guest-bingo.js`; `GuestBingoController` `GET /p/{code}/bingo`): the
card under the DJ's question, above the request form, folded to one line — "🎱 Bingo muzyczne · Zaznaczone: 5 z 9 · Linie: 1 z 8 ▾" —;
unfolded the 3 × 3 grid (the ticked fields green ✅, a swapped one "⇄ liczy od 22:15"), "↻ Sprawdź kartę" and, folded, "⇄ Wymień wykonawcę ·
zostało 2 z 3 ▾" ("Wszystkie wymiany wykorzystane (3 z 3)." once none are left, and no tap on a field; a full card without a
code — the game's `MAX_WINS` given — has no form and no such line) (two lists — "Pole", the ticked
fields disabled, "Na wykonawcę z listy DJ-a" — the artists played already last, "Wilki — już zagrane": one will hardly play again
and a swap for them is lost —, "Wymień"; a tap on a field not ticked opens it with that field picked and outlined on the
card; sent in the background, its button off until the answer, the card back in place, a note when it was not swapped,
`guest.bingo.note.*`; an expired form reloads the page (`GuestFormExpiredHandler`; the card is drawn from the session, a new one has another card, so the
swap is never sent again by itself), a failure says so under the form; the card fetched again — back on the
page, "↻" — keeps the form open with its picks, or folded when the field has played or the artist is no longer offered; no card is
fetched while a swap goes, and one fetched before it never covers its answer; the server reads a card into its memory through the
cache's loader, so a swap's forgetting never leaves a row from before it). The help says a field may be swapped only
while one can be. The DJ's page says the guests may swap and that "Zagrane" and ✔ are clicked when the song starts (`bingo.help`). A full card comes open: "🎉 BINGO! Pokaż DJ-owi swój kod:
7K2". Fetched again when the guest comes back to the page and on "↻" (`?open=true` keeps it unfolded) — no timer, and the card says so
("Karta nie odświeża się sama"). The session is made before the page is drawn while a game runs (as a question to answer); the card
alone (`GET /p/{code}/bingo`) makes none — a request without the cookie gets an empty place, no session, no card; an ended game shows
the guest's card for 15 minutes (`SHOWN_AFTER_END`) and makes no session. Its fields' names and ✅ have classes of their own
(`s2p-bingo-cell-*`), apart from the DJ's list (`s2p-bingo-row*`, `s2p-bingo-mark-btn`). On "DJ nie przyjmuje teraz próśb" too. Not on the kiosk (one device, many guests).

**The TV** (`tv.html`, `BingoView.addForScreen`): above the question or the list, "🎉 Bingo! Podejdź do DJ-a: 7K2 4QX" — the codes not
handed over in the last 15 minutes (at most 6) —, else while the game runs "🎱 Bingo trwa — Twoja karta jest na telefonie".

**The DJ's page** `/dj/bingo` (`DjBingoController`, `bingo.html`, `fragments/bingo-live.html`, `js/bingo.js`; reached from the dashboard's
QR card "🎱 Bingo muzyczne" and the page of "Pytanie do gości" — not a row of the settings: the folded page must fit one phone screen): the game running — "Karty: 214 · zagrani wykonawcy: 7 z 25", the winners (code, time,
"Wydaj nagrodę" — "look at the guest's phone: the code and nine ✅" —, then "✔ wydane 23:45"), each artist with what ticked it and when,
"✔ Zagrane" for the others (in columns of at least 14.5rem — one on a phone; with a mouse on a laptop rows of one line, 2.25rem, in columns of 12.5rem,
three — 50 artists about 900 px) (fetched again every 4 s, `GET /dj/bingo/{id}/live`) —, "Zakończ grę" (asks first) and the TV's link; for
15 minutes after the end (`BingoService.shownNow`) the same card as "Gra zakończona o 23:10", its winners and "Wydaj nagrodę" still
there, no "✔ Zagrane"; the list for a new game (open without a game, folded behind "Zacznij nową grę (kończy tę)"
while one runs, which asks first): the last game's list in the field, its count and the game's length as typed
(`BingoService.songsToFullCard`: ≈ 0.71 × the artists, the median of the analysis' simulation; a list refused says how many different
artists the server counted — `distinctArtists`, repeats by the queue's keys once), "+ artist" from the DJ's library (the 40
single artists with the most songs, `libraryArtists`, cached 10 min; not the rows read the other way round — `swapped`, an untagged
"Elektryczne Gitary - Kiler" would offer "Kiler" —, nor a file named the other way round, "Przyjaciel wie - Elektryczne Gitary": a row
whose twin, the same two names swapped — by their keys (`title_key` / `artists`), so other capitals or a version's words do not
hide it —, has an artist with more songs), **"🎲 Wylosuj 25 z biblioteki"** (`BingoService.DRAW_ARTISTS`; only with at least 12 of them;
a library of no more than 25: "Wstaw wszystkich z biblioteki (14)"): those artists shuffled in `bingo.js`, the first 25 replace the field's
list, their "+" off, the page back to the field (on a phone it is above the button), again for another draw — nothing sent until "Zacznij
grę" (the help says so), so the DJ takes out whom they will not play; the party's earlier lists at one tap; the earlier games (date,
artists, cards, winners — `winCounts` —, "Usuń"). Without Pro the offer; a game started before may be ended, handed over and deleted. **The evening summary**: "🎱
Bingo o 21:05: karty 214, zwycięzcy 3" (`EveningSummaryService.bingo`). The privacy policy (PL / EN) says what a card keeps and for how long.

Tests: `BingoServiceTest`, `BingoServiceIT`, `GuestBingoWebTest`, `BingoPageRenderTest`, `StaffPermissionEndpointsTest`,
`PlanFeatureEndpointsTest`; browser scenarios `guest-bingo-*` (with `guest-bingo-field-name-clear`), `bingo-list-tools`, `bingo-list-draw`, `bingo-list-draw-shows-the-list`,
`bingo-marks-in-rows-390` / `-1280` (each "✔ Zagrane" in its row), `bingo-list-columns-1280` / `-390`, `bingo-live-refresh`, `tv-bingo`.
