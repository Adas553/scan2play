/**
 * The guests' songs of this evening's event (V92) on the panel's card: "Piosenki gości (38)" fetches them as they stand against the queue
 * at that moment, the DJ ticks up to data-wishes-max of them, "Dodaj do kolejki" sends them; the list goes, the server's line of what it
 * did is said under the card's buttons, and the queue is fetched at once. After that nothing is left to press twice: more songs are added
 * by unfolding the list again. The number on the button is how many may still be added.
 *
 * Several at once: "Zaznacz wszystkie" (the most wished first, up to the limit), "Odznacz wszystkie", and Shift + click for every song
 * from the one clicked last, in a row up to the limit. A song the hosts do not want, or played already, is ticked only by its own box:
 * the queue is on the guests' phones and the TV. What each of them did is said under the list, and read out. While the wishes are on
 * their way the ticks stay as they were sent.
 *
 * Its own submit listener, on the card: it stops the event's default, so forms.js (which listens on the document) leaves it alone.
 *
 * Dependencies (DOM): [data-wishes-card] with data-wishes-url, [data-wishes-open] with data-text ("Piosenki gości ({0})"),
 * [data-wishes-body], [data-wishes-result] (role="status"); the fragments of fragments/wishes-queue.html: [data-wishes-done] with
 * data-wishes-left, [data-wishes-form] with data-wishes-max, [data-wishes-tick] "all" / "none", its rows .s2p-wishes-row with the
 * checkboxes "song" (the ones to tick under [data-wish-free], with others at once under [data-wish-with-rest]), [data-wishes-full] with
 * data-text, data-text-ticked, data-text-left-out and data-text-own, [data-wishes-add] with data-text ("Dodaj do kolejki ({0})").
 */
import { EVENTS, emit } from './events.js';
import { csrfHeaders, hideRefused, partyCode, showRefused } from './common.js';

/** The server's fragment; an error for anything else — a session that ran out answers with a redirect to the login page. */
function fragment(response) {
    if (!response.ok) throw new Error('HTTP ' + response.status);
    return response.text();
}

function isTicked(box) {
    return box.checked;
}

/** Whether {box} may be ticked with others at once: not a song the hosts do not want, or played already. */
function goesWithOthers(box) {
    return !!box.closest('[data-wish-with-rest]');
}

/** Ticks {boxes} in their order while there is {room}; of those not to be ticked with others only {own}, the one the DJ clicked. */
function tick(boxes, room, own) {
    boxes.forEach(function (box) {
        if (box.checked || room <= 0 || (box !== own && !goesWithOthers(box))) return;
        box.checked = true;
        room--;
    });
}

/** The {boxes} from {first} to {last}, both of them too, in that order. */
function between(boxes, first, last) {
    const from = boxes.indexOf(first);
    const to = boxes.indexOf(last);
    const part = boxes.slice(Math.min(from, to), Math.max(from, to) + 1);
    return from > to ? part.reverse() : part;
}

/** The ticks of one fetched list; gone with it. The answer: a function told when the wishes set off (true) and when they did not go. */
function initPick(form) {
    const add = form.querySelector('[data-wishes-add]');
    const status = form.querySelector('[data-wishes-full]');
    const atMostTicked = Number(form.dataset.wishesMax);
    let sending = false;
    let lastBox = null;    // the box clicked last: Shift + click goes from it

    const freeBoxes = function () { return Array.from(form.querySelectorAll('[data-wish-free] input')); };
    const room = function () { return atMostTicked - freeBoxes().filter(isTicked).length; };

    /**
     * The button's number, and no more boxes to tick once the limit is reached — said, not only locked. After {several} boxes at once
     * also how many are ticked now and how many of them were left out: a screen reader reads out a box ticked by itself, not these.
     */
    const count = function (several) {
        const free = freeBoxes();
        const ticked = free.filter(isTicked).length;
        const full = ticked >= atMostTicked && free.length > ticked;
        const leftOut = (several || []).filter(function (box) { return !box.checked && !goesWithOthers(box); }).length;
        free.forEach(function (box) { box.disabled = full && !box.checked; });
        const texts = [];
        if (full) texts.push(status.dataset.text);
        else if (several) texts.push(status.dataset.textTicked.replace('{0}', String(ticked)));
        if (leftOut > 0) texts.push(status.dataset.textLeftOut.replace('{0}', String(leftOut)));
        if (leftOut > 0 && !full) texts.push(status.dataset.textOwn);   // at the limit their boxes are locked as well
        const said = texts.join(' ');
        if (status.textContent !== said) status.textContent = said;
        status.classList.toggle('text-warning', full || leftOut > 0);
        add.textContent = add.dataset.text.replace('{0}', String(ticked));
        add.disabled = ticked === 0;
        add.hidden = free.length === 0;
    };

    /** Every box from the one clicked last to {box} made as {box} is now. */
    const pickAsFarAs = function (box) {
        const boxes = between(freeBoxes(), lastBox, box);
        if (box.checked) {
            box.checked = false;   // ticked in its turn: with no room left before it, it would be one song far from the others
            tick(boxes, room(), box);
            count(boxes);
        } else {
            boxes.forEach(function (one) { one.checked = false; });
            count([]);
        }
        (boxes.filter(isTicked).pop() || box).focus();   // a locked box would drop the focus to the page
    };

    form.addEventListener('click', function (e) {
        const button = e.target.closest('[data-wishes-tick]');
        const row = e.target.closest('.s2p-wishes-row');
        if (!button && !row) return;
        if (sending) {
            e.preventDefault();   // the box stays as it was sent
            return;
        }
        if (button) {
            const boxes = freeBoxes();
            const all = button.dataset.wishesTick === 'all';
            if (all) tick(boxes, room());
            else boxes.forEach(function (box) { box.checked = false; });
            count(all ? boxes : []);
            return;
        }
        const box = row.querySelector('input');
        if (box.disabled) return;
        if (e.target !== box) {
            if (!e.shiftKey) return;   // the label clicks its box itself, and that click comes here too
            e.preventDefault();        // with Shift not in every browser
            box.checked = !box.checked;
        }
        if (e.shiftKey && lastBox) pickAsFarAs(box);
        else count();
        lastBox = box;
    });

    // Shift + click selects the page's text up to the click
    form.addEventListener('mousedown', function (e) {
        if (e.shiftKey && e.target.closest('.s2p-wishes-row')) e.preventDefault();
    });

    // Enter on a box would send the whole form (the browser's own way): the wishes go with their button only
    form.addEventListener('keydown', function (e) {
        if (e.key === 'Enter' && e.target.type === 'checkbox') e.preventDefault();
    });

    count();
    return function (isSending) {
        sending = isSending;
        form.classList.toggle('s2p-wishes-sending', sending);
        // only said to wait, not disabled: a disabled button drops the focus to the page, and a second Enter there was "Zagrane"
        [add].concat(Array.from(form.querySelectorAll('[data-wishes-tick]'))).forEach(function (button) {
            button.setAttribute('aria-disabled', String(sending));
            button.classList.toggle('disabled', sending);
        });
    };
}

function initCard(card) {
    const open = card.querySelector('[data-wishes-open]');
    const body = card.querySelector('[data-wishes-body]');
    const result = card.querySelector('[data-wishes-result]');
    // the party in the address, not a field of the form: the server takes 50 parts of a form, as many as the songs that may be ticked
    const url = card.dataset.wishesUrl + '?partyCode=' + encodeURIComponent(partyCode());
    let waiting = false;     // for the server's answer: one request at a time
    let setSending = null;   // of the list shown now

    const setOpen = function (isOpen) { open.setAttribute('aria-expanded', String(isOpen)); };
    const setLeft = function (left) { open.textContent = open.dataset.text.replace('{0}', String(left)); };

    const failed = function (err, notice) {
        console.error('[Dashboard] Wishes error:', err);
        showRefused(notice);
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
            result.innerHTML = '';
            body.innerHTML = html;
            const form = body.querySelector('[data-wishes-form]');
            setLeft(form.querySelectorAll('[data-wish-free]').length);   // the queue is another, the guests may have written more
            setSending = initPick(form);
            setOpen(true);
            hideRefused('load');
        }).catch(function (err) { failed(err, 'load'); }).finally(function () { waiting = false; });
    });

    card.addEventListener('submit', function (e) {
        e.preventDefault();
        if (waiting) return;
        const data = new FormData(e.target);
        waiting = true;
        setSending(true);
        fetch(url, { method: 'POST', headers: csrfHeaders(), body: data, redirect: 'manual' }).then(fragment).then(function (html) {
            const atTheCard = card.contains(document.activeElement);   // else the DJ has gone on, to the search box say
            body.innerHTML = '';
            result.innerHTML = html;
            setLeft(result.querySelector('[data-wishes-done]').dataset.wishesLeft);
            setOpen(false);
            if (atTheCard) open.focus();
            hideRefused();
            emit(EVENTS.GUEST_QUEUE_CHANGED);
        }).catch(function (err) {
            setSending(false);
            failed(err, 'again');
        }).finally(function () { waiting = false; });
    });
}

document.querySelectorAll('[data-wishes-card]').forEach(initCard);
