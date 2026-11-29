// "Bingo muzyczne" (V88) on the guest's page (index.html, party_ended.html; fragments/guest-bingo.html): the card is fetched again
// when the guest comes back to the page and on "↻ Sprawdź kartę" — no timer: a room of phones asks only when someone looks, and a
// guest checks the card after a song anyway. The card stays unfolded if the guest opened it, and opens by itself once it won. An answer
// that is not the card (the session ended, a Wi-Fi login page) leaves the card as it was. A file of its own for the CSP.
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

    box.addEventListener('click', function (e) {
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
