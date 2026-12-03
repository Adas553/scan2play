// "TWOJE KONTO" (AccountAdvice, AccountController): the person's own login on "Ustawienia imprezy" — the address and how they log in,
// and for a password account "Zmień hasło" with the current password first. That form is a page load, not a form sent in the
// background (forms.js, RELOADS): the browser's password manager sees the new password saved, and the page comes back with the card
// unfolded and its answer. The account menu says who is logged in and leads to the card.
(function () {
    const shows = function (el) { return !!el && el.checkVisibility(); };

    S2P.scenario({
        name: 'account-password-change',
        title: '"Twoje konto": folded to the address; unfolded, the address whole and "Zmień hasło" — sent as a page load with the party, not a fetch()',
        page: 'settings-account',
        viewport: '390,844',
        run: async function (t) {
            const loads = [];
            navigation.addEventListener('navigate', function (e) {
                if (!e.formData) return;
                loads.push([e.destination.url.replace(location.origin, ''), e.formData.get('partyCode'),
                    e.formData.get('currentPassword'), e.formData.get('newPassword'), e.formData.get('repeatPassword')]);
                e.preventDefault();
            });
            const card = document.getElementById('accountCard');
            t.step('folded to its heading and the address', [!!card && !card.open, card && card.querySelector('#accountState').textContent.trim()],
                [true, 'ola.kowalska-dj-na-wesela@example.com']);
            t.check('the last card of the page', !!card && card === Array.from(document.querySelectorAll('details.s2p-fold')).pop());
            const state = document.getElementById('accountState');
            t.step('the long address cut on its line, not wider than the card', state.scrollWidth > state.clientWidth
                && state.getBoundingClientRect().right <= card.getBoundingClientRect().right, true);

            card.querySelector('summary').click();
            t.step('unfolded: the address whole, the way of logging in', [shows(document.getElementById('accountEmail')),
                document.getElementById('accountEmail').textContent.trim(), document.getElementById('accountMethod').textContent.trim()],
                [true, 'ola.kowalska-dj-na-wesela@example.com', 'Adres e-mail i hasło']);

            document.getElementById('currentPasswordInput').value = 'stare-haslo-1';
            document.getElementById('newPasswordInput').value = 'nowe-haslo-22';
            document.getElementById('repeatPasswordInput').value = 'nowe-haslo-22';
            document.getElementById('passwordChangeBtn').click();
            await t.sleep(300);
            t.step('a page load of the form, with the party and the three fields', loads,
                [['/dj/account/password', 'HARN1', 'stare-haslo-1', 'nowe-haslo-22', 'nowe-haslo-22']]);
            t.step('not sent in the background', await t.stand.count('POST /dj/account/password'), 0);
            t.step('nothing wider than the screen', document.documentElement.scrollWidth <= document.documentElement.clientWidth, true);
        }
    });

    S2P.scenario({
        name: 'account-password-answer',
        title: 'the answer of "Zmień hasło" (a page load back, no anchor): under the button, not above the form — the page does not jump — and on the screen',
        page: 'settings-account-error',
        viewport: '390,844',
        run: async function (t) {
            const answer = document.getElementById('accountError');
            const button = document.getElementById('passwordChangeBtn');
            t.step('the card unfolded with the answer', [document.getElementById('accountCard').open, shows(answer),
                answer.textContent.trim()], [true, true, 'Nowe hasła się różnią. Wpisz to samo hasło dwa razy.']);
            t.step('under the button', answer.getBoundingClientRect().top > button.getBoundingClientRect().bottom, true);
            const box = answer.getBoundingClientRect();
            t.step('brought onto the screen from the page\'s top (scroll-restore.js)',
                [box.top >= 0 && box.bottom <= document.documentElement.clientHeight, window.scrollY > 0], [true, true]);
            t.step('no anchor in the address', location.hash, '');
        }
    });

    S2P.scenario({
        name: 'account-menu-who',
        title: 'the account menu: "Zalogowano jako" with the address first, and "Twoje konto i hasło" unfolding the card',
        page: 'settings-account',
        viewport: '390,844',
        run: async function (t) {
            document.getElementById('accountMenuBtn').click();
            await t.sleep(200);
            const who = document.getElementById('accountWho');
            t.step('who is logged in, shown', [shows(who), who.textContent.replace(/\s+/g, ' ').trim()],
                [true, 'Zalogowano jako ola.kowalska-dj-na-wesela@example.com']);
            const menu = who.closest('.dropdown-menu');
            t.step('never wider than the screen', menu.getBoundingClientRect().right <= document.documentElement.clientWidth
                && menu.getBoundingClientRect().left >= 0, true);
            const link = document.getElementById('accountMenuLink');
            t.step('the way to the card', link.getAttribute('href'), '/dj/settings?party=HARN1#accountCard');

            location.hash = 'accountCard';   // what the link does on this page (its address is this page's)
            await t.sleep(200);
            t.step('the card unfolded (folds.js)', document.getElementById('accountCard').open, true);
        }
    });

    S2P.scenario({
        name: 'account-phone-320',
        title: 'on the narrowest phone: the folded cards\' names ("Logowanie i hasło", "To urządzenie") break between words, not inside one; the menu shows the whole address',
        page: 'settings-account',
        viewport: '320,640',
        run: async function (t) {
            const name = document.querySelector('#accountCard .s2p-fold-name');
            const lines = function (el, word) {
                const text = el.firstChild;
                const range = document.createRange();
                const at = text.textContent.indexOf(word);
                range.setStart(text, at);
                range.setEnd(text, at + word.length);
                return new Set(Array.from(range.getClientRects()).map(function (r) { return Math.round(r.top); })).size;
            };
            t.step('"Logowanie" on one line', lines(name, 'Logowanie'), 1);
            t.step('"To urządzenie" breaks between its words too', lines(document.querySelector('#deviceCard .s2p-fold-name'), 'urządzenie'), 1);
            const state = document.getElementById('accountState');
            t.step('the address beside it, cut', [shows(state), state.scrollWidth > state.clientWidth], [true, true]);

            document.getElementById('accountMenuBtn').click();
            await t.sleep(200);
            const who = document.getElementById('accountWhoName');
            t.step('the whole address, its domain too (broken onto a second line, not cut)',
                [who.scrollWidth <= who.clientWidth, who.textContent.trim()], [true, 'ola.kowalska-dj-na-wesela@example.com']);
            const menu = who.closest('.dropdown-menu');
            t.step('the menu within the screen', menu.getBoundingClientRect().right <= document.documentElement.clientWidth
                && menu.getBoundingClientRect().left >= 0, true);
            t.step('nothing wider than the screen', document.documentElement.scrollWidth <= document.documentElement.clientWidth, true);
        }
    });

    S2P.scenario({
        name: 'account-google',
        title: 'a Google account: its address, no password form, the way to Google\'s security page in a new tab',
        page: 'settings-account-google',
        run: async function (t) {
            document.querySelector('#accountCard summary').click();
            t.step('the address and the way of logging in', [document.getElementById('accountEmail').textContent.trim(),
                document.getElementById('accountMethod').textContent.trim()], ['ola@gmail.com', 'Konto Google']);
            t.step('no password form', !!document.getElementById('passwordChangeForm'), false);
            const google = document.getElementById('googleSecurityLink');
            t.step('Google\'s page, in a new tab', [shows(google), google.getAttribute('href'), google.getAttribute('target')],
                [true, 'https://myaccount.google.com/security', '_blank']);
            t.step('the card\'s name names no password', document.querySelector('#accountCard .s2p-fold-name').textContent.trim(), 'Logowanie');
            t.step('the menu\'s way to the card names no password', document.getElementById('accountMenuLink').textContent.trim(),
                'Twoje konto');
        }
    });
})();
