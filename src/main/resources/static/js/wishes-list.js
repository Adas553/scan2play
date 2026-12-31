// An event's songs (wish-event.html), up to 500 of them.
//
// The long lists ([data-more-list]): the server shows the first data-shown rows, the rest hidden; "Pokaż więcej" shows data-step more
// (how many are left beside it), "Pokaż mniej" goes back to the first ones and brings its buttons back on the screen. How many are shown
// is remembered for the tab (session storage, by the page's address with its event, each list by its name — data-more-list): "Ukryj"
// loads the page again, and it must come back as long as it was, or scroll-restore.js would put the DJ somewhere else. A plain script at
// the end of the body: it runs before DOMContentLoaded, when scroll-restore.js puts the page back where it was.
//
// Which songs show (#wishFilter: all, "★ Wybrane", without the artist, not in the library) and the one looked for (#wishSearch): every
// song that fits, "Pokaż więcej" aside. Kept only over a page load one of the page's forms makes — a page opened anew shows all.
//
// ☆ ([data-wish-star]) is sent without a page load; a song no longer picked stays under "★ Wybrane" until another choice, so a tap by
// mistake is taken back where it was made.
//
// "Popraw" of a wish without its artist ([data-wish-correct]): the page's one form (#wishCorrectForm) put into that row, the guest's
// words in its field with the suggestions asked for at once (song-autocomplete.js) — often the song is the first of them; a second tap
// folds it away.
//
// [data-auto-submit]: a switch sends its form as soon as it is switched; the page loads again with the answer.
document.addEventListener('change', function (e) {
    if (e.target.matches('[data-auto-submit]')) e.target.form.requestSubmit();
});
(function () {
    var lists = Array.prototype.slice.call(document.querySelectorAll('[data-more-list]'));
    if (!lists.length) return;
    var key = 'more_' + location.pathname + location.search;
    var filter = document.getElementById('wishFilter');
    var search = document.getElementById('wishSearch');
    var none = document.getElementById('wishNone');
    var chosen = 'all';

    function rowsOf(list) {
        return Array.prototype.slice.call(list.querySelectorAll('ol > li, ul > li'));
    }

    function first(list) {
        return parseInt(list.getAttribute('data-shown'), 10) || 10;
    }

    /** The words as they are compared: "Małomiasteczkowy" is found by "malo". */
    function plain(text) {
        return text.toLowerCase().normalize('NFD').replace(/[\u0300-\u036f]/g, '').replace(/\u0142/g, 'l');
    }

    function words() {
        return search ? plain(search.value).split(/\s+/).filter(Boolean) : [];
    }

    function fits(row, looked) {
        if (chosen === 'starred' && row.getAttribute('data-starred') !== 'true' && !row.s2pJustUnpicked) return false;
        if (chosen === 'missing' && row.getAttribute('data-library') !== 'missing') return false;
        if (!looked.length) return true;
        var name = plain(row.querySelector('[data-wish-song]').textContent);
        return looked.every(function (word) { return name.indexOf(word) >= 0; });
    }

    /** The first {@code count} rows shown, the rest hidden; the buttons say what they would do. Chosen or looked for: all that fit. */
    function show(list, count) {
        var rows = rowsOf(list);
        var looked = words();
        var narrowed = chosen !== 'all' || looked.length > 0;
        count = Math.max(first(list), Math.min(count, rows.length));
        var fitting = 0;
        rows.forEach(function (row, i) {
            row.hidden = narrowed ? !fits(row, looked) : i >= count;
            if (!row.hidden) fitting++;
        });
        var more = list.querySelector('[data-more-show]');
        var fold = list.querySelector('[data-more-fold]');
        var left = rows.length - count;
        if (more) {
            more.hidden = narrowed || left <= 0;
            var says = more.querySelector('[data-more-left]');
            if (says) says.textContent = '(' + left + ')';
        }
        if (fold) fold.hidden = narrowed || count <= first(list);
        list.s2pShown = count;
        return fitting;
    }

    /** Both lists as chosen and looked for; a list with nothing to show goes with its heading. */
    function draw() {
        var fitting = 0;
        lists.forEach(function (list) {
            var section = list.closest('[data-wish-section]');
            var asked = !section || chosen === 'all' || (chosen === 'unnamed') === (section.getAttribute('data-wish-section') === 'unnamed');
            var here = show(list, list.s2pShown || first(list));
            if (section) section.hidden = !asked || here === 0;
            if (asked) fitting += here;
        });
        if (none) {
            var button = filter && filter.querySelector('[data-wish-filter="' + chosen + '"]');
            none.hidden = fitting > 0;
            none.textContent = fitting > 0 ? '' : !words().length && button && button.getAttribute('data-none') || none.getAttribute('data-none');
        }
        if (filter) filter.querySelectorAll('[data-wish-filter]').forEach(function (one) {
            var on = one.getAttribute('data-wish-filter') === chosen;
            one.classList.toggle('active', on);
            one.setAttribute('aria-pressed', String(on));
        });
    }

    var remembered = {};
    try {
        remembered = JSON.parse(sessionStorage.getItem(key) || '{}') || {};
    } catch (e) { /* storage blocked or a stray value: the first ones */ }

    /** A list's name in the memory: its own, so a list that appears later (the ones without an artist first, the named ones after) takes no other's. */
    function nameOf(list, i) {
        return list.getAttribute('data-more-list') || String(i);
    }

    if (filter) filter.hidden = false;
    if (search) search.hidden = false;
    if (filter && remembered.filter && filter.querySelector('[data-wish-filter="' + String(remembered.filter).replace(/\W/g, '') + '"]')) chosen = remembered.filter;
    if (search && typeof remembered.search === 'string') search.value = remembered.search;

    lists.forEach(function (list, i) {
        var kept = remembered[nameOf(list, i)];
        list.s2pShown = typeof kept === 'number' ? kept : first(list);
        list.addEventListener('click', function (e) {
            if (e.target.closest('[data-more-show]')) {
                var step = parseInt(e.target.closest('[data-more-show]').getAttribute('data-step'), 10) || 10;
                show(list, list.s2pShown + step);
            } else if (e.target.closest('[data-more-fold]')) {
                show(list, first(list));
                // the list is shorter now: its buttons brought to the middle of the screen — not left far below them
                var buttons = list.querySelector('[data-more-show]').parentElement;
                buttons.scrollIntoView({ block: 'center' });
            }
        });
    });
    draw();

    if (filter) filter.addEventListener('click', function (e) {
        var button = e.target.closest('[data-wish-filter]');
        if (!button) return;
        chosen = button.getAttribute('data-wish-filter');
        document.querySelectorAll('.s2p-wish-row').forEach(function (row) { row.s2pJustUnpicked = false; });
        draw();
    });
    if (search) search.addEventListener('input', draw);

    /** ☆ or ★ as the server keeps it now: the button, what its next tap sends, and how many are picked. */
    function starred(row, form, on) {
        var button = form.querySelector('button');
        row.setAttribute('data-starred', String(on));
        row.s2pJustUnpicked = !on;
        form.elements.on.value = String(!on);
        button.setAttribute('aria-pressed', String(on));
        button.textContent = on ? '\u2605' : '\u2606';
        var count = document.querySelector('[data-wish-starred-count]');
        if (count) count.textContent = String(document.querySelectorAll('.s2p-wish-row[data-starred="true"]').length);
    }

    var refused = document.getElementById('wishStarRefused');
    document.addEventListener('submit', function (e) {
        var form = e.target;
        if (!form.hasAttribute('data-wish-star') || e.defaultPrevented) return;
        e.preventDefault();
        if (form.s2pSending) return;
        form.s2pSending = true;
        var on = form.elements.on.value === 'true';
        fetch(form.action, {
            method: 'POST', headers: { 'X-Requested-With': 'fetch' }, body: new URLSearchParams(new FormData(form)), redirect: 'manual'
        }).then(function (response) {
            if (response.status === 204) {
                starred(form.closest('.s2p-wish-row'), form, on);
                if (refused) refused.hidden = true;
            } else {
                form.submit();   // signed out, Pro ended, the event deleted: the page that says so
            }
        }).catch(function () {
            if (refused) refused.hidden = false;
        }).then(function () { form.s2pSending = false; });
    });

    var form = document.getElementById('wishCorrectForm');
    document.addEventListener('click', function (e) {
        var button = e.target.closest('[data-wish-correct]');
        if (!button || !form) return;
        var opens = button.getAttribute('aria-expanded') !== 'true';
        document.querySelectorAll('[data-wish-correct]').forEach(function (one) {
            one.setAttribute('aria-expanded', String(opens && one === button));
        });
        form.hidden = !opens;
        if (!opens) return;
        button.closest('.s2p-wish-check').appendChild(form);
        form.elements.song.value = button.getAttribute('data-song');
        var field = form.elements.corrected;
        field.value = button.getAttribute('data-song');
        field.focus();
        field.dispatchEvent(new Event('input', { bubbles: true }));
    });

    var byForm = false;
    document.addEventListener('submit', function (e) { byForm = byForm || !e.defaultPrevented; });
    // "pagehide" too: Safari on an iPhone leaves a page without "beforeunload"
    function remember() {
        var kept = {};
        lists.forEach(function (list, i) { kept[nameOf(list, i)] = list.s2pShown; });
        if (byForm) {
            kept.filter = chosen;
            if (search) kept.search = search.value;
        }
        try {
            sessionStorage.setItem(key, JSON.stringify(kept));
        } catch (e) { /* storage blocked: nothing remembered */ }
    }
    window.addEventListener('beforeunload', remember);
    window.addEventListener('pagehide', remember);
})();
