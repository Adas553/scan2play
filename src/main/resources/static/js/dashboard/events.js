/**
 * The events the dashboard's modules tell each other with — the whole contract between them in one place, instead of functions put
 * on `window` and called after a `typeof … === 'function'`, where a typo switches a feature off without a word. An event is a
 * CustomEvent on `document`; nobody listening is fine.
 */
export const EVENTS = Object.freeze({
    /**
     * The DJ changed the guest queue here (a song played, skipped or put back, the queue cleared). Dashboard: fetch the queue now,
     * not in 3 s.
     */
    GUEST_QUEUE_CHANGED: 's2p:guest-queue-changed',
    /** The DJ changed the history here (a skipped request put back in the queue, the history cleared). The History tab: fetch the list again. */
    HISTORY_CHANGED: 's2p:history-changed',
    /**
     * The queue's poll answered with tonight's plan's version (`version`, the X-Plan-Tonight header; "-" for none). plan-card.js:
     * a version other than the page's says the plan changed since.
     */
    PLAN_TONIGHT: 's2p:plan-tonight',
    /**
     * A form sent in the background (forms.js) was refused by the server or never reached it (`form`): nothing was done.
     * queue-keys.js: a request sent with Enter / S may be sent again.
     */
    FORM_REFUSED: 's2p:form-refused'
});

export function emit(name, detail) {
    document.dispatchEvent(new CustomEvent(name, { detail: detail || {} }));
}

export function on(name, handler) {
    document.addEventListener(name, function (e) { handler(e.detail || {}); });
}
