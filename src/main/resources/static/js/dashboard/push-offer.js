/**
 * "Powiadomienia o prośbach" above the queue: the offer to switch the notifications on for this device, at the place the DJ looks,
 * not only as the switch on "Ustawienia imprezy" (push.js). "Włącz" switches them on as that switch does (subscribeThisDevice: the
 * browser's own question comes from this click, as Safari wants); "Nie, dziękuję" or "✕" hides it on this device for good.
 *
 * Kept in this browser, not on the server: the notifications belong to a device — a DJ who switched them on on the laptop is asked
 * again on the phone. Shown only while the browser has not been asked yet (the permission "default"): once allowed or blocked, the
 * switch in the settings says the rest. Never where the browser cannot take them (an iPhone's Safari outside the Home Screen app:
 * "Panel jako aplikacja" says how, install-hint.js). The template renders it only with the server's keys, never in the demo; app.css
 * keeps it under the welcome and "Nowości" until they are closed; app.css keeps it off a queue with requests (never over a party's requests), not off an answer.
 *
 * Dependencies (DOM): <section id="pushOffer" hidden data-public-key> with #pushOfferOn, [data-push-offer-close] buttons,
 * [data-push-offer-ways] and its [data-push-offer-state] notes; #queueList.
 */
import { keyBytes, pushSupported, subscribeThisDevice } from './push.js';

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

    /** The card away, the focus on the queue under it (the button that had it is gone with the card). */
    function hide() {
        card.hidden = true;
        const queue = document.getElementById('queueList');
        if (queue) {
            queue.tabIndex = -1;
            queue.focus({ preventScroll: true });
        }
    }

    card.querySelectorAll('[data-push-offer-close]').forEach(function (button) {
        button.addEventListener('click', function () {
            remember();
            hide();
        });
    });

    on.addEventListener('click', function () {
        on.disabled = true;
        subscribeThisDevice(key).then(function (result) {
            if (result === 'default') {   // the browser's question closed without an answer: the offer stays
                on.disabled = false;
                return;
            }
            // on, blocked or failed: the note says what now, and the offer does not come back on this device
            remember();
            card.dataset.answered = '';   // app.css: the answer stays over requests that come meanwhile
            ways.classList.add('d-none');   // .d-flex outweighs [hidden]
            showState(result);
        });
    });
})();
