// The DJ's page of "Bingo muzyczne" (bingo.html, DjBingoController): the list's count and how long the game will run, as the DJ
// types; "+ Wilki" from the library adds an artist the list has not; "🎲 Wylosuj" puts a list drawn from those artists in the field
// (all of them, when the library has no more); an earlier list put in the field at one tap; and the running
// game's fields and winners fetched again every few seconds (a song the program sent, a guest's full card) — put in place only when
// they changed, a failed fetch keeps them; the login ended (a redirect): no more asking. A file of its own for the CSP.
(function () {
    const field = document.getElementById('bingoArtists');
    const count = document.getElementById('bingoArtistsCount');

    function lines() {
        return field.value.split(/[\r\n;]+/).map(function (line) { return line.trim(); }).filter(function (line) { return line; });
    }

    /** The same artist twice counts once, by its letters (the server compares them as the queue does). */
    function same(one, other) {
        return one.toLocaleLowerCase() === other.toLocaleLowerCase();
    }

    function distinct() {
        const kept = [];
        lines().forEach(function (line) {
            if (!kept.some(function (one) { return same(one, line); })) kept.push(line);
        });
        return kept;
    }

    function showCount() {
        if (!field || !count) return;
        const n = distinct().length;
        const min = Number(field.dataset.min);
        const max = Number(field.dataset.max);
        // about how many songs of the list until the first full card (BingoService.songsToFullCard)
        const songs = Math.max(9, Math.round(Math.min(n, max) * 0.71));
        count.textContent = n < min ? field.dataset.textFew.replace('{0}', n).replace('{1}', min)
            : field.dataset.textCount.replace('{0}', Math.min(n, max)).replace('{1}', songs);
        count.classList.toggle('text-warning', n < min || n > max);
        count.classList.toggle('text-secondary', n >= min && n <= max);
    }

    if (field) {
        field.addEventListener('input', showCount);
        showCount();
        document.addEventListener('click', function (e) {
            const add = e.target.closest('[data-bingo-add]');
            if (add) {
                const artist = add.dataset.bingoAdd;
                if (!lines().some(function (line) { return same(line, artist); })) {
                    field.value = (field.value.replace(/\s+$/, '') + (field.value.trim() ? '\n' : '') + artist);
                }
                add.disabled = true;
                showCount();
                return;
            }
            const draw = e.target.closest('[data-bingo-draw]');
            if (draw) {
                // the library's suggested artists shuffled (Fisher–Yates), the first ones the list; each one drawn has its "+" off
                const pool = Array.from(document.querySelectorAll('[data-bingo-add]'));
                for (let i = pool.length - 1; i > 0; i--) {
                    const j = Math.floor(Math.random() * (i + 1));
                    const kept = pool[i];
                    pool[i] = pool[j];
                    pool[j] = kept;
                }
                const drawn = pool.slice(0, Number(draw.dataset.bingoDraw));
                field.value = drawn.map(function (b) { return b.dataset.bingoAdd; }).join('\n');
                pool.forEach(function (b) { b.disabled = drawn.indexOf(b) >= 0; });
                showCount();
                // the button lies below the field: on a phone the list drawn would be off the screen; no focus — no keyboard
                field.scrollIntoView({ block: 'nearest' });
                return;
            }
            const use = e.target.closest('[data-bingo-use]');
            if (use) {
                field.value = use.dataset.bingoUse.split(';').join('\n');
                document.querySelectorAll('[data-bingo-add]').forEach(function (b) { b.disabled = false; });
                showCount();
                field.focus({ preventScroll: true });
            }
        });
    }

    const EVERY_MS = 4000;
    const live = document.querySelector('[data-bingo-live]');
    if (!live) return;
    let last = null;
    let timer = null;

    async function refresh() {
        if (document.visibilityState !== 'visible' || timer === null) return;
        try {
            const response = await fetch(live.dataset.bingoLive, { headers: { 'Accept': 'text/html' }, cache: 'no-store' });
            if (response.redirected) {
                clearInterval(timer);
                timer = null;
                return;
            }
            if (!response.ok) return;
            const html = (await response.text()).trim();
            const template = document.createElement('template');
            template.innerHTML = html;
            if (!template.content.querySelector('#bingoArtistsList')) return;
            if (html === last) return;
            last = html;
            // the focus stays where the DJ was (a button of the same artist or code), not lost to the page's top
            const focused = document.activeElement && live.contains(document.activeElement)
                ? document.activeElement.closest('form') : null;
            const key = focused ? (focused.querySelector('[name="cell"]') || focused.querySelector('[name="code"]')) : null;
            live.replaceChildren(template.content);
            if (key) {
                const again = live.querySelector('input[name="' + key.name + '"][value="' + key.value + '"]');
                const button = again && again.form && again.form.querySelector('button');
                if (button) button.focus({ preventScroll: true });
            }
        } catch (e) {
            // offline for a moment: the fields stay, the next fetch tries again
        }
    }

    timer = setInterval(refresh, EVERY_MS);
    document.addEventListener('visibilitychange', refresh);
})();
