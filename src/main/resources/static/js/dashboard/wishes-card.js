/**
 * "Dodaj życzenia do kolejki" (V92): the panel's card on the event's evening. "Dodaj do kolejki…" fetches the event's wishes as they
 * stand against the queue at that moment, the DJ ticks up to data-wishes-max of them, "Dodaj zaznaczone" sends them; the list goes, the
 * server's line of what it did is said under the card's name, and the queue is fetched at once. After that nothing is left to press
 * twice: more wishes are added by unfolding the list again.
 *
 * Its own submit listener, on the card: it stops the event's default, so forms.js (which listens on the document) leaves it alone.
 *
 * Dependencies (DOM): [data-wishes-card] with data-wishes-url, [data-wishes-open] with data-text-close, [data-wishes-body],
 * [data-wishes-result] (role="status"); the fragments of fragments/wishes-queue.html: [data-wishes-form] with data-wishes-max, its
 * checkboxes "song" (the ones to tick under [data-wish-free]), [data-wishes-full] with data-text, [data-wishes-add] with data-text
 * ("Dodaj zaznaczone ({0})").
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
    const openText = open.textContent;
    // the party in the address, not a field of the form: the server takes 50 parts of a form, as many as the songs that may be ticked
    const url = card.dataset.wishesUrl + '?partyCode=' + encodeURIComponent(partyCode());
    let waiting = false;   // for the server's answer: one request at a time

    const setOpen = function (isOpen) {
        open.setAttribute('aria-expanded', String(isOpen));
        open.textContent = isOpen ? open.dataset.textClose : openText;
    };

    /** The button's number, and no more boxes to tick once the limit is reached — said, not only locked. */
    const count = function () {
        const form = body.querySelector('[data-wishes-form]');
        const add = form.querySelector('[data-wishes-add]');
        const full = form.querySelector('[data-wishes-full]');
        const free = Array.from(form.querySelectorAll('[data-wish-free] input'));
        const ticked = free.filter(function (box) { return box.checked; }).length;
        const atMost = ticked >= Number(form.dataset.wishesMax);
        free.forEach(function (box) { box.disabled = atMost && !box.checked; });
        const said = atMost && free.length > ticked ? full.dataset.text : '';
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
            setOpen(true);
            count();
            hideRefused('load');
        }).catch(failed).finally(function () { waiting = false; });
    });

    card.addEventListener('change', count);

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
