/**
 * "Powiadomienia o prośbach" above the queue: the offer to switch the notifications on for this device, at the place the DJ looks,
 * not only as the switch on "Ustawienia imprezy" (push.js). "Włącz" switches them on as that switch does (subscribeThisDevice: the
 * browser's own question comes from this click, as Safari wants); "Nie, dziękuję" or "✕" hides it on this device for good.
 *
 * Kept in this browser, not on the server: the notifications belong to a device — a DJ who switched them on on the laptop is asked
 * again on the phone. Shown only while the browser has not been asked yet (the permission "default"): once allowed or blocked, the
 * switch in the settings says the rest. Never where the browser cannot take them (an iPhone's Safari outside the Home Screen app:
 * "Panel jako aplikacja" says how, install-hint.js). The template renders it only with the server's keys, never in the demo.
 * app.css keeps it under the welcome and "Nowości" and off a queue with requests — but not while the browser asks (data-asking)
 * nor once answered (data-answered): a note that asks for something (blocked, failed) stays; "✓ on" goes with the first request.
 *
 * Dependencies (DOM): <section id="pushOffer" hidden data-public-key> with #pushOfferOn, [data-push-offer-close] buttons,
 * [data-push-offer-ways] and its [data-push-offer-state] notes; #queueList with #song-list.
 */
import { deniedNote, keyBytes, pushSupported, subscribeThisDevice } from './push.js';

const KEY = 'scan2play.pushOfferDismissed';

(function initPushOffer() {
    const card = document.getElementById('pushOffer');
    if (!card || !pushSupported() || Notification.permission !== 'default') return;
    try {
        if (localStorage.getItem(KEY) === '1') return;
    } catch (e) { /* storage blocked: the offer shows, "Nie, dziękuję" hides it for this page */ }

    let key;
    try {
        key = keyBytes(card.dataset.publicKey);
    } catch (e) {
        return;   // a key that is not base64url: "Włącz" could only fail
    }
    const on = document.getElementById('pushOfferOn');
    const ways = card.querySelector('[data-push-offer-ways]');
    const queue = document.getElementById('queueList');
    card.hidden = false;

    /** Shows the note of {@code state} and gives it the focus: the button that had it is gone, the note is what to read now. */
    function showState(state) {
        card.querySelectorAll('[data-push-offer-state]').forEach(function (note) {
            note.hidden = note.dataset.pushOfferState !== state;
            if (!note.hidden) {
                note.tabIndex = -1;
                note.focus({ preventScroll: true });
            }
        });
    }

    function remember() {
        try {
            localStorage.setItem(KEY, '1');
        } catch (e) { /* storage blocked: only this page remembers */ }
    }

    /**
     * The card away, the focus on the queue under it: always after the DJ's own "✕" (the button that had it is gone with the card —
     * Safari does not focus a clicked button, so it is not asked); else only a focus that was inside the card, never one taken from
     * elsewhere (the search field, a request).
     */
    function hide(always) {
        const hadFocus = always || card.contains(document.activeElement);
        card.hidden = true;
        if (hadFocus && queue) {
            queue.tabIndex = -1;
            queue.focus({ preventScroll: true });
        }
    }

    /** "✓ on" has said its piece once the first request comes (its notification with it): gone, not standing over the requests. */
    function leaveAtTheFirstRequest() {
        if (!queue) return;
        const gone = function () {
            if (!queue.querySelector('#song-list > tr[data-song-id]')) return false;
            hide(false);
            return true;
        };
        if (gone()) return;
        const watch = new MutationObserver(function () {
            if (gone()) watch.disconnect();
        });
        watch.observe(queue, { childList: true, subtree: true });   // the poll replaces the queue's rows
    }

    card.querySelectorAll('[data-push-offer-close]').forEach(function (button) {
        button.addEventListener('click', function () {
            remember();
            hide(true);
        });
    });

    on.addEventListener('click', function () {
        on.disabled = true;
        card.dataset.asking = '';   // app.css: not taken away from under the browser's question by a request that comes
        subscribeThisDevice(key).then(function (result) {
            delete card.dataset.asking;
            if (result === 'default') {   // the browser's question closed without an answer: the offer stays
                on.disabled = false;
                return;
            }
            // on, blocked or failed: the note says what now, and the offer does not come back on this device
            remember();
            card.dataset.answered = '';
            ways.classList.add('d-none');   // .d-flex outweighs [hidden]
            showState(result === 'denied' ? deniedNote() : result);
            if (result === 'on') leaveAtTheFirstRequest();
        });
    });
})();
