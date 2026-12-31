// "Wydarzenia" (V68): the guests' page /w/{token} on a phone, the DJ's pages /dj/wishes on a phone, and the invitation's
// print — the editor of the QR print shows its changes and saves none (qr-print.js, data-preview-only), so it never says "not saved"
// nor asks on leaving.
(function () {
    /** Nothing wider than the screen: measured on the document, not window.innerWidth (CLAUDE.md, "Mind" 2). */
    const fits = function () {
        return document.documentElement.scrollWidth <= document.documentElement.clientWidth;
    };

    /** The guests' page on a phone: the event, the field and "Wyślij piosenkę" on the first screen, tappable, nothing sideways. */
    const phonePage = async function (t) {
        const field = document.getElementById('songInput');
        const send = document.getElementById('wishSubmit');
        t.check('nothing sideways', fits());
        t.check('the event named', document.getElementById('wishEventName').textContent.trim() === 'Wesele Ani i Kuby');
        t.check('the field and the button at least 44 px high',
            field.getBoundingClientRect().height >= 44 && send.getBoundingClientRect().height >= 44);
        t.check('"Wyślij piosenkę" on the first screen', send.getBoundingClientRect().bottom <= window.innerHeight);
    };

    S2P.scenario({
        name: 'wish-page-phone-390',
        title: 'the guests\' page of wishes on a phone (390 × 844): the event, the field and "Wyślij piosenkę" on the first screen, tappable, nothing sideways',
        page: 'wish',
        viewport: '390,844',
        run: phonePage
    });

    S2P.scenario({
        name: 'wish-page-phone-320',
        title: 'the guests\' page of wishes on a small phone (320 × 640): the same',
        page: 'wish',
        viewport: '320,640',
        run: phonePage
    });

    /** The guests' page of an event whose guests vote (V94): the field first, the songs under it, each with a 👍 to tap. */
    const votePage = async function (t) {
        const box = document.getElementById('guestQueueBox');
        const card = document.querySelector('#wishForm').closest('.card').getBoundingClientRect();
        t.check('nothing sideways', fits());
        t.check('"Wyślij piosenkę" on the first screen', document.getElementById('wishSubmit').getBoundingClientRect().bottom <= window.innerHeight);
        t.check('the list under the card, as wide', box.getBoundingClientRect().top >= card.bottom
            && Math.abs(box.getBoundingClientRect().width - card.width) <= 1);
        const rows = Array.from(box.querySelectorAll('li[data-song-id]'));
        t.step('ten songs, one pill each', [rows.length, new Set(rows.map(function (li) { return li.querySelectorAll('.s2p-vote-pill').length; })).size], [10, 1]);
        const pills = rows.map(function (li) { return li.querySelector('.s2p-vote-pill').getBoundingClientRect(); });
        t.check('the pills in one column, at least 44 px high', new Set(pills.map(function (p) { return Math.round(p.right); })).size === 1
            && rows.every(function (li) { const b = li.querySelector('.s2p-vote-btn'); return !b || b.getBoundingClientRect().height >= 43.5; }));
        t.check('the guest\'s own said so', /Twoja/.test(rows[0].textContent) && !rows[0].querySelector('.s2p-vote-btn'));
    };

    S2P.scenario({
        name: 'wish-vote-page-390',
        title: 'the guests\' page of wishes with the others\' songs (390 × 844): the field on the first screen, the songs under it, a 👍 each',
        page: 'wish-vote',
        viewport: '390,844',
        run: votePage
    });

    S2P.scenario({
        name: 'wish-vote-page-320',
        title: 'the guests\' page of wishes with the others\' songs on a small phone (320 × 640): the same',
        page: 'wish-vote',
        viewport: '320,640',
        run: votePage
    });

    S2P.scenario({
        name: 'wish-vote-tap',
        title: 'the guests\' page of wishes: a 👍 goes in the background, once however fast the taps; the rest of the list is fetched when unfolded, and searched',
        page: 'wish-vote',
        viewport: '390,844',
        setup: { delays: {} },
        run: async function (t) {
            const token = document.getElementById('guestQueueBox').dataset.url.split('/')[2];
            const row = function () { return document.querySelector('#guestQueueBox li[data-song-id="2"]'); };
            const before = row().querySelector('.s2p-vote-btn');
            t.step('not given yet, named with its song for a screen reader', [before.getAttribute('aria-pressed'), before.textContent.trim(),
                before.getAttribute('aria-label')], ['false', '👍 11', '👍 11 — ABBA - Dancing Queen']);
            const top = row().getBoundingClientRect().top;
            before.focus({ preventScroll: true });
            before.click();
            before.click();
            await t.waitFor(function () { return row().querySelector('.s2p-vote-btn') !== before; }, 'the 👍 comes back', 5000);
            const sent = await t.stand.requests('POST /w/' + token + '/vote');
            t.step('one vote sent, for that song', sent.map(function (r) { return [r.q.id, r.q.on, r.q['X-Requested-With']]; }), [['2', 'true', 'fetch']]);
            const after = row().querySelector('.s2p-vote-btn');
            t.step('given, the new count, the focus on it, nothing moved', [after.getAttribute('aria-pressed'), after.textContent.trim(),
                after.getAttribute('aria-label'), document.activeElement === after, Math.round(row().getBoundingClientRect().top - top)],
                ['true', '👍 12', '👍 12 — ABBA - Dancing Queen', true, 0]);

            document.querySelector('#moreRequests summary').click();
            await t.waitFor(function () { return document.querySelectorAll('#guestQueueBox li[data-song-id]').length === 12; }, 'the rest', 5000);
            const search = document.getElementById('requestSearch');
            search.value = 'kochanie';
            search.dispatchEvent(new Event('input', { bubbles: true }));
            t.step('the search finds it in the rest', Array.from(document.querySelectorAll('#guestQueueBox li[data-song-id]')).filter(function (li) {
                return li.checkVisibility();
            }).map(function (li) { return li.querySelector('.s2p-song-name').textContent.trim(); }), ['Maanam - Kocham Cię, kochanie moje']);
            t.check('nothing sideways', fits());
        }
    });

    S2P.scenario({
        name: 'wish-vote-sending',
        title: 'the guests\' page of wishes: while the song is on its way the button says so and takes no second tap; what was no song is back in the field',
        page: 'wish-vote-refused',
        viewport: '390,844',
        run: async function (t) {
            const form = document.getElementById('wishForm');
            const button = document.getElementById('wishSubmit');
            t.step('the guest\'s words back in the field', document.getElementById('songInput').value, 'dj jest "słaby"');
            t.check('and why', document.getElementById('wishNote').checkVisibility());
            t.check('the first song still to come said', /będzie pierwsza/.test(document.getElementById('noSongsYet').textContent));
            form.addEventListener('submit', function (e) { e.preventDefault(); });   // the page stays, to look at the button
            button.click();
            await t.sleep(50);
            t.step('sending', [button.disabled, /Zapisujemy piosenkę/.test(button.textContent)], [true, true]);
        }
    });

    /** The songs the screen shows, by their names. */
    const songsShown = function () {
        return Array.from(document.querySelectorAll('.s2p-wish-row')).filter(function (li) { return li.checkVisibility(); })
            .map(function (li) { return li.querySelector('[data-wish-song]').textContent.trim(); });
    };

    /** The DJ's side of it (V94): "Ukryj" or "Pokaż gościom" of each song under its "⋯", nothing sideways. */
    const voteOnTheDjsPage = async function (t) {
        t.check('nothing sideways', fits());
        const width = document.documentElement.clientWidth;
        const rows = Array.from(document.querySelectorAll('#wishRows li'));
        const buttons = rows.map(function (li) { return li.querySelector('form[action$="/visibility"] button'); });
        t.step('each song hidden or shown, the blocked one neither', buttons.map(function (b) { return b && b.textContent.trim(); }),
            ['Ukryj przed gośćmi', 'Pokaż gościom', null, 'Pokaż gościom']);
        t.check('folded until asked for', buttons.every(function (b) { return !b || !b.checkVisibility(); }));
        for (const row of rows) {
            const more = row.querySelector('button.s2p-wish-more');
            if (!more) continue;
            more.scrollIntoView({ block: 'center', behavior: 'instant' });
            more.click();
            const act = row.querySelector('form[action$="/visibility"] button');
            await t.waitFor(function () { return act.checkVisibility(); }, 'the menu', 3000);
            await t.sleep(30);   // placed (Popper)
            const box = act.getBoundingClientRect();
            t.check('"' + act.textContent.trim() + '" whole on the screen', box.left >= 0 && box.right <= width && act.scrollWidth <= act.clientWidth + 1);
            more.click();
        }
        t.step('the stars in one column, the blocked song\'s too', new Set(rows.map(function (li) {
            return Math.round(li.querySelector('.s2p-wish-star').getBoundingClientRect().left);
        })).size, 1);
        const split = document.querySelector('#wishRows [data-wish-split]');
        t.check('how many wrote the song and how many voted, whole', split.checkVisibility() && split.getBoundingClientRect().right <= width);
        t.check('nothing sideways after the menus', fits());
    };

    S2P.scenario({
        name: 'wishes-vote-320',
        title: 'an event\'s songs, its guests vote (320 × 640): "Ukryj" and "Pokaż gościom" under "⋯", whole on the screen, nothing sideways',
        page: 'wishes-vote',
        viewport: '320,640',
        run: voteOnTheDjsPage
    });

    S2P.scenario({
        name: 'wishes-vote-1280',
        title: 'an event\'s songs, its guests vote (1280 × 900): the same',
        page: 'wishes-vote',
        viewport: '1280,900',
        run: voteOnTheDjsPage
    });

    /** A new event: whether its guests see the list is asked, no answer picked, and nothing is sent without one. */
    const newEventAsks = async function (t) {
        const form = document.getElementById('wishNewForm');
        const answers = Array.from(form.querySelectorAll('input[name="guestsVote"]'));
        t.step('two answers, none picked', answers.map(function (a) { return a.value + ':' + a.checked; }), ['true:false', 'false:false']);
        const rows = answers.map(function (a) { return a.parentElement.getBoundingClientRect(); });
        t.check('a finger\'s size on a phone', window.innerWidth >= 768 || rows.every(function (r) { return r.height >= 44; }));
        t.check('above the button', rows[1].bottom <= document.getElementById('wishCreateBtn').getBoundingClientRect().top);
        t.check('nothing sideways', fits());
        const sent = [];
        form.addEventListener('submit', function (e) { e.preventDefault(); sent.push(new FormData(form).get('guestsVote')); });
        document.getElementById('wishName').value = 'Wesele';
        document.getElementById('wishDate').value = document.getElementById('wishDate').min;
        document.getElementById('wishCreateBtn').click();
        t.step('without an answer nothing is sent', sent, []);
        form.querySelector('label[for="wishNewVoteNo"]').click();
        document.getElementById('wishCreateBtn').click();
        t.step('"Nie", tapped by its words, is sent', sent, ['false']);
    };

    /** The page of a DJ with no event yet: what will happen, in four steps, each beside its number, then the form. */
    const firstEvent = async function (t) {
        t.check('nothing sideways', fits());
        const steps = Array.from(document.querySelectorAll('#wishSteps > li'));
        t.step('four steps', steps.length, 4);
        t.check('each with its title and what it means', steps.every(function (li) {
            return li.querySelector('strong').textContent.trim() && li.querySelector('span').textContent.trim();
        }));
        t.check('one under another', steps.every(function (li, i) {
            return i === 0 || li.getBoundingClientRect().top >= steps[i - 1].getBoundingClientRect().bottom;
        }));
        t.check('the form under them, open at once', document.getElementById('wishName').getBoundingClientRect().height >= 38
            && document.getElementById('wishName').getBoundingClientRect().top > steps[3].getBoundingClientRect().bottom);
    };

    S2P.scenario({
        name: 'wishes-first-320',
        title: 'no event yet (320 × 640): four steps say how it goes, the form under them, nothing sideways',
        page: 'wishes-first',
        viewport: '320,640',
        run: firstEvent
    });

    S2P.scenario({
        name: 'wishes-first-1280',
        title: 'no event yet (1280 × 900): the same',
        page: 'wishes-first',
        viewport: '1280,900',
        run: firstEvent
    });

    S2P.scenario({
        name: 'wishes-new-asks-320',
        title: 'a new event (320 × 640): it asks whether the guests see the list, and is not made without the answer',
        page: 'wishes-new',
        viewport: '320,640',
        run: newEventAsks
    });

    S2P.scenario({
        name: 'wishes-new-asks-1280',
        title: 'a new event (1280 × 900): the same',
        page: 'wishes-new',
        viewport: '1280,900',
        run: newEventAsks
    });

    S2P.scenario({
        name: 'wishes-vote-switch-sends',
        title: 'an event\'s settings: "Goście widzą listę i głosują" is sent as soon as it is switched',
        page: 'wishes-vote-settings',
        viewport: '390,844',
        run: async function (t) {
            const form = document.getElementById('wishGuestsVoteForm');
            const sent = [];
            form.addEventListener('submit', function (e) {
                e.preventDefault();
                sent.push([form.getAttribute('action'), new FormData(form).get('on')]);
            });
            document.getElementById('wishGuestsVote').click();
            t.step('switched off: sent without "on"', sent, [['/dj/wishes/7/guests-vote', null]]);
        }
    });

    S2P.scenario({
        name: 'wish-page-closed',
        title: 'the guests\' page of an event that stopped collecting: no field, the farewell, nothing sideways',
        page: 'wish-closed',
        viewport: '390,844',
        run: async function (t) {
            t.check('no field', !document.getElementById('songInput'));
            t.check('the farewell shown', document.getElementById('wishClosed').checkVisibility());
            t.check('nothing sideways', fits());
        }
    });

    /** "Wydarzenia": each event a card to tap anywhere, one under another, the ones past folded. */
    const events = async function (t) {
        t.check('nothing sideways', fits());
        const width = document.documentElement.clientWidth;
        const cards = Array.from(document.querySelectorAll('#wishEvents > li'));
        t.step('two events, the form not asked for', [cards.length, !!document.getElementById('wishNewForm')], [2, false]);
        cards.forEach(function (card) {
            const name = card.querySelector('.s2p-event-name');
            const box = card.getBoundingClientRect();
            t.check('"' + name.textContent.trim() + '" inside the screen, a finger\'s size', box.right <= width && box.height >= 44);
            t.check('its whole card opens it', name.contains(document.elementFromPoint(box.right - 6, box.top + 6)));
        });
        const changed = document.querySelector('#wishEvents a[href*="/plan"]').getBoundingClientRect();
        t.check('"zmiany od gospodarzy" opens the plan, not the event',
            /\/plan\?/.test(document.elementFromPoint(changed.left + changed.width / 2, changed.top + changed.height / 2).closest('a').getAttribute('href')));
        const past = document.getElementById('wishPast');
        t.step('the past ones folded', past.open, false);
        past.querySelector('summary').click();
        t.check('unfolded by a tap', past.querySelector('li').checkVisibility());
        t.check('"+ Nowe" a finger\'s size, inside the screen', document.getElementById('wishNewBtn').getBoundingClientRect().right <= width
            && (width >= 768 || document.getElementById('wishNewBtn').getBoundingClientRect().height >= 44));
    };

    S2P.scenario({
        name: 'wishes-events-320',
        title: '"Wydarzenia" (320 × 640): each event a card that opens it, the hosts\' change its plan, the past ones folded, nothing sideways',
        page: 'wishes',
        viewport: '320,640',
        run: events
    });

    S2P.scenario({
        name: 'wishes-events-390',
        title: '"Wydarzenia" (390 × 844): each event a card that opens it, the hosts\' change its plan, the past ones folded, nothing sideways',
        page: 'wishes',
        viewport: '390,844',
        run: events
    });

    S2P.scenario({
        name: 'wishes-events-1280',
        title: '"Wydarzenia" (1280 × 900): each event a card that opens it, the hosts\' change its plan, the past ones folded, nothing sideways',
        page: 'wishes',
        viewport: '1280,900',
        run: events
    });

    /** An event's songs: the name, the link and the way to the other pages on the first screen; the rows in their columns. */
    const eventPage = async function (t) {
        t.check('nothing sideways', fits());
        const width = document.documentElement.clientWidth;
        const tabs = Array.from(document.querySelectorAll('#wishTabs > a'));
        t.step('the three pages of the event, this one said', tabs.map(function (a) { return a.textContent.trim() + (a.getAttribute('aria-current') ? '*' : ''); }),
            ['Piosenki gości (5)*', 'Plan (6)', 'Ustawienia']);
        t.check('on one line, whole, a finger\'s size', new Set(tabs.map(function (a) { return Math.round(a.getBoundingClientRect().top); })).size === 1
            && tabs.every(function (a) { return a.scrollWidth <= a.clientWidth + 1 && (width >= 768 || a.getBoundingClientRect().height >= 44); }));
        t.check('"Wyślij link gościom" and the pages on the first screen', tabs[0].getBoundingClientRect().bottom <= window.innerHeight
            && document.getElementById('wishSendBtn').getBoundingClientRect().bottom <= window.innerHeight);
        const rows = Array.from(document.querySelectorAll('#wishRows > li'));
        t.step('every row inside the screen', rows.filter(function (row) { return row.getBoundingClientRect().right > width; }).length, 0);
        const lefts = function (selector) {
            return new Set(rows.map(function (row) { return Math.round(row.querySelector(selector).getBoundingClientRect().left); })).size;
        };
        t.step('the votes, the songs and the stars one under another', ['.s2p-wish-votes', '[data-wish-song]', '.s2p-wish-star'].map(lefts), [1, 1, 1]);
        t.check('every ☆ a finger\'s size', rows.every(function (row) {
            const star = row.querySelector('.s2p-wish-star').getBoundingClientRect();
            return star.height >= 44 && star.width >= 44;
        }));
    };

    S2P.scenario({
        name: 'wishes-event-320',
        title: 'an event\'s page (320 × 640): its link and its three pages on the first screen, the songs in low rows, a ☆ each, nothing sideways',
        page: 'wishes-event',
        viewport: '320,640',
        run: eventPage
    });

    S2P.scenario({
        name: 'wishes-event-390',
        title: 'an event\'s page (390 × 844): its link and its three pages on the first screen, the songs in low rows, a ☆ each, nothing sideways',
        page: 'wishes-event',
        viewport: '390,844',
        run: eventPage
    });

    S2P.scenario({
        name: 'wishes-event-1280',
        title: 'an event\'s page (1280 × 900): its link and its three pages on the first screen, the songs in low rows, a ☆ each, nothing sideways',
        page: 'wishes-event',
        viewport: '1280,900',
        run: eventPage
    });

    S2P.scenario({
        name: 'wishes-send-link',
        title: 'an event\'s page: "Wyślij link gościom" opens a phone\'s own window of sharing; closed there nothing happens; refused, or on a computer, the link is copied',
        page: 'wishes-event',
        viewport: '390,844',
        run: async function (t) {
            const button = document.getElementById('wishSendBtn');
            const link = button.getAttribute('data-copy-text');
            const shared = [];
            const copied = [];
            let answer = Promise.resolve();
            let phone = true;
            Object.defineProperty(navigator, 'share', { configurable: true, value: function (what) { shared.push(what); return answer; } });
            Object.defineProperty(navigator, 'clipboard', { configurable: true, value: { writeText: function (text) { copied.push(text); return Promise.resolve(); } } });
            const media = window.matchMedia.bind(window);
            window.matchMedia = function (query) { return query === '(pointer: coarse)' ? { matches: phone } : media(query); };
            button.click();
            answer = Promise.reject(new DOMException('closed', 'AbortError'));
            button.click();
            await t.sleep(30);
            t.step('shared by the event\'s name, nothing copied', [shared, copied],
                [[{ title: 'Wesele Ani i Kuby', url: link }, { title: 'Wesele Ani i Kuby', url: link }], []]);
            answer = Promise.reject(new DOMException('not here', 'NotAllowedError'));
            button.click();
            await t.sleep(30);
            t.step('refused: copied, and said so', [copied, button.textContent.trim()], [[link], button.getAttribute('data-copied')]);
            phone = false;
            button.click();
            await t.sleep(30);
            t.step('a computer copies', [shared.length, copied.length], [3, 2]);
        }
    });

    S2P.scenario({
        name: 'wishes-star-in-place',
        title: 'an event\'s songs: ☆ picks a song without a page load, ★ takes it back; a lost connection says so and changes nothing; a refusal loads the page',
        page: 'wishes-event',
        viewport: '390,844',
        run: async function (t) {
            const row = document.querySelector('#wishRows > li');
            const form = row.querySelector('[data-wish-star]');
            const star = form.querySelector('button');
            const count = document.querySelector('[data-wish-starred-count]');
            const before = parseInt(count.textContent, 10);
            const path = 'POST ' + form.getAttribute('action');
            star.click();
            star.click();
            await t.waitFor(function () { return star.getAttribute('aria-pressed') === 'true'; }, 'picked', 5000);
            t.step('sent once however fast the taps', (await t.stand.requests(path)).map(function (r) { return [r.q.song, r.q.on, r.q['X-Requested-With']]; }),
                [['Wilki - Baśka', 'true', 'fetch']]);
            t.step('picked, and counted', [star.textContent, parseInt(count.textContent, 10), form.elements.on.value], ['★', before + 1, 'false']);

            document.querySelector('[data-wish-filter="starred"]').click();
            t.check('among the picked ones', songsShown().indexOf('Wilki - Baśka') >= 0);
            star.click();
            await t.waitFor(function () { return star.getAttribute('aria-pressed') === 'false'; }, 'taken back', 5000);
            t.step('taken back, still there to pick again', [star.textContent, parseInt(count.textContent, 10), row.checkVisibility()], ['☆', before, true]);
            document.querySelector('[data-wish-filter="all"]').click();
            document.querySelector('[data-wish-filter="starred"]').click();
            t.step('gone from the picked ones once they are asked for anew', row.checkVisibility(), false);
            document.querySelector('[data-wish-filter="all"]').click();

            const refused = document.getElementById('wishStarRefused');
            const original = window.fetch;
            window.fetch = function () { return Promise.reject(new TypeError('offline')); };
            star.click();
            await t.waitFor(function () { return !refused.hidden; }, 'the notice', 3000);
            t.step('not saved: the star as it was, the notice on the screen', [star.getAttribute('aria-pressed'),
                refused.getBoundingClientRect().bottom <= window.innerHeight], ['false', true]);
            window.fetch = original;

            await t.stand.config({ postStatus: { [form.getAttribute('action')]: 403 } });
            let loaded = 0;
            form.submit = function () { loaded++; };
            star.click();
            await t.waitFor(function () { return loaded > 0; }, 'the page asked for', 3000);
            t.step('refused: sent as a page load, which says why', [loaded, star.getAttribute('aria-pressed')], [1, 'false']);
        }
    });

    S2P.scenario({
        name: 'wishes-filter-and-search',
        title: 'an event\'s many songs: "Bez wykonawcy" and "★ Wybrane" show those alone, the search finds a song past the first ten; '
            + 'kept over a form\'s page load, not over any other',
        page: 'wishes-long',
        viewport: '390,844',
        run: async function (t) {
            const chip = function (name) { return document.querySelector('[data-wish-filter="' + name + '"]'); };
            const search = document.getElementById('wishSearch');
            const none = document.getElementById('wishNone');
            const type = function (text) {
                search.value = text;
                search.dispatchEvent(new Event('input', { bubbles: true }));
            };
            const pressed = function () {
                return Array.from(document.querySelectorAll('[data-wish-filter][aria-pressed="true"]')).map(function (b) { return b.dataset.wishFilter; });
            };
            t.step('all at first', pressed(), ['all']);
            const some = songsShown().length;
            t.check('the choices a finger\'s size', Array.from(document.querySelectorAll('[data-wish-filter]')).every(function (b) { return b.getBoundingClientRect().height >= 44; }));
            chip('unnamed').click();
            t.step('every one without an artist, the others gone with their list', [songsShown().length, document.getElementById('wishRows').checkVisibility(), pressed()],
                [document.querySelectorAll('#wishCheck > li').length, false, ['unnamed']]);
            chip('starred').click();
            t.step('none picked: what to tap', [songsShown(), none.checkVisibility(), /☆/.test(none.textContent)], [[], true, true]);
            chip('all').click();
            t.step('all again: as many as at first', [songsShown().length, none.checkVisibility()], [some, false]);
            const hidden = document.querySelector('#wishRows > li[hidden] [data-wish-song]').textContent.trim();
            type(hidden.toUpperCase());
            t.check('found past the first ten, whatever the case', songsShown().indexOf(hidden) >= 0 && songsShown().length < some);
            t.check('no "Pokaż więcej" under what was found', !document.querySelector('#wishRows ~ div [data-more-show]') || !document.querySelector('[data-more-list="wishRows"] [data-more-show]').checkVisibility());
            type('tytul');   // "tytuł": found without the Polish letters
            t.check('found without the Polish letters', songsShown().length > 0 && songsShown().every(function (name) { return /tytuł/i.test(name); }));
            type('nie ma takiej');
            t.step('nothing found: said', [songsShown(), none.textContent.trim().length > 0], [[], true]);
            t.check('nothing sideways', fits());

            const key = 'more_' + location.pathname + location.search;
            window.dispatchEvent(new Event('pagehide'));
            t.step('left by a link: only how many are shown is kept', Object.keys(JSON.parse(sessionStorage.getItem(key))).sort(), ['wishCheck', 'wishRows']);
            type('tytuł');
            const form = document.querySelector('#wishCheck form');
            form.removeAttribute('data-confirm');
            form.addEventListener('submit', function (e) { e.stopPropagation(); e.preventDefault(); });
            const sent = new Event('submit', { bubbles: true, cancelable: true });
            document.body.dispatchEvent(sent);   // any form of the page on its way
            window.dispatchEvent(new Event('pagehide'));
            const kept = JSON.parse(sessionStorage.getItem(key));
            t.step('left by a form: what was looked for too', [kept.filter, kept.search], ['all', 'tytuł']);
            sessionStorage.clear();
        }
    });

    /** "Ustawienia" of an event: each select shows its value whole, the fields in even lines, every card inside the screen. */
    const eventSettings = async function (t) {
        t.check('nothing sideways', fits());
        const width = document.documentElement.clientWidth;
        const theme = document.getElementById('wishDetailsTheme');
        const probe = document.createElement('span');
        probe.style.cssText = 'position:absolute;visibility:hidden;white-space:nowrap;font:' + getComputedStyle(theme).font;
        document.body.appendChild(probe);
        const widest = Math.max.apply(null, Array.from(theme.options).map(function (o) { probe.textContent = o.text; return probe.getBoundingClientRect().width; }));
        probe.remove();
        const style = getComputedStyle(theme);
        const room = theme.clientWidth - parseFloat(style.paddingLeft) - parseFloat(style.paddingRight);
        t.check('the look\'s select shows its longest one whole (' + Math.round(room) + ' px for ' + Math.round(widest) + ')', room >= widest);
        t.check('every field labelled on the page', ['wishDetailsName', 'wishDetailsDate', 'wishDetailsTheme', 'wishDetailsPerGuest'].every(function (id) {
            return document.querySelector('label[for="' + id + '"]').checkVisibility();
        }));
        t.check('each action inside the screen, a finger\'s size on a phone', ['wishDetailsBtn', 'wishNewLinkBtn', 'wishCloseBtn', 'wishDeleteBtn'].every(function (id) {
            const box = document.getElementById(id).getBoundingClientRect();
            return box.left >= 0 && box.right <= width && (width >= 768 || box.height >= 44);
        }));
    };

    S2P.scenario({
        name: 'wishes-settings-320',
        title: 'an event\'s settings (320 × 640): the fields labelled and readable, every action inside the screen',
        page: 'wishes-settings',
        viewport: '320,640',
        run: eventSettings
    });

    S2P.scenario({
        name: 'wishes-settings-390',
        title: 'an event\'s settings (390 × 844): the fields labelled and readable, every action inside the screen',
        page: 'wishes-settings',
        viewport: '390,844',
        run: eventSettings
    });

    S2P.scenario({
        name: 'wishes-settings-1280',
        title: 'an event\'s settings (1280 × 900): the fields labelled and readable, every action inside the screen',
        page: 'wishes-settings',
        viewport: '1280,900',
        run: eventSettings
    });

    /** The form of a new event: "Piosenek na gościa" (V93) five picked, the fields readable, in even lines. */
    const newEventFields = async function (t) {
        const select = document.getElementById('wishPerGuest');
        t.step('a new event starts with five, of one to ten', [select.value, select.options.length, select.options[0].text, select.options[9].text],
            ['5', 10, '1', '10']);
        t.check('labelled on the page', document.querySelector('label[for="wishPerGuest"]').checkVisibility());
        const name = document.getElementById('wishName').getBoundingClientRect();
        t.check('the name keeps room to read it (' + Math.round(name.width) + ' px)', name.width >= 200);
        const under = document.getElementById('wishName').parentElement.getBoundingClientRect().bottom - name.bottom;
        t.check('no hole under the name (' + Math.round(under) + ' px)', under <= 8);
        // one under another on a phone, else in even lines: the last field alone under the others looks forgotten there
        const lines = new Map();
        ['wishName', 'wishDate', 'wishTheme', 'wishPerGuest'].forEach(function (id) {
            const top = Math.round(document.getElementById(id).getBoundingClientRect().top);
            lines.set(top, (lines.get(top) || 0) + 1);
        });
        const inLines = Array.from(lines.values());
        t.check('no field alone on its line (' + inLines.join(' + ') + ')', new Set(inLines).size === 1);
        t.check('nothing sideways', fits());
    };

    S2P.scenario({
        name: 'wishes-new-fields-320',
        title: 'a new event (320 × 640): its four fields readable, in even lines',
        page: 'wishes-new',
        viewport: '320,640',
        run: newEventFields
    });

    S2P.scenario({
        name: 'wishes-new-fields-390',
        title: 'a new event (390 × 844): its four fields readable, in even lines',
        page: 'wishes-new',
        viewport: '390,844',
        run: newEventFields
    });

    S2P.scenario({
        name: 'wishes-new-fields-600',
        title: 'a new event (600 × 900): its four fields readable, in even lines',
        page: 'wishes-new',
        viewport: '600,900',
        run: newEventFields
    });

    S2P.scenario({
        name: 'wishes-new-fields-820',
        title: 'a new event (820 × 1180): its four fields readable, in even lines',
        page: 'wishes-new',
        viewport: '820,1180',
        run: newEventFields
    });

    S2P.scenario({
        name: 'wishes-new-fields-1280',
        title: 'a new event (1280 × 900): its four fields readable, in even lines',
        page: 'wishes-new',
        viewport: '1280,900',
        run: newEventFields
    });

    S2P.scenario({
        name: 'wishes-answer-in-place',
        title: 'an event\'s songs after a form: the page where it was (scroll-restore.js, no anchor), what was done said at the '
            + 'bottom of the screen whatever the scroll — the page under it not moved — and closed with ✕',
        page: 'wishes-empty',
        viewport: '390,844',
        run: async function (t) {
            t.check('the page remembers its scroll (scroll-restore.js)', !!document.querySelector('script[src*="scroll-restore"]'));
            t.step('no link jumps to an anchor', Array.from(document.querySelectorAll('a[href*="/dj/wishes"], a[href*="/dj/settings"]'))
                .map(function (a) { return a.getAttribute('href'); }).filter(function (href) { return href.indexOf('#') >= 0; }), []);
            const done = document.getElementById('wishDone');
            const box = done.getBoundingClientRect();
            t.check('said on the screen, at its bottom', box.bottom <= window.innerHeight && box.top > window.innerHeight / 2);
            t.check('over the page, not in it', getComputedStyle(done).position === 'fixed');
            window.scrollTo({ top: document.documentElement.scrollHeight, behavior: 'instant' });
            t.check('still on the screen at the end of the page', done.getBoundingClientRect().bottom <= window.innerHeight);
            const close = done.querySelector('[data-toast-close]');
            t.check('✕ a finger\'s size', close.getBoundingClientRect().height >= 44 && close.getBoundingClientRect().width >= 44);
            t.check('nothing sideways', fits());
            await t.sleep(4500);
            t.step('a success goes by itself — it covers no ☆ for long', done.hidden, true);
            done.hidden = false;
            close.click();
            t.step('✕ closes it', done.hidden, true);
        }
    });

    S2P.scenario({
        name: 'wishes-long-list',
        title: 'an event\'s songs with many songs: the 10 most wished, "Pokaż więcej" 10 more each time — how many left beside it —, '
            + '"Zwiń" back to 10; no box that scrolls on its own; how many shown kept when the page loads again after a form',
        page: 'wishes-long',
        viewport: '390,844',
        run: async function (t) {
            const list = document.querySelector('[data-more-list]');
            // what the screen shows, not the attribute: a row's d-flex (!important) once drew the hidden ones too
            const shown = function () { return Array.from(list.querySelectorAll('#wishRows > li')).filter(function (li) { return li.checkVisibility(); }).length; };
            const more = list.querySelector('[data-more-show]');
            const fold = list.querySelector('[data-more-fold]');
            const check = document.querySelectorAll('#wishCheck > li');
            t.step('the ones to check: 10 drawn too', Array.from(check).filter(function (li) { return li.checkVisibility(); }).length, 10);
            t.step('10 shown, "Pokaż więcej (15)", no "Zwiń"', [shown(), more.hidden, more.textContent.replace(/\s+/g, ' ').trim(), fold.hidden],
                [10, false, 'Pokaż więcej (15)', true]);
            // but the suggestions' list, closed here (song-autocomplete.js)
            t.check('no list scrolls on its own', Array.from(document.querySelectorAll('#wishEvent *')).filter(function (el) {
                return el.checkVisibility();
            }).every(function (el) {
                const overflow = getComputedStyle(el).overflowY;
                return overflow !== 'auto' && overflow !== 'scroll';
            }));
            t.check('the buttons a finger\'s size', more.getBoundingClientRect().height >= 44);
            more.click();
            t.step('10 more, "Pokaż mniej" offered', [shown(), more.textContent.replace(/\s+/g, ' ').trim(), fold.hidden, fold.textContent.trim()],
                [20, 'Pokaż więcej (5)', false, 'Pokaż mniej']);
            more.click();
            t.step('the last 5, "Pokaż więcej" gone', [shown(), more.hidden], [25, true]);

            const src = document.querySelector('script[src*="wishes-list"]').src;
            window.dispatchEvent(new Event('pagehide'));   // a form sent — Safari on an iPhone says only "pagehide"
            list.querySelectorAll('#wishRows > li').forEach(function (li, i) { li.hidden = i >= 10; });   // the page as the server sends it
            const again = document.createElement('script');
            again.src = src;
            await new Promise(function (resolve) { again.onload = resolve; document.body.appendChild(again); });
            t.step('loaded again: as many shown as before', shown(), 25);

            fold.scrollIntoView();
            fold.click();
            await t.sleep(800);   // brought back smoothly (Bootstrap's scroll-behavior)
            t.step('"Pokaż mniej": back to 10, its buttons on the screen', [shown(), more.hidden, fold.hidden,
                more.getBoundingClientRect().top >= 0 && more.getBoundingClientRect().bottom <= window.innerHeight + 2], [10, false, true, true]);
            t.step('remembered by the list, not its place on the page', Object.keys(JSON.parse(sessionStorage.getItem('more_' + location.pathname + location.search) || '{}')).sort(),
                ['wishCheck', 'wishRows']);
            sessionStorage.clear();
            t.check('nothing sideways', fits());
        }
    });

    /** "Popraw" and "Usuń" of a wish to check: the one form goes into the row tapped, its suggestions asked for by the guest's words. */
    const toCheck = async function (t) {
        const asked = [];
        const original = window.fetch;
        window.fetch = function (resource) {
            const url = new URL(String(resource && resource.url ? resource.url : resource), location.href);
            if (url.hostname !== 'itunes.apple.com') return original.apply(this, arguments);   // the harness's own
            asked.push(url.searchParams.get('term'));
            return Promise.resolve(new Response(JSON.stringify({ results: [{ artistName: 'Król Lew', trackName: 'Tytuł 1' }] }),
                { status: 200, headers: { 'Content-Type': 'application/json' } }));
        };
        const rows = document.querySelectorAll('#wishCheck > li');
        const button = function (i) { return rows[i].querySelector('[data-wish-correct]'); };
        const form = document.getElementById('wishCorrectForm');
        const field = document.getElementById('wishCorrectInput');
        t.step('folded at first', [form.checkVisibility(), button(1).getAttribute('aria-expanded')], [false, 'false']);
        const menu = rows[1].querySelector('.s2p-wish-more');
        t.check('"Popraw" and "⋯" to tap, on one line', [button(1), menu].every(function (b) {
            return document.documentElement.clientWidth >= 768 || b.getBoundingClientRect().height >= 44;
        }) && Math.abs(button(1).getBoundingClientRect().top - menu.getBoundingClientRect().top) < 1);
        t.check('"Usuń" under "⋯"', !rows[1].querySelector('form[action$="/check/remove"] button').checkVisibility());
        button(1).click();
        t.check('the form in its row, seen', rows[1].contains(form) && form.checkVisibility());
        t.step('the guest\'s words in the field, the focus there', [field.value, form.elements.song.value, document.activeElement === field,
            button(1).getAttribute('aria-expanded')], ['tytuł 1', 'tytuł 1', true, 'true']);
        t.check('nothing sideways', fits());
        t.check('the words alone cannot be sent: the artist is missing', !form.checkValidity());
        const list = function () { return form.querySelector('.song-autocomplete-dropdown.is-open'); };
        await t.waitFor(function () { return !!list(); }, 'the suggestions, nothing typed', 3000);
        t.check('asked for by the guest\'s words', asked.length > 0 && asked[0].indexOf('tytuł') === 0);
        const first = list().querySelector('.song-autocomplete-item');
        first.scrollIntoView({ block: 'center', behavior: 'instant' });
        const box = first.getBoundingClientRect();
        t.check('on top, to tap', first.contains(document.elementFromPoint(box.left + 5, box.top + box.height / 2)));
        first.click();
        t.step('picked: the artist and the title', field.value, 'Król Lew \u2013 Tytuł 1');
        t.check('and it can be sent', form.checkValidity());
        ['Król Lew - Tytuł 1', 'A \u2014 B'].forEach(function (typed) {
            field.value = typed;
            t.check('"' + typed + '" too', form.checkValidity());
        });
        ['Król Lew', 'Król-Lew', '- Tytuł', 'Król Lew - '].forEach(function (typed) {
            field.value = typed;
            t.check('"' + typed + '" not', !form.checkValidity());
        });
        button(3).click();
        t.step('another row: the form moves there, with its words', [rows[3].contains(form), field.value, form.elements.song.value,
            button(1).getAttribute('aria-expanded'), button(3).getAttribute('aria-expanded')], [true, 'tytuł 3', 'tytuł 3', 'false', 'true']);
        button(3).click();
        t.step('a second tap folds it', [form.checkVisibility(), button(3).getAttribute('aria-expanded')], [false, 'false']);
        t.check('"Usuń" asks first, naming the line', /tytuł 1/.test(rows[1].querySelector('form[action$="/check/remove"]').dataset.confirm));
        window.fetch = original;
    };

    S2P.scenario({
        name: 'wishes-to-check-320',
        title: 'an event\'s songs (320 × 640), "Bez wykonawcy": "Popraw" opens the one form in its row, the suggestions for the '
            + 'guest\'s words at once, only "Artist - Title" sent; "Usuń" asks first',
        page: 'wishes-long',
        viewport: '320,640',
        run: toCheck
    });

    S2P.scenario({
        name: 'wishes-to-check-390',
        title: 'an event\'s songs (390 × 844), "Bez wykonawcy": "Popraw" opens the one form in its row, the suggestions for the '
            + 'guest\'s words at once, only "Artist - Title" sent; "Usuń" asks first',
        page: 'wishes-long',
        viewport: '390,844',
        run: toCheck
    });

    S2P.scenario({
        name: 'wishes-to-check-1280',
        title: 'an event\'s songs (1280 × 900), "Bez wykonawcy": "Popraw" opens the one form in its row, the suggestions for the '
            + 'guest\'s words at once, only "Artist - Title" sent; "Usuń" asks first',
        page: 'wishes-long',
        viewport: '1280,900',
        run: toCheck
    });

    S2P.scenario({
        name: 'wishes-scroll-kept-on-pagehide',
        title: 'an event\'s songs: where it was is kept when the page goes ("pagehide", all Safari on an iPhone says), not only on "beforeunload"',
        page: 'wishes-long',
        viewport: '390,844',
        run: async function (t) {
            sessionStorage.clear();
            window.scrollTo({ top: 900, behavior: 'instant' });
            window.dispatchEvent(new Event('pagehide'));
            t.step('the scroll kept', sessionStorage.getItem('scroll_' + document.body.dataset.scrollKey), String(window.scrollY));
            sessionStorage.clear();
        }
    });

    S2P.scenario({
        name: 'qr-print-invitation-saves-nothing',
        title: 'the invitation\'s print: a heading typed shows on every card, the editor says nothing of "not saved" and leaving asks nothing',
        page: 'qr-print-cards-own-tables-invitation',
        viewport: '1280,900',
        run: async function (t) {
            const form = document.getElementById('posterForm');
            t.check('no "Zapisz", no language', !document.getElementById('posterSave') && !form.elements.language);
            const heading = form.elements.heading;
            heading.value = 'Twoja piosenka na nasze wesele';
            heading.dispatchEvent(new Event('input', { bubbles: true }));
            await t.sleep(50);
            t.step('the cards show it', Array.from(document.querySelectorAll('.card [data-poster-heading]')).filter(function (el) {
                return !el.hidden && el.textContent.indexOf('Twoja piosenka') >= 0;
            }).length, 8);
            t.step('no "not saved" note', document.getElementById('posterAnswer').textContent.trim(), '');
            const leaving = new Event('beforeunload', { cancelable: true });
            window.dispatchEvent(leaving);
            t.check('leaving asks nothing', !leaving.defaultPrevented);
            form.requestSubmit();
            await t.sleep(50);
            t.check('Enter in a field sends nothing: the page stays', document.getElementById('posterForm') === form);
        }
    });
})();
