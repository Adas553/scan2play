// The folded cards of "Ustawienia imprezy" and "Obsługa" (details.s2p-fold, folds.js): every card one line — its heading and its
// state, as the panel's row — and a tap unfolds it; unfolded, the state goes (the fields say it). The card the address names
// (#libraryCard: a row of the panel, the page again after a form that reloads it) unfolds by itself, the others stay folded; a form
// saved in the background leaves its card unfolded.
(function () {
    function folds() { return Array.from(document.querySelectorAll('details.s2p-fold')); }
    /** Drawn on the screen: a folded card's content is laid out but not drawn (content-visibility), so no getClientRects() here. */
    function shows(element) { return !!element && element.checkVisibility(); }
    function text(element) { return element ? element.textContent.replace(/\s+/g, ' ').trim() : null; }
    function stateOf(id) { return text(document.querySelector('#' + id + ' > summary .s2p-fold-state')); }

    S2P.scenario({
        name: 'settings-folded',
        title: 'the page "Ustawienia imprezy": every card folded to one line — its heading and its state —, a tap unfolds it, the state goes',
        page: 'settings',
        viewport: '390,844',
        run: async function (t) {
            t.step('four groups, each under its heading, with its cards and rows in order',
                Array.from(document.querySelectorAll('#settingsCards > section')).map(function (group) {
                    return [text(group.querySelector('h2')), Array.from(group.querySelectorAll('details.s2p-fold, a.s2p-fold-link')).map(function (card) {
                        return card.id;
                    })];
                }),
                [['Impreza', ['partyHoursCard', 'limitsCard', 'hostListsCard', 'kioskCard']],
                    ['Dla gości', ['guestThemeCard', 'wishesRow', 'pollsRow']],
                    ['Ty jako DJ', ['linksCard', 'logoCard', 'libraryCard', 'morningSummaryCard', 'newsEmailsCard']],
                    ['Dostęp', ['staffRow', 'deviceCard', 'partyCodeCard']]]);
            t.step('every card folded', folds().filter(function (fold) { return fold.open; }).length, 0);
            t.step('each line\'s state, as the panel\'s rows', [stateOf('partyHoursCard'), stateOf('guestThemeCard'), stateOf('hostListsCard'),
                stateOf('linksCard'), stateOf('logoCard'), stateOf('limitsCard'), stateOf('libraryCard'), stateOf('morningSummaryCard'),
                stateOf('partyCodeCard')],
                ['Nie ustawiono', 'Klasyczny', '🚫 0 · ⭐ 1 · link', 'Ustawione: 3', 'Nie wgrano', '2 na gościa · 3 min', 'Nie wgrano', 'Włączone',
                    'HARN1']);
            t.step('what is not set greyed, what is set not', ['partyHoursCard', 'logoCard', 'libraryCard', 'linksCard', 'morningSummaryCard'].map(function (id) {
                return document.querySelector('#' + id + ' > summary .s2p-fold-state').classList.contains('s2p-fold-state-empty');
            }), [true, true, true, false, false]);
            t.step('"Obsługa", "Życzenia", "Pytanie" lines like them, leading to their pages', ['staffRow', 'wishesRow', 'pollsRow'].map(function (id) {
                const row = document.getElementById(id);
                return [text(row.querySelector('.s2p-fold-name')), row.getAttribute('href')];
            }), [['Obsługa', '/dj/staff?party=HARN1'], ['Życzenia i plan imprezy', '/dj/wishes?party=HARN1'], ['Pytanie do gości', '/dj/polls?party=HARN1']]);
            const rows = ['staffRow', 'wishesRow', 'pollsRow'].map(function (id) { return document.getElementById(id); });
            const lines = folds().map(function (fold) { return fold.querySelector('summary'); }).concat(rows);
            t.step('the page\'s first heading its h1 — the "party closed" banner above it is no heading (dj-nav)',
                Array.from(document.querySelectorAll('h1, h2, h3, h4, h5, h6')).filter(function (heading) {
                    return !heading.closest('.modal');   // a closed dialog's title (the feedback form) is the dialog's, not the page's
                })[0].tagName, 'H1');
            t.step('every line\'s name a heading under its group\'s, the rows too (a screen reader jumping by headings meets them all)',
                lines.filter(function (line) { return line.querySelector('.s2p-fold-name').tagName !== 'H3'; })
                    .map(function (line) { return line.parentElement.id || line.id; }), []);
            t.step('each line a finger\'s height, the state beside its heading, inside the card', lines.filter(function (line) {
                const box = line.getBoundingClientRect();
                const state = line.querySelector('.s2p-fold-state');
                const name = line.querySelector('.s2p-fold-name').getBoundingClientRect();
                return box.height < 44 || (state && state.getBoundingClientRect().right > box.right)
                    || (state && state.getBoundingClientRect().left < name.right);
            }).map(function (line) { return line.parentElement.id || line.id; }), []);
            // each card folded is one line of ~50 px: a new card may add its line to this bound, never its fields
            t.step('the page folded fits one phone screen', document.documentElement.scrollHeight <= 1460, true);
            t.step('no field of a card shown while folded', shows(document.getElementById('hostBlockedInput')), false);

            document.querySelector('#hostListsCard > summary').click();
            t.step('a tap: the card unfolds, its fields shown, its state gone (the fields say it)',
                [document.getElementById('hostListsCard').open, shows(document.getElementById('hostBlockedInput')),
                    shows(document.querySelector('#hostListsCard .s2p-fold-state'))], [true, true, false]);
            t.step('the others stay folded', folds().filter(function (fold) { return fold.open; }).map(function (fold) { return fold.id; }),
                ['hostListsCard']);

            document.getElementById('hostListsForm').querySelector('button[type="submit"]').click();
            await t.sleep(800);
            t.step('saved in the background (forms.js): sent once, the card stays unfolded',
                [await t.stand.count('POST /dj/dashboard/host-lists'), document.getElementById('hostListsCard').open], [1, true]);
            t.check('nothing wider than the screen', document.documentElement.scrollWidth <= document.documentElement.clientWidth);
        }
    });

    /** The colour a token gives where an element is (the guests' themes and the DJ's pages set their own): a probe beside it. */
    function colourOf(token, near) {
        const probe = document.createElement('span');
        probe.style.color = 'var(' + token + ')';
        near.appendChild(probe);
        const colour = getComputedStyle(probe).color;
        probe.remove();
        return colour;
    }

    /** A state's colour named by the token it matches: light (set), grey (nothing set), the warning's yellow. */
    function toneOf(state) {
        const colour = getComputedStyle(state).color;
        return ['--s2p-light', '--s2p-text-muted', '--s2p-warning'].find(function (token) {
            return colourOf(token, state.parentElement) === colour;
        }) || colour;
    }

    S2P.scenario({
        name: 'settings-fold-state-tones',
        title: 'the page "Ustawienia imprezy": a folded line\'s state light when something is set, grey when nothing is, yellow near a server limit',
        page: 'settings',
        viewport: '390,844',
        run: async function (t) {
            const state = function (id) { return document.querySelector('#' + id + ' .s2p-fold-state'); };
            t.step('set: light; nothing set: grey (a card and a row)', [toneOf(state('linksCard')), toneOf(state('logoCard')),
                toneOf(state('staffRow'))], ['--s2p-light', '--s2p-text-muted', '--s2p-light']);
            state('limitsCard').classList.add('s2p-row-warn');   // as the server renders it from 80 % of a limit ("Impreza 250/300")
            t.step('a server limit near: the warning\'s yellow', toneOf(state('limitsCard')), '--s2p-warning');
        }
    });

    S2P.scenario({
        name: 'staff-fold-state-tones',
        title: 'the page "Obsługa", by the same rule: "Brak linku" grey, every place taken in the warning\'s yellow',
        page: 'staff-invite-problem',
        viewport: '390,844',
        run: async function (t) {
            t.step('"Miejsca zajęte: 10 z 10" yellow, "Brak linku" grey',
                [toneOf(document.querySelector('#staffInviteCard > summary .s2p-fold-state')),
                    toneOf(document.querySelector('#staffLinkCard > summary .s2p-fold-state'))], ['--s2p-warning', '--s2p-text-muted']);
        }
    });

    /** The words of an element split over two lines (a word whose range has two boxes). */
    function splitWords(element) {
        const node = element.firstChild;
        const found = [];
        const re = /\S+/g;
        let match;
        while ((match = re.exec(node.textContent)) !== null) {
            const range = document.createRange();
            range.setStart(node, match.index);
            range.setEnd(node, match.index + match[0].length);
            const lines = new Set(Array.from(range.getClientRects()).map(function (box) { return Math.round(box.top); }));
            if (lines.size > 1) {
                found.push(match[0]);
            }
        }
        return found;
    }

    /**
     * A folded card's state on a phone: a long one-word state ("Nieustawione", longer than any the page says) beside "Profile, kontakt
     * i napiwki" whole — the heading wraps, never a word of the state ("Nieustawion / e" otherwise). Every state, the rows' "›" too, set
     * to it; one of them to three words.
     */
    async function stateWordsWhole(t) {
        const states = Array.from(document.querySelectorAll('details.s2p-fold > summary .s2p-fold-state, a.s2p-fold-link .s2p-fold-state'));
        states.forEach(function (state) {
            state.textContent = 'Nieustawione';
        });
        document.querySelector('#guestThemeCard .s2p-fold-state').textContent = 'Instagram · kontakt · napiwki';
        t.step('no word of a state split over two lines', states.filter(function (state) { return splitWords(state).length > 0; })
            .map(function (state) { return state.closest('details, a').id + ': ' + splitWords(state).join(' '); }), []);
        t.step('each state inside its line, right of its heading', states.filter(function (state) {
            const line = state.parentElement.getBoundingClientRect();
            const box = state.getBoundingClientRect();
            const name = state.parentElement.querySelector('.s2p-fold-name').getBoundingClientRect();
            return box.right > line.right || box.left < name.right;
        }).map(function (state) { return state.closest('details, a').id; }), []);
        t.check('nothing wider than the screen', document.documentElement.scrollWidth <= document.documentElement.clientWidth);
    }

    S2P.scenario({
        name: 'settings-staff-groups',
        title: 'a co-organiser\'s "Ustawienia imprezy": the groups they have cards in — the last one "Urządzenie", not "Dostęp" over this device alone',
        page: 'settings-staff',
        viewport: '390,844',
        run: async function (t) {
            t.step('the groups and their cards', Array.from(document.querySelectorAll('#settingsCards > section')).map(function (group) {
                return [text(group.querySelector('h2')), Array.from(group.querySelectorAll('details.s2p-fold, a.s2p-fold-link')).map(function (card) {
                    return card.id;
                })];
            }), [['Impreza', ['partyHoursCard', 'limitsCard', 'hostListsCard', 'kioskCard']], ['Dla gości', ['guestThemeCard', 'wishesRow', 'pollsRow']],
                ['Urządzenie', ['deviceCard']]]);
        }
    });

    S2P.scenario({
        name: 'settings-hosts-state-one-line-320',
        title: 'the hosts\' list folded on a 320 px phone: "🚫 0 · ⭐ 1 · link" in one line (the heading wraps instead), never "link" alone below',
        page: 'settings',
        viewport: '320,640',
        run: async function (t) {
            const state = document.querySelector('#hostListsCard > summary .s2p-fold-state');
            const line = state.parentElement.getBoundingClientRect();
            const name = state.parentElement.querySelector('.s2p-fold-name').getBoundingClientRect();
            const box = state.getBoundingClientRect();
            t.step('one line, inside the card, right of the heading', [text(state), box.height <= parseFloat(getComputedStyle(state).fontSize) * 2,
                box.right <= line.right && box.left >= name.right], ['🚫 0 · ⭐ 1 · link', true, true]);
            t.check('nothing wider than the screen', document.documentElement.scrollWidth <= document.documentElement.clientWidth);
        }
    });

    S2P.scenario({
        name: 'settings-fold-state-count-one-line',
        title: 'a folded line\'s count on a 360 px phone: "Ustawione: 3" in one line beside "Profile, kontakt i napiwki", never "Ustawione:" over "3"',
        page: 'settings',
        viewport: '360,800',
        run: async function (t) {
            const counts = Array.from(document.querySelectorAll('#settingsCards .s2p-fold-state')).filter(function (state) {
                return shows(state) && /:\s*\d/.test(state.textContent);
            });
            t.check('the page has counts to measure ("Ustawione: 3")', counts.length > 0);
            t.step('each count in one line', counts.filter(function (state) {
                // a flex item (one box): two lines are twice a line's height
                return state.getBoundingClientRect().height > parseFloat(getComputedStyle(state).fontSize) * 2;
            }).map(function (state) { return text(state); }), []);
        }
    });

    S2P.scenario({
        name: 'settings-fold-state-whole-words-360',
        title: 'a folded card\'s state on a 360 px phone: its words whole, the heading wraps instead',
        page: 'settings',
        viewport: '360,800',
        run: stateWordsWhole
    });

    S2P.scenario({
        name: 'settings-fold-state-whole-words-390',
        title: 'a folded card\'s state on a 390 px phone: its words whole, the heading wraps instead',
        page: 'settings',
        viewport: '390,844',
        run: stateWordsWhole
    });

    S2P.scenario({
        name: 'settings-unfolds-the-named-card',
        title: 'the page "Ustawienia imprezy": the card the address names (#libraryCard — a row of the panel) unfolds, the others stay folded',
        page: 'settings',
        run: async function (t) {
            t.step('at first every card folded', folds().filter(function (fold) { return fold.open; }).length, 0);
            location.hash = 'libraryCard';
            await t.waitFor(function () { return document.getElementById('libraryCard').open; }, 'the library unfolded', 2000);
            t.step('the library unfolded, its form shown; the others folded', [shows(document.getElementById('libraryForm')),
                folds().filter(function (fold) { return fold.open; }).map(function (fold) { return fold.id; })], [true, ['libraryCard']]);
            location.hash = 'serverLimitsInfo';   // an element inside a card: its card unfolds
            await t.waitFor(function () { return document.getElementById('limitsCard').open; }, 'the limits unfolded', 2000);
            t.step('an element inside a card unfolds its card', document.getElementById('limitsCard').open, true);
            location.hash = '%zz';
            await t.sleep(200);
            t.step('an address typed by hand breaks nothing', document.getElementById('libraryCard').open, true);
            history.replaceState(null, '', location.pathname + location.search);
        }
    });

    S2P.scenario({
        name: 'settings-back-where-it-was',
        title: 'the page "Ustawienia imprezy" left and opened again in the tab ("← Ustawienia imprezy" of "Życzenia przed imprezą"): the cards '
            + 'unfolded then are unfolded again and the page is where it was — no jump to a card, nor to the top',
        page: 'settings',
        viewport: '390,844',
        run: async function (t) {
            const src = document.querySelector('script[src*="folds"]').src;
            t.check('the page remembers its scroll (scroll-restore.js)', !!document.querySelector('script[src*="scroll-restore"]'));
            document.querySelector('#linksCard > summary').click();
            window.dispatchEvent(new Event('pagehide'));   // the DJ follows the row "Życzenia przed imprezą" (all an iPhone's Safari says)
            document.getElementById('linksCard').open = false;   // the page as it loads again: every card folded
            const again = document.createElement('script');   // folds.js once more, as on a page load
            again.src = src;
            await new Promise(function (resolve) { again.onload = resolve; document.body.appendChild(again); });
            t.step('the card unfolded when the page was left is unfolded again; the others folded',
                folds().filter(function (fold) { return fold.open; }).map(function (fold) { return fold.id; }), ['linksCard']);
            sessionStorage.clear();
        }
    });

    S2P.scenario({
        name: 'settings-folded-wide',
        title: 'the page "Ustawienia imprezy" on a computer: the folded lines one under another, the states on the right, all of one width',
        page: 'settings',
        viewport: '1280,900',
        run: async function (t) {
            const rows = Array.from(document.querySelectorAll('#settingsCards a.s2p-fold-link'));
            const cards = folds().concat(rows);
            const widths = cards.map(function (card) { return Math.round(card.getBoundingClientRect().width); });
            t.step('every card of one width, the rows too', widths.every(function (w) { return w === widths[0]; }), true);
            const lines = folds().map(function (fold) { return fold.querySelector('summary'); }).concat(rows);
            t.step('each state right-aligned, near the line\'s end', lines.filter(function (line) {
                const state = line.querySelector('.s2p-fold-state');
                return state && shows(state) && line.getBoundingClientRect().right - state.getBoundingClientRect().right > 60;
            }).map(function (line) { return line.parentElement.id || line.id; }), []);
        }
    });

    /** A card's buttons on a phone (app.css): its width, or half of it in a row of two; a field's own button and a text one aside. */
    function buttonsOfOneWidth(t, label) {
        const odd = [];
        folds().concat(Array.from(document.querySelectorAll('details.s2p-staff-member'))).forEach(function (fold) {
            const body = fold.querySelector('.s2p-fold-body, .s2p-staff-body');
            const width = body.getBoundingClientRect().width - parseFloat(getComputedStyle(body).paddingLeft)
                - parseFloat(getComputedStyle(body).paddingRight);
            body.querySelectorAll('form .btn').forEach(function (button) {
                if (!button.checkVisibility() || button.closest('.input-group') || button.classList.contains('btn-link')
                    || button.parentElement.classList.contains('d-flex') && button.parentElement.querySelector('input')) return;
                // a row of n buttons: n shares of the width less the gaps (8 px) between them — one alone has it all
                const row = button.closest('.s2p-btn-row');
                const share = row ? (width - 8 * (row.children.length - 1)) / row.children.length : width;
                if (Math.abs(button.getBoundingClientRect().width - share) > 1.5) odd.push(button.textContent.trim());
            });
        });
        t.step(label, odd, []);
    }

    S2P.scenario({
        name: 'settings-buttons-one-width',
        title: 'the page "Ustawienia imprezy" on a phone, every card unfolded: each "Zapisz" and "Wgraj" the card\'s width, "Nowy link" / "Wyłącz" half each',
        page: 'settings',
        viewport: '390,844',
        run: async function (t) {
            folds().forEach(function (fold) { fold.querySelector('summary').click(); });
            buttonsOfOneWidth(t, 'every button of a card as wide as the card (a row of two: half each)');
            const row = Array.from(document.querySelectorAll('#hostLinkBox .s2p-btn-row .btn'));
            t.step('"Nowy link" and "Wyłącz" side by side, of one width', [row.length, row.length === 2
                && Math.abs(row[0].getBoundingClientRect().top - row[1].getBoundingClientRect().top) < 1
                && Math.abs(row[0].getBoundingClientRect().width - row[1].getBoundingClientRect().width) < 1], [2, true]);
        }
    });

    S2P.scenario({
        name: 'staff-buttons-one-width',
        title: 'the page "Obsługa" on a phone, everything unfolded: each "Zapisz", "Usuń dostęp", "Cofnij zaproszenie", "Nowy link" the card\'s width',
        page: 'staff',
        viewport: '390,844',
        run: async function (t) {
            document.querySelectorAll('details.s2p-fold, details.s2p-staff-member').forEach(function (fold) { fold.open = true; });
            buttonsOfOneWidth(t, 'every button of a card as wide as the card');
        }
    });

    /** A card's buttons on a computer: each as wide as its words, all of one height — the card's action ("Wgraj", "Zaproś") too. */
    function buttonsOfTheirWords(t) {
        const buttons = [];
        folds().concat(Array.from(document.querySelectorAll('details.s2p-staff-member'))).forEach(function (fold) {
            fold.querySelectorAll('.s2p-fold-body form .btn, .s2p-staff-body form .btn').forEach(function (button) {
                if (button.checkVisibility() && !button.closest('.input-group') && !button.classList.contains('btn-link')) buttons.push(button);
            });
        });
        const heights = buttons.map(function (button) { return Math.round(button.getBoundingClientRect().height); });
        t.step('no button of a card as wide as the card', buttons.filter(function (button) {
            return button.getBoundingClientRect().width > 300;
        }).map(function (button) { return button.textContent.trim(); }), []);
        t.step('every button of a card of one height', heights.every(function (h) { return h === heights[0]; }), true);
    }

    S2P.scenario({
        name: 'settings-buttons-wide',
        title: 'the page "Ustawienia imprezy" on a computer, every card unfolded: each button as wide as its words, all of one height, "Wgraj" too',
        page: 'settings',
        viewport: '1280,900',
        run: async function (t) {
            folds().forEach(function (fold) { fold.querySelector('summary').click(); });
            buttonsOfTheirWords(t);
            const row = Array.from(document.querySelectorAll('#hostLinkBox .s2p-btn-row .btn'));
            t.step('"Nowy link" and "Wyłącz" side by side', Math.abs(row[0].getBoundingClientRect().top - row[1].getBoundingClientRect().top) < 1, true);
        }
    });

    S2P.scenario({
        name: 'staff-buttons-wide',
        title: 'the page "Obsługa" on a computer, everything unfolded: each button as wide as its words, all of one height, "Zaproś" too',
        page: 'staff',
        viewport: '1280,900',
        run: async function (t) {
            document.querySelectorAll('details.s2p-fold, details.s2p-staff-member').forEach(function (fold) { fold.open = true; });
            buttonsOfTheirWords(t);
        }
    });

    S2P.scenario({
        name: 'staff-back-where-it-was',
        title: 'the page "Obsługa" after "Zaproś" or "Nowy link" (a page load): where it was (scroll-restore.js, no anchor), the cards '
            + 'unfolded then unfolded again — no jump to a card',
        page: 'staff',
        viewport: '390,844',
        run: async function (t) {
            const src = document.querySelector('script[src*="folds"]').src;
            t.check('the page remembers its scroll (scroll-restore.js)', !!document.querySelector('script[src*="scroll-restore"]'));
            document.querySelector('#staffLinkCard > summary').click();
            window.dispatchEvent(new Event('pagehide'));   // "Nowy link" sent (all an iPhone's Safari says)
            document.getElementById('staffLinkCard').open = false;   // the page as it loads again
            const again = document.createElement('script');
            again.src = src;
            await new Promise(function (resolve) { again.onload = resolve; document.body.appendChild(again); });
            t.step('the link\'s card unfolded again', document.getElementById('staffLinkCard').open, true);
            sessionStorage.clear();
        }
    });

    S2P.scenario({
        name: 'staff-folded',
        title: 'the page "Obsługa": "Zaproś" and the link folded, each with its state; the link unfolds by its address (#staffLinkCard)',
        page: 'staff',
        viewport: '390,844',
        run: async function (t) {
            const invite = document.getElementById('staffInviteCard');
            const link = document.getElementById('staffLinkCard');
            t.step('both folded (people help already: inviting is not the first thing to do)', [invite.open, link.open], [false, false]);
            t.step('their states: the places free, the link\'s role and how long it works',
                // the link works 30 days from the render: in December its day falls in the next year, and Times.day adds the year
                [stateOf('staffInviteCard'), /^Podgląd · do \d{1,2}\.\d{2}(\.\d{4})?$/.test(stateOf('staffLinkCard'))], ['Wolne miejsca: 7 z 10', true]);
            t.step('each line a finger\'s height', [invite, link].map(function (fold) {
                return fold.querySelector('summary').getBoundingClientRect().height >= 44;
            }), [true, true]);
            location.hash = 'staffLinkCard';
            await t.waitFor(function () { return link.open; }, 'the link unfolded', 2000);
            t.step('the link unfolded by its address, its field shown; "Zaproś" folded',
                [shows(document.getElementById('staffLinkInput')), invite.open], [true, false]);
            history.replaceState(null, '', location.pathname + location.search);
            t.check('nothing wider than the screen', document.documentElement.scrollWidth <= document.documentElement.clientWidth);
        }
    });
})();
