// "POWIADOMIENIA O PROŚBACH" above the queue (js/dashboard/push-offer.js): the offer to switch the notifications on for this device,
// shown while the browser has not been asked (the permission "default") and until "Nie, dziękuję" on this device (localStorage). "Włącz"
// does what the switch on "Ustawienia imprezy" does (push.js's subscribeThisDevice). The browser's side — the permission, the service
// worker, its PushManager — is the stand-in of scenarios/push.js (every scenario named "push-…"); the page, the scripts and their
// requests to the server are real. The other scenarios
// never see the offer (dismissed below before the page's modules run).
(function () {
    const scenarioName = new URLSearchParams(location.search).get('scenario') || '';
    if (scenarioName.indexOf('push-offer-') !== 0) {
        // Every other scenario: the offer away, as after "Nie, dziękuję" — the run's headless Chrome has not been asked either, and the
        // offer would move the layouts the other scenarios measure
        try { localStorage.setItem('scan2play.pushOfferDismissed', '1'); } catch (e) { /* the offer shows then */ }
        return;
    }

    // Before the page's modules run (classic scripts at the end of <body> come first)
    if (scenarioName === 'push-offer-dismissed-before') {
        try { localStorage.setItem('scan2play.pushOfferDismissed', '1'); } catch (e) { /* the step below fails then */ }
    }
    if (scenarioName === 'push-offer-iphone-tab') {
        delete window.PushManager;   // Safari on an iPhone, in a tab: push only for the Home Screen app
    }

    const SUBSCRIBE = 'POST /dj/push/subscribe';
    const shows = function (el) { return !!el && el.checkVisibility(); };
    const card = function () { return document.getElementById('pushOffer'); };
    const on = function () { return document.getElementById('pushOfferOn'); };
    const notes = function () {
        return Array.from(card().querySelectorAll('[data-push-offer-state]')).filter(shows)
            .map(function (note) { return note.dataset.pushOfferState; });
    };
    const remembered = function () {
        try { return localStorage.getItem('scan2play.pushOfferDismissed'); } catch (e) { return 'storage blocked'; }
    };
    const tooSmall = function (root) {
        return Array.from(root.querySelectorAll('a.btn, button'))
            .filter(function (el) { return el.checkVisibility(); })
            .filter(function (el) { return el.getBoundingClientRect().height < 44 - 0.5; })
            .map(function (el) { return (el.id || el.textContent.trim().slice(0, 20)) + ' ' + Math.round(el.getBoundingClientRect().height) + 'px'; });
    };
    // the offer waits for an empty queue: the page comes with the rendered rows, the first poll empties it
    const ready = function (t) { return t.waitFor(function () { return shows(card()); }, 'the offer', 8000); };

    S2P.scenario({
        name: 'push-offer-turn-on',
        title: 'a phone not asked yet: "Powiadomienia o prośbach" above the queue, an outline button — "Drukuj" the one action —; "Włącz" asks once, subscribes with the server\'s key, tells the server, says where to turn them off, and does not come back',
        viewport: '390,844',
        setup: { queue: [] },
        run: async function (t) {
            await ready(t);
            await t.waitFor(function () { return shows(document.getElementById('queueEmpty')); }, 'the empty queue', 8000);
            t.step('its heading', card().querySelector('h2').textContent.trim(), 'Powiadomienia o prośbach');
            t.check('above the queue', card().getBoundingClientRect().bottom <= document.getElementById('queueList').getBoundingClientRect().top);
            const actions = Array.from(document.querySelectorAll('.btn-action')).filter(shows).map(function (el) { return el.textContent.trim(); });
            t.step('one action in view, "Drukuj …"', actions.length === 1 && actions[0].startsWith('Drukuj'), true);
            t.step('a thumb\'s target, each', tooSmall(card()), []);
            t.step('nothing asked yet', [S2P_PUSH.permissionAsked, await t.stand.count(SUBSCRIBE)], [0, 0]);
            t.step('nothing wider than the screen', document.documentElement.scrollWidth <= document.documentElement.clientWidth, true);

            on().click();
            await t.waitFor(function () { return notes().length > 0; }, 'the answer', 3000);
            t.step('the permission asked once', S2P_PUSH.permissionAsked, 1);
            t.step('the service worker registered while the browser asks, not after the answer', S2P_PUSH.registeredWhenAsked, true);
            t.check('subscribed with the server\'s key (65 bytes, uncompressed point)',
                !!S2P_PUSH.subscribedWith && S2P_PUSH.subscribedWith.length === 65 && S2P_PUSH.subscribedWith[0] === 4);
            const sent = await t.stand.requests(SUBSCRIBE);
            t.step('the server is given the subscription', sent.length === 1 && sent[0].q.endpoint, 'https://fcm.googleapis.com/fcm/send/scenario-device');
            t.step('the note: on, and where to turn them off', notes(), ['on']);
            t.check('… naming "To urządzenie"', card().querySelector('[data-push-offer-state="on"]').textContent.includes('„To urządzenie”'));
            t.step('"Włącz" and "Nie, dziękuję" gone', [shows(on()), shows(document.getElementById('pushOfferLater'))], [false, false]);
            t.step('the focus on the note, not lost with "Włącz"', document.activeElement === card().querySelector('[data-push-offer-state="on"]'), true);
            t.step('not offered again on this device', remembered(), '1');
            const go = card().querySelector('[data-push-offer-state="on"] a');
            t.step('… a link to that card', go && new URL(go.href).hash, '#deviceCard');
            t.step('… in the card\'s link colour, as "Nie, dziękuję", not the browser\'s blue', getComputedStyle(go).color,
                getComputedStyle(document.getElementById('pushOfferLater')).color);
            await t.stand.config({ queue: [{ id: 7, name: 'Wilki - Baśka', url: '' }] });
            await t.waitFor(function () { return !!document.querySelector('#song-list > tr[data-song-id]'); }, 'a request', 8000);
            // the first request is what the DJ was told about: the note has said its piece, and does not stand over the party's requests
            t.step('the first request: the note gone for good', [shows(card()), card().hidden], [false, true]);
            t.check('the focus not lost with it', document.activeElement !== document.body);
            await t.stand.config({ queue: [] });
            await t.waitFor(function () { return shows(document.getElementById('queueEmpty')); }, 'the empty queue again', 8000);
            t.step('… not back over an empty queue', shows(card()), false);
        }
    });

    S2P.scenario({
        name: 'push-offer-not-now',
        title: '"Nie, dziękuję": the offer gone at once, the focus on the queue, remembered on this device; nothing asked, nothing sent',
        run: async function (t) {
            await ready(t);
            document.getElementById('pushOfferLater').click();
            t.step('gone at once', shows(card()), false);
            t.check('the focus on the queue, not lost', document.activeElement !== document.body && document.getElementById('queueList').contains(document.activeElement));
            t.step('remembered on this device', remembered(), '1');
            t.step('nothing asked or sent', [S2P_PUSH.permissionAsked, await t.stand.count(SUBSCRIBE)], [0, 0]);
        }
    });

    S2P.scenario({
        name: 'push-offer-blocked',
        title: '"Włącz", and the DJ blocks them: the note how to unblock, nothing subscribed or sent, not offered again',
        run: async function (t) {
            S2P_PUSH.answer = 'denied';
            await ready(t);
            on().click();
            await t.waitFor(function () { return notes().length > 0; }, 'the answer', 3000);
            t.step('the note says they are blocked', notes(), ['denied']);
            const note = card().querySelector('[data-push-offer-state="denied"]');
            t.check('… and, unblocked, where to turn them on', note.textContent.includes('potem włącz je') && note.textContent.includes('„To urządzenie”'));
            t.step('… a link to that card', note.querySelector('a') && new URL(note.querySelector('a').href).hash, '#deviceCard');
            t.step('nothing subscribed or sent', [S2P_PUSH.subscribedWith, await t.stand.count(SUBSCRIBE)], [null, 0]);
            t.step('not offered again on this device', remembered(), '1');
            await t.stand.config({ queue: [{ id: 7, name: 'Wilki - Baśka', url: '' }] });
            await t.waitFor(function () { return !!document.querySelector('#song-list > tr[data-song-id]'); }, 'a request', 8000);
            t.step('the answer stays over a request that came: there is still something to do', shows(card()), true);
            card().querySelector('.btn-close').click();
            t.step('"✕" closes the note', shows(card()), false);
        }
    });

    S2P.scenario({
        name: 'push-offer-blocked-in-the-app',
        title: '"Włącz" in the iPhone\'s app, and the DJ blocks them: the note sends to the phone\'s settings, not to an address bar the app has not',
        viewport: '390,844',
        setup: { queue: [] },
        run: async function (t) {
            S2P_PUSH.answer = 'denied';
            await ready(t);
            on().click();
            await t.waitFor(function () { return notes().length > 0; }, 'the answer', 3000);
            t.step('the note for the app', notes(), ['denied-app']);
            const note = card().querySelector('[data-push-offer-state="denied-app"]');
            t.check('… the phone\'s settings, then the switch', note.textContent.includes('ustawieniach telefonu') && note.textContent.includes('potem włącz je'));
            t.step('… a link to that card', note.querySelector('a') && new URL(note.querySelector('a').href).hash, '#deviceCard');
            t.step('the focus on the note', document.activeElement === note, true);
        }
    });

    S2P.scenario({
        name: 'push-offer-request-while-asking',
        title: 'a request comes while the browser asks: the offer stays under the question (no jump under the DJ\'s finger); closed unanswered, it waits for an empty queue again',
        viewport: '390,844',
        setup: { queue: [] },
        run: async function (t) {
            S2P_PUSH.answer = 'wait';
            await ready(t);
            on().click();
            await t.waitFor(function () { return typeof S2P_PUSH.answerNow === 'function'; }, 'the question', 3000);
            await t.stand.config({ queue: [{ id: 7, name: 'Wilki - Baśka', url: '' }] });
            await t.waitFor(function () { return !!document.querySelector('#song-list > tr[data-song-id]'); }, 'a request', 8000);
            t.step('the offer stays while the browser asks', shows(card()), true);
            S2P_PUSH.answerNow('default');
            await t.waitFor(function () { return !on().disabled; }, 'the question closed', 3000);
            t.step('closed unanswered: it waits for an empty queue', shows(card()), false);
        }
    });

    S2P.scenario({
        name: 'push-offer-question-closed',
        title: '"Włącz", and the browser\'s question closed without an answer: the offer stays, "Włącz" works again, nothing remembered',
        run: async function (t) {
            S2P_PUSH.answer = 'default';
            await ready(t);
            on().click();
            await t.waitFor(function () { return S2P_PUSH.permissionAsked === 1 && !on().disabled; }, 'the answer', 3000);
            t.step('the offer stays, no note', [shows(card()), shows(on()), notes()], [true, true, []]);
            t.step('nothing remembered', remembered(), null);
        }
    });

    S2P.scenario({
        name: 'push-offer-question-fails',
        title: '"Włącz", and the browser\'s question itself fails: the error note, "Włącz" not left disabled for good',
        run: async function (t) {
            S2P_PUSH.answer = 'throw';
            await ready(t);
            on().click();
            await t.waitFor(function () { return notes().length > 0; }, 'the answer', 3000);
            t.step('the error note', notes(), ['error']);
            t.step('nothing subscribed or sent', [S2P_PUSH.subscribedWith, await t.stand.count(SUBSCRIBE)], [null, 0]);
        }
    });

    S2P.scenario({
        name: 'push-offer-server-refuses',
        title: '"Włącz", and the server refuses the subscription: the browser drops it, the note sends to "Ustawienia imprezy"',
        setup: { pushStatus: 400 },
        run: async function (t) {
            await ready(t);
            on().click();
            await t.waitFor(function () { return notes().length > 0; }, 'the answer', 3000);
            t.step('the error note', notes(), ['error']);
            t.step('the browser drops the subscription the server did not take', S2P_PUSH.unsubscribed, 1);
        }
    });

    S2P.scenario({
        name: 'push-offer-narrow-phone',
        title: 'a 320 px phone: the heading one line, "✕" off it, "Włącz" the card\'s width, nothing wider than the screen',
        viewport: '320,700',
        run: async function (t) {
            await ready(t);
            const title = card().querySelector('h2');
            t.step('the heading one line', Math.round(title.getBoundingClientRect().height / parseFloat(getComputedStyle(title).lineHeight)), 1);
            const range = document.createRange();
            range.selectNodeContents(title);
            const x = range.getBoundingClientRect(), y = card().querySelector('.btn-close').getBoundingClientRect();
            t.check('"✕" off the heading', x.right <= y.left || x.bottom <= y.top);
            t.check('"Włącz" the card\'s width', Math.abs(on().getBoundingClientRect().width - on().parentElement.getBoundingClientRect().width) < 1);
            t.step('nothing wider than the screen', document.documentElement.scrollWidth <= document.documentElement.clientWidth, true);
        }
    });

    S2P.scenario({
        name: 'push-offer-not-over-requests',
        title: 'requests in the queue: no offer over them (it waits for an empty queue, as "Panel jako aplikacja"); it comes when the queue is empty again',
        setup: { queue: [{ id: 3, name: 'Wilki - Baśka', url: '' }] },
        run: async function (t) {
            await t.waitFor(function () { return !card().hidden; }, 'the script', 4000);
            await t.sleep(600);
            t.step('not over the requests', shows(card()), false);
            await t.stand.config({ queue: [] });
            await t.waitFor(function () { return shows(card()); }, 'the offer over an empty queue', 8000);
        }
    });

    // One card at a time, without a reload: the offer waits under the welcome / the news and comes the moment it is closed
    // (as "Panel jako aplikacja" does) — a DJ seldom reloads the panel, the queue refreshes itself
    const afterTheCard = function (cardId, closeSelector) {
        return async function (t) {
            const first = document.getElementById(cardId);
            await t.waitFor(function () { return shows(first) && shows(document.getElementById('queueEmpty')); }, 'the first card', 8000);
            t.step('rendered, waiting under the first card', [!!card(), shows(card())], [true, false]);
            first.querySelector(closeSelector).click();
            t.step('the first card gone', shows(first), false);
            t.step('the offer at once, no reload', shows(card()), true);
            t.check('above the queue', card().getBoundingClientRect().bottom <= document.getElementById('queueList').getBoundingClientRect().top);
        };
    };
    S2P.scenario({
        name: 'push-offer-after-the-welcome',
        title: 'a new organiser: the offer waits while "Pierwszy raz?" shows, and comes the moment it is closed, without a reload',
        page: 'dashboard-welcome',
        setup: { queue: [] },
        run: afterTheCard('welcomeCard', 'button[data-welcome-close].btn-close')
    });
    S2P.scenario({
        name: 'push-offer-after-the-news',
        title: '"Nowości" first: the offer waits under it, and comes the moment it is closed, without a reload',
        page: 'dashboard-news',
        setup: { queue: [] },
        run: afterTheCard('newsCard', '[data-news-close]')
    });

    S2P.scenario({
        name: 'push-offer-before-the-install-hint',
        title: 'a phone whose browser offers the app: "Panel jako aplikacja" waits while the offer shows, and comes once it is closed',
        viewport: '390,844',
        setup: { queue: [] },
        run: async function (t) {
            const hint = document.getElementById('installHint');
            window.dispatchEvent(new Event('beforeinstallprompt'));   // the browser offers the app: install-hint.js shows the hint
            await ready(t);
            t.step('the hint waits under the offer', [hint.hidden, shows(hint)], [false, false]);
            document.getElementById('pushOfferLater').click();
            t.step('the offer closed: the hint comes', shows(hint), true);
        }
    });

    // Over an empty queue: with requests the offer waits anyway (app.css), and these steps would pass whatever the script did
    const notShown = function (why) {
        return async function (t) {
            await t.waitFor(function () { return shows(document.getElementById('queueEmpty')); }, 'the empty queue', 8000);
            await t.sleep(300);
            t.step('rendered, but not shown: ' + why, [!!card(), shows(card())], [true, false]);
        };
    };
    S2P.scenario({ name: 'push-offer-asked-before', title: 'a browser that answered the question before: no offer', setup: { queue: [] },
        run: notShown('asked before') });
    S2P.scenario({ name: 'push-offer-dismissed-before', title: '"Nie, dziękuję" on this device before: no offer', setup: { queue: [] },
        run: notShown('"Nie, dziękuję" before') });
    S2P.scenario({ name: 'push-offer-iphone-tab', title: 'an iPhone\'s Safari in a tab (no push there): no offer — "Panel jako aplikacja" says how',
        setup: { queue: [] }, run: notShown('no push here') });
})();
