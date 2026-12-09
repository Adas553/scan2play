// The day theme of the DJ's panel (css/dj-day.css): this device's choice, kept in its local storage — a DJ switches to "☀️" for a
// wedding's afternoon and back to "🌙" for the evening, on the laptop at the booth, whatever the phone of a co-organiser chose.
// Not the system's light / dark setting: a DJ's laptop is often light by day in the office, and the panel must be dark in the hall.
//
// Loaded in <head> without defer (fragments/components :: dj-theme), so the theme is set before the first paint — no dark flash of a
// cream page. A file of its own, not an inline script, for the Content-Security-Policy. The button (#themeToggle in dj-nav) is
// wired on DOMContentLoaded; what it shows (☀️ or 🌙) follows the attribute in CSS, so it is right from the first paint too.
(function () {
    var KEY = 's2p-dj-theme';
    var root = document.documentElement;

    function stored() {
        try {
            return localStorage.getItem(KEY);
        } catch (e) {
            return null;   // storage blocked (a private window): the night, and the button still switches this page
        }
    }

    /** The phone's browser bar (<meta name="theme-color">, the dashboard and the settings): the page's own colour by day, not a dark
     *  bar over the cream. Read from the stylesheet's --s2p-bg, so it waits for dj-day.css (called again on load). */
    function paintBar(day) {
        var meta = document.querySelector('meta[name="theme-color"]');
        if (!meta) return;
        if (!meta.hasAttribute('data-night')) meta.setAttribute('data-night', meta.getAttribute('content'));
        var page = getComputedStyle(root).getPropertyValue('--s2p-bg').trim();
        meta.setAttribute('content', day && page ? page : meta.getAttribute('data-night'));
    }

    function apply(day) {
        if (day) {
            root.setAttribute('data-s2p-theme', 'day');
        } else {
            root.removeAttribute('data-s2p-theme');
        }
        var button = document.getElementById('themeToggle');
        if (button) {
            button.setAttribute('aria-pressed', day ? 'true' : 'false');
            // the tooltip names where a click goes (🌙 by day: back to the night); the name for a screen reader stays
            var title = button.getAttribute(day ? 'data-title-night' : 'data-title-day');
            if (title) button.title = title;
        }
        paintBar(day);
    }

    apply(stored() === 'day');

    document.addEventListener('DOMContentLoaded', function () {
        var button = document.getElementById('themeToggle');
        if (!button) return;
        apply(root.getAttribute('data-s2p-theme') === 'day');
        button.addEventListener('click', function () {
            var day = root.getAttribute('data-s2p-theme') !== 'day';
            apply(day);
            try {
                if (day) {
                    localStorage.setItem(KEY, 'day');
                } else {
                    localStorage.removeItem(KEY);
                }
            } catch (e) { /* storage blocked: this page only */ }
        });
    });

    window.addEventListener('load', function () {
        paintBar(root.getAttribute('data-s2p-theme') === 'day');
    });

    // Another tab of the panel switched: this one follows, so two tabs never disagree (a key of null: the storage was cleared).
    window.addEventListener('storage', function (event) {
        if (event.key === KEY || event.key === null) apply(stored() === 'day');
    });

    // A page brought back by "Wstecz" from the browser's back-forward cache missed the switch made meanwhile (a frozen page gets no
    // "storage"): it takes what the device chose now.
    window.addEventListener('pageshow', function (event) {
        if (event.persisted) apply(stored() === 'day');
    });
})();
