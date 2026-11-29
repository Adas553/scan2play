// "Bingo muzyczne" (V88). The guest's page: the card folded to one line above the request field, unfolded a 3 × 3 grid that fits a
// small phone; "↻ Sprawdź kartę" fetches the card at once (guest-bingo.js) — a full card comes back open with its code. The DJ's
// page: the list's count as typed, "+ artist" from the library, an earlier list at one tap; the running game fetched again (bingo.js).
// The TV: the winners' codes on the one screen.
(function () {
    /** Nothing wider than the screen: measured on the document, not window.innerWidth (CLAUDE.md, "Mind" 2). */
    const fits = function () {
        return document.documentElement.scrollWidth <= document.documentElement.clientWidth;
    };

    const phone = async function (t) {
        t.check('nothing sideways, folded', fits());
        const box = document.getElementById('guestBingo');
        const fold = document.getElementById('bingoFold');
        t.check('folded to one line', !fold.open);
        t.check('above the request form', box.getBoundingClientRect().bottom <= document.getElementById('requestForm').getBoundingClientRect().top);
        const line = fold.querySelector('summary');
        t.check('its line at least 44 px high', line.getBoundingClientRect().height >= 44);
        t.check('folded, the request field is on the first screen',
            document.getElementById('songInput').getBoundingClientRect().bottom <= window.innerHeight);
        line.click();
        t.check('a tap unfolds it', fold.open);
        const cells = Array.from(document.querySelectorAll('#bingoGrid .s2p-bingo-cell'));
        const width = document.documentElement.clientWidth;
        t.step('nine fields, three a row, every one inside the screen', [cells.length,
            new Set(cells.map(function (c) { return Math.round(c.getBoundingClientRect().top); })).size,
            cells.filter(function (c) { const b = c.getBoundingClientRect(); return b.left < 0 || b.right > width; }).length], [9, 3, 0]);
        t.check('the longest artist stays inside its field', cells.every(function (c) {
            return c.scrollWidth <= c.clientWidth + 1;
        }));
        t.check('nothing sideways, unfolded', fits());
    };

    S2P.scenario({ name: 'guest-bingo-phone-320', title: 'the bingo card on a small phone (320 × 640): one line above the field, the grid inside the screen',
        page: 'guest-bingo', viewport: '320,640', run: phone });
    S2P.scenario({ name: 'guest-bingo-phone-390', title: 'the bingo card on a phone (390 × 844): the same', page: 'guest-bingo',
        viewport: '390,844', run: phone });

    S2P.scenario({
        name: 'guest-bingo-check',
        title: '"↻ Sprawdź kartę" fetches the card at once: a full card comes back open with its code, in the same live region',
        page: 'guest-bingo',
        viewport: '390,844',
        run: async function (t) {
            document.querySelector('#bingoFold > summary').click();
            const check = document.querySelector('#guestBingo [data-bingo-refresh]');
            t.check('"↻ Sprawdź kartę" tappable', check.getBoundingClientRect().height >= 44);
            check.click();
            await t.waitFor(function () { return document.getElementById('bingoCode'); }, 'the code', 5000);
            const asked = await t.stand.requests('GET /p/ABC12/bingo');
            t.step('asked once, saying it was open', [asked.length, asked.length && asked[0].q.open], [1, 'true']);
            t.step('the code shown, the card open', [document.getElementById('bingoCode').textContent.trim(),
                document.getElementById('bingoFold').open], ['7K2', true]);
            t.check('the same live region (put in place, not a new section)', document.querySelectorAll('#guestBingo').length === 1);
            t.check('nothing sideways', fits());
        }
    });

    S2P.scenario({
        name: 'guest-bingo-swap',
        title: '"⇄ Wymień" (V90): a tap on a field opens the form with that field picked; sent in the background, the card comes back in place with the new field',
        page: 'guest-bingo',
        viewport: '390,844',
        run: async function (t) {
            document.querySelector('#bingoFold > summary').click();
            const swap = document.getElementById('bingoSwap');
            t.check('folded at first', !swap.open);
            t.check('its line at least 44 px high', swap.querySelector('summary').getBoundingClientRect().height >= 44);
            document.querySelector('#bingoGrid [data-bingo-position="3"]').click();
            t.step('a tap on the fourth field: the form open, that field picked, the artist list focused',
                [swap.open, document.getElementById('bingoSwapPosition').value, document.activeElement && document.activeElement.id],
                [true, '3', 'bingoSwapCell']);
            const cell = document.getElementById('bingoSwapCell');
            cell.value = '12';
            document.querySelector('#bingoSwapForm button[type="submit"]').click();
            await t.waitFor(function () { return document.querySelector('#guestBingo .s2p-bingo-cell-since'); }, 'the swapped field', 5000);
            const sent = await t.stand.requests('POST /p/ABC12/bingo/swap');
            t.step('sent once in the background, with the field and the artist', sent.map(function (r) {
                return [r.q['X-Requested-With'], r.q.position, r.q.cell, !!r.q._csrf];
            }), [['fetch', '3', '12', true]]);
            t.step('the card back unfolded in the same live region, the new field saying since when',
                [document.querySelectorAll('#guestBingo').length, document.getElementById('bingoFold').open,
                    document.querySelector('#guestBingo .s2p-bingo-cell-since').textContent.trim()], [1, true, '⇄ od 22:10']);
            t.check('no page load', location.search.indexOf('scenario=guest-bingo-swap') >= 0);
            t.check('nothing sideways', fits());
        }
    });

    S2P.scenario({
        name: 'guest-bingo-won-phone-320',
        title: 'a full card on a small phone (320 × 640): open, its code large and inside the screen',
        page: 'guest-bingo-won',
        viewport: '320,640',
        run: async function (t) {
            t.check('open by itself', document.getElementById('bingoFold').open);
            const code = document.getElementById('bingoCode').getBoundingClientRect();
            t.check('the code inside the screen', code.left >= 0 && code.right <= document.documentElement.clientWidth);
            t.check('the code large', parseFloat(getComputedStyle(document.getElementById('bingoCode')).fontSize) >= 28);
            t.check('nothing sideways', fits());
        }
    });

    S2P.scenario({
        name: 'bingo-list-tools',
        title: 'the DJ\'s list: counted as typed, "+ artist" adds one the list has not, an earlier list at one tap',
        page: 'bingo',
        viewport: '390,844',
        run: async function (t) {
            const fold = document.querySelector('.s2p-bingo-new');
            t.check('folded while a game runs', !fold.open);
            fold.querySelector('summary').click();
            const field = document.getElementById('bingoArtists');
            const count = document.getElementById('bingoArtistsCount');
            t.check('the last game\'s 14 artists counted, with the game\'s length', count.textContent.indexOf('Wykonawcy: 14') === 0
                && count.textContent.indexOf('około 10') > 0);
            const add = document.querySelector('[data-bingo-add="Sanah"]');
            add.click();
            t.step('"+ Sanah" added once, its button off', [field.value.split('\n').filter(function (l) { return l === 'Sanah'; }).length,
                add.disabled, count.textContent.indexOf('Wykonawcy: 15') === 0], [1, true, true]);
            document.querySelector('[data-bingo-add="Wilki"]').click();
            t.step('"+ Wilki", on the list already: not twice', field.value.split('\n').filter(function (l) { return l === 'Wilki'; }).length, 1);
            document.querySelector('[data-bingo-use]').click();
            t.step('an earlier list in the field, one a line', field.value, 'Queen\nABBA');
            t.check('too few: said in amber', count.classList.contains('text-warning') && count.textContent.indexOf('co najmniej 12') > 0);
            t.check('nothing sideways', fits());
        }
    });

    /** Whether two boxes overlap (more than a pixel each way). */
    const overlap = function (a, b) {
        return a.left < b.right - 1 && b.left < a.right - 1 && a.top < b.bottom - 1 && b.top < a.bottom - 1;
    };

    /** Each "✔ Zagrane" / "Cofnij" in its artist's row, none on another — a class shared with the guest's card once put them all in one corner. */
    const marksInRows = async function (t) {
        const rows = Array.from(document.querySelectorAll('#bingoArtistsList > li'));
        const buttons = rows.map(function (row) { return row.querySelector('form button'); }).filter(Boolean);
        t.check('a "✔ Zagrane" for the artists not played', buttons.length >= 10);
        t.step('every button inside its row', buttons.filter(function (button) {
            const b = button.getBoundingClientRect();
            const r = button.closest('li').getBoundingClientRect();
            return b.top < r.top - 1 || b.bottom > r.bottom + 1 || b.left < r.left - 1 || b.right > r.right + 1;
        }).length, 0);
        let overlapping = 0;
        buttons.forEach(function (one, i) {
            buttons.slice(i + 1).forEach(function (other) {
                if (overlap(one.getBoundingClientRect(), other.getBoundingClientRect())) overlapping++;
            });
        });
        t.step('no button over another', overlapping, 0);
        const badge = document.querySelector('#bingoRunningCard .badge').getBoundingClientRect();
        t.check('the badge "trwa" uncovered', buttons.every(function (b) { return !overlap(b.getBoundingClientRect(), badge); }));
        t.check('nothing sideways', fits());
    };

    S2P.scenario({ name: 'bingo-marks-in-rows-390', title: 'the DJ\'s running game on a phone (390 × 844): each "✔ Zagrane" in its artist\'s row',
        page: 'bingo', viewport: '390,844', run: marksInRows });
    S2P.scenario({ name: 'bingo-marks-in-rows-1280', title: 'the same on a laptop (1280 × 800)', page: 'bingo', viewport: '1280,800',
        run: marksInRows });

    S2P.scenario({
        name: 'guest-bingo-field-name-clear',
        title: 'a field of the guest\'s card: the artist\'s name in the middle, no line under it, clear of the ✅ in the corner',
        page: 'guest-bingo-won',
        viewport: '320,640',
        run: async function (t) {
            const cells = Array.from(document.querySelectorAll('#bingoGrid .s2p-bingo-cell'));
            // by its place in the field (the ✅, then the name), not by a class: the check holds whatever the classes are called
            const names = cells.map(function (c) { return c.children[1]; });
            t.step('no line under a name (the DJ\'s list rows have one)', names.filter(function (n) {
                return parseFloat(getComputedStyle(n).borderBottomWidth) > 0;
            }).length, 0);
            t.check('the longest name\'s text clear of its ✅', cells.every(function (cell) {
                const mark = cell.children[0];
                if (!mark || !mark.textContent.trim()) return true;
                const range = document.createRange();
                range.selectNodeContents(cell.children[1]);
                const m = mark.getBoundingClientRect();
                return Array.from(range.getClientRects()).every(function (line) { return !overlap(line, m); });
            }));
            t.check('nothing sideways', fits());
        }
    });

    S2P.scenario({
        name: 'bingo-live-refresh',
        title: 'the DJ\'s running game is fetched again and put in place: a new winner shows up, the list\'s field stays',
        page: 'bingo',
        run: async function (t) {
            const live = document.querySelector('[data-bingo-live]');
            t.check('one winner to hand over', live.textContent.indexOf('7K2') >= 0 && live.textContent.indexOf('9PX') < 0);
            const field = document.getElementById('bingoArtists');
            await t.stand.config({ bingoLive: 'bingo-live-next' });
            await t.waitFor(function () { return live.textContent.indexOf('9PX') >= 0; }, 'the new winner', 9000);
            t.check('the list\'s field stayed (no page load)', document.getElementById('bingoArtists') === field);
            t.check('asked for the game running', (await t.stand.requests('GET /dj/bingo/5/live')).length >= 1);
        }
    });

    S2P.scenario({
        name: 'tv-bingo',
        title: 'the TV (1280 × 720) with two winners: their codes above the list, all on the one screen, nothing sideways',
        page: 'tv-bingo',
        viewport: '1280,720',
        run: async function (t) {
            const won = document.getElementById('tvBingoWon');
            t.step('both codes', Array.from(won.querySelectorAll('.tv-bingo-code')).map(function (c) { return c.textContent.trim(); }),
                ['7K2', '4QX']);
            t.check('the codes on the screen', won.getBoundingClientRect().bottom <= window.innerHeight);
            t.check('nothing sideways', fits());
        }
    });
})();
