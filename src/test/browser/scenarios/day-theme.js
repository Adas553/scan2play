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

// The day theme read the way a DJ in the sun reads it: every text at WCAG AA on what is really under it (the backgrounds of its
// ancestors laid on each other, their alpha too), every field's edge at 3 : 1 (WCAG 1.4.11), the focus ring seen, the picked button
// of a pair picked-looking. A dark class of Bootstrap the theme forgot, a token that misses AA, or a field gone pale fails here; the
// contrast test of the tokens (DjDayThemeCssTest) cannot see what the templates and app.css's rules make of them.
(function () {
    const root = document.documentElement;
    const parse = function (colour) {
        const m = colour && colour.match(/rgba?\(([^)]+)\)/);
        if (!m) return null;
        const p = m[1].split(/[ ,/]+/).filter(Boolean).map(Number);
        return [p[0], p[1], p[2], p.length > 3 ? p[3] : 1];
    };
    const channel = function (v) { v /= 255; return v <= 0.03928 ? v / 12.92 : Math.pow((v + 0.055) / 1.055, 2.4); };
    const luminance = function (c) { return 0.2126 * channel(c[0]) + 0.7152 * channel(c[1]) + 0.0722 * channel(c[2]); };
    const ratio = function (a, b) {
        const x = luminance(a), y = luminance(b);
        return Math.round((Math.max(x, y) + 0.05) / (Math.min(x, y) + 0.05) * 100) / 100;
    };
    const over = function (top, under) {
        const a = top[3];
        return [top[0] * a + under[0] * (1 - a), top[1] * a + under[1] * (1 - a), top[2] * a + under[2] * (1 - a), 1];
    };
    /** What is under an element: its ancestors' background colours laid on each other, from the page up. */
    const backgroundOf = function (el) {
        const stack = [];
        for (let n = el; n && n.nodeType === 1; n = n.parentElement) {
            const c = parse(getComputedStyle(n).backgroundColor);
            if (c && c[3] > 0) { stack.push(c); if (c[3] >= 1) break; }
        }
        let bg = [255, 255, 255, 1];
        for (let i = stack.length - 1; i >= 0; i--) bg = over(stack[i], bg);
        return bg;
    };
    const shown = function (el) {
        const s = getComputedStyle(el), box = el.getBoundingClientRect();
        return box.width > 0 && box.height > 0 && s.visibility !== 'hidden' && s.display !== 'none'
            && !el.closest('[hidden], .visually-hidden, progress, select, :disabled, [aria-disabled="true"]')
            // a disabled control's label is dimmed by Bootstrap — WCAG 1.4.3 asks no contrast of an inactive control
            && !(el.control && el.control.disabled);
    };
    const name = function (el) {
        return el.id ? '#' + el.id : el.tagName.toLowerCase() + '.' + Array.from(el.classList).slice(0, 3).join('.');
    };

    async function day(t) {
        const toggle = document.getElementById('themeToggle');
        if (toggle) {
            if (root.getAttribute('data-s2p-theme') !== 'day') toggle.click();
        } else {
            await chosenOnThisDevice(t);   // a page on the way in has no switch: it follows what the panel chose
        }
        await new Promise(function (resolve) { setTimeout(resolve, 400); });   // Bootstrap's buttons fade their colours (0.15 s)
    }

    /** The day chosen on this device (the panel's "☀️"), and dj-theme.js once more, as on the next page load. A page without
     *  the script says so as a failed step (not a TypeError of the scenario). */
    async function chosenOnThisDevice(t) {
        localStorage.setItem('s2p-dj-theme', 'day');
        const script = document.querySelector('script[src*="dj-theme"]');
        t.check('the page loads dj-theme.js (components :: dj-theme)', !!script);
        if (!script) return;
        const again = document.createElement('script');
        again.src = script.src;
        await new Promise(function (resolve) { again.onload = resolve; document.head.appendChild(again); });
    }

    /** The texts under AA: "name "text" ratio". */
    function lowTexts() {
        const low = [];
        for (const el of document.body.querySelectorAll('*')) {
            if (!shown(el)) continue;
            const own = Array.from(el.childNodes).filter(function (n) { return n.nodeType === 3; })
                .map(function (n) { return n.textContent; }).join('').trim();
            if (!own || /^[\p{Extended_Pictographic}\s‍️·•|]+$/u.test(own)) continue;
            const s = getComputedStyle(el);
            let opacity = 1;
            for (let n = el; n && n.nodeType === 1; n = n.parentElement) opacity *= parseFloat(getComputedStyle(n).opacity);
            const bg = backgroundOf(el), fg = parse(s.color);
            const r = ratio(over([fg[0], fg[1], fg[2], fg[3] * opacity], bg), bg);
            const large = parseFloat(s.fontSize) >= 24 || (parseInt(s.fontWeight, 10) >= 700 && parseFloat(s.fontSize) >= 18.66);
            if (r < (large ? 3 : 4.5)) low.push(name(el) + ' "' + own.slice(0, 24) + '" ' + r);
        }
        return low;
    }

    /** The fields whose edge is under 3 : 1 against what is around them. */
    function paleFields() {
        const pale = [];
        document.querySelectorAll('input:not([type=hidden]):not([type=checkbox]):not([type=radio]):not(.s2p-file-input), select, textarea')
            .forEach(function (el) {
                const s = getComputedStyle(el), box = el.getBoundingClientRect();
                if (box.width === 0 || s.display === 'none' || s.visibility === 'hidden' || el.closest('[hidden]')) return;
                const around = backgroundOf(el.parentElement), edge = parse(s.borderTopColor);
                const r = ratio(over(edge, around), around);
                if (r < 3) pale.push(name(el) + ' ' + r);
            });
        return pale;
    }

    /** Every text at AA, every field's edge at 3 : 1, the folded cards unfolded (run.py reads each scenario's name and viewport
     *  from its own lines, so each page is written out). */
    async function reads(t) {
        document.querySelectorAll('details').forEach(function (d) { d.open = true; });
        await day(t);
        t.step('the day theme', root.getAttribute('data-s2p-theme'), 'day');
        t.step('no text under AA', lowTexts(), []);
        t.step('no field with an edge under 3 : 1', paleFields(), []);
    }
    const READS = 'by day every text at WCAG AA on what is under it, every field\'s edge at 3 : 1: ';
    S2P.scenario({ name: 'day-theme-reads-dashboard', page: 'dashboard', title: READS + 'dashboard', run: reads });
    S2P.scenario({ name: 'day-theme-reads-dashboard-plan', page: 'dashboard-plan', title: READS + 'dashboard-plan', run: reads });
    S2P.scenario({ name: 'day-theme-reads-dashboard-wishes', page: 'dashboard-wishes', title: READS + 'dashboard-wishes', run: reads });
    S2P.scenario({ name: 'day-theme-reads-dashboard-wishes-list', page: 'dashboard-wishes', title: READS + 'the wishes unfolded, 50 ticked',
        run: async function (t) {
            document.querySelector('[data-wishes-open]').click();
            await t.waitFor(function () { return !!document.querySelector('[data-wishes-add]'); }, 'the wishes', 3000);
            document.querySelectorAll('[data-wish-free] input').forEach(function (box) { if (!box.disabled && !box.checked) box.click(); });
            await reads(t);
        }
    });
    S2P.scenario({ name: 'day-theme-reads-dashboard-library', page: 'dashboard-library', title: READS + 'dashboard-library', run: reads });
    S2P.scenario({ name: 'day-theme-reads-settings', page: 'settings', title: READS + 'settings', run: reads });
    S2P.scenario({ name: 'day-theme-reads-settings-account', page: 'settings-account', title: READS + 'settings-account', run: reads });
    S2P.scenario({ name: 'day-theme-reads-history-page', page: 'history-page', title: READS + 'history-page', run: reads });
    S2P.scenario({ name: 'day-theme-reads-dashboard-other-version', page: 'dashboard-other-version', title: READS + 'the other versions asked for', run: reads });
    S2P.scenario({
        name: 'day-theme-reads-queue-clearing', page: 'dashboard-other-version', title: READS + 'the requests that go tonight, in yellow',
        setup: { updatesStatus: 204 },
        run: async function (t) {
            t.check('the yellow line is there', document.getElementById('queueClearing').classList.contains('alert-warning'));
            await reads(t);
        }
    });
    S2P.scenario({
        name: 'day-theme-reads-queue-cleared', page: 'dashboard-morning', title: READS + 'what the night took, and the two buttons',
        setup: { updatesStatus: 204 },
        run: async function (t) {
            t.check('the line is there', document.getElementById('queueCleared').getClientRects().length > 0);
            await reads(t);
        }
    });
    S2P.scenario({ name: 'day-theme-reads-staff', page: 'staff', title: READS + 'staff', run: reads });
    S2P.scenario({ name: 'day-theme-reads-bingo', page: 'bingo', title: READS + 'bingo', run: reads });
    S2P.scenario({ name: 'day-theme-reads-polls', page: 'polls', title: READS + 'polls', run: reads });
    S2P.scenario({ name: 'day-theme-reads-wishes', page: 'wishes', title: READS + 'wishes', run: reads });
    S2P.scenario({ name: 'day-theme-reads-wishes-event', page: 'wishes-vote', title: READS + 'wishes-vote', run: reads });
    S2P.scenario({ name: 'day-theme-reads-wishes-settings', page: 'wishes-settings', title: READS + 'wishes-settings', run: reads });
    S2P.scenario({ name: 'day-theme-reads-event-plan', page: 'event-plan', title: READS + 'event-plan', run: reads });
    // the way in (login, the account's pages, no-panel): no switch, the device's choice
    S2P.scenario({ name: 'day-theme-reads-login', page: 'login', title: READS + 'login', run: reads });
    S2P.scenario({ name: 'day-theme-reads-register', page: 'register', title: READS + 'register', run: reads });
    S2P.scenario({ name: 'day-theme-reads-password-forgot', page: 'password-forgot', title: READS + 'password-forgot', run: reads });
    S2P.scenario({ name: 'day-theme-reads-password-reset', page: 'password-reset', title: READS + 'password-reset', run: reads });
    S2P.scenario({ name: 'day-theme-reads-account-confirm', page: 'account-confirm', title: READS + 'account-confirm', run: reads });
    S2P.scenario({ name: 'day-theme-reads-account-sent', page: 'account-sent', title: READS + 'account-sent', run: reads });
    S2P.scenario({ name: 'day-theme-reads-no-panel', page: 'no-panel', title: READS + 'no-panel', run: reads });
    S2P.scenario({ name: 'day-theme-reads-join-confirm', page: 'join-confirm', title: READS + 'the staff\'s invitation', run: reads });
    // "Jak to działa" and the pricing: the panel's help and account menus open them
    S2P.scenario({ name: 'day-theme-reads-guide-pl', page: 'guide-pl', title: READS + 'guide-pl', run: reads });
    S2P.scenario({ name: 'day-theme-reads-guide-en', page: 'guide-en', title: READS + 'guide-en', run: reads });
    S2P.scenario({ name: 'day-theme-reads-pro-pl', page: 'pro-pl', title: READS + 'pro-pl', run: reads });
    S2P.scenario({ name: 'day-theme-reads-pro-free-pl', page: 'pro-free-pl', title: READS + 'pro-free-pl', run: reads });
    S2P.scenario({ name: 'day-theme-reads-pro-en', page: 'pro-en', title: READS + 'pro-en', run: reads });
    S2P.scenario({ name: 'day-theme-reads-pro-free-en', page: 'pro-free-en', title: READS + 'pro-free-en', run: reads });
    // the privacy policy and the terms: the panel's footer and news, and the pricing's "Regulamin, pkt 5", lead there
    S2P.scenario({ name: 'day-theme-reads-privacy-pl', page: 'privacy-pl', title: READS + 'privacy-pl', run: reads });
    S2P.scenario({ name: 'day-theme-reads-privacy-en', page: 'privacy-en', title: READS + 'privacy-en', run: reads });
    S2P.scenario({ name: 'day-theme-reads-terms-pl', page: 'terms-pl', title: READS + 'terms-pl', run: reads });
    S2P.scenario({ name: 'day-theme-reads-terms-en', page: 'terms-en', title: READS + 'terms-en', run: reads });
    S2P.scenario({ name: 'day-theme-reads-dashboard-cards', page: 'dashboard-cards', viewport: '390,844', title: READS + 'the queue\'s cards on a phone', run: reads });

    /** The night, as a device that never chose sees the site's pages the panel opens (a visitor, a search engine): every text at
     *  AA too — the audit measures contrasts by day only. */
    async function readsAtNight(t) {
        document.querySelectorAll('details').forEach(function (d) { d.open = true; });
        t.step('the night', root.getAttribute('data-s2p-theme'), null);
        t.step('no text under AA', lowTexts(), []);
    }
    const READS_AT_NIGHT = 'at night (a device that never chose) every text at WCAG AA on what is under it: ';
    S2P.scenario({ name: 'night-reads-guide-pl', page: 'guide-pl', title: READS_AT_NIGHT + 'guide-pl', run: readsAtNight });
    S2P.scenario({ name: 'night-reads-guide-en', page: 'guide-en', title: READS_AT_NIGHT + 'guide-en', run: readsAtNight });
    S2P.scenario({ name: 'night-reads-pro-pl', page: 'pro-pl', title: READS_AT_NIGHT + 'pro-pl', run: readsAtNight });
    S2P.scenario({ name: 'night-reads-pro-free-pl', page: 'pro-free-pl', title: READS_AT_NIGHT + 'pro-free-pl', run: readsAtNight });
    S2P.scenario({ name: 'night-reads-privacy-pl', page: 'privacy-pl', title: READS_AT_NIGHT + 'privacy-pl', run: readsAtNight });
    S2P.scenario({ name: 'night-reads-privacy-en', page: 'privacy-en', title: READS_AT_NIGHT + 'privacy-en', run: readsAtNight });
    S2P.scenario({ name: 'night-reads-terms-pl', page: 'terms-pl', title: READS_AT_NIGHT + 'terms-pl', run: readsAtNight });

    S2P.scenario({
        name: 'day-theme-pro-card-stands-apart',
        page: 'pro-pl',
        title: 'by day the Pro plan\'s card is marked by its edge as at night — not the night\'s cyan veil, 1.5 : 1 on the cream',
        run: async function (t) {
            const card = document.querySelector('.s2p-plan-pro');
            const edge = function () {
                const around = backgroundOf(card.parentElement);
                return ratio(over(parse(getComputedStyle(card).borderTopColor), around), around);
            };
            t.check('at night its edge at 2 : 1 or more (' + edge() + ')', edge() >= 2);
            await day(t);
            t.step('the day theme', root.getAttribute('data-s2p-theme'), 'day');
            t.check('by day its edge at 2 : 1 or more (' + edge() + ')', edge() >= 2);
        }
    });

    S2P.scenario({
        name: 'day-theme-switch-height',
        page: 'settings',
        title: 'on a computer the switch is as tall as "Konto" beside it on every DJ page, not only the panel (dj-day.css after app.css)',
        run: async function (t) {
            const toggle = document.getElementById('themeToggle').getBoundingClientRect();
            const account = document.getElementById('accountMenuBtn').getBoundingClientRect();
            t.step('as tall as "Konto", at its height', [Math.round(toggle.height), Math.round(toggle.top)],
                [Math.round(account.height), Math.round(account.top)]);
        }
    });

    /** The selects whose arrow is under 3 : 1 on the field: its colour is in Bootstrap's picture, no colour of the page reaches it. */
    function paleArrows() {
        const pale = [];
        document.querySelectorAll('select.form-select').forEach(function (select) {
            const stroke = getComputedStyle(select).backgroundImage.match(/stroke='%23([0-9a-f]{6})'/i);
            const colour = stroke && [0, 2, 4].map(function (i) { return parseInt(stroke[1].slice(i, i + 2), 16); });
            const r = colour ? ratio(colour, backgroundOf(select)) : 0;
            if (r < 3) pale.push(name(select) + ' ' + r);
        });
        return pale;
    }
    /** At night, and on the DJ's pages by day too (a guest's page has no day theme). */
    async function arrowsSeen(t) {
        t.check('a select on the page', !!document.querySelector('select.form-select'));
        t.step('at night no arrow under 3 : 1', paleArrows(), []);
        if (document.body.classList.contains('page-dj')) {
            await day(t);
            t.step('by day neither', paleArrows(), []);
        }
    }
    const ARROWS = 'a select\'s arrow at 3 : 1 on its field, at night and by day: ';
    S2P.scenario({ name: 'select-arrows-wishes', page: 'wishes-new', title: ARROWS + 'wishes-new', run: arrowsSeen });
    S2P.scenario({ name: 'select-arrows-settings', page: 'settings-library', title: ARROWS + 'settings-library', run: arrowsSeen });
    S2P.scenario({ name: 'select-arrows-dashboard', page: 'dashboard', title: ARROWS + 'dashboard', run: arrowsSeen });
    S2P.scenario({ name: 'select-arrows-polls', page: 'polls-edit', title: ARROWS + 'polls-edit', run: arrowsSeen });
    S2P.scenario({ name: 'select-arrows-plan', page: 'event-plan-empty', title: ARROWS + 'event-plan-empty', run: arrowsSeen });
    S2P.scenario({ name: 'select-arrows-guest-bingo', page: 'guest-bingo', title: ARROWS + 'guest-bingo', run: arrowsSeen });

    S2P.scenario({
        name: 'checkbox-focus-ring',
        page: 'dashboard-wishes',
        title: 'the keyboard on a box to tick (the wishes): the focus ring of the buttons and fields, at 3 : 1, at night and by day',
        run: async function (t) {
            document.querySelector('[data-wishes-open]').click();
            await t.waitFor(function () { return !!document.querySelector('[data-wishes-add]'); }, 'the wishes', 3000);
            const ring = function (box) {
                box.focus();
                const s = getComputedStyle(box);
                return s.outlineStyle !== 'none' && parseFloat(s.outlineWidth) >= 2 ? ratio(parse(s.outlineColor), backgroundOf(box.parentElement)) : 0;
            };
            const boxes = Array.from(document.querySelectorAll('[data-wish-free] input'));
            const ticked = boxes.find(function (b) { return b.checked; });
            const empty = boxes.find(function (b) { return !b.checked && !b.disabled; });
            for (const theme of ['night', 'day']) {
                if (theme === 'day') await day(t);
                const rings = [ring(ticked), ring(empty)];
                t.check(theme + ': the ring of a ticked and of an empty box ' + rings.join(' and '), rings.every(function (r) { return r >= 3; }));
            }
        }
    });

    S2P.scenario({
        name: 'day-theme-states',
        page: 'dashboard-plan',
        title: 'by day: a ticked moment\'s ✓, the feedback\'s toast, the keyboard\'s focus rings read on the cream',
        run: async function (t) {
            await day();
            const tick = document.querySelector('[data-plan-tick]');
            document.getElementById('planAll').open = true;
            tick.hidden = false;
            tick.setAttribute('aria-pressed', 'true');
            const tickStyle = getComputedStyle(tick);
            t.check('a ticked moment\'s ✓ at AA on its fill: ' + ratio(parse(tickStyle.color), parse(tickStyle.backgroundColor)),
                ratio(parse(tickStyle.color), parse(tickStyle.backgroundColor)) >= 4.5);

            // the feedback's toast as the template has it (dj-nav.js keeps its kind of class: text-bg-success / -danger)
            const toast = document.getElementById('feedbackToast');
            toast.classList.add('show');
            document.getElementById('feedbackToastBody').textContent = 'Dziękujemy!';
            const toastText = ratio(parse(getComputedStyle(document.getElementById('feedbackToastBody')).color), backgroundOf(toast));
            t.check('the toast\'s words at AA on its green: ' + toastText, toastText >= 4.5);
            t.step('its ✕ white on the green, as at night', getComputedStyle(toast.querySelector('.btn-close')).filter !== 'none', true);
            toast.classList.remove('show');

            for (const el of [document.querySelector('.s2p-account-bar .s2p-home-logo'), document.getElementById('accountMenuBtn'),
                // a field the DJ can reach: the panel's settings are folded, and a hidden field takes no focus
                [...document.querySelectorAll('input.form-control:not([type=hidden])')].find(i => i.getClientRects().length)]) {
                el.focus();
                t.step('the keyboard is on ' + name(el), document.activeElement === el, true);
                const s = getComputedStyle(el);
                const ring = s.outlineStyle !== 'none' && parseFloat(s.outlineWidth) >= 2
                    ? ratio(parse(s.outlineColor), backgroundOf(el.parentElement)) : 0;
                t.check('the focus ring of ' + name(el) + ' at 3 : 1: ' + ring, ring >= 3);
                el.blur();
            }
        }
    });

    S2P.scenario({
        name: 'day-theme-picked-button',
        page: 'polls',
        title: 'by day the picked one of "Na TV" (Bootstrap\'s light button) stands out from the card more than the outlined one beside it',
        run: async function (t) {
            await day();
            const picked = document.querySelector('.s2p-poll-tv-toggle[aria-pressed="true"]');
            const other = document.querySelector('.s2p-poll-tv-toggle[aria-pressed="false"]');
            const card = backgroundOf(picked.parentElement);
            const fill = ratio(backgroundOf(picked), card);
            t.check('the picked one\'s fill at 3 : 1 on the card: ' + fill, fill >= 3);
            t.check('the other one not filled', backgroundOf(other).join() === card.join());
        }
    });
    S2P.scenario({
        name: 'day-theme-way-in',
        page: 'login',
        viewport: '390,844',
        title: 'the login page follows the day the DJ chose on this device (the cream before the first paint, no switch of its own); a device that never chose sees it at night, as the rest of the site',
        run: async function (t) {
            t.step('a device that never chose: the night', [localStorage.getItem('s2p-dj-theme'), root.getAttribute('data-s2p-theme')],
                [null, null]);
            t.step('no switch on the page', document.getElementById('themeToggle'), null);
            const script = document.querySelector('head > script[src*="dj-theme"]');
            const sheet = document.querySelector('head > link[href*="dj-day.css"]');
            const app = document.querySelector('head > link[href*="app.css"]');
            t.check('dj-theme.js in <head>, without defer: it runs before the first paint', !!script && !script.defer && !script.async);
            t.check('dj-day.css after app.css', !!sheet && !!app
                && (app.compareDocumentPosition(sheet) & Node.DOCUMENT_POSITION_FOLLOWING) !== 0);
            const night = getComputedStyle(document.body).backgroundColor;

            await chosenOnThisDevice(t);
            t.step('the day chosen in the panel: the login is cream', root.getAttribute('data-s2p-theme'), 'day');
            t.check('its page is no longer the night\'s', getComputedStyle(document.body).backgroundColor !== night);
            // the card lighter than the page, as on the panel (app.css raises it on --s2p-bg-elevated: by day darker than the page)
            const card = backgroundOf(document.querySelector('.card')), page = backgroundOf(document.body);
            t.check('the card lighter than the page: ' + card.slice(0, 3) + ' on ' + page.slice(0, 3),
                card[0] + card[1] + card[2] > page[0] + page[1] + page[2]);
            localStorage.removeItem('s2p-dj-theme');
        }
    });
})();
