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
        title: '"⇄ Wymień" (V90): a tap on a field not ticked opens the form with that field picked and outlined; a ticked one has no tap; sent once in the background, the card comes back in place with the new field',
        page: 'guest-bingo',
        viewport: '390,844',
        setup: { delays: { '/p/ABC12/bingo/swap': 0.4 } },
        run: async function (t) {
            document.querySelector('#bingoFold > summary').click();
            const swap = document.getElementById('bingoSwap');
            t.check('folded at first', !swap.open);
            t.check('its line at least 44 px high', swap.querySelector('summary').getBoundingClientRect().height >= 44);
            t.check('its line says it unfolds (▾)', getComputedStyle(swap.querySelector('summary'), '::after').content.indexOf('▾') >= 0);
            t.step('the ticked fields (the first five) have no tap, the others have',
                Array.from(document.querySelectorAll('#bingoGrid li')).map(function (li) { return li.hasAttribute('data-bingo-position'); }),
                [false, false, false, false, false, true, true, true, true]);
            t.step('in the list "Pole" the ticked fields are off',
                Array.from(document.querySelectorAll('#bingoSwapPosition option')).map(function (o) { return o.disabled; }),
                [true, true, true, true, true, false, false, false, false]);
            document.querySelector('#bingoGrid li').click();
            t.check('a tap on a ticked field opens nothing', !swap.open);
            document.querySelector('#bingoGrid [data-bingo-position="6"]').click();
            t.step('a tap on the seventh field: the form open, that field picked and outlined, the artist list focused',
                [swap.open, document.getElementById('bingoSwapPosition').value, document.activeElement && document.activeElement.id,
                    Array.from(document.querySelectorAll('#bingoGrid li')).map(function (li) { return li.classList.contains('s2p-bingo-cell-picked'); }).indexOf(true)],
                [true, '6', 'bingoSwapCell', 6]);
            const position = document.getElementById('bingoSwapPosition');
            position.value = '7';
            position.dispatchEvent(new Event('change', { bubbles: true }));
            t.step('another field picked in the list: the outline follows', document.querySelectorAll('#bingoGrid .s2p-bingo-cell-picked').length === 1
                && document.querySelector('#bingoGrid [data-bingo-position="7"]').classList.contains('s2p-bingo-cell-picked'), true);
            document.getElementById('bingoSwapCell').value = '12';
            const button = document.querySelector('#bingoSwapForm button[type="submit"]');
            button.click();
            t.check('the button off while it goes', button.disabled);
            button.click();
            await t.waitFor(function () { return document.querySelector('#guestBingo .s2p-bingo-cell-since'); }, 'the swapped field', 5000);
            const sent = await t.stand.requests('POST /p/ABC12/bingo/swap');
            t.step('sent once (a second tap while it goes sends nothing), in the background, with the field and the artist', sent.map(function (r) {
                return [r.q['X-Requested-With'], r.q.position, r.q.cell, !!r.q._csrf];
            }), [['fetch', '7', '12', true]]);
            t.step('the card back unfolded in the same live region, the new field saying from when it counts',
                [document.querySelectorAll('#guestBingo').length, document.getElementById('bingoFold').open,
                    document.querySelector('#guestBingo .s2p-bingo-cell-since').textContent.trim()], [1, true, '⇄ liczy od 22:15']);
            t.check('no page load', location.search.indexOf('scenario=guest-bingo-swap') >= 0);
            t.check('nothing sideways', fits());
        }
    });

    S2P.scenario({
        name: 'guest-bingo-swap-kept-on-refresh',
        title: '"⇄ Wymień" open when the guest comes back to the page (another tab, another window): the card fetched again keeps the form open, its field and artist picked, the focus where it was',
        page: 'guest-bingo',
        viewport: '1280,900',
        setup: { guestBingo: 'guest-bingo-card-swapped' },
        run: async function (t) {
            document.querySelector('#bingoFold > summary').click();
            document.querySelector('#bingoGrid [data-bingo-position="6"]').click();
            document.getElementById('bingoSwapCell').value = '20';
            document.getElementById('bingoSwapCell').focus();
            document.dispatchEvent(new Event('visibilitychange'));
            await t.waitFor(function () { return document.querySelector('#guestBingo .s2p-bingo-cell-since'); }, 'the card fetched again', 5000);
            const swap = document.getElementById('bingoSwap');
            t.step('the form still open, the field and the artist as picked, the field outlined, the focus kept',
                [swap.open, document.getElementById('bingoSwapPosition').value, document.getElementById('bingoSwapCell').value,
                    !!document.querySelector('#bingoGrid [data-bingo-position="6"].s2p-bingo-cell-picked'),
                    document.activeElement && document.activeElement.id],
                [true, '6', '20', true, 'bingoSwapCell']);
            t.check('the card is the new one (2 of 3 left)', swap.querySelector('summary').textContent.indexOf('2') >= 0);
        }
    });

    S2P.scenario({
        name: 'guest-bingo-swap-kept-only-as-picked',
        title: '"⇄ Wymień" open when the card is fetched again, its artist no longer offered (on the card now): the form stays folded, not open with another artist the guest did not pick',
        page: 'guest-bingo',
        viewport: '390,844',
        setup: { guestBingo: 'guest-bingo-card-swapped' },
        run: async function (t) {
            document.querySelector('#bingoFold > summary').click();
            document.querySelector('#bingoGrid [data-bingo-position="6"]').click();
            document.getElementById('bingoSwapCell').value = '12';
            document.dispatchEvent(new Event('visibilitychange'));
            await t.waitFor(function () { return document.querySelector('#guestBingo .s2p-bingo-cell-since'); }, 'the card fetched again', 5000);
            t.step('folded, no field outlined', [document.getElementById('bingoSwap').open,
                document.querySelectorAll('#bingoGrid .s2p-bingo-cell-picked').length], [false, 0]);
        }
    });

    S2P.scenario({
        name: 'guest-bingo-swap-opened-by-its-line',
        title: '"⇄ Wymień" unfolded by its line, not by a tap on a field: the field picked in the list is outlined; folded again, none',
        page: 'guest-bingo',
        viewport: '390,844',
        run: async function (t) {
            document.querySelector('#bingoFold > summary').click();
            document.querySelector('#bingoSwap > summary').click();
            await t.waitFor(function () { return document.querySelector('#bingoGrid .s2p-bingo-cell-picked'); }, 'the outline', 2000);
            t.step('the first field not ticked outlined', document.querySelector('#bingoGrid .s2p-bingo-cell-picked').dataset.bingoPosition, '5');
            document.querySelector('#bingoSwap > summary').click();
            await t.waitFor(function () { return !document.querySelector('#bingoGrid .s2p-bingo-cell-picked'); }, 'no outline', 2000);
        }
    });

    S2P.scenario({
        name: 'guest-bingo-swap-not-covered-by-a-refresh',
        title: '"⇄ Wymień" on its way when the guest comes back to the page: no card fetched meanwhile, and the swap\'s answer is the card shown',
        page: 'guest-bingo',
        viewport: '390,844',
        setup: { delays: { '/p/ABC12/bingo/swap': 0.3, '/p/ABC12/bingo': 1.0 } },
        run: async function (t) {
            document.querySelector('#bingoFold > summary').click();
            document.querySelector('#bingoGrid [data-bingo-position="6"]').click();
            document.getElementById('bingoSwapCell').value = '12';
            document.querySelector('#bingoSwapForm button[type="submit"]').click();
            document.dispatchEvent(new Event('visibilitychange'));
            await t.waitFor(function () { return document.querySelector('#guestBingo .s2p-bingo-cell-since'); }, 'the swapped field', 5000);
            await new Promise(function (resolve) { setTimeout(resolve, 1500); });
            t.step('the swapped field still shown, the card not fetched while the swap went',
                [!!document.querySelector('#guestBingo .s2p-bingo-cell-since'), await t.stand.count('GET /p/ABC12/bingo')], [true, 0]);
        }
    });

    S2P.scenario({
        name: 'guest-bingo-swap-failed',
        title: '"⇄ Wymień" that did not go through: no second POST, the form stays, its button works again, a line says so',
        page: 'guest-bingo',
        setup: { postStatus: { '/p/ABC12/bingo/swap': 500 } },
        run: async function (t) {
            document.querySelector('#bingoFold > summary').click();
            document.querySelector('#bingoGrid [data-bingo-position="5"]').click();
            document.querySelector('#bingoSwapForm button[type="submit"]').click();
            await t.waitFor(function () { return document.getElementById('bingoSwapFailed'); }, 'the note', 5000);
            t.check('the note says it did not go through', document.getElementById('bingoSwapFailed').textContent.indexOf('Nie udało się') === 0);
            t.check('the button works again', !document.querySelector('#bingoSwapForm button[type="submit"]').disabled);
            t.step('one POST, no page load', [await t.stand.count('POST /p/ABC12/bingo/swap'),
                location.search.indexOf('scenario=guest-bingo-swap-failed') >= 0], [1, true]);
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

    S2P.scenario({
        name: 'bingo-list-draw',
        title: '"🎲 Wylosuj 25 z biblioteki": 25 different artists of the library in the field, their "+" off; again, another list',
        page: 'bingo',
        viewport: '390,844',
        run: async function (t) {
            document.querySelector('.s2p-bingo-new summary').click();
            const field = document.getElementById('bingoArtists');
            const count = document.getElementById('bingoArtistsCount');
            const library = Array.from(document.querySelectorAll('[data-bingo-add]')).map(function (b) { return b.dataset.bingoAdd; });
            t.check('the library of the page: 30 artists', library.length === 30);
            document.getElementById('bingoDraw').click();
            const first = field.value.split('\n');
            t.step('25 lines, all different, all of the library', [first.length, new Set(first).size,
                first.every(function (a) { return library.indexOf(a) >= 0; })], [25, 25, true]);
            t.step('the last game\'s list replaced', first.indexOf('Artist 2'), -1);
            t.step('the "+" of each one drawn off, the others on', Array.from(document.querySelectorAll('[data-bingo-add]'))
                .filter(function (b) { return b.disabled !== (first.indexOf(b.dataset.bingoAdd) >= 0); }).length, 0);
            t.check('counted', count.textContent.indexOf('Wykonawcy: 25') === 0 && count.classList.contains('text-secondary'));
            let other = first.join('\n');
            for (let i = 0; i < 5 && other === first.join('\n'); i++) {
                document.getElementById('bingoDraw').click();
                other = field.value;
            }
            t.check('another draw, another list', other !== first.join('\n') && other.split('\n').length === 25);
            t.check('nothing sideways', fits());
        }
    });

    S2P.scenario({
        name: 'bingo-list-draw-shows-the-list',
        title: 'a phone: "🎲" lies below the field, so after the draw the page comes back to the list drawn',
        page: 'bingo',
        viewport: '390,844',
        run: async function (t) {
            document.querySelector('.s2p-bingo-new summary').click();
            const field = document.getElementById('bingoArtists');
            const draw = document.getElementById('bingoDraw');
            // the DJ looking at the library below it; not smooth (Bootstrap's): the box is read at once
            draw.scrollIntoView({ block: 'start', behavior: 'instant' });
            t.check('before: the field above the screen', field.getBoundingClientRect().bottom < 0);
            draw.click();
            const seen = function () {
                const box = field.getBoundingClientRect();
                return box.top >= 0 && box.top < document.documentElement.clientHeight;
            };
            await t.waitFor(seen, 'the field on the screen', 2000);
            t.check('after: the field on the screen', seen());
            t.check('no keyboard: the field not focused', document.activeElement !== field);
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
        page: 'bingo',
        viewport: '390,844',
        run: marksInRows });
    S2P.scenario({ name: 'bingo-marks-in-rows-1280', title: 'the same on a laptop (1280 × 800)', page: 'bingo',
        viewport: '1280,800',
        run: marksInRows });

    /** The DJ's list of the game in columns: how many, and the list's height against one column of its rows. */
    const listColumns = function () {
        const rows = Array.from(document.querySelectorAll('#bingoArtistsList > li'));
        const lefts = new Set(rows.map(function (row) { return Math.round(row.getBoundingClientRect().left); }));
        const list = document.getElementById('bingoArtistsList').getBoundingClientRect();
        const oneColumn = rows.reduce(function (sum, row) { return sum + row.getBoundingClientRect().height; }, 0);
        return { columns: lefts.size, share: list.height / oneColumn };
    };

    S2P.scenario({
        name: 'bingo-list-columns-1280',
        title: 'the DJ\'s list of the game on a laptop (1280 × 800): the artists in columns of short rows, the list a third of one column\'s height or less',
        page: 'bingo',
        viewport: '1280,800',
        run: async function (t) {
            const list = listColumns();
            t.check('three columns or more (' + list.columns + ')', list.columns >= 3);
            t.check('at most a third of the height of one column (' + list.share.toFixed(2) + ')', list.share <= 0.4);
            const rows = Array.from(document.querySelectorAll('#bingoArtistsList > li'));
            t.step('a mouse: rows of one line, 40 px high at most', rows.filter(function (row) {
                return row.querySelector('.s2p-bingo-row-name').textContent.length < 15 && row.getBoundingClientRect().height > 40;
            }).length, 0);
            t.check('nothing sideways', fits());
        }
    });

    S2P.scenario({
        name: 'bingo-list-columns-390',
        title: 'the same on a phone (390 × 844): one column — a name and its "✔ Zagrane" need the width',
        page: 'bingo',
        viewport: '390,844',
        run: async function (t) {
            t.step('one column', listColumns().columns, 1);
            t.step('a finger: every row at least 44 px high', Array.from(document.querySelectorAll('#bingoArtistsList > li')).filter(function (row) {
                return row.getBoundingClientRect().height < 44;
            }).length, 0);
            t.check('nothing sideways', fits());
        }
    });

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
