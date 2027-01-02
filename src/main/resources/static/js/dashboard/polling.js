/**
 * TABLE POLLING — refreshes the guest queue table every 3 seconds.
 *
 * The poll names the version of the queue it shows (X-Queue-Version, a header of our own: the proxies in front of the server take an
 * ETag off the answer); unchanged, the answer is a 204 without the rows, and the table is left as it is. This preserves client-side
 * sorting and reduces bandwidth. Every answer, a 204 too, also carries the server's guest limits (X-Guest-Limits, X-Guest-Limits-Use).
 *
 * A hidden window does not poll at all — the DJ's phone in a pocket, a second tab, the dashboard behind the DJ's own software: nobody
 * sees the list, and it is fetched at once when the window is shown again.
 */
import { EVENTS, emit, on } from './events.js';
import { csrfHeaders, demoMode, focusSpot, hideRefused, partyCode, showPartyActive, showRefused } from './common.js';
import { applyListFilters, reapplySort } from './list-tools.js';
import { reopenCards } from './cards.js';
import { keepChosen } from './queue-keys.js';

// the version of the queue in the table; null until the first answer (the page's own rows carry none)
let shownVersion = null;

/**
 * Shows the warning of each server limit the header names (party-full) and hides the others. A missing
 * header (an answer from before this version, an error page) changes nothing.
 */
function applyGuestLimits(value) {
    if (value === null) return;
    const active = value.split(',').map(function (flag) { return flag.trim(); });
    document.querySelectorAll('#guestLimitWarnings [data-guest-limit]').forEach(function (warning) {
        warning.classList.toggle('d-none', active.indexOf(warning.dataset.guestLimit) < 0);
    });
}

/** What the rows say of the queue as a whole, in the lines above it. */
function showQueueLines(rows) {
    showClearing(rows);
    showCleared(rows);
    const over = document.getElementById('queueOver');
    if (over && over.textContent !== (rows.dataset.over || '')) {
        over.textContent = rows.dataset.over || '';
        over.hidden = !rows.dataset.over;
    }
}

const CLEARED_SEEN = 's2p-cleared-seen';   // this device's: the night whose line was closed

/** The party and the night, as CLEARED_SEEN keeps it: a DJ works more than one panel. */
function clearedNight(day) {
    return partyCode() + ':' + day;
}

function clearedSeen() {
    try {
        return window.localStorage.getItem(CLEARED_SEEN);
    } catch (e) {
        return null;   // storage switched off: the line stays until it is put back
    }
}

/**
 * The line about what the last night took off the queue (data-cleared, "W nocy 31.12 zniknęły z kolejki 152 prośby.") and its
 * "↩ Przywróć" for that day; gone once they are back, or closed with ✕.
 */
function showCleared(rows) {
    const line = document.getElementById('queueCleared');
    if (!line) return;
    const day = rows.dataset.clearedDay || '';
    const said = day && clearedSeen() !== clearedNight(day) ? rows.dataset.cleared : '';
    const words = line.querySelector('[data-cleared-words]');
    if (words.textContent !== said) words.textContent = said;   // a status line: written again, a screen reader would say it again
    line.hidden = !said;
    line.dataset.day = day;
    const form = line.querySelector('form');
    if (form) form.elements.day.value = day;
}

const clearedClose = document.querySelector('[data-cleared-close]');
if (clearedClose) {
    clearedClose.addEventListener('click', function () {
        const line = clearedClose.closest('#queueCleared');
        line.hidden = true;
        try {
            window.localStorage.setItem(CLEARED_SEEN, clearedNight(line.dataset.day));
        } catch (e) { /* storage switched off: closed until the next change of the queue */ }
    });
}

/**
 * The line above the queue about requests leaving it after a day: what the rows say of the next night (data-clearing, "34 prośby znikną
 * dziś w nocy …"), in yellow with "Zostaw na kolejną dobę"; the plain rule when it takes none.
 */
function showClearing(rows) {
    const line = document.getElementById('queueClearing');
    if (!line) return;
    const tonight = rows.dataset.clearing || '';
    const words = line.querySelector('[data-clearing-tonight]');
    if (words.textContent === tonight) return;   // a status line: written again, a screen reader would say it again
    words.textContent = tonight;
    words.hidden = !tonight;
    line.querySelector('[data-clearing-rule]').hidden = !!tonight;
    const keep = line.querySelector('[data-clearing-keep]');
    if (keep) keep.hidden = !tonight;
    line.classList.toggle('text-secondary', !tonight);
    ['alert', 'alert-warning', 'py-2'].forEach(function (name) { line.classList.toggle(name, !!tonight); });
}

/**
 * The use of the server limits from '<busiest network>,<party>[,<the Free plan's AI checks tonight>]' (the third only where that
 * limit applies), for the warnings near a limit above the queue. A missing or malformed header changes nothing. The badges
 * "used/limit" are on the page "Ustawienia imprezy", which does not poll: its template sets them.
 */
function applyGuestLimitsUse(value) {
    if (value === null) return;
    const used = value.split(',').map(function (n) { return parseInt(n, 10); });
    if (used.length < 2 || used.length > 3 || used.some(isNaN)) return;
    applyLimitsNear(used[0], used[1], used.length > 2 ? used[2] : null);
}

/**
 * Near a server limit (from 80 %, the template's rule): each warning [data-limit-near] above the queue shows how much of its limit is
 * used — the party's day (data-below: only under the limit, where "wyczerpany" takes over), one network's ten minutes and the Free
 * plan's AI checks of the evening (ai: null from an answer without it — left as it is).
 */
function applyLimitsNear(network, party, ai) {
    document.querySelectorAll('[data-limit-near]').forEach(function (element) {
        const kind = element.dataset.limitNear;
        const used = kind === 'party' ? party : kind === 'ai' ? ai : network;
        if (used === null) return;
        const limit = parseInt(element.dataset.limit, 10);
        if (isNaN(limit) || limit <= 0) return;
        element.textContent = element.dataset.template.replace('{used}', used).replace('{limit}', limit);
        element.hidden = !(used * 5 >= limit * 4 && (element.dataset.below !== 'true' || used < limit));
    });
}

/**
 * The party's plan as the poll says it (X-Party-Schedule, V55: "open:<s>,close:<s>", either, or empty): a line of #partySchedule whose
 * moment is no longer planned — applied, cancelled, made pointless by "Zakończ" / "Wznów" — is hidden, and the line with the last one.
 * A moment planned since on another device shows after a reload. A missing header changes nothing.
 */
function applySchedule(value) {
    const line = document.getElementById('partySchedule');
    if (value === null || !line) return;   // no line: no plan when the page was made, the banner says the plain words
    const planned = value.split(',');
    let shown = 0;
    line.querySelectorAll('[data-schedule-key]').forEach(function (item) {
        item.hidden = planned.indexOf(item.dataset.scheduleKey) < 0;
        if (!item.hidden) shown++;
    });
    line.hidden = shown === 0;
    // the "party closed" banner said what the guests read before the open ("Prośby od 20:00"): without it, its plain words again
    const description = document.getElementById('partyClosedDescription');
    if (description && !value.split(',').some(function (key) { return key.indexOf('open:') === 0; })) {
        description.textContent = description.dataset.plain;
    }
}

/** Whether the poll says other permissions than the page was made with (#panelAccess); a missing header changes nothing. */
function accessChanged(value) {
    const shown = document.getElementById('panelAccess');
    return value !== null && shown !== null && shown.value !== '' && value !== shown.value;
}

/**
 * Polls that failed in a row (no network, a 5xx). From OFFLINE_AFTER the bar [data-poll-offline] says the list may be out of date —
 * one failure is a hiccup the next poll puts right; the first answer hides it (the review of 2026-10-14, W12: the DJ's Wi-Fi gone
 * for minutes, and the queue looked current).
 */
const OFFLINE_AFTER = 3;
let failedPolls = 0;

function pollAnswered(ok) {
    failedPolls = ok ? 0 : failedPolls + 1;
    const bar = document.querySelector('[data-poll-offline]');
    if (bar) bar.hidden = failedPolls < OFFLINE_AFTER;
    if (ok) {
        forgetReload();
        hideRefused('load');
    }
}

const RELOADED = 's2p-poll-reloaded';

/**
 * The page loads itself again when the poll says it must (the access taken away or changed, the session gone) — once in a run of
 * such answers: a page that comes back to the same refusal (a 403 the new page cannot cure) loaded itself again every 3 s for as long
 * as it was open (the review of 2026-10-14, M14). The second time the notice says the list did not load, with its "reload" button,
 * and the poll counts as failed; a good answer starts over. Remembered in the tab's sessionStorage, which a reload keeps.
 *
 * @return whether the page is being loaded again
 */
function reloadOnce() {
    let reloadedAlready = false;
    try {
        reloadedAlready = sessionStorage.getItem(RELOADED) === '1';
        if (!reloadedAlready) sessionStorage.setItem(RELOADED, '1');
    } catch (e) {
        // no storage (a private window may refuse it): loaded again as before
    }
    if (reloadedAlready) {
        showRefused('load');
        return false;
    }
    window.location.reload();
    return true;
}

function forgetReload() {
    try {
        sessionStorage.removeItem(RELOADED);
    } catch (e) {
        // no storage: nothing remembered
    }
}

// One chain of polls: the next one is scheduled when one ends; a poll asked for meanwhile (pollNow) comes right after it
let nextPoll = null;
let polling = false;
let pollAgain = false;

/** Fetches the queue now instead of at the next 3 s tick (EVENTS.GUEST_QUEUE_CHANGED: the DJ changed it here). */
function pollNow() {
    if (polling) {
        pollAgain = true;
        return;
    }
    clearTimeout(nextPoll);
    refreshTable();
}
on(EVENTS.GUEST_QUEUE_CHANGED, pollNow);
// the history cleared: the queue is the one shown, yet what the last night took can no longer be put back — the rows are asked for anew
on(EVENTS.HISTORY_CHANGED, function () {
    shownVersion = null;
    pollNow();
});

document.addEventListener('visibilitychange', function () {
    if (document.visibilityState === 'visible') pollNow();
});

async function refreshTable() {
    polling = true;
    try {
        const party = partyCode();
        if (!party) return;

        const headers = csrfHeaders();
        if (shownVersion) {
            headers['X-Queue-Version'] = shownVersion;
        }

        const sentAt = Date.now();
        // the demo's panel polls its own queue (DemoController), the DJ's the party's
        const response = await fetch((demoMode() ? '/demo/updates' : '/dj/dashboard/updates') + '?partyCode=' + encodeURIComponent(party), {
            method: 'GET',
            headers: headers
        });

        // Every answer, a 204 too, says which server limit stops guest songs now, and how much of each is used
        applyGuestLimits(response.headers.get('X-Guest-Limits'));
        applyGuestLimitsUse(response.headers.get('X-Guest-Limits-Use'));
        // …and whether the party is open: it may have been ended or resumed in another window
        const partyActive = response.headers.get('X-Party-Active');
        if (partyActive === 'true' || partyActive === 'false') showPartyActive(partyActive === 'true', sentAt);
        // …and its plan (V55): a moment applied or cancelled leaves the line under the heading
        applySchedule(response.headers.get('X-Party-Schedule'));
        // …and tonight's party plan's version (V77): the card says when the plan changed since the page was drawn
        const planTonight = response.headers.get('X-Plan-Tonight');
        if (planTonight) emit(EVENTS.PLAN_TONIGHT, { version: planTonight });

        // The person's access (V32): taken away (403) or changed by the organiser (X-Panel-Access) — the page loads itself again, and
        // the panel says what happened; before, the queue stood still and only the console knew
        if (response.status === 403 || accessChanged(response.headers.get('X-Panel-Access'))) {
            if (!reloadOnce()) pollAnswered(false);
            return;
        }

        // 204: the queue is the one shown, the table stays as it is
        if (response.status === 204) {
            pollAnswered(true);
            return;
        }

        if (response.redirected) {   // the login page: the session is gone
            if (!reloadOnce()) pollAnswered(false);
            return;
        }
        if (!response.ok) throw new Error('HTTP ' + response.status);

        const html = await response.text();

        // Use <table> as temp container — <div>.innerHTML strips tbody/tr/td
        const tempTable = document.createElement('table');
        tempTable.innerHTML = html;
        const newTbody = tempTable.querySelector('#song-list');
        // An answer without the queue is not the server's (a Wi-Fi login page that took the request over): the queue stays as it
        // was, and the poll counts as failed — it once put that page into the table (review 2026-10-14, M14)
        if (!newTbody) throw new Error('an answer without the queue');
        pollAnswered(true);

        shownVersion = response.headers.get('X-Queue-Version');
        const focusBack = focusSpot(document.getElementById('song-list'));
        document.getElementById('song-list').replaceWith(newTbody);
        focusBack(newTbody);   // the keyboard's focus where it was, not on the page's top
        showQueueLines(newTbody);

        // Re-apply user's sort preference after table refresh
        reapplySort();

        // The rows are new: apply the search text again, and update the number of songs in the heading
        applyListFilters(document.getElementById('queueList'));
        // …and open again the cards of a phone that were open (cards.js)
        reopenCards(document.getElementById('song-list'));
        // …and choose again the request the keyboard works on (queue-keys.js)
        keepChosen();
    } catch (err) {
        console.error('[Polling] Refresh error:', err);
        pollAnswered(false);
    } finally {
        polling = false;
        nextPoll = pollAgain || !document.hidden ? setTimeout(refreshTable, pollAgain ? 0 : 3000) : null;
        pollAgain = false;
    }
}

showQueueLines(document.getElementById('song-list'));
nextPoll = setTimeout(refreshTable, 3000);
