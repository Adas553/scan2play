// The guide's jump bar (templates/guide*.html, #guideJump): marks the section being read (aria-current), keeps its chip in sight
// in the bar's row on a phone, and opens a folded "Więcej" (.s2p-guide-more) that a link points into. Without the script the bar
// still jumps (plain anchors) and the folds open by a tap; only the mark is missing.
(function () {
    'use strict';
    const nav = document.getElementById('guideJump');
    if (!nav) return;
    const row = nav.querySelector('.s2p-chips') || nav;
    const links = Array.from(nav.querySelectorAll('a[href^="#"]'));
    const sections = links.map(function (a) { return document.getElementById(a.getAttribute('href').slice(1)); });
    // a chip tapped stays marked until the reader scrolls by themselves (a wheel, a touch, a key): a jump that ends
    // at the page's end (a short section near it, a tall screen) would mark the last section instead, and a smooth jump would
    // flicker through every section on its way
    let chosen = null;
    const FADE = 48;
    // the jumps slide smoothly (app.css) only once the reader has touched the page: the browser's own jump to a link's place (#deck
    // from the panel) is made while the page loads — after its load event in Chrome — and lands there at once, not after a slide
    // through the whole page
    const root = document.documentElement;
    ['wheel', 'pointerdown', 'keydown'].forEach(function (type) {
        window.addEventListener(type, function () {
            chosen = null;
            if (!root.classList.contains('s2p-guide-smooth')) root.classList.add('s2p-guide-smooth');
        }, {passive: true});
    });

    function current() {
        if (chosen) return chosen;
        const line = nav.getBoundingClientRect().bottom + 24;
        let found = null;
        sections.forEach(function (section) {
            if (section && section.getBoundingClientRect().top <= line) found = section;
        });
        // the page's end: the last section, however short
        const end = document.documentElement.scrollHeight - window.innerHeight;
        if (found && end > 0 && window.scrollY >= end - 2) found = sections[sections.length - 1];
        return found;
    }

    function mark() {
        const section = current();
        let on = null;
        links.forEach(function (a, i) {
            if (section && sections[i] === section) {
                on = a;
                if (a.getAttribute('aria-current') !== 'location') a.setAttribute('aria-current', 'location');
            } else if (a.hasAttribute('aria-current')) {
                a.removeAttribute('aria-current');
            }
        });
        // a phone's one row: the marked chip slid into sight (the row alone moves, never the page) — into its middle when it is under
        // a faded side (2.5rem of app.css at either end, kept 48 px here), where it is not yet readable; at the row's ends the
        // browser stops the slide, so the first and the last chip end where the row's padding begins
        if (on && row.scrollWidth > row.clientWidth) {
            const r = row.getBoundingClientRect();
            const c = on.getBoundingClientRect();
            if (c.left < r.left + FADE || c.right > r.right - FADE) {
                const to = Math.max(0, Math.min(row.scrollWidth - row.clientWidth,
                    row.scrollLeft + c.left - r.left - (r.width - c.width) / 2));
                if (Math.abs(to - row.scrollLeft) > 1) row.scrollLeft = to;
            }
        }
    }

    // a phone's one row: faded at the side where more chips are, as it has no scroll bar to show that it slides
    function edges() {
        const max = row.scrollWidth - row.clientWidth;
        const start = max > 1 && row.scrollLeft > 1;
        const end = max > 1 && row.scrollLeft < max - 1;
        if (row.classList.contains('s2p-guide-more-start') !== start) row.classList.toggle('s2p-guide-more-start', start);
        if (row.classList.contains('s2p-guide-more-end') !== end) row.classList.toggle('s2p-guide-more-end', end);
    }

    let queued = false;
    function later() {
        if (queued) return;
        queued = true;
        requestAnimationFrame(function () { queued = false; mark(); edges(); });
    }

    links.forEach(function (a, i) {
        a.addEventListener('click', function () { chosen = sections[i]; later(); });
    });
    window.addEventListener('scroll', later, {passive: true});
    window.addEventListener('resize', later);
    row.addEventListener('scroll', later, {passive: true});
    // the bar's own height, measured, is where a jump puts a heading (app.css --s2p-guide-jump-h): a third row (a longer name, text
    // made larger) would hide it behind the bar; 12 px of air under it
    if (window.ResizeObserver) {
        new ResizeObserver(function () {
            root.style.setProperty('--s2p-guide-jump-h', (nav.offsetHeight + 12) + 'px');
        }).observe(nav);
    }

    // a link into a fold (#guidePicture4, a jump from the panel): the fold opened, then the place shown under the bar
    function openTo() {
        let id;
        try {
            id = decodeURIComponent(location.hash.slice(1));
        } catch (e) {
            return;   // a broken %-code (a link cut in a messenger): no place to open — and the bar is still marked below
        }
        const target = id && document.getElementById(id);
        if (!target) return;
        const fold = target.closest('details.s2p-guide-more');
        if (fold && !fold.open) {
            fold.open = true;
            target.scrollIntoView();
        }
    }
    window.addEventListener('hashchange', openTo);
    openTo();
    mark();
    edges();
})();
