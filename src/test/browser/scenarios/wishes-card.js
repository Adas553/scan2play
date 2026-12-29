// "Dodaj życzenia do kolejki" on the event's evening (V92, js/dashboard/wishes-card.js): the card fetches the wishes when it is
// unfolded, the 20 most wished ticked; the button counts the ticked ones and at 50 no more can be ticked, which it says; "Dodaj
// zaznaczone" sends them once, by the card's own fetch — not by forms.js too —, says what it did under the card's name and fetches the
// queue. While the list is unfolded the queue's keys (queue-keys.js) do nothing on the card.
(function () {
    const card = function () { return document.getElementById('wishesCard5'); };
    const open = function () { return card().querySelector('[data-wishes-open]'); };
    const add = function () { return card().querySelector('[data-wishes-add]'); };
    const free = function () {
        return Array.from(card().querySelectorAll('[data-wish-free] input'));
    };
    const fits = function () {
        return document.documentElement.scrollWidth <= document.documentElement.clientWidth;
    };
    const unfold = async function (t) {
        open().click();
        await t.waitFor(function () { return !!add(); }, 'the wishes', 3000);
    };
    const tickAll = function () {
        free().forEach(function (box) { if (!box.disabled && !box.checked) box.click(); });
    };
    const QUEUE = [{ id: 1, name: 'Daft Punk - One More Time', url: '' }];

    S2P.scenario({
        name: 'wishes-card-adds',
        title: 'the wishes on a phone: unfolded with 20 ticked, at most 50, sent once, what it did said, the queue fetched',
        page: 'dashboard-wishes',
        viewport: '390,844',
        setup: { queue: QUEUE },
        run: async function (t) {
            await t.sleep(400);
            t.step('folded: nothing fetched yet', [open().getAttribute('aria-expanded'),
                await t.stand.count('GET /dj/wishes/5/queue')], ['false', 0]);
            await unfold(t);
            t.step('unfolded, 20 counted on the button', [open().getAttribute('aria-expanded'), open().textContent, add().textContent],
                ['true', 'Zwiń', 'Dodaj zaznaczone (20)']);
            t.check('nothing sideways', fits());
            const list = card().querySelector('.s2p-wishes-list');
            t.check('the list scrolls in its box, the button under it', list.scrollHeight > list.clientHeight
                && add().getBoundingClientRect().top >= list.getBoundingClientRect().bottom);
            t.check('rows and buttons to tap: 44 px', [open(), add(), card().querySelector('.s2p-wishes-row')].every(function (e) {
                return e.getBoundingClientRect().height >= 44;
            }));

            const full = function () { return card().querySelector('[data-wishes-full]').textContent; };
            t.step('under the limit nothing is said of it', full(), '');
            tickAll();
            t.step('no more than 50 ticked', [free().filter(function (b) { return b.checked; }).length, add().textContent],
                [50, 'Dodaj zaznaczone (50)']);
            t.check('the others cannot be ticked', free().every(function (b) { return b.checked || b.disabled; }));
            t.check('why is said', /^Zaznaczone 50, więcej naraz się nie da\./.test(full()));
            t.check('nothing sideways with it', fits());
            free().filter(function (b) { return b.checked; }).forEach(function (b) { b.click(); });
            t.step('none ticked: nothing to send', [add().textContent, add().disabled, full()], ['Dodaj zaznaczone (0)', true, '']);
            free().slice(0, 3).forEach(function (b) { b.click(); });

            let told = 0;   // the poll comes every 3 s anyway: that it is asked for at once shows in the page's event
            document.addEventListener('s2p:guest-queue-changed', function () { told++; });
            const button = add();
            button.focus();   // as a finger's or a mouse's click does
            button.click();
            button.click();
            await t.waitFor(function () { return !!card().querySelector('[data-wishes-done]'); }, 'what it did', 3000);
            await t.waitFor(function () { return /Artysta 1 - Piosenka 1/.test(document.getElementById('song-list').textContent); },
                'the song in the queue', 2500);
            const sent = await t.stand.requests('POST /dj/wishes/5/queue');
            t.step('sent once: the three songs, the party, the token', [sent.length, sent[0].q.songs, sent[0].q.partyCode,
                sent[0].q['X-CSRF-TOKEN']], [1, '3', 'HARN1', 'harness-csrf-token']);
            t.step('the queue asked for at once', told, 1);
            t.check('what it did said', /Dodane do kolejki: 19\./.test(card().textContent));
            t.step('folded, the list gone, the focus on its button', [open().getAttribute('aria-expanded'), !!add(),
                document.activeElement === open()], ['false', false, true]);
            t.check('what it did is in the part read out', !!card().querySelector('[role="status"] [data-wishes-done]'));
            await unfold(t);
            t.step('unfolded again: the last answer gone', !!card().querySelector('[data-wishes-done]'), false);
        }
    });

    S2P.scenario({
        name: 'wishes-card-fifty',
        title: '50 wishes ticked are sent, the longest names too: no more parts of the form, and no larger, than the server takes',
        page: 'dashboard-wishes',
        setup: { queue: QUEUE },
        run: async function (t) {
            await unfold(t);
            free().forEach(function (b, i) { b.value = ('Ż'.repeat(150) + i).slice(-150); });
            tickAll();
            add().click();
            await t.waitFor(function () { return !!card().querySelector('[data-wishes-done]'); }, 'what it did', 3000);
            const sent = await t.stand.requests('POST /dj/wishes/5/queue');
            t.step('the 50 songs and the party', [sent.length, sent[0].q.songs, sent[0].q.partyCode], [1, '50', 'HARN1']);
            t.step('no notice', document.querySelector('[data-form-refused]').hidden, true);
        }
    });

    S2P.scenario({
        name: 'wishes-card-keys',
        title: 'the keyboard on the wishes: the queue\'s S, Enter and arrows do nothing on the unfolded card, and the focus stays on it',
        page: 'dashboard-wishes',
        setup: { queue: QUEUE, delays: { '/dj/wishes/5/queue': 0.4 } },
        run: async function (t) {
            const press = function (key, target) {
                const event = new KeyboardEvent('keydown', { key: key, bubbles: true, cancelable: true });
                target.dispatchEvent(event);
                return event.defaultPrevented;
            };
            const chosen = function () { return document.querySelectorAll('#song-list tr.s2p-chosen').length; };
            await t.waitFor(function () { return /One More Time/.test(document.getElementById('song-list').textContent); }, 'the queue', 4000);
            open().focus();
            open().click();
            await t.sleep(100);
            t.check('while the list is fetched the button keeps the focus', document.activeElement === open());
            await t.waitFor(function () { return !!add(); }, 'the wishes', 3000);
            t.check('and after it', document.activeElement === open());
            t.step('right after it: the DJ is at the list, not at the queue', ['ArrowDown', 'ArrowDown', 's'].map(function (key) {
                return press(key, document.activeElement); }), [false, false, false]);
            card().focus();   // what a click on the card's words does
            t.check('the card takes the focus of a click on its words', document.activeElement === card());
            t.step('there too', ['ArrowDown', 's', 'Enter'].map(function (key) { return press(key, card()); }), [false, false, false]);

            const list = card().querySelector('.s2p-wishes-list');
            list.focus();
            t.check('the list takes the focus: the arrows scroll it', document.activeElement === list);
            t.step('its keys are its own', ['ArrowDown', 's', 'c', 'Enter', 'Enter'].map(function (key) { return press(key, list); }),
                [false, false, false, false, false]);
            t.step('on its button too', ['s', 'ArrowDown'].map(function (key) { return press(key, add()); }), [false, false]);
            await t.sleep(300);
            t.step('no request chosen, played or skipped', [chosen(), await t.stand.count(t.PLAY),
                await t.stand.count('POST /dj/dashboard/dismiss')], [0, 0, 0]);
            t.step('Enter on a box sends nothing', [press('Enter', free()[0]), await t.stand.count('POST /dj/wishes/5/queue')], [true, 0]);
            t.step('beside the card the keys work', [press('ArrowDown', document.body), chosen()], [true, 1]);
            press('Escape', document.body);
            open().click();
            t.step('and on it, once folded', [press('ArrowDown', open()), chosen()], [true, 1]);
        }
    });

    S2P.scenario({
        name: 'wishes-card-sends-once',
        title: 'a box ticked and the button pressed again while the wishes are on their way: one request',
        page: 'dashboard-wishes',
        setup: { queue: QUEUE },
        run: async function (t) {
            await unfold(t);
            await t.stand.config({ delays: { '/dj/wishes/5/queue': 0.6 } });
            add().focus();
            add().click();
            free()[25].click();
            t.step('the button waits, whatever is ticked', [add().getAttribute('aria-disabled'), add().textContent],
                ['true', 'Dodaj zaznaczone (21)']);
            t.check('and keeps the focus: a second Enter is its own, not the queue\'s "Zagrane"', document.activeElement === add());
            add().click();
            open().click();
            t.step('nor is the list folded under it', open().getAttribute('aria-expanded'), 'true');
            await t.waitFor(function () { return !!card().querySelector('[data-wishes-done]'); }, 'what it did', 3000);
            await t.sleep(200);
            const sent = await t.stand.requests('POST /dj/wishes/5/queue');
            t.step('one request, the 20 songs of the click', [sent.length, sent[0].q.songs], [1, '20']);
            t.check('the focus back on the card\'s button', document.activeElement === open());
        }
    });

    S2P.scenario({
        name: 'wishes-card-leaves-the-search',
        title: 'the DJ goes on to the search box while the wishes are on their way: the answer does not take the focus from it',
        page: 'dashboard-wishes',
        setup: { queue: QUEUE, delays: { '/dj/wishes/5/queue': 0.4 } },
        run: async function (t) {
            await unfold(t);
            add().click();
            const search = document.querySelector('#queueList .s2p-list-search');
            search.focus();
            await t.waitFor(function () { return !!card().querySelector('[data-wishes-done]'); }, 'what it did', 3000);
            t.check('the search box keeps it', document.activeElement === search);
        }
    });

    const notice = function () { return document.querySelector('[data-form-refused]'); };
    /** The page's notice as it reads now: one of its texts. */
    const said = function () {
        return Array.from(notice().querySelectorAll('[data-refused-text]')).filter(function (e) { return e.checkVisibility(); })
            .map(function (e) { return e.textContent; }).join(' | ');
    };

    S2P.scenario({
        name: 'wishes-card-refused',
        title: 'the wishes the server refuses (the session ran out): the page\'s notice, the ticks kept',
        page: 'dashboard-wishes',
        setup: { queue: QUEUE, postStatus: { '/dj/wishes/5/queue': 403 } },
        run: async function (t) {
            await unfold(t);
            add().click();
            await t.waitFor(function () { return !notice().hidden; }, 'the notice', 3000);
            t.step('the list as it was, to send again', [add().textContent, add().disabled], ['Dodaj zaznaczone (20)', false]);
            t.check('it says to try again, not to copy a text — nothing is typed here: "' + said() + '"',
                /jeszcze raz/.test(said()) && !/skopiuj/.test(said()));
            await t.stand.config({ postStatus: { '/dj/wishes/5/queue': null } });
            add().click();
            await t.waitFor(function () { return !!card().querySelector('[data-wishes-done]'); }, 'what it did', 3000);
            t.step('sent again: the notice gone', notice().hidden, true);
            await unfold(t);
            open().click();
            await t.stand.config({ wishQueueStatus: 403 });
            notice().hidden = true;
            open().click();
            await t.waitFor(function () { return !notice().hidden; }, 'the notice for a list that did not come', 3000);
            t.step('the card stays folded', open().getAttribute('aria-expanded'), 'false');
        }
    });

    S2P.scenario({
        name: 'wishes-card-session-over',
        title: 'the session ran out: the login page the server leads to is not taken for its answer — the notice, never a login in the card',
        page: 'dashboard-wishes',
        setup: { queue: QUEUE, wishQueueStatus: 302, postStatus: { '/dj/wishes/5/queue': 302 } },
        run: async function (t) {
            const login = function () { return !!card().querySelector('form[action*="login"], input[type="password"], a[href*="oauth2"]'); };
            open().click();
            await t.waitFor(function () { return !notice().hidden; }, 'the notice for the list', 3000);
            t.step('the card folded, no login in it', [open().getAttribute('aria-expanded'), login()], ['false', false]);
            await t.stand.config({ wishQueueStatus: null });
            await unfold(t);
            t.step('the list came after all: the notice gone', notice().hidden, true);
            add().click();
            await t.waitFor(function () { return !notice().hidden || !add(); }, 'the notice for the wishes sent', 3000);
            t.step('not said to be added, the list as it was, no login in the card', [notice().hidden, !!add() && add().textContent, login(),
                !!card().querySelector('[data-wishes-result]').textContent.trim()], [false, 'Dodaj zaznaczone (20)', false, false]);
        }
    });
})();
