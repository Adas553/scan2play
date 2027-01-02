// The history split by day (2026-10-03): it keeps 30 days, so the parties of a month share it — a heading where a new day starts
// ("wtorek, 29.09"; "dziś —" / "wczoraj —" before it for the last two days). The headings are the server's (history.html); the
// search hides a heading with no rows left under it, and a sort by a column hides them all (the rows of a day are no longer
// together) — until the sort is undone, which puts the rows back in the server's order. The sample timeline
// (DashboardPageRenderTest): five entries on Tuesday 29.09, five on Monday 28.09.
(function () {
    const names = function (rows) { return Array.from(rows).map(function (row) { return row.getAttribute('data-song-name'); }); };
    const type = function (input, text) {
        input.value = text;
        input.dispatchEvent(new Event('input', { bubbles: true }));
    };

    S2P.scenario({
        name: 'history-by-day',
        title: 'the history: a heading where a new day starts; the search hides a day with nothing left, a sort hides the headings, undoing it brings the server\'s order back',
        setup: {},
        run: async function (t) {
            const box = document.getElementById('history-content');
            const list = function () { return box.querySelector('[data-list]'); };
            const titles = function () { return names(list().querySelectorAll('tbody tr[data-song-name]')); };
            const tuesday = '# wtorek, ' + t.day('29.09.2026');
            const monday = '# poniedziałek, ' + t.day('28.09.2026');
            /** The rows of the list as the DJ sees them: a day heading as "# its text", a song as its name. */
            const seen = function () {
                return Array.from(list().querySelectorAll('tbody tr')).filter(function (row) {
                    return row.getClientRects().length > 0 && (row.hasAttribute('data-day-heading') || row.hasAttribute('data-song-name'));
                }).map(function (row) {
                    return row.hasAttribute('data-day-heading') ? '# ' + row.textContent.replace(/\s+/g, ' ').trim() : row.getAttribute('data-song-name');
                });
            };
            document.querySelector('[data-dj-tab="history"]').click();
            await t.waitFor(function () { return list(); }, 'the history', 5000);
            t.step('the first page: one day, its heading on top', seen(),
                [tuesday, 'Żółć — piosenka', 'Played Alpha', 'Rejected Beat', 'Played Bravo']);

            list().querySelector('[data-history-more]').click();
            await t.waitFor(function () { return titles().length === 10; }, 'the longer history', 5000);
            t.step('the whole timeline: a second heading where Monday starts', seen(),
                [tuesday, 'Żółć — piosenka', 'Played Alpha', 'Rejected Beat', 'Played Bravo', 'Guest Charlie',
                 monday, 'Rejected Delta', 'Played Echo', 'Guest Foxtrot', 'Rejected Golf', 'Played Hotel']);

            const search = list().querySelector('[data-list-search]');
            type(search, 'played');
            t.step('a search that finds rows of both days keeps both headings', seen(),
                [tuesday, 'Played Alpha', 'Played Bravo', monday, 'Played Echo', 'Played Hotel']);
            type(search, 'echo');
            t.step('a search that finds rows of one day shows only its heading', seen(), [monday, 'Played Echo']);
            type(search, 'nothing like this');
            t.step('nothing found: no heading either', seen(), []);
            type(search, '');

            const songHeader = list().querySelector('th[data-sort="song"]');
            songHeader.click();
            t.step('sorted by song: no headings (the days are mixed)', seen().slice(0, 3), ['Guest Charlie', 'Guest Foxtrot', 'Played Alpha']);
            songHeader.click();
            songHeader.click();
            t.step('the sort undone (third click): the server\'s order and the headings are back', seen(),
                [tuesday, 'Żółć — piosenka', 'Played Alpha', 'Rejected Beat', 'Played Bravo', 'Guest Charlie',
                 monday, 'Rejected Delta', 'Played Echo', 'Guest Foxtrot', 'Rejected Golf', 'Played Hotel']);
        }
    });

    // The owner (2026-10-03): "jak naciskam pokaż więcej, to filtr znika" — the longer list replaced the old one, and the sort by a
    // column was gone (the filter button and the search text were kept). Now the sort is kept too.
    S2P.scenario({
        name: 'history-more-keeps-the-sort',
        title: 'the history sorted by a column: "Show more" and a filter button keep the sort (and the search text)',
        setup: {},
        run: async function (t) {
            const box = document.getElementById('history-content');
            const list = function () { return box.querySelector('[data-list]'); };
            const titles = function () { return names(list().querySelectorAll('tbody tr[data-song-name]')); };
            const headingsShown = function () {
                return Array.from(list().querySelectorAll('tr[data-day-heading]')).filter(function (row) { return row.getClientRects().length > 0; }).length;
            };
            const sortOf = function (key) { return list().querySelector('th[data-sort="' + key + '"]').className.match(/sort-(asc|desc)/); };
            document.querySelector('[data-dj-tab="history"]').click();
            await t.waitFor(function () { return list(); }, 'the history', 5000);

            const songHeader = function () { return list().querySelector('th[data-sort="song"]'); };
            songHeader().click();
            songHeader().click();
            t.step('sorted by song, Z to A', titles(), ['Żółć — piosenka', 'Rejected Beat', 'Played Bravo', 'Played Alpha']);

            list().querySelector('[data-history-more]').click();
            await t.waitFor(function () { return titles().length === 10; }, 'the longer history', 5000);
            t.step('after "Show more" the longer list is sorted the same way, the header says so, no day headings',
                [titles().slice(0, 3), sortOf('song') && sortOf('song')[1], headingsShown()], [['Żółć — piosenka', 'Rejected Golf', 'Rejected Delta'], 'desc', 0]);

            type(list().querySelector('[data-list-search]'), 'rejected');
            list().querySelector('[data-list-filter="rejected"]').click();
            await t.waitFor(function () { return titles().length === 3; }, 'the rejected entries', 5000);
            t.step('a filter button keeps the sort and the search text', [titles(), sortOf('song') && sortOf('song')[1],
                list().querySelector('[data-list-search]').value], [['Rejected Golf', 'Rejected Delta', 'Rejected Beat'], 'desc', 'rejected']);

            songHeader().click();
            t.step('the third click still undoes it: the server\'s order', titles(), ['Rejected Beat', 'Rejected Delta', 'Rejected Golf']);
        }
    });
})();

// The owner (2026-10-08): on a wide screen "⏭ Pominięta przez DJ-a" / "🧹 Wyczyszczona przez DJ-a" stretched the verdict's column
// (the songs broke into four lines) and "↩ Przywróć" went under the words. Now one word in capitals, as "ZAGRANE" / "ODRZUCONE",
// what it means in its title, and "↩ Przywróć" on the same line.
S2P.scenario({
    name: 'history-wide-skip-and-clear',
    title: 'the history on a wide screen: a skip and a clear are one word in capitals (the meaning in the title), "↩ Przywróć" on the same line',
    setup: {},
    run: async function (t) {
        const row = function (name) { return document.querySelector('#history-content tr[data-song-name="' + name + '"]'); };
        const word = function (tr) {
            const label = Array.from(tr.querySelectorAll('.s2p-skipped-label')).filter(function (el) { return el.getClientRects().length > 0; })[0];
            return label ? [label.innerText.trim(), /przez DJ-a/.test(label.title)] : null;
        };
        const middle = function (el) { const box = el.getBoundingClientRect(); return box.top + box.height / 2; };
        document.querySelector('[data-dj-tab="history"]').click();
        await t.waitFor(function () { return row('Rejected Beat'); }, 'the history', 5000);
        const skipped = row('Rejected Beat');
        t.step('skipped: one word in capitals, the meaning in its title', word(skipped), ['POMINIĘTE', true]);
        const label = skipped.querySelector('.s2p-skipped-label');
        const restore = skipped.querySelector('form[action="/dj/dashboard/restore"] button');
        t.check('"↩ Przywróć" beside the word, on the same line',
            restore.getBoundingClientRect().left > label.getBoundingClientRect().right && Math.abs(middle(restore) - middle(label)) < 6);
        document.querySelector('#history-content [data-history-more]').click();   // the cleared one is older than the first four
        await t.waitFor(function () { return row('Rejected Delta'); }, 'the older entries', 5000);
        t.step('cleared: one word in capitals, the meaning in its title, no "↩ Przywróć"',
            [word(row('Rejected Delta')), row('Rejected Delta').querySelectorAll('form[action="/dj/dashboard/restore"]').length],
            [['WYCZYSZCZONE', true], 0]);
    }
});

// The owner (2026-10-12): the history's count was a small badge in the row of the filters; the queue's is in its heading, "Kolejka 8".
S2P.scenario({
    name: 'history-count-in-heading',
    title: 'the History tab: its count in the heading "Historia imprezy", as big as the queue\'s in "Kolejka" — and still the search\'s "n / m"',
    setup: { queue: [{ id: 1, name: 'Wilki - Baśka', url: 'https://www.youtube.com/results?search_query=Wilki' }] },
    run: async function (t) {
        const queueCount = document.querySelector('#queueList [data-list-count]');
        const size = function (el) { return Math.round(el.getBoundingClientRect().height); };
        const queueSize = size(queueCount);
        document.querySelector('[data-dj-tab="history"]').click();
        await t.waitFor(function () { return document.querySelector('#history-content tr[data-decision]'); }, 'the history', 5000);
        const count = document.querySelector('#history-content [data-list-count]');
        t.step('in the heading, the only count of the list', [!!count.closest('h4'), document.querySelectorAll('#history-content [data-list-count]').length],
            [true, 1]);
        t.check('as big as the queue\'s (' + size(count) + ' / ' + queueSize + ' px)', Math.abs(size(count) - queueSize) <= 1);
        const search = document.querySelector('#history-content [data-list-search]');
        search.value = 'played';
        search.dispatchEvent(new Event('input', { bubbles: true }));
        t.check('the search still counts in it (' + count.textContent + ')', /^\d+ \/ \d+\+?$/.test(count.textContent.trim()));
    }
});

// The design review of 2026-10-10 (variant C, https://claude.ai/artifact/HJ7JdqVoXRpBGdD7h3d2Wv): on a computer the comment's column was
// the widest and the loudest, the songs broke inside words, "Klimat" said the same in every row, eight colours of text competed.
S2P.scenario({
    name: 'history-wide-calm',
    title: 'the history on a wide screen: no "Klimat" or comment column, under the song one muted line "Gość: … · AI: …" (the whole in its title), the decision a coloured dot and one quiet word, the vibe in its title',
    setup: {},
    run: async function (t) {
        document.querySelector('[data-dj-tab="history"]').click();
        await t.waitFor(function () { return document.querySelector('#history-content tr[data-song-name="Rejected Beat"]'); }, 'the history', 5000);
        const row = function (name) { return document.querySelector('#history-content tr[data-song-name="' + name + '"]'); };
        const shows = function (el) { return !!el && el.getClientRects().length > 0; };
        t.step('the columns: ID, time, song, votes, decision', Array.from(document.querySelectorAll('#history-content thead th')).filter(shows)
            .map(function (th) { return th.innerText.trim().split('\n')[0].toLowerCase(); }), ['id', 'godzina', 'piosenka', 'głosy', 'decyzja']);

        const alpha = row('Played Alpha');
        const sub = alpha.querySelector('.s2p-history-sub');
        t.step('under the song one line: the guest\'s words · the AI\'s comment; no separate guest\'s line, no comment cell',
            [shows(sub) && sub.textContent.trim(), shows(alpha.querySelector('.guest-text')), shows(alpha.querySelector('td.s2p-comment-cell'))],
            ['Gość: „orła cień” · AI: ok', false, false]);
        const long = row('Rejected Beat').querySelector('.s2p-history-sub');
        t.check('a long comment: one line, the whole of it in the title (' + Math.round(long.getBoundingClientRect().height) + ' px)',
            long.getBoundingClientRect().height < 1.6 * parseFloat(getComputedStyle(long).lineHeight) && /parkiet chce dziś czegoś szybszego/.test(long.title));
        const table = document.querySelector('#history-content table').getBoundingClientRect();
        t.check('the song takes the width (its column at least 45 % of the table)',
            alpha.querySelector('td[data-sort-value="song"]').getBoundingClientRect().width >= table.width * 0.45);

        const word = function (name) { return row(name).querySelector('.s2p-decision-word'); };
        const colour = function (el, pseudo) { return getComputedStyle(el, pseudo).color; };
        const words = ['Played Alpha', 'Rejected Beat', 'Played Bravo'].map(function (name) { return colour(word(name)); });
        t.step('the words one quiet colour', new Set(words).size, 1);
        t.step('the dots tell played from skipped', colour(word('Played Alpha'), '::before') !== colour(word('Rejected Beat'), '::before'), true);
        t.step('the vibe the AI judged by: the decision\'s title', word('Played Alpha').closest('td').title, 'Klimat: Pop');
    }
});

// The owner (2026-10-10): with "↩ Przywróć" at the played ones too, the buttons stood at different places — right after "ZAGRANE",
// further after the longer "POMINIĘTE". The words take one width (the longest of those with a button), so the buttons form a column —
// with "✓ Przyjmij" of the ones the AI rejected.
S2P.scenario({
    name: 'history-wide-restore-aligned',
    title: 'the history on a wide screen: every "↩ Przywróć" (after "ZAGRANE" or "POMINIĘTE") and "✓ Przyjmij" (after "ODRZUCONE") starts at the same place',
    setup: {},
    run: async function (t) {
        document.querySelector('[data-dj-tab="history"]').click();
        await t.waitFor(function () { return document.querySelector('#history-content tr[data-song-name="Rejected Beat"]'); }, 'the history', 5000);
        document.querySelector('#history-content [data-history-more]').click();   // the one the AI rejected is older than the first four
        await t.waitFor(function () { return document.querySelector('#history-content tr[data-song-name="Rejected Golf"]'); }, 'the older entries', 5000);
        const buttons = Array.from(document.querySelectorAll('#history-content form[action="/dj/dashboard/restore"] button'))
            .filter(function (b) { return b.getClientRects().length > 0; });
        const lefts = buttons.map(function (b) { return Math.round(b.getBoundingClientRect().left); });
        const words = buttons.map(function (b) { return b.closest('td').innerText.replace(b.innerText, '').trim(); });
        t.step('after a played, a skipped and a rejected one', ['ZAGRANE', 'POMINIĘTE', 'ODRZUCONE'].map(function (word) {
            return words.indexOf(word) >= 0;
        }), [true, true, true]);
        t.check('one column of buttons (left edges ' + lefts.join(', ') + ')', Math.max.apply(null, lefts) - Math.min.apply(null, lefts) <= 1);
    }
});

// The longest word before a button, with "automatycznie" under it — in English the second line is the longer one.
const clearedLinedUp = function (words) {
    return async function (t) {
        const left = function (b) { return Math.round(b.getBoundingClientRect().left); };
        const middle = function (el) { const box = el.getBoundingClientRect(); return (box.top + box.bottom) / 2; };
        const buttons = Array.from(document.querySelectorAll('form[action="/dj/dashboard/restore"] button'));
        const cleared = document.querySelector('tr[data-song-name="Boney M. - Rasputin"] td[class*="status-"]');
        const word = cleared.querySelector('.s2p-decision-word');
        t.step('its word', word.innerText.split('\n').slice(0, 2), words);
        t.step('a button in every row', buttons.length, document.querySelectorAll('tr[data-decision]').length);
        t.step('one column of buttons', new Set(buttons.map(left)).size, 1);
        t.check('beside both lines', Math.abs(middle(word) - middle(cleared.querySelector('button'))) <= 2);
    };
};
S2P.scenario({
    name: 'history-cleared-restore-aligned',
    title: 'the history on a wide screen with a request the app cleared: its "↩ Przywróć" starts where the others do, beside the middle of both its lines',
    page: 'history-page',
    setup: {},
    run: clearedLinedUp(['WYCZYSZCZONE', 'automatycznie'])
});
S2P.scenario({
    name: 'history-cleared-restore-aligned-en',
    title: 'the same in English',
    page: 'history-page-en',
    setup: {},
    run: clearedLinedUp(['CLEARED', 'automatically'])
});

// The AI rejected about one request in fourteen at the first real party, some of them songs the DJ then typed in by hand.
S2P.scenario({
    name: 'history-accept-rejected',
    title: 'a request the AI rejected has "✓ Przyjmij" in the history: one click sends it to the queue in the background',
    setup: {},
    run: async function (t) {
        document.querySelector('[data-dj-tab="history"]').click();
        await t.waitFor(function () { return document.querySelector('#history-content [data-history-more]'); }, 'the history', 5000);
        document.querySelector('#history-content [data-history-more]').click();
        const row = function () { return document.querySelector('#history-content tr[data-song-name="Rejected Golf"]'); };
        await t.waitFor(row, 'the older entries', 5000);
        const button = row().querySelector('form[action="/dj/dashboard/restore"] button');
        t.step('what it says', [button.textContent.trim(), /mimo decyzji AI/.test(button.title)], ['✓ Przyjmij', true]);
        const fetched = await t.stand.count('GET /dj/history-view/fragment');
        button.click();
        for (let i = 0; i < 40 && await t.stand.count('POST /dj/dashboard/restore') === 0; i++) await t.sleep(100);
        t.step('sent: which request, of which party', (await t.stand.requests('POST /dj/dashboard/restore')).map(function (r) {
            return [r.q.id, !!r.q.partyCode];
        }), [['9', true]]);
        for (let i = 0; i < 40 && await t.stand.count('GET /dj/history-view/fragment') === fetched; i++) await t.sleep(100);
        t.check('the history fetched again', await t.stand.count('GET /dj/history-view/fragment') > fetched);
    }
});

S2P.scenario({
    name: 'history-accept-waits-already',
    title: '"✓ Przyjmij" of a song that waits already: the panel says which one waits, for a few seconds, where "Cofnij" stands and never over it; put back, it says nothing',
    setup: { queue: [{ id: 1, name: 'Wilki - Baśka', url: '' }], restoreWaits: 'Ta piosenka już czeka w kolejce: Golf <b> (#27)' },
    run: async function (t) {
        const note = document.getElementById('restoreNote');
        // the rendered row has the buttons (the stand-in's polled rows do not): kept for the skip below
        const waiting = document.querySelector('#song-list tr[data-song-id="1"]').cloneNode(true);
        const button = function () { return document.querySelector('#history-content tr[data-song-name="Rejected Golf"] form[action="/dj/dashboard/restore"] button'); };
        document.querySelector('[data-dj-tab="history"]').click();
        // the history fetched after each click shows its newest entries only
        const accept = async function (what) {
            await t.waitFor(function () { return !button() && document.querySelector('#history-content [data-history-more]'); }, 'the history, ' + what, 5000);
            document.querySelector('#history-content [data-history-more]').click();
            await t.waitFor(button, 'the older entries, ' + what, 5000);
            button().click();
        };
        t.step('nothing said before', note.hidden, true);
        await accept('first');
        await t.waitFor(function () { return !note.hidden; }, 'the line', 5000);
        t.step('the server\'s line, as text', [note.textContent, note.querySelector('b')], ['Ta piosenka już czeka w kolejce: Golf <b> (#27)', null]);
        const place = note.getBoundingClientRect();
        t.check('on the screen', place.left >= 0 && place.right <= document.documentElement.clientWidth && place.bottom <= window.innerHeight);
        t.check('not taken for a refusal', document.querySelector('[data-form-refused]').hidden);
        await t.waitFor(function () { return note.hidden; }, 'gone by itself', 10000);

        await accept('before a skip');
        await t.waitFor(function () { return !note.hidden; }, 'the line before a skip', 5000);
        document.querySelector('#song-list').appendChild(waiting);
        waiting.querySelector('form[action="/dj/dashboard/dismiss"] button').click();
        await t.waitFor(function () { return !document.getElementById('undoSkip').hidden; }, '"Cofnij" of a song skipped meanwhile', 5000);
        t.step('"Cofnij" is not covered by the line', note.hidden, true);

        await accept('before one put back');
        await t.waitFor(function () { return !note.hidden; }, 'the line before one put back', 5000);
        await t.stand.config({ restoreWaits: null });
        const sent = await t.stand.count('POST /dj/dashboard/restore');
        await accept('put back');
        for (let i = 0; i < 40 && await t.stand.count('POST /dj/dashboard/restore') === sent; i++) await t.sleep(100);
        await t.sleep(300);
        t.step('put back: no words', note.hidden, true);
    }
});

S2P.scenario({
    name: 'undo-waits-already',
    title: '"Cofnij" of a song that waits again meanwhile: the panel says which one waits; a page in place of the answer (a Wi-Fi login) is no message',
    setup: { queue: [{ id: 1, name: 'Wilki - Baśka', url: '' }], restoreWaits: 'Ta piosenka już czeka w kolejce: Wilki - Baśka (#27)' },
    run: async function (t) {
        const note = document.getElementById('restoreNote');
        const undo = document.getElementById('undoSkip');
        // the rendered row has the buttons (the stand-in's polled rows do not)
        const row = document.querySelector('#song-list tr[data-song-id="1"]').cloneNode(true);
        const skipAndUndo = async function (what) {
            const sent = await t.stand.count('POST /dj/dashboard/restore');
            document.querySelector('#song-list').appendChild(row.cloneNode(true));
            document.querySelector('#song-list tr:last-child form[action="/dj/dashboard/dismiss"] button').click();
            await t.waitFor(function () { return !undo.hidden; }, '"Cofnij", ' + what, 5000);
            undo.querySelector('[data-undo-button]').click();
            for (let i = 0; i < 40 && await t.stand.count('POST /dj/dashboard/restore') === sent; i++) await t.sleep(100);
        };
        await skipAndUndo('first');
        await t.waitFor(function () { return !note.hidden; }, 'the line', 5000);
        t.step('which one waits, in place of "Cofnij"', [note.textContent, undo.hidden], ['Ta piosenka już czeka w kolejce: Wilki - Baśka (#27)', true]);

        await t.stand.config({ restoreWaits: '<h1>Wi-Fi</h1>', restoreWaitsType: 'text/html' });
        await skipAndUndo('with a page for an answer');
        await t.sleep(400);
        t.step('nothing said', note.hidden, true);
    }
});

(function () {
    const open = async function (t) {
        document.querySelector('[data-dj-tab="history"]').click();
        await t.waitFor(function () { return document.querySelector('#history-content [data-day-heading] form'); }, 'the history', 5000);
        return document.querySelector('#history-content [data-day-heading] form');
    };

    S2P.scenario({
        name: 'history-restore-all',
        title: '"↩ Przywróć wszystkie" at a day the app cleared: asks first, sends the day, the panel says how many went back, the history fetched again',
        setup: { historyPage: 'history-cleared.html' },
        run: async function (t) {
            const form = await open(t);
            const button = form.querySelector('button');
            t.step('what it says', button.textContent.trim(), '↩ Przywróć wszystkie (34)');
            const asked = [];
            let answer = false;
            window.confirm = function (text) { asked.push(text); return answer; };
            button.click();
            await t.sleep(300);
            t.step('"no": nothing sent', [asked.length, await t.stand.count('POST /dj/dashboard/restore-day')], [1, 0]);

            const fetched = await t.stand.count('GET /dj/history-view/fragment');
            answer = true;
            button.click();
            const note = document.getElementById('restoreNote');
            await t.waitFor(function () { return !note.hidden; }, 'the line', 5000);
            t.step('how many', note.textContent, 'Wróciło do kolejki: 34.');
            t.step('sent: which day, of which party', (await t.stand.requests('POST /dj/dashboard/restore-day')).map(function (r) {
                return [r.q.day, !!r.q.partyCode];
            }), [['2026-09-29', true]]);
            for (let i = 0; i < 40 && await t.stand.count('GET /dj/history-view/fragment') === fetched; i++) await t.sleep(100);
            t.check('the history fetched again', await t.stand.count('GET /dj/history-view/fragment') > fetched);
        }
    });

    S2P.scenario({
        name: 'history-restore-all-phone',
        title: '"↩ Przywróć wszystkie" on a phone: in the day\'s heading, inside the screen, big enough for a thumb',
        viewport: '390,844',
        setup: { historyPage: 'history-cleared.html' },
        run: async function (t) {
            const button = (await open(t)).querySelector('button');
            const box = button.getBoundingClientRect();
            t.check('inside the screen', box.left >= 0 && box.right <= document.documentElement.clientWidth);
            t.check('at least 44 px high (' + Math.round(box.height) + ')', box.height >= 43.5);
            const heading = button.closest('td').getBoundingClientRect();
            const card = document.querySelector('#history-content tr[data-decision]').getBoundingClientRect();
            t.step('the heading as wide as the cards under it', [heading.left, heading.right].map(Math.round), [card.left, card.right].map(Math.round));
            const day = button.closest('td').querySelector('span');
            day.textContent = 'wczoraj — poniedziałek, 28.09.2026';
            const wrapped = button.getBoundingClientRect();
            t.check('under a long date too the button ends where the cards do (' + Math.round(card.right - wrapped.right) + ' px)',
                wrapped.top >= day.getBoundingClientRect().bottom && card.right - wrapped.right < 8);
        }
    });
})();
