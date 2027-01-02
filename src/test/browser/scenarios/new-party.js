// "Zacznij nową imprezę" (new-party.html, a plain form): with requests waiting the DJ must say what becomes of them — neither answer is
// picked, and the browser sends nothing without one —; the ways to it, in the card "Impreza" and under "Wznów imprezę" of a closed party.
(function () {
    const fits = function () { return document.documentElement.scrollWidth <= document.documentElement.clientWidth; };
    const height = function (el) { return el.getBoundingClientRect().height; };

    const asks = async function (t) {
        const form = document.getElementById('newPartyForm');
        const answers = Array.from(form.querySelectorAll('input[name="queue"]'));
        t.step('two answers, none picked', answers.map(function (a) { return a.value + ':' + a.checked; }), ['KEEP:false', 'TO_HISTORY:false']);
        t.check('each a finger\'s size on a phone', window.innerWidth >= 768
            || answers.every(function (a) { return height(a.parentElement) >= 44; }));
        t.check('the question above the button', answers[1].parentElement.getBoundingClientRect().bottom
            <= document.getElementById('newPartyStart').getBoundingClientRect().top);
        t.check('nothing sideways', fits());
        const sent = [];
        form.addEventListener('submit', function (e) {
            e.preventDefault();
            const data = new FormData(form);
            sent.push([data.get('queue'), data.get('vibe'), data.get('vibeNote')]);
        });
        document.getElementById('newPartyStart').click();
        t.step('without an answer nothing is sent', sent, []);
        form.querySelector('label[for="newPartyKeep"]').click();
        document.getElementById('newPartyStart').click();
        t.step('"Zostaw", tapped by its words, is sent with the vibe as it was', sent, [['KEEP', 'ROCK_AND_METAL', 'wesele 40+']]);
    };

    S2P.scenario({
        name: 'new-party-asks-320',
        title: 'a new party with requests waiting (320 × 640): the DJ says what becomes of them, or nothing is sent',
        page: 'new-party',
        viewport: '320,640',
        run: asks
    });

    S2P.scenario({
        name: 'new-party-asks-390',
        title: 'a new party with requests waiting (390 × 780): the DJ says what becomes of them, or nothing is sent',
        page: 'new-party',
        viewport: '390,780',
        run: asks
    });

    S2P.scenario({
        name: 'new-party-asks-1280',
        title: 'a new party with requests waiting (1280 × 800): the DJ says what becomes of them, or nothing is sent',
        page: 'new-party',
        viewport: '1280,800',
        run: asks
    });

    S2P.scenario({
        name: 'new-party-nothing-waits',
        title: 'a new party with an empty queue: no question, one tap starts it',
        page: 'new-party-empty',
        viewport: '390,780',
        run: async function (t) {
            const form = document.getElementById('newPartyForm');
            t.check('no question', !form.querySelector('[name="queue"]'));
            let sent = 0;
            form.addEventListener('submit', function (e) { e.preventDefault(); sent++; });
            document.getElementById('newPartyStart').click();
            t.step('sent at once', sent, 1);
            const start = document.getElementById('newPartyStart');
            t.check('closed: the one button that starts a party, in its colour', !document.querySelector('form[action="/dj/start-party"]')
                && getComputedStyle(start).backgroundColor !== 'rgba(0, 0, 0, 0)');
            t.check('nothing sideways', fits());
        }
    });

    S2P.scenario({
        name: 'new-party-ways',
        title: 'the ways to a new party: in the card "Impreza", and under "Wznów imprezę" once the party is closed (390 × 780)',
        viewport: '390,780',
        run: async function (t) {
            const shown = function (id) { const el = document.getElementById(id); return !!el && el.getClientRects().length > 0; };
            t.step('folded settings, an open party: neither is in the way', [shown('newPartyLink'), shown('newPartyFromClosed')], [false, false]);
            document.getElementById('settingsToggle').click();
            await t.waitFor(function () { return shown('newPartyLink'); }, 'the card "Impreza" unfolded');
            const link = document.getElementById('newPartyLink');
            t.check('in the card "Impreza", a finger\'s size', !!link.closest('#partyCard') && height(link) >= 44);
            t.check('leads to this party\'s page', /\/dj\/new-party\?party=\w+$/.test(link.getAttribute('href')));
            document.getElementById('party-closed-banner').classList.remove('d-none');   // as showPartyActive does
            t.check('under "Wznów", a finger\'s size', shown('newPartyFromClosed') && height(document.getElementById('newPartyFromClosed')) >= 44);
            t.check('nothing sideways', fits());
        }
    });
})();
