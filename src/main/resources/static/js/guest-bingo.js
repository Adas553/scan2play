// "Bingo muzyczne" (V88) on the guest's page (index.html, party_ended.html; fragments/guest-bingo.html): the card is fetched again
// when the guest comes back to the page and on "↻ Sprawdź kartę" — no timer: a room of phones asks only when someone looks, and a
// guest checks the card after a song anyway. The card stays unfolded if the guest opened it, and opens by itself once it won. An answer
// that is not the card (the session ended, a Wi-Fi login page) leaves the card as it was. "⇄ Wymień" (V90): a tap on a field opens the
// form with that field picked (outlined on the card); the form goes in the background, once — its button off until the answer — and
// the card comes back in place — the card is not fetched again meanwhile, and one fetched before it never covers its answer; an expired
// form reloads the page (the card is drawn from the session: a new one has another card, so the swap is not sent again), a failure says so under the form (without the script: a page load).
// A file of its own for the CSP.
(function () {
    const box = document.getElementById('guestBingo');
    if (!box) return;
    const url = box.dataset.url;
    let lastRefresh = 0;
    let busy = false;
    // "⇄ Wymień" on its way: the card is not fetched meanwhile, and a card fetched before it is not put back over its answer
    let sending = false;
    let swaps = 0;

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
        if (busy || sending || (!force && now - lastRefresh < 5000)) return;
        busy = true;
        lastRefresh = now;
        const swapsBefore = swaps;
        const fold = box.querySelector('#bingoFold');
        const open = !!(fold && fold.open);
        const swapping = swapState();
        try {
            const response = await fetch(url + (open ? '?open=true' : ''), { headers: { 'Accept': 'text/html' }, cache: 'no-store' });
            if (!response.ok || response.redirected) return;
            const html = await response.text();
            if (swaps === swapsBefore && replace(html)) restoreSwap(swapping);
        } catch (e) {
            // offline for a moment: the card stays as it was
        } finally {
            busy = false;
        }
    }

    // "⇄ Wymień" open while the card is fetched again (back on the page, "↻"): it stays open, with the field and the artist picked —
    // the server's card comes back with the form folded. A field ticked meanwhile, or an artist no longer offered: the form stays
    // folded, rather than open with another field or artist the guest did not pick.
    function swapState() {
        const swapBox = box.querySelector('#bingoSwap');
        if (!swapBox || !swapBox.open) return null;
        const focused = document.activeElement && box.contains(document.activeElement) ? document.activeElement.id : null;
        return {
            position: box.querySelector('#bingoSwapPosition').value, cell: box.querySelector('#bingoSwapCell').value, focused: focused
        };
    }

    function restoreSwap(state) {
        const swapBox = box.querySelector('#bingoSwap');
        if (!state || !swapBox) return;
        const offered = function (id, value) {
            const select = box.querySelector('#' + id);
            return !!select && Array.from(select.options).some(function (o) { return o.value === value && !o.disabled; });
        };
        if (!offered('bingoSwapPosition', state.position) || !offered('bingoSwapCell', state.cell)) return;
        box.querySelector('#bingoSwapPosition').value = state.position;
        box.querySelector('#bingoSwapCell').value = state.cell;
        swapBox.open = true;
        pick(state.position);
        const focused = state.focused && box.querySelector('#' + state.focused);
        if (focused) focused.focus({ preventScroll: true });
    }

    function showFailed(form) {
        let note = form.querySelector('#bingoSwapFailed');
        if (!note) {
            note = document.createElement('p');
            note.id = 'bingoSwapFailed';
            note.className = 'small text-warning mb-0';
            note.setAttribute('role', 'status');
            form.append(note);
        }
        note.textContent = form.dataset.textFailed || '';
    }

    function pick(position) {
        box.querySelectorAll('.s2p-bingo-cell-picked').forEach(function (cell) { cell.classList.remove('s2p-bingo-cell-picked'); });
        const field = box.querySelector('[data-bingo-position="' + position + '"]');
        if (field) field.classList.add('s2p-bingo-cell-picked');
    }

    async function swap(form) {
        const button = form.querySelector('button[type="submit"]');
        if (button.disabled) return;
        button.disabled = true;
        sending = true;
        swaps++;
        try {
            const response = await fetch(form.action, {
                method: 'POST', body: new FormData(form), headers: { 'X-Requested-With': 'fetch', 'Accept': 'text/html' }
            });
            if (response.redirected) {
                window.location.reload();   // the form had expired: the page again, a new session and token
                return;
            }
            if (response.ok && replace(await response.text())) {
                lastRefresh = Date.now();
                const target = box.querySelector('#bingoNote') || box.querySelector('#bingoFold > summary');
                if (target) target.focus({ preventScroll: true });
                return;
            }
        } catch (e) {
            // offline for a moment: nothing was swapped, the button can be tapped again
        } finally {
            sending = false;
        }
        button.disabled = false;
        showFailed(form);
    }

    box.addEventListener('submit', function (e) {
        const form = e.target.closest('#bingoSwapForm');
        if (!form) return;
        e.preventDefault();
        swap(form);
    });

    box.addEventListener('change', function (e) {
        if (e.target.id === 'bingoSwapPosition') pick(e.target.value);
    });

    box.addEventListener('toggle', function (e) {
        if (e.target.id !== 'bingoSwap') return;
        const position = box.querySelector('#bingoSwapPosition');
        if (e.target.open && position) pick(position.value); else pick(-1);
    }, true);

    box.addEventListener('click', function (e) {
        const field = e.target.closest('[data-bingo-position]');
        if (field) {
            const swapBox = box.querySelector('#bingoSwap');
            const position = box.querySelector('#bingoSwapPosition');
            if (swapBox && position) {
                swapBox.open = true;
                position.value = field.dataset.bingoPosition;
                pick(position.value);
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
