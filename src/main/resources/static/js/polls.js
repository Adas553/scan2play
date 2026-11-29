// The DJ's page of "Pytanie do gości" (polls.html, DjPollsController): the results of the question asked now fetched again every few
// seconds while the page is shown — the guests' answers come in as the DJ watches. Put in place only when they changed; a failed fetch
// keeps them as they were. The login ended (the answer a redirect): no more asking. The question ended meanwhile (someone of the
// staff on another phone, or by itself): the page again, as it is now. And "Anuluj" of a card's folded form. A file of its own for the
// Content-Security-Policy.
(function () {
    // "Anuluj" of a card's "Edytuj" / "Popraw jako nowe" (a reset button: without the script the words go back at least): the form
    // folds back, the words as they were, the focus on its button — nothing else moves.
    document.addEventListener('click', function (e) {
        const close = e.target.closest('[data-poll-change-close]');
        if (!close) return;
        const fold = close.closest('details');
        if (!fold) return;
        // after the reset has put the words back (the click's default comes after this listener)
        setTimeout(function () {
            fold.open = false;
            const summary = fold.querySelector('summary');
            if (summary) summary.focus({ preventScroll: true });
        }, 0);
    });

    // "Zgadnij piosenkę" (V87) in a question's form: the right answer's choice names the answers as they are typed ("Odpowiedź 2:
    // Wehikuł czasu"), and with one picked the results' choice is off — a guessing game shows its numbers when it ends, with the answer (the
    // server ignores the choice then too; a disabled field is not sent).
    function syncCorrect(form) {
        const correct = form.querySelector('.s2p-poll-correct-select');
        if (!correct) return;
        const answers = form.querySelectorAll('input[name="answer"]');
        Array.from(correct.options).forEach(function (option) {
            const field = answers[Number(option.value)];
            if (option.value === '' || !field || !option.dataset.label) return;
            const typed = field.value.trim();
            option.textContent = typed ? option.dataset.label + ': ' + typed : option.dataset.label;
        });
        const results = form.querySelector('.s2p-poll-results-select');
        if (results) results.disabled = correct.value !== '';
    }
    document.querySelectorAll('form').forEach(function (form) {
        if (!form.querySelector('.s2p-poll-correct-select')) return;
        syncCorrect(form);
        form.addEventListener('input', function () { syncCorrect(form); });
        form.addEventListener('change', function () { syncCorrect(form); });
        // "Anuluj" (a reset): after the fields went back
        form.addEventListener('reset', function () { setTimeout(function () { syncCorrect(form); }, 0); });
    });

    const EVERY_MS = 3000;
    const live = document.querySelector('[data-poll-live]');
    if (!live) return;
    let last = null;
    let timer = null;

    async function refresh() {
        if (document.visibilityState !== 'visible' || timer === null) return;
        try {
            const response = await fetch(live.dataset.pollLive, { headers: { 'Accept': 'text/html' }, cache: 'no-store' });
            if (response.redirected) {
                clearInterval(timer);
                timer = null;
                return;
            }
            if (!response.ok) return;
            const html = (await response.text()).trim();
            const template = document.createElement('template');
            template.innerHTML = html;
            if (!template.content.querySelector('.s2p-poll-results')) return;
            if (template.content.querySelector('[data-poll-ended]')) {
                clearInterval(timer);
                timer = null;
                window.location.reload();
                return;
            }
            if (html === last) return;
            last = html;
            live.replaceChildren(template.content);
        } catch (e) {
            // offline for a moment: the results stay, the next fetch tries again
        }
    }

    timer = setInterval(refresh, EVERY_MS);
    document.addEventListener('visibilitychange', refresh);
})();
