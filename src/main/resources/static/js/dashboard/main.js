/**
 * The DJ dashboard's script: loaded as a module by dashboard.html (`<script type="module">`, no bundler). Each part is a module of
 * its own with explicit imports; they talk through the events of events.js. A module runs once, in import order, after the page has
 * been parsed.
 *
 *   list-tools.js      sorting, search, filters, "Show more" of the lists (the standalone history page loads it alone)
 *   forms.js           AJAX forms, the party link's "copy"
 *   tabs.js            Panel / History, the History tab loaded in place
 *   polling.js         the guest queue every 3 s, the server's guest limits
 *   settings-toggle.js the card "Impreza" and the QR code folded under one button
 *   cards.js           on a phone: the requests of the queue and the history folded, a tap unfolds one
 *   queue-keys.js      "Kopiuj" of a request and the queue's keys (↑ ↓, C, Enter, S, Esc)
 *   add-song.js        "Dodaj piosenkę": the form of a song asked for at the booth folded out over the queue
 *   install-hint.js    on a phone, under an empty queue: "Panel jako aplikacja", leading to "Zainstaluj aplikację"
 *   welcome.js         a new organiser's welcome above the queue, "Pierwszy raz? Napisz do nas", closed on the server
 *   push-offer.js      "Powiadomienia o prośbach" above the queue: the notifications switched on for this device, until "Nie, dziękuję"
 *   plan-card.js       "Plan wieczoru" above the queue (V77): tonight's plan, the next moment counted down, ✓ for each
 *   wishes-card.js     "Dodaj życzenia do kolejki" on the event's evening (V92): the guests' wishes picked into the queue
 *   play-history.js    "Zagrane samo": the card that pairs the DJ's program on the computer, which marks the queue's songs played
 *
 * "Zainstaluj aplikację" (install.js) and the notifications' switch (push.js) are on the page "Ustawienia imprezy" since 2026-10-10
 * (settings-page.js loads them with forms.js).
 *
 * Dependencies (DOM): <meta name="_csrf">, <meta name="_csrf_header">, <input id="partyCode">, <tbody id="song-list">,
 * <div id="queue-content">, <div id="history-content">.
 */
import './demo.js';   // first: in the demo, it stops every form before forms.js sees it
import './list-tools.js';
import './forms.js';
import './tabs.js';
import './polling.js';
import './settings-toggle.js';
import './cards.js';
import './queue-keys.js';
import './add-song.js';
import './install-hint.js';
import './welcome.js';
import './news.js';
import './push-offer.js';
import './plan-card.js';
import './wishes-card.js';
import './play-history.js';
