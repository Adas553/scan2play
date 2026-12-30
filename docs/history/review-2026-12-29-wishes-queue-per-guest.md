# Review 2026-12-29: the wishes into the queue (V92) and the songs per guest (V93)

An independent review of `2f97323c..fc406baa` by the owner's list (security, does it work, speed, looks, code and tests), on a running
application with its own database, then the fixes. Verdict: both ready after fixes, nothing urgent on production.

## Found and fixed (each with a test seen red first)

1. **One guest's repeated song counted each time** (V68, hurt by V92): ten times "Wilki - Baśka" was 10 wishes, ticked as "wished by at
   least 2 guests" and 10 votes in the queue. The session keeps the songs written; a repeat is said, not counted.
2. **"Wyczyść kolejkę" and "Dodaj zaznaczone" at once: a deadlock** (35 of 120 operations failed in a race test, 0 after): `clearQueue`
   takes the party's lock, as `clearHistory` and `restoreSong` do.
3. **A select's arrow hardly seen at night** (1.8 : 1 and 1.3 : 1): Bootstrap's light arrow, its dark one by day.
4. **A ticked song vanished without a word** when guests writing meanwhile gave a duet its other name: found by the song now.
5. **No focus ring on the boxes to tick**: the ring of the buttons and fields.
6. **The CSV's "Czekała (min)" of a wish** was the time since the DJ's click: empty.
7. **The wishes counted two ways:** the owner's report and the morning e-mail's threshold took them for the DJ's own additions.
8. **The wishes' secret link in the log** (`QrCodeService` logged every code's text; the kiosk's and the hosts' too): its length only.
9. **Looks:** the new event's fourth field alone on a line on a tablet; the wishes' refusal said to copy a text nobody typed.
10. **An IPv6 connection passed the limits by address** (a new address of its /64 for each request): counted by the /64, as at the login.
11. **The nightly clearing (04:40, and after every start) and "Dodaj zaznaczone" at once: a deadlock**, the shape of point 2 — a suspicion
    in the review, reproduced by a test after it. The clearing is over every party's rows, so it takes no party's lock; it skips the rows
    someone is writing until its next run (`FOR UPDATE SKIP LOCKED`).

Tests that were missing, found by breaking the code: the queue refreshed after `addWishes`, the login page not taken for an answer
(`redirect: 'manual'`, twice) — `WishQueueIT`, `wishes-card-session-over`.

## Measured (a big evening: 500 wishes, 350 waiting, 2 000 requests)

The list 0.10 s (median) / 0.20 s, 50 added 0.26 / 0.27 s, the longest another waited 0.08 s; a wedding: 0.01 / 0.02 s and 0.17 / 0.21 s.
100 guests writing 500 wishes at once: 2.6 s, no error, the numbers exact. Statements: the panel 10, the list 9, 50 added 97 (two a song),
the wishes' page 9, a guest's wish 6.

## The second review: `fc406baa..a5c67405` (2026-12-29, the fixes 2026-12-30)

An independent look at the fixes above and at the card's "Zaznacz wszystkie" and Shift + click. Verdict: both ready, nothing urgent.
Fixed after it, all minor:

1. **"Zaznacz / Odznacz wszystkie" said nothing to a screen reader** unless something was left out: "Zaznaczone: N." under the list.
2. **Shift + click left out the hosts' and the played songs without a word:** said as after "Zaznacz wszystkie", at the limit too.
3. **Shift past the 50 left a gap** (1 … 49 and 200): in a row up to the limit; the focus on the last one ticked.
4. **The ticks could be changed while the wishes were sent**, to no effect: they stay as sent.
5. **A live version refused as "already among your wishes":** the note names the guest's wish it is, and says that versions count as one.
6. **A duet's two artists from one guest were two votes** for one song: refused once another guest wrote both.
7. **The two buttons one under another at 320 px:** halves of one row.
8. `wishes-card.js` split (`initPick`, `initCard`); `WishQueue`'s positions no longer pose as a request's id; `(pointer: none)` explained.

Tests that were missing (six places broken on purpose stayed green): a guest's songs per event, the card for this evening's event only,
the /64 of the connection's own address, the wishes cleared from the queue in `guestRequestsSince`, Shift upwards at the limit, no text
selected by Shift. The `guide-nav-*` scenarios took a page that had not begun to scroll for one that had stopped (a busy computer).

Measured: the list of 500 0.08 s, 50 added 0.13 s, the longest another waited 0.09 s; 100 guests' 500 wishes at once 3.9 s, exact;
"Zaznacz wszystkie" over 500 27 ms. Not tried: Firefox, a phone, a screen reader.
