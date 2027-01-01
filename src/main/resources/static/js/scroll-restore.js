// Per-page scroll memory of the DJ pages (fragments/components.html, "dj-head"): loaded in <head> without defer, so
// it runs before the first paint. Hides the page, restores the scroll on DOMContentLoaded, then shows the page — no visible jump
// when the DJ switches between the panels. A file of its own, not an inline script, for the Content-Security-Policy (review 5.1).

// Hide page before first paint to prevent scroll restoration flash
document.documentElement.style.visibility = 'hidden';

// Safety net: reveal page even if DOMContentLoaded never fires
setTimeout(function() { document.documentElement.style.visibility = ''; }, 2000);

// A browser may refuse the session storage (a private window, storage blocked): the page shows at once, without its scroll memory —
// it stayed hidden for the 2 s of the safety net, with an error (review 2026-10-14).
document.addEventListener("DOMContentLoaded", function () {
    // pages at one address told apart by what follows it (an event's songs and its settings) name themselves
    var scrollKey = "scroll_" + (document.body.getAttribute("data-scroll-key") || window.location.pathname);
    var savedScroll = null;
    try {
        savedScroll = sessionStorage.getItem(scrollKey);
    } catch (e) { /* storage blocked: no memory */ }

    // A link with an anchor (…/dj/dashboard#queue-content, #top) says where to go: the browser scrolls there.
    if (savedScroll !== null && !window.location.hash) {
        window.scrollTo({ top: parseInt(savedScroll, 10), behavior: 'instant' });
    }
    // The answer of a form that reloads the page, shown under its button (settings.html, "Zmień hasło"): brought onto the screen
    // only when the place the page came back to leaves it below the edge (a phone's short screen).
    var answer = document.querySelector('[data-s2p-answer]');
    if (answer) answer.scrollIntoView({ block: 'nearest', behavior: 'instant' });

    document.documentElement.style.visibility = '';

    // "pagehide" too: Safari on an iPhone leaves a page without "beforeunload" — the page would come back at its top
    function remember() {
        try {
            sessionStorage.setItem(scrollKey, window.scrollY);
        } catch (e) { /* storage blocked: nothing remembered */ }
    }
    window.addEventListener("beforeunload", remember);
    window.addEventListener("pagehide", remember);
});
