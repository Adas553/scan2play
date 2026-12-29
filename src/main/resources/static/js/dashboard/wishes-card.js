/**
 * "Dodaj życzenia do kolejki" (V92): the panel's card on the event's evening. "Dodaj do kolejki…" fetches the event's wishes as they
 * stand against the queue at that moment, the DJ ticks up to data-wishes-max of them, "Dodaj zaznaczone" sends them; the list goes, the
 * server's line of what it did is said under the card's name, and the queue is fetched at once. After that nothing is left to press
 * twice: more wishes are added by unfolding the list again.
 *
 * Several at once: "Zaznacz wszystkie" (the most wished first, up to the limit), "Odznacz wszystkie", and Shift + click for every song
 * from the one clicked last. A song the hosts do not want, or played already, is ticked only by its own box: the queue is on the guests'
 * phones and the TV.
 *
 * Its own submit listener, on the card: it stops the event's default, so forms.js (which listens on the document) leaves it alone.
 *
 * Dependencies (DOM): [data-wishes-card] with data-wishes-url, [data-wishes-songs] (its number of songs), [data-wishes-open] with
 * data-text-close, [data-wishes-body], [data-wishes-result] (role="status"); the fragments of fragments/wishes-queue.html:
 * [data-wishes-form] with data-wishes-max and data-text-songs, [data-wishes-tick] "all" / "none", its rows .s2p-wishes-row with the
 * checkboxes "song" (the ones to tick under [data-wish-free], with others at once under [data-wish-with-rest]), [data-wishes-full] with
 * data-text and data-text-left-out, [data-wishes-add] with data-text ("Dodaj zaznaczone ({0})").
 */
import { EVENTS, emit } from './events.js';
import { csrfHeaders, hideRefused, partyCode, showRefused } from './common.js';

/** The server's fragment; an error for anything else — a session that ran out answers with a redirect to the login page. */
function fragment(response) {
    if (!response.ok) throw new Error('HTTP ' + response.status);
    return response.text();
}

function initCard(card) {
    const open = card.querySelector('[data-wishes-open]');
    const body = card.querySelector('[data-wishes-body]');
    const result = card.querySelector('[data-wishes-result]');
    const songs = card.querySelector('[data-wishes-songs]');
    const openText = open.textContent;
    // the party in the address, not a field of the form: the server takes 50 parts of a form, as many as the songs that may be ticked
    const url = card.dataset.wishesUrl + '?partyCode=' + encodeURIComponent(partyCode());
    let waiting = false;   // for the server's answer: one request at a time
    let lastBox = null;    // the box clicked last: Shift + click goes from it
    let leftOut = 0;       // the songs "Zaznacz wszystkie" did not tick, said until the next tick

    const setOpen = function (isOpen) {
        open.setAttribute('aria-expanded', String(isOpen));
        open.textContent = isOpen ? open.dataset.textClose : openText;
    };

    const freeBoxes = function () { return Array.from(body.querySelectorAll('[data-wish-free] input')); };
    const isTicked = function (box) { return box.checked; };
    const atMostTicked = function () { return Number(body.querySelector('[data-wishes-form]').dataset.wishesMax); };

    /** Ticks {boxes} in their order, up to the limit; those not to be ticked with others stay as they are. */
    const tick = function (boxes) {
        let room = atMostTicked() - freeBoxes().filter(isTicked).length;
        boxes.forEach(function (box) {
            if (box.checked || room <= 0 || !box.closest('[data-wish-with-rest]')) return;
            box.checked = true;
            room--;
        });
    };

    /** Every box from the one clicked last to {box} made as {box} is now, starting from the one clicked last. */
    const tickAsFarAs = function (box) {
        const boxes = freeBoxes();
        const from = boxes.indexOf(lastBox);   // -1: none yet in this list
        const to = boxes.indexOf(box);
        if (from < 0) return;
        const between = boxes.slice(Math.min(from, to), Math.max(from, to) + 1);
        if (from > to) between.reverse();
        if (box.checked) tick(between);
        else between.forEach(function (b) { b.checked = false; });
    };

    /** The button's number, and no more boxes to tick once the limit is reached — said, not only locked. */
    const count = function () {
        const form = body.querySelector('[data-wishes-form]');
        const add = form.querySelector('[data-wishes-add]');
        const full = form.querySelector('[data-wishes-full]');
        const free = freeBoxes();
        const ticked = free.filter(isTicked).length;
        const atMost = ticked >= atMostTicked();
        free.forEach(function (box) { box.disabled = atMost && !box.checked; });
        const said = atMost && free.length > ticked ? full.dataset.text
            : leftOut > 0 ? full.dataset.textLeftOut.replace('{0}', String(leftOut)) : '';
        if (full.textContent !== said) full.textContent = said;
        add.textContent = add.dataset.text.replace('{0}', String(ticked));
        add.disabled = ticked === 0;
        // only said to wait, not disabled: a disabled button drops the focus to the page, and a second Enter there was "Zagrane"
        add.setAttribute('aria-disabled', String(waiting));
        add.classList.toggle('disabled', waiting);
        add.hidden = free.length === 0;
    };

    const failed = function (err) {
        console.error('[Dashboard] Wishes error:', err);
        showRefused('load');
    };

    open.addEventListener('click', function () {
        if (waiting) return;
        if (open.getAttribute('aria-expanded') === 'true') {
            body.innerHTML = '';
            setOpen(false);
            return;
        }
        // not disabled while it waits: a disabled button loses the keyboard's focus to the page's top
        waiting = true;
        fetch(url, { redirect: 'manual' }).then(fragment).then(function (html) {
            waiting = false;
            result.innerHTML = '';
            body.innerHTML = html;
            // the guests may have written more since the page was opened
            songs.textContent = body.querySelector('[data-wishes-form]').dataset.textSongs;
            setOpen(true);
            leftOut = 0;
            count();
            hideRefused('load');
        }).catch(failed).finally(function () { waiting = false; });
    });

    card.addEventListener('change', function () {
        leftOut = 0;
        count();
    });

    body.addEventListener('click', function (e) {
        const button = e.target.closest('[data-wishes-tick]');
        if (button) {
            const all = button.dataset.wishesTick === 'all';
            if (all) tick(freeBoxes());
            else freeBoxes().forEach(function (box) { box.checked = false; });
            leftOut = all ? freeBoxes().filter(function (box) { return !box.checked; }).length : 0;
            count();
            return;
        }
        const row = e.target.closest('.s2p-wishes-row');
        const box = row && row.querySelector('input');
        if (!box || box.disabled) return;
        if (e.target !== box) {
            if (!e.shiftKey) return;   // the label clicks its box itself, and that click comes here too
            e.preventDefault();        // with Shift not in every browser
            box.checked = !box.checked;
        }
        if (e.shiftKey) {
            tickAsFarAs(box);
            box.focus();
            leftOut = 0;
            count();
        }
        lastBox = box;
    });

    // Shift + click selects the page's text up to the click
    body.addEventListener('mousedown', function (e) {
        if (e.shiftKey && e.target.closest('.s2p-wishes-row')) e.preventDefault();
    });

    // Enter on a box would send the whole form (the browser's own way): the wishes go with their button only
    card.addEventListener('keydown', function (e) {
        if (e.key === 'Enter' && e.target.type === 'checkbox') e.preventDefault();
    });

    card.addEventListener('submit', function (e) {
        e.preventDefault();
        if (waiting) return;
        const data = new FormData(e.target);
        waiting = true;
        count();
        fetch(url, { method: 'POST', headers: csrfHeaders(), body: data, redirect: 'manual' }).then(fragment).then(function (html) {
            const atTheCard = card.contains(document.activeElement);   // else the DJ has gone on, to the search box say
            body.innerHTML = '';
            result.innerHTML = html;
            setOpen(false);
            if (atTheCard) open.focus();
            hideRefused();
            emit(EVENTS.GUEST_QUEUE_CHANGED);
        }).catch(function (err) {
            console.error('[Dashboard] Wishes error:', err);
            showRefused('again');
        }).finally(function () {
            waiting = false;
            if (body.querySelector('[data-wishes-form]')) count();
        });
    });
}

document.querySelectorAll('[data-wishes-card]').forEach(initCard);
