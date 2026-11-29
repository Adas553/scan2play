// "Bingo muzyczne" (V88) on the guest's page (index.html, party_ended.html; fragments/guest-bingo.html): the card is fetched again
// when the guest comes back to the page and on "↻ Sprawdź kartę" — no timer: a room of phones asks only when someone looks, and a
// guest checks the card after a song anyway. The card stays unfolded if the guest opened it, and opens by itself once it won. An answer
// that is not the card (the session ended, a Wi-Fi login page) leaves the card as it was. "⇄ Wymień" (V90): a tap on a field opens the
// form with that field picked; the form goes in the background and the card comes back in place (without the script: a page load).
// A file of its own for the CSP.
(function () {
    const box = document.getElementById('guestBingo');
    if (!box) return;
    const url = box.dataset.url;
    let lastRefresh = 0;
    let busy = false;

    function replace(html) {
        const template = document.createElement('template');
        template.innerHTML = html.trim();
        const next = template.content.firstElementChild;
        if (!next || next.id !== 'guestBingo') return false;
        box.hidden = next.hidden;
        box.replaceChildren.apply(box, Array.from(next.childNodes));
        return true;
    }

    async function refresh(force) {
        const now = Date.now();
        if (busy || (!force && now - lastRefresh < 5000)) return;
        busy = true;
        lastRefresh = now;
        const fold = box.querySelector('#bingoFold');
        const open = !!(fold && fold.open);
        try {
            const response = await fetch(url + (open ? '?open=true' : ''), { headers: { 'Accept': 'text/html' }, cache: 'no-store' });
            if (response.ok && !response.redirected) replace(await response.text());
        } catch (e) {
            // offline for a moment: the card stays as it was
        } finally {
            busy = false;
        }
    }

    async function swap(form) {
        try {
            const response = await fetch(form.action, {
                method: 'POST', body: new FormData(form), headers: { 'X-Requested-With': 'fetch', 'Accept': 'text/html' }
            });
            if (response.ok && !response.redirected && replace(await response.text())) {
                lastRefresh = Date.now();
                const target = box.querySelector('#bingoNote') || box.querySelector('#bingoFold > summary');
                if (target) target.focus({ preventScroll: true });
                return;
            }
        } catch (e) {
            // offline: the plain form below
        }
        form.submit();
    }

    box.addEventListener('submit', function (e) {
        const form = e.target.closest('#bingoSwapForm');
        if (!form) return;
        e.preventDefault();
        swap(form);
    });

    box.addEventListener('click', function (e) {
        const field = e.target.closest('[data-bingo-position]');
        if (field) {
            const swapBox = box.querySelector('#bingoSwap');
            const position = box.querySelector('#bingoSwapPosition');
            if (swapBox && position) {
                swapBox.open = true;
                position.value = field.dataset.bingoPosition;
                const cell = box.querySelector('#bingoSwapCell');
                if (cell) cell.focus({ preventScroll: true });
                swapBox.scrollIntoView({ block: 'nearest' });
            }
            return;
        }
        if (e.target.closest('[data-bingo-refresh]')) {
            refresh(true).then(function () {
                const button = box.querySelector('[data-bingo-refresh]') || box.querySelector('#bingoFold > summary');
                if (button) button.focus({ preventScroll: true });
            });
        }
    });
    document.addEventListener('visibilitychange', function () {
        if (document.visibilityState === 'visible') refresh(false);
    });
    window.addEventListener('pageshow', function (e) {
        if (e.persisted) refresh(true);
    });
})();
