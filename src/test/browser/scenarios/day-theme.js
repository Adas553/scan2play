// The day theme of the DJ's panel (dj-theme.js, dj-day.css): "☀️" in the account bar switches the panel to the cream page, the
// device remembers it (local storage) and the next page load starts in it before the first paint; "🌙" switches back and forgets it.
// The night stays the default.
(function () {
    const KEY = 's2p-dj-theme';
    const root = document.documentElement;
    const shows = function (el) { return !!el && el.checkVisibility(); };
    const colour = function (el, property) { return getComputedStyle(el)[property || 'color']; };
    const day = function () { return root.getAttribute('data-s2p-theme'); };
    /** dj-theme.js once more, as on the next page load (it sets the theme the moment it runs, in <head>). */
    async function loadAgain() {
        const again = document.createElement('script');
        again.src = document.querySelector('script[src*="dj-theme"]').src;
        await new Promise(function (resolve) { again.onload = resolve; document.head.appendChild(again); });
    }

    S2P.scenario({
        name: 'day-theme',
        title: 'the DJ\'s panel: "☀️" switches to the cream day theme, remembered on the device for the next page load; "🌙" back to the night',
        run: async function (t) {
            const toggle = document.getElementById('themeToggle');
            const sun = toggle.querySelector('.s2p-theme-sun');
            const moon = toggle.querySelector('.s2p-theme-moon');
            const settings = document.getElementById('settingsToggle');   // a btn-outline-light: at night its text is light
            const played = document.querySelector('.s2p-btn-played');

            t.step('the night by default: dark page, ☀️ offered, not pressed', [day(), colour(document.body, 'backgroundColor'),
                shows(sun), shows(moon), toggle.getAttribute('aria-pressed'), toggle.getAttribute('aria-label')],
                [null, 'rgb(11, 11, 11)', true, false, 'false', 'Motyw dzienny']);

            toggle.click();
            await t.sleep(300);   // Bootstrap's buttons fade their colours (0.15 s)
            t.step('"☀️": the cream page, 🌙 offered, pressed, remembered', [day(), colour(document.body, 'backgroundColor'),
                shows(sun), shows(moon), toggle.getAttribute('aria-pressed'), localStorage.getItem(KEY)],
                ['day', 'rgb(245, 239, 227)', false, true, 'true', 'day']);
            t.step('the text dark, the light outline button dark on the cream (Bootstrap\'s own light colours moved onto the tokens)',
                [colour(document.body), colour(settings), colour(document.querySelector('.text-light'))],
                ['rgb(43, 38, 32)', 'rgb(43, 38, 32)', 'rgb(43, 38, 32)']);
            t.step('"▶ Zagrane" filled with the day\'s cyan, its ink dark', [colour(played, 'backgroundColor'), colour(played)],
                ['rgb(31, 181, 209)', 'rgb(6, 44, 51)']);
            t.step('the lit tab\'s words in the deep teal (cyan as text)', colour(document.querySelector('.dj-tabbar .nav-link.active')),
                'rgb(6, 106, 125)');

            root.removeAttribute('data-s2p-theme');   // a new page starts without it …
            await loadAgain();
            t.step('the next page load starts in the day theme (the script in <head>)', day(), 'day');

            toggle.click();
            await t.sleep(300);
            t.step('"🌙": the night again, ☀️ offered, forgotten', [day(), colour(document.body, 'backgroundColor'), shows(sun),
                toggle.getAttribute('aria-pressed'), localStorage.getItem(KEY)], [null, 'rgb(11, 11, 11)', true, 'false', null]);
            await loadAgain();
            t.step('… and the next page load stays at night', day(), null);
        }
    });

    S2P.scenario({
        name: 'day-theme-phone',
        title: 'the switch on the narrowest phone: on the logo\'s row with "Zakończ" and "Konto", a finger\'s size, no sideways scroll',
        viewport: '320,640',
        run: async function (t) {
            const toggle = document.getElementById('themeToggle');
            const row = toggle.parentElement.getBoundingClientRect();
            const box = toggle.getBoundingClientRect();
            const end = document.querySelector('#end-party-form button').getBoundingClientRect();
            const account = document.getElementById('accountMenuBtn').getBoundingClientRect();
            t.step('one row: the switch between "Zakończ" and "Konto", inside the screen', [box.top >= row.top && box.bottom <= row.bottom,
                end.right <= box.left, box.right <= account.left, account.right <= document.documentElement.clientWidth], [true, true, true, true]);
            t.step('as tall as "Konto" beside it, a finger\'s size', [Math.round(box.height) === Math.round(account.height), box.height >= 44,
                box.width >= 44], [true, true, true]);
            toggle.click();
            t.step('switched: no sideways scroll', document.documentElement.scrollWidth <= document.documentElement.clientWidth, true);
            toggle.click();
        }
    });
})();
