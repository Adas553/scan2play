/**
 * The tools of the long lists — the active queue and the history, on the dashboard and on the standalone history page (which loads
 * this module alone): sorting by a column header, the search box, the filter buttons and "Show more".
 *
 * TABLE SORTING — persistent across polling refreshes
 *   - Each sortable <th> has a data-sort attribute (e.g. "time", "song", "votes")
 *   - Each sortable <td> has data-sort-value + data-val with the raw value
 *   - Clicking a header toggles ASC → DESC → (reset to default server order); a header with data-sort-first="desc" starts
 *     with DESC (the votes: the most wanted song first)
 *   - Sort state for the queue table is remembered and re-applied after each polling cycle (3 s) via reapplySort()
 *   - The history table (loaded by AJAX in the History tab) gets its click handlers via initSortableHeaders()
 *
 * LONG LISTS — search, filter and "Show more"
 * A list is any element with data-list. Inside it: an input [data-list-search], buttons [data-list-filter="all" | "played" |
 * "rejected"] (the chosen one has class "active"; the history only), a count [data-list-count] (its
 * data-suffix is appended: the history's "+" says that older requests exist) and the rows tbody tr[data-song-name];
 * tr[data-nomatch] is the "nothing matches" row. The search hides rows (of what is loaded) with class d-none. The filter buttons
 * do not hide anything: the server reads the entries of the chosen kind, inside its bounded queries, so a filter reaches as far
 * back as the limit allows however many other entries lie between — the list is asked for again (the History tab's reloader, set
 * by tabs.js with setHistoryReloader; a page load on the standalone page). The queue's <tbody> is replaced by every poll, so
 * applyListFilters(list) is called again after each refresh. The listeners are delegated, so a list that arrives by AJAX (the
 * History tab) needs no set-up.
 *
 * "UKRYJ „NIE MASZ”" — the queue's button [data-list-library] (V42, a party with a library its plan marks by): pressed
 * (aria-pressed), the rows whose request the DJ's library has no song of ([data-library="missing"]) are hidden too; "?" and unmarked
 * rows stay.
 *
 * DAY HEADINGS — the history's tr[data-day-heading] (history.html), one where a new day starts. The search hides a heading with
 * no row left under it; a sort by a column hides them all (the table gets .s2p-sorted), undoing it brings them back in place.
 */

import { partyCode } from './common.js';

// Sort state for the main queue table (survives polling refreshes)
let queueSortColumn = null;   // e.g. "time", "song", "votes"
let queueSortDir    = null;   // "asc" or "desc"

/** The rows of a <tbody> in the server's order, kept at its first sort, so that undoing the sort puts them back (restoreServerOrder). */
const serverOrders = new WeakMap();

/**
 * Sorts the rows of a <tbody> by the given column key and direction.
 * Pre-extracts values to avoid DOM queries inside the comparator,
 * and detaches the tbody during reordering to prevent per-row reflows.
 */
function sortTbody(tbody, colKey, direction) {
    if (!tbody || !colKey || !direction) return;
    if (!serverOrders.has(tbody)) serverOrders.set(tbody, Array.from(tbody.children));

    const isNumeric = (colKey === 'votes' || colKey === 'number');

    // Pre-extract { row, value } pairs — O(N) DOM reads, then pure array sort
    const items = [];
    const allRows = tbody.querySelectorAll('tr');
    for (let i = 0; i < allRows.length; i++) {
        const cell = allRows[i].querySelector('td[data-sort-value="' + colKey + '"]');
        if (!cell) continue; // skip placeholder rows
        const raw = cell.getAttribute('data-val') || '';
        items.push({ row: allRows[i], val: isNumeric ? (parseFloat(raw) || 0) : raw });
    }
    if (items.length < 2) return;

    items.sort(function(a, b) {
        const result = isNumeric
            ? a.val - b.val
            : a.val.localeCompare(b.val, undefined, { sensitivity: 'base' });
        return direction === 'desc' ? -result : result;
    });

    // Detach tbody, reorder, reattach — single reflow instead of N
    const parent = tbody.parentNode;
    const next   = tbody.nextSibling;
    parent.removeChild(tbody);
    for (let j = 0; j < items.length; j++) {
        tbody.appendChild(items[j].row);
    }
    parent.insertBefore(tbody, next);
}

/** Undoes the sort of a <tbody>: its rows in the server's order again, the history's day headings among them. */
function restoreServerOrder(tbody) {
    const rows = serverOrders.get(tbody);
    if (!rows) return;
    serverOrders.delete(tbody);
    for (let i = 0; i < rows.length; i++) {
        tbody.appendChild(rows[i]);
    }
}

/**
 * Updates the state of the <th> sort indicators within a <thead>: the arrow (sort-asc / sort-desc) and, for a screen reader,
 * aria-sort on the sorted column only (review 2026-10-14).
 */
function updateHeaderIndicators(thead, activeCol, activeDir) {
    const ths = thead.querySelectorAll('th[data-sort]');
    for (let i = 0; i < ths.length; i++) {
        ths[i].classList.remove('sort-asc', 'sort-desc');
        ths[i].removeAttribute('aria-sort');
        if (ths[i].getAttribute('data-sort') === activeCol && activeDir) {
            ths[i].classList.add('sort-' + activeDir);
            ths[i].setAttribute('aria-sort', activeDir === 'asc' ? 'ascending' : 'descending');
        }
    }
}

/** The filter buttons of a list: the one on lit and pressed (aria-pressed), the others not. */
function pressFilter(buttons, on) {
    for (let i = 0; i < buttons.length; i++) {
        buttons[i].classList.toggle('active', buttons[i] === on);
        buttons[i].setAttribute('aria-pressed', String(buttons[i] === on));
    }
}

/**
 * Attaches click handlers to all <th data-sort> within a container.
 * Used for the page as it loads and for dynamically loaded history content.
 */
export function initSortableHeaders(container) {
    if (!container) return;
    const ths = container.querySelectorAll('th[data-sort]');
    for (let i = 0; i < ths.length; i++) {
        // Skip if already initialized
        if (ths[i].hasAttribute('data-sort-init')) continue;
        ths[i].setAttribute('data-sort-init', '1');
        // a header sorts from the keyboard too: focusable, Enter or Space as a click — taken here, so the queue's Enter
        // ("Zagrane", queue-keys.js) does not get it
        ths[i].tabIndex = 0;
        ths[i].addEventListener('keydown', function (e) {
            if (e.key !== 'Enter' && e.key !== ' ') return;
            e.preventDefault();
            this.click();
        });

        ths[i].addEventListener('click', function() {
            const colKey = this.getAttribute('data-sort');
            const table  = this.closest('table');
            const thead  = table.querySelector('thead');
            const tbody  = table.querySelector('tbody');
            const isQueueTable = tbody && tbody.id === 'song-list';

            // Determine current state for this table
            let curCol, curDir;
            if (isQueueTable) {
                curCol = queueSortColumn;
                curDir = queueSortDir;
            } else {
                curCol = thead.getAttribute('data-sort-col');
                curDir = thead.getAttribute('data-sort-dir');
            }

            // Cycle: none → asc → desc → none (or none → desc → asc → none for data-sort-first="desc")
            const first = this.getAttribute('data-sort-first') === 'desc' ? 'desc' : 'asc';
            const second = first === 'asc' ? 'desc' : 'asc';
            let newDir;
            if (curCol !== colKey) {
                newDir = first;
            } else if (curDir === first) {
                newDir = second;
            } else {
                newDir = null; // reset
            }

            // Store state
            if (isQueueTable) {
                queueSortColumn = newDir ? colKey : null;
                queueSortDir    = newDir;
            } else {
                thead.setAttribute('data-sort-col', newDir ? colKey : '');
                thead.setAttribute('data-sort-dir', newDir || '');
            }

            // Apply. Sorted by a column, the history's day headings hide (app.css, .s2p-sorted): the rows of a day are no longer
            // together. Reset (newDir === null) puts the server's order back, headings and all.
            updateHeaderIndicators(thead, newDir ? colKey : null, newDir);
            table.classList.toggle('s2p-sorted', !!newDir);
            if (newDir) {
                sortTbody(tbody, colKey, newDir);
            } else {
                restoreServerOrder(tbody);
                applyListFilters(table.closest('[data-list]'));
            }
        });
    }
}

/**
 * Re-applies the remembered queue sort after each polling refresh.
 * Called from the polling (polling.js) after #song-list is replaced.
 */
export function reapplySort() {
    if (!queueSortColumn || !queueSortDir) return;
    const tbody = document.getElementById('song-list');
    if (!tbody) return;
    sortTbody(tbody, queueSortColumn, queueSortDir);

    // Re-apply header indicators (thead is NOT replaced by polling)
    const thead = tbody.closest('table') && tbody.closest('table').querySelector('thead');
    if (thead) {
        updateHeaderIndicators(thead, queueSortColumn, queueSortDir);
    }
}

// Lower case and without accents, so that "zolc" finds "Żółć" (ł has no accent to strip, hence the extra replace)
const COMBINING_MARKS = new RegExp('[' + String.fromCharCode(0x300) + '-' + String.fromCharCode(0x36f) + ']', 'g');
function normalize(text) {
    return (text || '').toLowerCase().normalize('NFD').replace(COMBINING_MARKS, '').replace(/ł/g, 'l');
}

/**
 * The search box: hides the rows (of what is loaded) whose name does not contain the text — or, for a number ("27" or "#27"), the
 * row of the song with that number (data-song-number, V28: a tip titled "#27" came in) — and, with "Ukryj „Nie masz”" pressed, the rows the
 * DJ's library has no song of. The filter buttons are the server's job.
 */
export function applyListFilters(list) {
    if (!list) return;
    const searchInput = list.querySelector('[data-list-search]');
    const needle = normalize(searchInput ? searchInput.value.trim() : '');
    const libraryButton = list.querySelector('[data-list-library]');
    const libraryOnly = !!libraryButton && libraryButton.getAttribute('aria-pressed') === 'true';
    const filtering = needle !== '' || libraryOnly;
    const number = /^#?\d+$/.test(needle) ? needle.replace('#', '') : null;

    const rows = list.querySelectorAll('tbody tr[data-song-name]');
    let shown = 0;
    for (let i = 0; i < rows.length; i++) {
        const visible = (needle === '' || (number !== null
            ? rows[i].getAttribute('data-song-number') === number
            : normalize(rows[i].getAttribute('data-song-name')).indexOf(needle) >= 0))
            && !(libraryOnly && rows[i].querySelector('[data-library="missing"]'));
        rows[i].classList.toggle('d-none', !visible);
        if (visible) shown++;
    }

    // A day heading of the history shows while a row under it (up to the next heading) does
    let heading = null;
    let headingHasRows = false;
    const allRows = list.querySelectorAll('tbody tr');
    for (let i = 0; i <= allRows.length; i++) {
        const row = allRows[i];
        if (!row || row.hasAttribute('data-day-heading')) {
            if (heading) heading.classList.toggle('d-none', !headingHasRows);
            heading = row || null;
            headingHasRows = false;
        } else if (row.hasAttribute('data-song-name') && !row.classList.contains('d-none')) {
            headingHasRows = true;
        }
    }

    const noMatch = list.querySelector('tr[data-nomatch]');
    if (noMatch) noMatch.classList.toggle('d-none', shown > 0 || rows.length === 0);

    const count = list.querySelector('[data-list-count]');
    if (count) {
        // the queue's table may show a part of a very long list (data-waiting: how many wait in all)
        const queue = list.querySelector('tbody[data-waiting]');
        count.textContent = (filtering ? shown + ' / ' + rows.length : queue ? queue.dataset.waiting : String(rows.length))
            + (count.getAttribute('data-suffix') || '');
    }
}

/**
 * What the DJ has set up in a history list: {search, filter, sortCol, sortDir} — kept when the list is replaced by a longer one
 * ("Show more") or one of another kind (a filter button). The sort of a history table lives on its <thead> (data-sort-col / -dir).
 */
export function captureListState(list) {
    const searchInput = list && list.querySelector('[data-list-search]');
    const thead = list && list.querySelector('thead');
    return {
        search: searchInput ? searchInput.value : '',
        filter: chosenFilter(list),
        sortCol: thead ? thead.getAttribute('data-sort-col') || '' : '',
        sortDir: thead ? thead.getAttribute('data-sort-dir') || '' : ''
    };
}

/** Puts a list back in a state saved earlier (captureListState) — after it was replaced by a freshly loaded one. */
export function restoreListState(list, state) {
    if (!list || !state) return;
    const searchInput = list.querySelector('[data-list-search]');
    if (searchInput) searchInput.value = state.search || '';
    const buttons = list.querySelectorAll('[data-list-filter]');
    pressFilter(buttons, Array.prototype.find.call(buttons, function (b) {
        return b.getAttribute('data-list-filter') === (state.filter || 'all');
    }));
    const table = list.querySelector('table');
    if (table && state.sortCol && state.sortDir) {
        const thead = table.querySelector('thead');
        thead.setAttribute('data-sort-col', state.sortCol);
        thead.setAttribute('data-sort-dir', state.sortDir);
        updateHeaderIndicators(thead, state.sortCol, state.sortDir);
        table.classList.add('s2p-sorted');
        sortTbody(table.querySelector('tbody'), state.sortCol, state.sortDir);
    }
    applyListFilters(list);
}

/**
 * The standalone history page asks for a longer list or another kind by a page load: what the DJ had set up (the search, the
 * sort) waits in sessionStorage for the next page and is put back there once (the filter and the limit are in the address).
 */
const PAGE_STATE_KEY = 'scan2play.historyListState';

function keepForNextPage(list) {
    try {
        sessionStorage.setItem(PAGE_STATE_KEY, JSON.stringify(captureListState(list)));
    } catch (e) { /* storage blocked: the next page starts plain */ }
}

function restoreFromPreviousPage() {
    let saved = null;
    try {
        saved = JSON.parse(sessionStorage.getItem(PAGE_STATE_KEY) || 'null');
        sessionStorage.removeItem(PAGE_STATE_KEY);
    } catch (e) { return; }
    const list = document.querySelector('[data-list] [data-list-filter]');
    if (!saved || !list) return;
    const history = list.closest('[data-list]');
    restoreListState(history, Object.assign(saved, { filter: chosenFilter(history) }));
}

/**
 * How the dashboard's History tab asks for its list again — (limit, filter) → a promise of true (replaced), false
 * (failed) or null (a newer request took over) — set by tabs.js, at every party. Null on the standalone history page: there the
 * buttons load the page again.
 */
let historyReloader = null;

export function setHistoryReloader(reload) {
    historyReloader = reload;
}

/** The button of the filter that is chosen in a list ('all' when none is marked). */
function chosenFilter(list) {
    const active = list && list.querySelector('[data-list-filter].active');
    return active ? active.getAttribute('data-list-filter') : 'all';
}

/**
 * The standalone history page: the same list, asked for again with a longer limit and/or another filter — of the same party (the
 * page's #partyCode; review 2026-10-14 W7: without it the server showed the person's default party under this one's heading).
 */
function historyPageUrl(limit, filter) {
    let url = '/dj/history-view?';
    const party = partyCode();
    if (party) url += 'party=' + encodeURIComponent(party) + '&';
    if (limit) url += 'limit=' + encodeURIComponent(limit) + '&';
    if (filter && filter !== 'all') url += 'filter=' + encodeURIComponent(filter) + '&';
    return url.replace(/[?&]$/, '');
}

document.addEventListener('input', function(e) {
    const input = e.target.closest ? e.target.closest('[data-list-search]') : null;
    if (input) applyListFilters(input.closest('[data-list]'));
});

document.addEventListener('click', function(e) {
    // "Ukryj „Nie masz”" (V42): pressed or not, then the list filtered again
    const library = e.target.closest('[data-list-library]');
    if (library) {
        const pressed = library.getAttribute('aria-pressed') !== 'true';
        library.setAttribute('aria-pressed', String(pressed));
        library.classList.toggle('active', pressed);
        applyListFilters(library.closest('[data-list]'));
        return;
    }

    // A filter button (the history): the server reads the entries of that kind, so the list is asked for again — in
    // place in the History tab (the button lights at once, and goes back if the answer does not come), by a page
    // load on the standalone page.
    const filter = e.target.closest('[data-list-filter]');
    if (filter) {
        const list = filter.closest('[data-list]');
        if (filter.classList.contains('active')) return;
        const value = filter.getAttribute('data-list-filter');
        if (historyReloader) {
            const before = list.querySelector('[data-list-filter].active');
            const buttons = list.querySelectorAll('[data-list-filter]');
            pressFilter(buttons, filter);
            historyReloader(null, value).then(function(replaced) {
                // The request failed (null: a newer one took over, and its answer decides): if the old list is still
                // the one on the screen, its button lights again
                if (replaced === false && list.isConnected && before) {
                    pressFilter(buttons, before);
                }
            });
        } else {
            keepForNextPage(list);
            window.location.href = historyPageUrl(null, value);
        }
        return;
    }

    // "Show more": a longer history of the kind that is chosen; the search text and the scroll position stay.
    const more = e.target.closest('[data-history-more]');
    if (more) {
        const limit = more.getAttribute('data-limit');
        const chosen = chosenFilter(more.closest('[data-list]'));
        if (historyReloader) {
            more.disabled = true;               // one request at a time
            historyReloader(limit, chosen).then(function() { more.disabled = false; }); // the History tab: replace in place
        } else {
            keepForNextPage(more.closest('[data-list]'));
            window.location.href = historyPageUrl(limit, chosen); // the standalone page
        }
    }
});

// The tables on the page as it loads: the queue on the dashboard, the history on the standalone page (with the search and the
// sort of the page before it, when "Show more" or a filter button loaded it).
initSortableHeaders(document.body);
restoreFromPreviousPage();
