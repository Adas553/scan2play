/* The line above the queue about requests leaving it after a day (#queueClearing; polling.js showClearing). */

S2P.scenario({
    name: 'queue-clearing-line',
    title: 'the line above the queue: the rule while nothing goes tonight, how many in yellow when some do, the way to the events in both; nothing waits — no line',
    setup: { queue: [{ id: 1, name: 'Wilki - Baśka', url: '' }] },
    run: async function (t) {
        const line = document.getElementById('queueClearing');
        const rule = line.querySelector('[data-clearing-rule]');
        const tonight = line.querySelector('[data-clearing-tonight]');
        const state = function () {
            return [line.getClientRects().length > 0, line.classList.contains('alert-warning'), !rule.hidden, !tonight.hidden, tonight.textContent];
        };
        await t.waitFor(function () { return !rule.hidden; }, 'the first poll', 8000);
        t.step('nothing goes tonight: the rule, quiet', state(), [true, false, true, false, '']);
        const events = line.querySelector('a');
        t.step('the way to the events', [events.textContent, new URL(events.href).pathname], ['Użyj Wydarzeń →', '/dj/wishes']);

        await t.stand.config({ clearing: '34 prośby znikną dziś w nocy i trafią do historii.' });
        await t.waitFor(function () { return !tonight.hidden; }, 'the number', 8000);
        t.step('some go: how many, in yellow', state(), [true, true, false, true, '34 prośby znikną dziś w nocy i trafią do historii.']);
        t.check('the way to the events stays', events.getClientRects().length > 0);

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
        const box = line.getBoundingClientRect();
        t.check('inside the screen', box.left >= 0 && box.right <= document.documentElement.clientWidth);
        t.check('above the list', box.bottom <= document.getElementById('song-list').getBoundingClientRect().top);
    }
});
