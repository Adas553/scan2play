/**
 * The forms of the DJ panel: the POST forms submitted by AJAX. ("Kopiuj" of the party link: dj-nav.js, as on every DJ page.)
 */
import { EVENTS, emit } from './events.js';
import { csrfHeaders, hideRefused, partyCode, showPartyActive, showRefused } from './common.js';

// ==========================================================================
// AJAX FORM INTERCEPTOR
//
// Most POST forms on the dashboard are submitted via fetch(): a full page
// reload would take the DJ away from their place in the list (and, on a
// phone, fold the settings away).
//
// Excluded: logout, delete-account, "Zmień hasło" (a page load, so the browser's password manager offers to save it), the hosts'
// link, the party's new code (V49), the party's hours (V55), the kiosk's link (V56),
// the guests' theme (V59), the morning summary (V64) and the guests' suggestions (V58) —
// cards-in-place.js sends them and puts the server's card in place; without that script, page loads back to the card —, the panel
// switcher, a pasted invitation, leaving a
// staff (V30) — a page reload / redirect is expected: the new link or code, the list or the other party's panel is shown at once — and
// deleting the DJ's library (V41) or logo (V45): library.js / logo.js send it and bring its card again; should that script be missing,
// the page loads.
//
// What a form does is chosen by its path, the whole of it (review 2026-10-14: a part of the address was looked for — "/staff-link"
// and "/staff-remove" matched no form at all, and a new path holding an old one would have taken its behaviour).
// ==========================================================================

/** The forms sent as a page load, not by fetch(). */
const RELOADS = new Set(['/dj/logout', '/dj/delete-account', '/dj/dashboard/host-link', '/dj/panel', '/dj/join', '/dj/staff/leave',
    '/dj/library/delete', '/dj/logo/delete', '/dj/dashboard/party-code', '/dj/dashboard/schedule', '/dj/dashboard/kiosk-link',
    '/dj/dashboard/guest-theme', '/dj/dashboard/morning-summary', '/dj/dashboard/news-emails', '/dj/library/hints',
    '/dj/account/password']);
/** The forms after which the queue is fetched at once (a song played, skipped, put back, kept; the hosts' lists; a tip; ...). */
const CHANGE_THE_QUEUE = new Set(['/dj/dashboard/play', '/dj/dashboard/dismiss', '/dj/dashboard/clear-queue', '/dj/dashboard/restore',
    '/dj/dashboard/restore-day', '/dj/dashboard/keep-queue', '/dj/dashboard/host-lists', '/dj/dashboard/guest-limit-reset', '/dj/dashboard/tip-count', '/dj/dashboard/add-song',
    '/dj/dashboard/schedule/cancel', '/dj/end-party', '/dj/start-party']);
/** The forms after which the history is fetched again. */
const CHANGE_THE_HISTORY = new Set(['/dj/dashboard/restore', '/dj/dashboard/restore-day', '/dj/dashboard/clear-history']);
/** The forms whose button does not say ✓: what follows shows it (the history fetched again, the new count, the party's state). */
const NO_FLASH = new Set(['/dj/dashboard/restore', '/dj/dashboard/restore-day', '/dj/dashboard/keep-queue', '/dj/dashboard/tip-count', '/dj/dashboard/clear-history', '/dj/end-party',
    '/dj/start-party', '/dj/dashboard/schedule/cancel']);

/** A request back into the queue, or one the AI rejected into it. */
const RESTORE = '/dj/dashboard/restore';
/**
 * The forms sent as a fetch the server can answer with a line for the DJ (sayWhatHappened): RESTORE, all of a day's ("↩ Przywróć
 * wszystkie"), "Zostaw na kolejną dobę"; the vibe and its words, when the change ended the DJ's earlier "✓ Przyjmij".
 */
const ANSWERED = new Set([RESTORE, '/dj/dashboard/restore-day', '/dj/dashboard/keep-queue', '/dj/dashboard/vibe', '/dj/dashboard/party-words']);
const IN_PLACE = { 'X-Requested-With': 'fetch' };

/** The form's path ("/dj/dashboard/play"), without the address and the query. */
function pathOf(form) {
    try {
        return new URL(form.action, location.href).pathname;
    } catch (e) {
        return '';
    }
}

(function initAjaxFormInterceptor() {
    document.addEventListener('submit', function(e) {
        const form = e.target.closest('form');
        if (!form || form.method.toLowerCase() !== 'post') return;
        if (!form.closest('.container')) return;

        // Respect confirm() dialogs — if onsubmit returned false, the browser
        // called preventDefault(). The event still bubbles, so we must check.
        if (e.defaultPrevented) return;

        // Allow these actions to do a full page reload
        const action = form.action || '';
        const path = pathOf(form);
        if (RELOADS.has(path)) return;

        e.preventDefault();

        // The button that sent the form waits for the answer: a double tap sends once (the review of 2026-10-14, W11 — two taps on
        // 💸 counted two tips). A form sent without a button (the vibe's select) is not held back: a second choice must be sent.
        const btn = e.submitter || form.querySelector('button[type="submit"]');
        const sender = e.submitter;
        if (sender) sender.disabled = true;
        const offered = undosOffered;

        fetch(action, {
            method: 'POST',
            headers: ANSWERED.has(path) ? Object.assign(csrfHeaders(), IN_PLACE) : csrfHeaders(),
            body: withParty(new FormData(form)),
            redirect: 'manual'
        }).then(function(response) {
            // Refused — the session ran out (403 for the CSRF token), the plan, the access, a field the server does not take: ✗ and
            // why, and nothing that would show the change as made (the review of 2026-10-14, W1: ✓ while nothing was saved)
            if (!accepted(response)) {
                refused(form, btn);
                return;
            }
            hideRefused();
            const error = form.querySelector('[data-form-error]');
            if (error) error.hidden = true;

            // The queue fetched now, so the change shows at once: a song played, skipped or put back from the history, the queue
            // cleared, the hosts' lists saved (V29: a song on the wish list gets its ⭐), the party's day of guest requests started
            // again (W4: the poll says so at once, X-Guest-Limits — the warning goes), a tip counted or taken back (V28), a song the
            // DJ added (V44); a planned moment cancelled, the party ended or resumed (V55: X-Party-Schedule hides the moment no longer
            // planned)
            if (CHANGE_THE_QUEUE.has(path)) emit(EVENTS.GUEST_QUEUE_CHANGED);
            // A song added: the field empty for the next one (it stays open, the cursor in it)
            if (path === '/dj/dashboard/add-song') form.reset();
            // A request put back (it is no longer in the history) or the history cleared (what is left of it: a skip that still
            // keeps its song out): the history fetched again
            if (CHANGE_THE_HISTORY.has(path)) emit(EVENTS.HISTORY_CHANGED);
            if (ANSWERED.has(path)) sayWhatHappened(response, offered);
            // A skip or a "Zagrane" that went through: "Cofnij" for a few seconds (the server answers with a redirect, read as
            // opaqueredirect) — "Zagrane" is the button tapped most, so the one tapped by mistake most (the owner, 2026-10-10)
            if (path === '/dj/dashboard/dismiss' || path === '/dj/dashboard/play') {
                offerUndo(form, path === '/dj/dashboard/play' ? 'play' : 'dismiss');
            }
            // The party ended or started: the panel shows it (the other windows follow with their next poll)
            if (path === '/dj/end-party' || path === '/dj/start-party') showPartyActive(path === '/dj/start-party');
            if (NO_FLASH.has(path)) return;

            flash(btn, true);   // the submit button says ✓ for a moment
        }).catch(function(err) {
            // the request never reached the server (no network): as refused — nothing was saved
            console.error('[Dashboard] AJAX form error:', err);
            refused(form, btn);
        }).finally(function() {
            if (sender) sender.disabled = false;
        });
    });
})();

/**
 * The button says ✓ (saved) or ✗ (not) for a moment, then its own label again — its markup, not only its text ("Zakończ imprezę"
 * has a long and a short label in spans). A second answer within the moment keeps the first label.
 */
export function flash(btn, ok) {
    if (!btn) return;
    if (btn.s2pLabel === undefined) btn.s2pLabel = btn.innerHTML;
    const style = ok ? 'btn-success' : 'btn-danger';
    btn.classList.remove('btn-success', 'btn-danger');
    btn.textContent = ok ? '✓' : '✗';
    btn.classList.add(style);
    clearTimeout(btn.s2pFlash);
    btn.s2pFlash = setTimeout(function() {
        btn.innerHTML = btn.s2pLabel;
        btn.s2pLabel = undefined;
        btn.classList.remove(style);
    }, 1500);
}

/**
 * A form the server refused, or that never reached it: ✗ on its button, and why — the form's own note when it has one (the DJ's
 * profiles: not a profile on that site), else the page's notice (fragments/components :: formRefused): not saved, copy what you
 * typed and reload. The page is not reloaded by itself: what the DJ typed would go with it.
 */
function refused(form, btn) {
    const error = form.querySelector('[data-form-error]');
    if (error) {
        error.hidden = false;
    } else {
        showRefused();
    }
    flash(btn, false);
    emit(EVENTS.FORM_REFUSED, { form: form });
}

document.querySelectorAll('[data-form-refused-reload]').forEach(function (button) {
    button.addEventListener('click', function () { window.location.reload(); });
});
document.querySelectorAll('[data-form-refused-close]').forEach(function (button) {
    button.addEventListener('click', hideRefused);
});

/**
 * The party the page shows goes with every form (V32): the server works on that party and checks the person's permissions there —
 * two tabs on two parties each do what they show (until 2026-10-10 the session's one party decided, and a tab still showing
 * another party's queue cleared the person's own).
 */
function withParty(body) {
    const party = partyCode();
    if (party && !body.has('partyCode')) body.append('partyCode', party);
    return body;
}

/** Whether the server took a form: it answers with a redirect to the dashboard (fetch with redirect: 'manual' sees opaqueredirect). */
function accepted(response) {
    return response.type === 'opaqueredirect' || response.ok;
}

// ==========================================================================
// "COFNIJ" AFTER "POMIŃ" OR "ZAGRANE"
//
// A skip or a "Zagrane" by mistake (a thumb on a phone) is put right at once: for UNDO_MS a bar at the bottom of the screen says
// which ("Pominięto:" / "Zagrane:"), names the song and offers "Cofnij", which puts the request back in the queue (POST
// /dj/dashboard/restore — a "Zagrane" taken back no longer counts as played, so the AI no longer refuses the song as played). A later
// one replaces the bar; after the bar is gone the history still offers "↩ Przywróć".
// ==========================================================================

const UNDO_MS = 8000;
let undoTimer = null;
let undosOffered = 0;

function offerUndo(form, kind) {
    const bar = document.getElementById('undoSkip');
    const idInput = form.querySelector('input[name="id"]');
    if (!bar || !idInput) return;
    const row = form.closest('tr[data-song-name]');
    bar.querySelectorAll('[data-undo-label]').forEach(function (label) {
        label.hidden = label.getAttribute('data-undo-label') !== kind;
    });
    bar.querySelector('[data-undo-song]').textContent = row ? row.getAttribute('data-song-name') : '';
    bar.setAttribute('data-undo-id', idInput.value);
    hideWhatHappened();
    undosOffered++;
    bar.hidden = false;
    clearTimeout(undoTimer);
    undoTimer = setTimeout(hideUndo, UNDO_MS);
}

function hideUndo() {
    const bar = document.getElementById('undoSkip');
    if (bar) bar.hidden = true;
}

let lineTimer = null;

function hideWhatHappened() {
    const note = document.getElementById('restoreNote');
    if (note) note.hidden = true;
}

/**
 * The server's answer is a line for the DJ (204: none) — the song is in the queue, or which one waits there already and got the votes; how many
 * of a day's requests went back; how many stay for another day; how many songs the AI judges again —, shown where "Cofnij" stands. Only its
 * plain text: a Wi-Fi login page in its place is not a message for the DJ. Both stand in one place, so a "Cofnij" offered since the form was
 * sent (offered: how many there were then) stays: a late answer must not take away the way back of the song just marked.
 */
async function sayWhatHappened(response, offered) {
    hideWhatHappened();
    const note = document.getElementById('restoreNote');
    if (!note || !(response.headers.get('Content-Type') || '').startsWith('text/plain')) return;
    const line = await response.text();
    if (offered !== undosOffered) return;
    note.textContent = line;
    hideUndo();
    note.hidden = false;
    clearTimeout(lineTimer);
    lineTimer = setTimeout(hideWhatHappened, UNDO_MS);
}

const undoButton = document.querySelector('#undoSkip [data-undo-button]');
if (undoButton) {
    undoButton.addEventListener('click', function () {
        const bar = document.getElementById('undoSkip');
        const body = new FormData();
        body.append('id', bar.getAttribute('data-undo-id'));
        withParty(body);
        clearTimeout(undoTimer);
        hideUndo();
        const offered = undosOffered;
        fetch(RESTORE, { method: 'POST', headers: Object.assign(csrfHeaders(), IN_PLACE), body: body, redirect: 'manual' })
            .then(function (response) {
                // refused (the session ran out): say so — the song is not back (it said nothing before)
                if (!accepted(response)) {
                    showRefused();
                    return;
                }
                emit(EVENTS.GUEST_QUEUE_CHANGED);
                emit(EVENTS.HISTORY_CHANGED);
                sayWhatHappened(response, offered);
            })
            .catch(function (err) {
                console.error('[Dashboard] Undo error:', err);
                showRefused();
            });
    });
}

// A select or a radio that saves as soon as the DJ picks (the party's vibe, "Motyw dla gości" — V59): requestSubmit, so the form
// goes through a submit listener (this file's fetch, or cards-in-place.js for a card answered in place) — data-auto-submit instead
// of an inline onchange (CSP, review 5.1). Listened for on the document: a card answered in place brings new radios.
document.addEventListener('change', function (e) {
    const field = e.target.closest('[data-auto-submit]');
    if (field && field.form) field.form.requestSubmit();
});
