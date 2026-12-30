// "Życzenia przed imprezą" (V68): the guests' page /w/{token} on a phone, the DJ's page /dj/wishes on a phone, and the invitation's
// print — the editor of the QR print shows its changes and saves none (qr-print.js, data-preview-only), so it never says "not saved"
// nor asks on leaving.
(function () {
    /** Nothing wider than the screen: measured on the document, not window.innerWidth (CLAUDE.md, "Mind" 2). */
    const fits = function () {
        return document.documentElement.scrollWidth <= document.documentElement.clientWidth;
    };

    /** The guests' page on a phone: the event, the field and "Wyślij życzenie" on the first screen, tappable, nothing sideways. */
    const phonePage = async function (t) {
        const field = document.getElementById('songInput');
        const send = document.getElementById('wishSubmit');
        t.check('nothing sideways', fits());
        t.check('the event named', document.getElementById('wishEventName').textContent.trim() === 'Wesele Ani i Kuby');
        t.check('the field and the button at least 44 px high',
            field.getBoundingClientRect().height >= 44 && send.getBoundingClientRect().height >= 44);
        t.check('"Wyślij życzenie" on the first screen', send.getBoundingClientRect().bottom <= window.innerHeight);
    };

    S2P.scenario({
        name: 'wish-page-phone-390',
        title: 'the guests\' page of wishes on a phone (390 × 844): the event, the field and "Wyślij życzenie" on the first screen, tappable, nothing sideways',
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
        t.check('"Wyślij życzenie" on the first screen', document.getElementById('wishSubmit').getBoundingClientRect().bottom <= window.innerHeight);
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

    /** The DJ's side of it (V94): the switch, "Ukryj" and "Pokaż gościom" on each song's row, nothing sideways. */
    const voteOnTheDjsPage = async function (t) {
        t.check('nothing sideways', fits());
        const label = document.querySelector('label[for="wishGuestsVote"]');
        t.check('the switch on, its label beside it', document.getElementById('wishGuestsVote').checked && label.checkVisibility());
        const rows = Array.from(document.querySelectorAll('#wishRows li'));
        const buttons = rows.map(function (li) { return li.querySelector('form[action$="/visibility"] button'); });
        t.step('each song hidden or shown, the blocked one neither', buttons.map(function (b) { return b && b.textContent.trim(); }),
            ['Ukryj', 'Pokaż gościom', null, 'Pokaż gościom']);
        t.check('whole on the screen', buttons.every(function (b) {
            return !b || (b.getBoundingClientRect().right <= document.documentElement.clientWidth && b.scrollWidth <= b.clientWidth + 1);
        }));
        const split = document.querySelector('#wishRows [data-wish-split]').getBoundingClientRect();
        t.check('how many wrote the song and how many voted, on one line', split.height <= 30 && split.right <= document.documentElement.clientWidth);
    };

    S2P.scenario({
        name: 'wishes-vote-320',
        title: 'the DJ\'s page of wishes whose guests vote (320 × 640): the switch, "Ukryj" and "Pokaż gościom" readable, nothing sideways',
        page: 'wishes-vote',
        viewport: '320,640',
        run: voteOnTheDjsPage
    });

    S2P.scenario({
        name: 'wishes-vote-1280',
        title: 'the DJ\'s page of wishes whose guests vote (1280 × 900): the same',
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

    S2P.scenario({
        name: 'wishes-new-asks-320',
        title: 'the DJ\'s page of wishes (320 × 640): a new event asks whether the guests see the list, and is not made without the answer',
        page: 'wishes',
        viewport: '320,640',
        run: newEventAsks
    });

    S2P.scenario({
        name: 'wishes-new-asks-1280',
        title: 'the DJ\'s page of wishes (1280 × 900): the same',
        page: 'wishes',
        viewport: '1280,900',
        run: newEventAsks
    });

    S2P.scenario({
        name: 'wishes-vote-switch-sends',
        title: 'the DJ\'s page of wishes: "Goście widzą listę i głosują" is sent as soon as it is switched',
        page: 'wishes-vote',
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

    S2P.scenario({
        name: 'wishes-page-phone',
        title: 'the DJ\'s page of wishes on a phone: a long song wraps in its row, every "⭐ Do „Koniecznie zagrać”" whole on the screen, nothing sideways',
        page: 'wishes',
        viewport: '390,844',
        run: async function (t) {
            t.check('nothing sideways', fits());
            const width = document.documentElement.clientWidth;
            const stars = Array.from(document.querySelectorAll('.s2p-wish-star'));
            t.check('a star on the songs not on the list yet', stars.length >= 3);
            t.step('every star inside the screen', stars.filter(function (b) {
                const box = b.getBoundingClientRect();
                return box.left < 0 || box.right > width;
            }).length, 0);
            const rows = Array.from(document.querySelectorAll('#wishRows > li'));
            t.step('every row inside the screen', rows.filter(function (row) { return row.getBoundingClientRect().right > width; }).length, 0);
            // numbered and the votes in a column, as the panel's queue: every number and every badge at the same place in its row
            const lefts = function (selector) {
                return Array.from(new Set(rows.map(function (row) { return Math.round(row.querySelector(selector).getBoundingClientRect().left); })));
            };
            t.step('the numbers one under another, the votes one under another', [lefts('.s2p-wish-rank').length, lefts('.s2p-wish-votes').length], [1, 1]);
            t.check('the heading\'s "Głosy" over the badges', Math.abs(document.querySelector('#wishHead .s2p-wish-votes').getBoundingClientRect().left
                - rows[0].querySelector('.s2p-wish-votes').getBoundingClientRect().left) <= 2);
        }
    });

    /** The look of the event's guests' page: its select shows its value whole — not squeezed into the row of buttons. */
    const themeSelectReadable = async function (t) {
        const select = document.querySelector('#wishThemeForm select');
        const probe = document.createElement('span');
        probe.style.cssText = 'position:absolute;visibility:hidden;white-space:nowrap;font:' + getComputedStyle(select).font;
        document.body.appendChild(probe);
        const widest = Math.max.apply(null, Array.from(select.options).map(function (o) { probe.textContent = o.text; return probe.getBoundingClientRect().width; }));
        probe.remove();
        const style = getComputedStyle(select);
        const room = select.clientWidth - parseFloat(style.paddingLeft) - parseFloat(style.paddingRight);
        t.check('the select shows its longest look whole (' + Math.round(room) + ' px for ' + Math.round(widest) + ')', room >= widest);
        t.check('labelled on the page, not only for a reader', !!document.querySelector('label[for="wishThemeSelect"]')
            && document.querySelector('label[for="wishThemeSelect"]').checkVisibility());
        t.check('"Nowy link" beside the link it makes new', !!document.getElementById('wishNewLinkBtn').closest('#wishLinkRow'));
        t.check('nothing sideways', fits());
    };

    S2P.scenario({
        name: 'wishes-theme-select-320',
        title: 'the DJ\'s page of wishes (320 × 640): the event\'s look readable in a line of its own, "Nowy link" beside the link',
        page: 'wishes',
        viewport: '320,640',
        run: themeSelectReadable
    });

    S2P.scenario({
        name: 'wishes-theme-select-390',
        title: 'the DJ\'s page of wishes (390 × 844): the event\'s look readable in a line of its own, "Nowy link" beside the link',
        page: 'wishes',
        viewport: '390,844',
        run: themeSelectReadable
    });

    S2P.scenario({
        name: 'wishes-theme-select-1280',
        title: 'the DJ\'s page of wishes (1280 × 900): the event\'s look readable in a line of its own, "Nowy link" beside the link',
        page: 'wishes',
        viewport: '1280,900',
        run: themeSelectReadable
    });

    /** "Piosenek na gościa" (V93): a new event's five picked, the opened event's own select and its button on one line. */
    const perGuest = async function (t) {
        t.step('a new event starts with five', document.getElementById('wishPerGuest').value, '5');
        const select = document.getElementById('wishPerGuestSelect');
        t.step('one to ten to pick', [select.options.length, select.options[0].text, select.options[9].text], [10, '1', '10']);
        t.check('labelled on the page', document.querySelector('label[for="wishPerGuestSelect"]').checkVisibility()
            && document.querySelector('label[for="wishPerGuest"]').checkVisibility());
        const box = select.getBoundingClientRect();
        const button = document.getElementById('wishPerGuestBtn').getBoundingClientRect();
        t.check('its button beside it, not under it', button.left >= box.right && Math.abs(button.top - box.top) <= 4);
        const style = getComputedStyle(select);
        t.check('room for "10" beside the arrow',
            select.clientWidth - parseFloat(style.paddingLeft) - parseFloat(style.paddingRight) >= parseFloat(style.fontSize) * 1.2);
        const name = document.getElementById('wishName').getBoundingClientRect();
        t.check('the new event\'s name keeps room to read it (' + Math.round(name.width) + ' px)', name.width >= 200);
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
        name: 'wishes-per-guest-320',
        title: 'the DJ\'s page of wishes (320 × 640): how many songs a guest may write, picked and readable',
        page: 'wishes',
        viewport: '320,640',
        run: perGuest
    });

    S2P.scenario({
        name: 'wishes-per-guest-390',
        title: 'the DJ\'s page of wishes (390 × 844): how many songs a guest may write, picked and readable',
        page: 'wishes',
        viewport: '390,844',
        run: perGuest
    });

    S2P.scenario({
        name: 'wishes-per-guest-600',
        title: 'the DJ\'s page of wishes (600 × 900): how many songs a guest may write, picked and readable',
        page: 'wishes',
        viewport: '600,900',
        run: perGuest
    });

    S2P.scenario({
        name: 'wishes-per-guest-820',
        title: 'the DJ\'s page of wishes on a tablet (820 × 1180): how many songs a guest may write, picked and readable',
        page: 'wishes',
        viewport: '820,1180',
        run: perGuest
    });

    S2P.scenario({
        name: 'wishes-per-guest-1280',
        title: 'the DJ\'s page of wishes (1280 × 900): how many songs a guest may write, picked and readable',
        page: 'wishes',
        viewport: '1280,900',
        run: perGuest
    });

    S2P.scenario({
        name: 'wishes-answer-in-place',
        title: 'the DJ\'s page of wishes after a form: the page where it was (scroll-restore.js, no anchor), what was done said at the '
            + 'bottom of the screen whatever the scroll — the page under it not moved — and closed with ✕',
        page: 'wishes-empty',
        viewport: '390,844',
        run: async function (t) {
            t.check('the page remembers its scroll (scroll-restore.js)', !!document.querySelector('script[src*="scroll-restore"]'));
            t.step('no link jumps to an anchor but "Zobacz życzenia", which goes to the event it opens',
                Array.from(document.querySelectorAll('a[href*="/dj/wishes"], a[href*="/dj/settings"]'))
                    .filter(function (a) { return a.getAttribute('href').indexOf('#') >= 0 && !/#wishEvent$/.test(a.getAttribute('href')); })
                    .map(function (a) { return a.getAttribute('href'); }), []);
            // the buttons only: "✏️ nowe od gospodarzy" beside an event is a link to its plan's page, not to the event
            t.check('"Zobacz życzenia" goes to the event it opens', Array.from(document.querySelectorAll('#wishEvents a.btn'))
                .filter(function (a) { return !a.classList.contains('active'); })
                .every(function (a) { return /#wishEvent$/.test(a.getAttribute('href')); }));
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
            t.step('a success goes by itself — it covers no "⭐" for long', done.hidden, true);
            done.hidden = false;
            close.click();
            t.step('✕ closes it', done.hidden, true);
        }
    });

    S2P.scenario({
        name: 'wishes-long-list',
        title: 'the DJ\'s page of wishes with many songs: the 10 most wished, "Pokaż więcej" 10 more each time — how many left beside it —, '
            + '"Zwiń" back to 10; no box that scrolls on its own; how many shown kept when the page loads again after a "⭐"',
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
            window.dispatchEvent(new Event('pagehide'));   // a "⭐" sent — Safari on an iPhone says only "pagehide"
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
        t.check('"Popraw" and "Usuń" to tap, on one line', Array.from(rows[1].querySelectorAll('button')).every(function (b) {
            return document.documentElement.clientWidth >= 768 || b.getBoundingClientRect().height >= 44;
        }) && Math.abs(button(1).getBoundingClientRect().top - rows[1].querySelector('form button').getBoundingClientRect().top) < 1);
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
        t.check('"Usuń" asks first, naming the line', /tytuł 1/.test(rows[1].querySelector('form').dataset.confirm));
        window.fetch = original;
    };

    S2P.scenario({
        name: 'wishes-to-check-320',
        title: 'the DJ\'s page of wishes (320 × 640), "Do sprawdzenia": "Popraw" opens the one form in its row, the suggestions for the '
            + 'guest\'s words at once, only "Artist - Title" sent; "Usuń" asks first',
        page: 'wishes-long',
        viewport: '320,640',
        run: toCheck
    });

    S2P.scenario({
        name: 'wishes-to-check-390',
        title: 'the DJ\'s page of wishes (390 × 844), "Do sprawdzenia": "Popraw" opens the one form in its row, the suggestions for the '
            + 'guest\'s words at once, only "Artist - Title" sent; "Usuń" asks first',
        page: 'wishes-long',
        viewport: '390,844',
        run: toCheck
    });

    S2P.scenario({
        name: 'wishes-to-check-1280',
        title: 'the DJ\'s page of wishes (1280 × 900), "Do sprawdzenia": "Popraw" opens the one form in its row, the suggestions for the '
            + 'guest\'s words at once, only "Artist - Title" sent; "Usuń" asks first',
        page: 'wishes-long',
        viewport: '1280,900',
        run: toCheck
    });

    S2P.scenario({
        name: 'wishes-scroll-kept-on-pagehide',
        title: 'the DJ\'s page of wishes: where it was is kept when the page goes ("pagehide", all Safari on an iPhone says), not only on "beforeunload"',
        page: 'wishes-long',
        viewport: '390,844',
        run: async function (t) {
            sessionStorage.clear();
            window.scrollTo({ top: 900, behavior: 'instant' });
            window.dispatchEvent(new Event('pagehide'));
            t.step('the scroll kept', sessionStorage.getItem('scroll_' + location.pathname), String(window.scrollY));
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
