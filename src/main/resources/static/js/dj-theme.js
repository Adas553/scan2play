// The day theme of the DJ's panel (css/dj-day.css): this device's choice, kept in its local storage — a DJ switches to "☀️" for a
// wedding's afternoon and back to "🌙" for the evening, on the laptop at the booth, whatever the phone of a co-organiser chose.
// Not the system's light / dark setting: a DJ's laptop is often light by day in the office, and the panel must be dark in the hall.
//
// Loaded in <head> without defer (fragments/components :: dj-head), so the theme is set before the first paint — no dark flash of a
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

    function apply(day) {
        if (day) {
            root.setAttribute('data-s2p-theme', 'day');
        } else {
            root.removeAttribute('data-s2p-theme');
        }
        var button = document.getElementById('themeToggle');
        if (button) button.setAttribute('aria-pressed', day ? 'true' : 'false');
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

    // Another tab of the panel switched: this one follows, so two tabs never disagree.
    window.addEventListener('storage', function (event) {
        if (event.key === KEY) apply(event.newValue === 'day');
    });
})();
