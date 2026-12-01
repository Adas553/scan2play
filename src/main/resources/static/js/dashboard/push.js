/**
 * NOTIFICATIONS ON THIS DEVICE — the switch "🔔 Powiadomienia na tym urządzeniu" (Web Push).
 *
 * On: the browser asks the DJ for the permission, registers the service worker (/sw.js, scope /dj/), subscribes to its push service
 * with the server's key (data-public-key) and gives the subscription to the server (POST /dj/push/subscribe); off: the server forgets
 * it (POST /dj/push/unsubscribe) and the browser drops it. The permission and the subscription belong to this browser on this
 * device — a phone and a laptop are switched on separately.
 *
 * Shown only when the server has the keys (the template renders #pushSettings with them). Where the browser cannot take
 * notifications, the switch stays off with the reason: an iPhone outside the Home Screen app (Safari gives push only to a site added
 * to the Home Screen), a blocked permission, a browser without push.
 *
 * The panel's offer above the queue (push-offer.js) switches them on the same way: subscribeThisDevice.
 *
 * Dependencies (DOM): <div id="pushSettings" data-public-key>, <input id="pushToggle">, its [data-push-state] notes.
 */
import { csrfHeaders, isInstalledApp, isIos } from './common.js';

const section = document.getElementById('pushSettings');
const toggle = document.getElementById('pushToggle');

/** Shows the note of one state (or none) and hides the others. */
function showState(state) {
    section.querySelectorAll('[data-push-state]').forEach(function (note) {
        note.classList.toggle('d-none', note.dataset.pushState !== state);
    });
}

/** Whether this browser can take notifications at all (an iPhone's Safari outside the Home Screen app cannot). */
export function pushSupported() {
    return 'serviceWorker' in navigator && 'PushManager' in window && 'Notification' in window;
}

/**
 * The note for blocked notifications: 'denied-app' in the app opened from a phone's Home Screen — it has no address bar and no
 * padlock, they are unblocked in the phone's settings —, else 'denied' (the browser's padlock).
 */
export function deniedNote() {
    return isInstalledApp() && (isIos() || /Android/.test(navigator.userAgent)) ? 'denied-app' : 'denied';
}

/** The service worker's registration for the dashboard's pages (registering it again gives the same one). */
function registerWorker() {
    return navigator.serviceWorker.register('/sw.js', { scope: '/dj/' })
        .then(function () { return navigator.serviceWorker.ready; });
}

/** The VAPID public key (base64url) as the bytes PushManager.subscribe wants. */
export function keyBytes(base64Url) {
    const base64 = (base64Url + '='.repeat((4 - base64Url.length % 4) % 4)).replace(/-/g, '+').replace(/_/g, '/');
    return Uint8Array.from(atob(base64), function (c) { return c.charCodeAt(0); });
}

function sameKey(subscription, key) {
    const own = subscription.options && subscription.options.applicationServerKey;
    if (!own) return true;   // a browser that does not tell: assume it is ours
    const a = new Uint8Array(own);
    return a.length === key.length && a.every(function (b, i) { return b === key[i]; });
}

function post(url, body) {
    return fetch(url, {
        method: 'POST',
        headers: Object.assign({ 'Content-Type': 'application/json' }, csrfHeaders()),
        body: JSON.stringify(body)
    }).then(function (response) {
        if (!response.ok) throw new Error('HTTP ' + response.status);
    });
}

/**
 * Switches the notifications on for this device: the permission, the subscription with the server's key ({@code key}, bytes), the
 * server told. To be called first thing in a click — Safari asks for the permission only inside the user's gesture. Resolves to
 * 'on', 'denied', 'default' (the question closed without an answer) or 'error' (nothing is left subscribed then); never rejects.
 */
export async function subscribeThisDevice(key) {
    // The worker registered while the DJ reads the question, not after the answer: on the panel it is not registered yet, and its
    // first registration would stand between the DJ's tap and the subscription (an iPhone's app wants them close). Registering needs
    // no gesture and the question is still asked in this same click; a failed registration is said only once the permission is there.
    const registering = registerWorker();
    registering.catch(function () {});
    let permission;
    try {
        permission = await Notification.requestPermission();
    } catch (e) {
        return 'error';   // the question itself failed: a rejection here would leave the caller's button disabled for good
    }
    if (permission !== 'granted') return permission === 'denied' ? 'denied' : 'default';
    let subscription = null;
    try {
        const registration = await registering;
        subscription = await registration.pushManager.subscribe({ userVisibleOnly: true, applicationServerKey: key });
        await post('/dj/push/subscribe', subscription.toJSON());
        return 'on';
    } catch (e) {
        if (subscription) subscription.unsubscribe().catch(function () {});
        return 'error';
    }
}

async function switchOn(key) {
    const result = await subscribeThisDevice(key);
    toggle.checked = result === 'on';
    showState(result === 'on' || result === 'default' ? null : result === 'denied' ? deniedNote() : result);
}

async function switchOff(registration) {
    const subscription = await registration.pushManager.getSubscription();
    if (subscription) {
        await post('/dj/push/unsubscribe', { endpoint: subscription.endpoint }).catch(function () {});
        await subscription.unsubscribe().catch(function () {});
    }
    showState(null);
}

async function init() {
    section.hidden = false;
    if (!pushSupported()) {
        showState(isIos() && !isInstalledApp() ? 'ios' : 'unsupported');
        return;
    }
    const key = keyBytes(section.dataset.publicKey);
    const registration = await registerWorker();

    let subscription = await registration.pushManager.getSubscription();
    if (subscription && !sameKey(subscription, key)) {
        // The server's key changed: this subscription can no longer be sent to
        await subscription.unsubscribe().catch(function () {});
        subscription = null;
    }
    if (subscription && Notification.permission === 'granted') {
        // Tell the server again: it may have forgotten it (a 410 once), or another DJ logged in on this browser since
        post('/dj/push/subscribe', subscription.toJSON()).catch(function () {});
    }
    toggle.checked = Boolean(subscription) && Notification.permission === 'granted';
    toggle.disabled = false;
    showState(Notification.permission === 'denied' ? deniedNote() : null);

    toggle.addEventListener('change', function () {
        toggle.disabled = true;
        (toggle.checked ? switchOn(key) : switchOff(registration))
            .finally(function () { toggle.disabled = false; });
    });
}

if (section && toggle) {
    init().catch(function () {
        toggle.checked = false;
        showState('unsupported');
    });
}
