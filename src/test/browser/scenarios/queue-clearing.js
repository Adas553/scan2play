/* The line above the queue about requests leaving it after a day (#queueClearing; polling.js showClearing). */

S2P.scenario({
    name: 'queue-clearing-line',
    title: 'the line above the queue: the rule while nothing goes tonight, how many in yellow when some do, the way to the events in both; nothing waits — no line',
    setup: { queue: [{ id: 1, name: 'Wilki - Baśka', url: '' }] },
    run: async function (t) {
        const line = document.getElementById('queueClearing');
        const rule = line.querySelector('[data-clearing-rule]');
        const tonight = line.querySelector('[data-clearing-tonight]');
        const keep = line.querySelector('[data-clearing-keep]');
        const state = function () {
            return [line.getClientRects().length > 0, line.classList.contains('alert-warning'), !rule.hidden, !tonight.hidden, tonight.textContent];
        };
        await t.waitFor(function () { return !rule.hidden; }, 'the first poll', 8000);
        t.step('nothing goes tonight: the rule, quiet', state(), [true, false, true, false, '']);
        t.step('nothing to keep: no button', keep.getClientRects().length, 0);
        const events = line.querySelector('a');
        t.step('the way to the events', [events.textContent, new URL(events.href).pathname], ['Użyj Wydarzeń →', '/dj/wishes']);

        await t.stand.config({ clearing: '34 prośby znikną dziś w nocy i trafią do historii.' });
        await t.waitFor(function () { return !tonight.hidden; }, 'the number', 8000);
        t.step('some go: how many, in yellow', state(), [true, true, false, true, '34 prośby znikną dziś w nocy i trafią do historii.']);
        t.check('the way to the events stays', events.getClientRects().length > 0);

        const button = keep.querySelector('button');
        t.step('the button that keeps them', [keep.getClientRects().length > 0, button.textContent], [true, 'Zostaw na kolejną dobę']);
        button.click();
        const note = document.getElementById('restoreNote');
        await t.waitFor(function () { return !note.hidden; }, 'the answer', 5000);
        t.step('it says what it did', note.textContent, 'Zostają na kolejną dobę: 152. Dziś w nocy nic nie zniknie.');
        await t.waitFor(function () { return !rule.hidden; }, 'the line quiet again, without waiting for the next poll', 2000);
        t.step('the rule again, no button', [state(), keep.getClientRects().length], [[true, false, true, false, ''], 0]);
        t.step('sent once, for this party', (await t.stand.requests('POST /dj/dashboard/keep-queue')).map(function (r) { return !!r.q.partyCode; }), [true]);

        await t.stand.config({ queue: [], clearing: null });
        await t.waitFor(function () { return !document.querySelector('#song-list tr[data-song-id]'); }, 'an empty queue', 8000);
        t.step('nothing waits: no line', line.getClientRects().length, 0);
    }
});

S2P.scenario({
    name: 'queue-clearing-line-phone',
    title: 'the line above the queue on a phone: inside the screen, drawn by the page itself before the first poll',
    page: 'dashboard-other-version',
    viewport: '390,844',
    setup: { updatesStatus: 204 },
    run: async function (t) {
        const line = document.getElementById('queueClearing');
        t.step('the page\'s own rows say it', line.querySelector('[data-clearing-tonight]').textContent, '2 prośby znikną dziś w nocy i trafią do historii.');
        t.step('its own button only: the way to the events waits for the quiet line', [line.querySelector('[data-clearing-keep] button').getClientRects().length,
            line.querySelector('a').getClientRects().length], [1, 0]);
        const box = line.getBoundingClientRect();
        t.check('inside the screen', box.left >= 0 && box.right <= document.documentElement.clientWidth);
        t.check('above the list', box.bottom <= document.getElementById('song-list').getBoundingClientRect().top);
    }
});

(function () {
    const NIGHT = ['W nocy 30.12 zniknęły z kolejki 152 prośby.', '2026-12-30'];
    const line = function () { return document.getElementById('queueCleared'); };
    const shown = function () { return line().getClientRects().length > 0 ? line().querySelector('[data-cleared-words]').textContent : ''; };

    S2P.scenario({
        name: 'queue-cleared-line',
        title: 'what the last night took off the queue: said above it, also an empty one, with "↩ Przywróć" for that day; gone once they are back',
        setup: { queue: [], cleared: NIGHT },
        run: async function (t) {
            await t.waitFor(function () { return shown(); }, 'the line', 8000);
            t.step('how many, and when', shown(), NIGHT[0]);
            line().querySelector('form button').click();
            const note = document.getElementById('restoreNote');
            await t.waitFor(function () { return !note.hidden; }, 'the answer', 5000);
            t.step('how many went back', note.textContent, 'Wróciło do kolejki: 34.');
            t.step('sent: which day, of which party', (await t.stand.requests('POST /dj/dashboard/restore-day')).map(function (r) {
                return [r.q.day, !!r.q.partyCode];
            }), [[NIGHT[1], true]]);
            await t.waitFor(function () { return !shown(); }, 'no line', 5000);
        }
    });

    S2P.scenario({
        name: 'queue-cleared-line-closed',
        title: '✕ hides the line of that night for good on this device; the next night has its own',
        setup: { queue: [{ id: 1, name: 'Wilki - Baśka', url: '' }], cleared: NIGHT },
        run: async function (t) {
            await t.waitFor(function () { return shown(); }, 'the line', 8000);
            line().querySelector('[data-cleared-close]').click();
            t.step('closed', shown(), '');
            await t.stand.config({ queue: [{ id: 1, name: 'Wilki - Baśka', url: '' }, { id: 2, name: 'sanah - Szampan', url: '' }] });
            await t.waitFor(function () { return document.querySelectorAll('#song-list tr[data-song-id]').length === 2; }, 'new rows', 8000);
            t.step('new rows say it again: still closed', shown(), '');
            await t.stand.config({ queue: [], cleared: ['W nocy 31.12 zniknęło z kolejki 89 próśb.', '2026-12-31'] });
            await t.waitFor(function () { return shown(); }, 'the next night\'s', 8000);
            t.step('the next night\'s', shown(), 'W nocy 31.12 zniknęło z kolejki 89 próśb.');
        }
    });

    S2P.scenario({
        name: 'queue-cleared-line-history-gone',
        title: '"Wyczyść historię" takes with it what the night took: the line goes at once, though the queue is the same',
        setup: { queue: [{ id: 1, name: 'Wilki - Baśka', url: '' }], cleared: NIGHT },
        run: async function (t) {
            await t.waitFor(function () { return shown(); }, 'the line', 8000);
            document.querySelector('[data-dj-tab="history"]').click();
            await t.waitFor(function () { return document.getElementById('clearHistoryBtn'); }, 'the history with its button', 5000);
            window.confirm = function () { return true; };
            document.getElementById('clearHistoryBtn').click();
            await t.waitFor(function () { return line().hidden; }, 'no line', 5000);
            t.step('the queue is the one it was', document.querySelectorAll('#song-list tr[data-song-id]').length, 1);
        }
    });

    S2P.scenario({
        name: 'queue-morning-phone',
        title: 'the morning on a phone: both lines inside the screen, above the list, their buttons big enough for a thumb',
        page: 'dashboard-morning',
        viewport: '390,844',
        setup: { updatesStatus: 204 },
        run: async function (t) {
            t.step('drawn by the page itself', [shown().replace(/30\.12(\.2026)?/, '30.12'),   // another year than this one is named
                document.querySelector('[data-clearing-tonight]').textContent],
                [NIGHT[0], '2 prośby znikną dziś w nocy i trafią do historii.']);
            const width = document.documentElement.clientWidth;
            [line(), document.getElementById('queueClearing')].forEach(function (one) {
                const box = one.getBoundingClientRect();
                t.check(one.id + ' inside the screen', box.left >= 0 && box.right <= width);
                t.check(one.id + ' above the list', box.bottom <= document.getElementById('song-list').getBoundingClientRect().top);
                one.querySelectorAll('button').forEach(function (button) {
                    const size = button.getBoundingClientRect();
                    t.check('"' + (button.textContent.trim() || '✕') + '" at least 44 px high (' + Math.round(size.height) + ')',
                        size.height >= 43.5 && size.right <= width);
                });
            });
        }
    });

    S2P.scenario({
        name: 'queue-over-line',
        title: 'more wait than the table shows: the line says so and the count is of them all; the search counts the rows',
        setup: { queue: [{ id: 1, name: 'Wilki - Baśka', url: '' }, { id: 2, name: 'sanah - Szampan', url: '' }] },
        run: async function (t) {
            const over = document.getElementById('queueOver');
            const count = document.querySelector('#queueList [data-list-count]');
            await t.waitFor(function () { return document.querySelectorAll('#song-list tr[data-song-id]').length === 2; }, 'the rows', 8000);
            t.step('all of them in the table: no line', [over.getClientRects().length, count.textContent.trim()], [0, '2']);
            await t.stand.config({ queue: [{ id: 1, name: 'Wilki - Baśka', url: '' }, { id: 3, name: 'Kult - Arahja', url: '' }],
                over: ['Pokazujemy 400 z 430 próśb: najnowsze i te z największą liczbą głosów.', 430] });
            await t.waitFor(function () { return !over.hidden; }, 'the line', 8000);
            t.step('how many of how many', [over.textContent, count.textContent.trim()],
                ['Pokazujemy 400 z 430 próśb: najnowsze i te z największą liczbą głosów.', '430']);
            const search = document.querySelector('#queueList [data-list-search]');
            search.value = 'kult';
            search.dispatchEvent(new Event('input', { bubbles: true }));
            await t.waitFor(function () { return count.textContent.trim() === '1 / 2'; }, 'the search counts what it looks through', 3000);
        }
    });
})();
