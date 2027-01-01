# Browser tests of the DJ dashboard

The dashboard's real modules (`js/dashboard/*.js`, once one `dashboard.js` — older notes in the scenarios still name it), running on
the **real rendered `dashboard.html`** in a headless Chrome, against a small stand-in for the server; and the guest page and the QR
print page under the real Content-Security-Policy. No Node, no new dependency — Python 3 (standard library only), the Java that `mvnw`
uses, and Chrome or Edge.

```
python src/test/browser/run.py                 # every scenario
python src/test/browser/run.py tabs            # one, or several, by name
python src/test/browser/run.py --list
python src/test/browser/run.py --no-render     # a quick loop while editing scenarios: copy the repo, skip Maven
python src/test/browser/run.py --clean         # start from an empty work directory (a full build)
python src/test/browser/run.py --no-sandbox    # Chrome without its sandbox: for a CI runner that forbids it (see "In CI")
python src/test/browser/run.py --jobs 1        # one scenario at a time (default 3 at once, each with its own browser and stand-in server)
```

The whole suite takes about 7 minutes on four cores, three scenarios at once (18 one at a time): most of a scenario's time is waiting
for a page's real timers (the queue polled every 3 s, the kiosk's list every 10 s), so scenarios run side by side, each in its own
browser against its own stand-in server (a scenario sets the server's state). A run ends with the verdicts — a scenario's lines
together, the failing steps with what was expected and what happened —, the slowest scenarios and the run's time, and exit code 1 if
anything failed. A scenario that waits for a timer needs a core: more scenarios at once than cores makes them miss their time. The `--chrome PATH` option (or
`S2P_CHROME`) names another browser.

**Never `mvnw` inside the repo** (`CLAUDE.md`): the app runs from IntelliJ out of `target/classes` and devtools restarts it whenever that
changes. `run.py` copies the repo — without `target/`, `.git`, `.idea` — to `%TEMP%\scan2play-browser-tests` (a second run copies only
what changed, so Maven there builds incrementally), runs `DashboardPageRenderTest` in the copy and serves everything from the copy.

## How it works

```
run.py ── copy of the repo ── mvnw test -Dtest=DashboardPageRenderTest,… ──► target/browser-harness/dashboard.html (+ -en, history-*, guest…)
   │
   ├─ server.py (stand-in, 127.0.0.1:<free port>) serves those pages, the real src/main/resources/static/{js,css},
   │     Bootstrap's webjar (/webjars/bootstrap/...), this directory (/harness/...), and answers the endpoints the scripts call
   └─ for each scenario: a headless Chrome with a fresh profile opens  /dj/dashboard?scenario=NAME
          (`new_profile`: the directory's name always the same — why, there; a script of your own that starts Chrome: use it too)
          the page loads harness.js (head) and scenarios/*.js (end of body); on `load` the scenario runs:
          POST /__reset, POST /__config (its `setup`), then run(t)
          clicks the real buttons, records steps, POSTs the verdict to /__result ── the stand-in writes results/NAME.json
          and run.py closes the browser
```

* **`DashboardPageRenderTest`** (`src/test/java/.../template`) is an ordinary unit test: it calls the real
  `DjDashboardController.dashboard()` with mocked services and renders the model with the real templates and message bundles. It
  writes `dashboard.html` (Polish, two requests waiting), `dashboard-en.html` (the same party in English) and
  `history-<filter>.html` / `history-<filter>-more.html` (the History tab's fragment for each of the five filters — the first page, and
  the longer list that "Show more" asks for — built by the real `DjDashboardController.historyFragment` from ten sample entries, with the
  real `HistoryFilter` deciding which of them a filter includes) and `history-page.html` (the standalone history page of a party,
  `/dj/history-view?party=`, through the real `historyView`; `history-page-en.html`: in English). It fails when the page loses something the scripts need.
* **The Content-Security-Policy:** `DashboardPageRenderTest` writes the real server's policy (`SecurityConfig.CONTENT_SECURITY_POLICY`)
  to `csp.txt`, and the stand-in sends it with every page — **enforced**, although the real server only reports until
  `CSP_ENFORCE=true`. `harness.js` listens for `securitypolicyviolation` and ends every scenario with the step `no CSP violation`, so a
  template or a script that needs an inline script, an `on…=` handler or a host the policy does not list fails whatever scenario
  loads it. `csp-catches-inline-code` is the control (an inline script and handler: blocked, and the step fails). Checked: an inline
  `<script>` put into the rendered dashboard fails an ordinary scenario; `itunes.apple.com` taken out of `connect-src` fails the guest
  page's scenario, `data:` out of `img-src` the print page's.
* **Other pages:** `GuestPageRenderTest` writes `guest.html` (the guest page with a queue) and `QrPrintPageTest` writes
  `qr-print-poster.html` / `qr-print-cards.html`, `StaffPageRenderTest` the owner's page "Obsługa" `staff.html` (V32), `SettingsPageRenderTest` the page "Ustawienia imprezy" `settings.html` (the owner's) and `settings-staff.html` (a co-organiser's), and with the plans enforced (V35) `dashboard-free.html` / `settings-free.html` (an organiser without Pro, `scenarios/plans.js`), `dashboard-welcome.html` / `dashboard-welcome-en.html` (a new organiser's panel with the welcome card, V48, `scenarios/welcome.js`), `settings-code-changed.html` ("Ustawienia imprezy" after "Zmień kod imprezy", V49, `scenarios/party-code.js`), `settings-account.html` / `settings-account-google.html` / `settings-account-error.html` (the card "Twoje konto", its answer after "Zmień hasło" and the account menu's "Zalogowano jako", `scenarios/account.js`), `settings-hours.html` / `settings-hours-error.html`, the card alone as the server answers it in the background (`settings-hours-answer-saved.html` / `-refused.html`, the stand-in's state `scheduleAnswer`) and `dashboard-schedule.html` ("Godziny imprezy" and the panel's line of the plan, V55, on Friday 2026-10-30 at noon — `PartySchedules.FRIDAY_NOON`; `scenarios/schedule.js`, the stand-in's state `partySchedule` is the poll's `X-Party-Schedule`), `party-ended-opens*.html` (`GuestPageRenderTest`) and `tv-list-opens.html` (a closed party that opens later), `GuidePageRenderTest` the public guide "Jak działa Scan2Play" `guide-pl.html` / `guide-en.html`, `LegalPageRenderTest` the privacy policy and the terms `privacy-pl.html` / `privacy-en.html` / `terms-pl.html` / `terms-en.html`, `TvScreenWebTest` (a `@WebMvcTest`: the real controller and security) the screen for a TV `tv.html` and the lists its script fetches, `tv-list*.html` (the stand-in's state `tvList`, `scenarios/tv.js`), `DemoPageRenderTest` the demo's panel `dashboard-demo.html` (`scenarios/demo.js`; its poll `/demo/updates` is answered as the panel's); `EmailStopWebTest` (a `@WebMvcTest`: the real controller and security) the morning e-mail's "Nie wysyłaj mi tego" — its question `email-stop.html` and the page after it `email-stopped-en.html` (`scenarios/email-stop.js`); a scenario names them with `page:` like the dashboards. Their scenarios
  (`scenarios/csp.js`) use what the page's scripts do — the mode switch, the iTunes suggestions (the host is blocked in Chrome: the CSP
  check comes before the network), "↻", "Print" — so their requests meet the policy too.
* **The stand-in** knows nothing about music. `POST /__config` merges a JSON object into its state (`server.py`, `default_state()`,
  lists the keys: `delays`, `queue`, `guestLimits`, `guestLimitsUse`, `partyActive`, `historyStatus`, `updatesStatus`,
  `postStatus` — the status a POST path answers instead of its usual answer, e.g. a 403 for a session that ran out —, `updatesBody` — the
  poll's body instead of the queue, e.g. a Wi-Fi login page —, `guestQueueStatus` — what the guest's "↻ Odśwież" gets instead of the list —, `guestToken` — the CSRF token of the guest's session: the list fetched again carries it, a 👍 with another one is a 403); a config is **merged**, so a key
  is set back to its default value, not left out (`delays: {'/path': 0}`, not `delays: {}`). What the poll of the queue answers is a
  `<tbody>` of the rows the scenario names plus the real "nothing matches" row (taken from the rendered page: it is part of the polled
  fragment); every answer, a 204 too, carries `X-Queue-Version` (sent back by the next poll: an unchanged queue is a 204), `X-Guest-Limits`, `X-Guest-Limits-Use` and `X-Party-Active` from the state.
* **Bootstrap is the real one, served like the app serves it:** the stand-in reads `/webjars/bootstrap/…` from the webjar Maven fetched
  for the pom's version (`~/.m2`, or `M2_REPO`), so the pages have the real styles and script, and the policy is checked against them
  too. Nothing needs the network.

## Writing a scenario

A file in `scenarios/` registers scenarios with `S2P.scenario({...})`; `run.py` finds the names itself.

```js
S2P.scenario({
    name: 'my-scenario',                 // the URL (?scenario=) and the result file
    title: 'one line: what it proves',
    page: 'dashboard-en',                // optional: which rendered page (default 'dashboard')
    viewport: '390,844',                 // optional: the browser window's size (default 1280,900) — a phone's screen; run.py reads it
    setup: { queue: [{ id: 1, name: 'Wilki - Baśka', url: 'https://www.youtube.com/results?search_query=Wilki' }] },   // told to the stand-in first
    without: 'Element.checkVisibility',  // optional: the page as an older browser runs it — the method taken away before its scripts
    hash: '#deck',                       // optional: the page entered by a link into that place (the browser's own jump on loading)
    pdf: 1,                              // optional: once it has its verdict, the page printed to a PDF (DevTools Page.printToPDF, the
                                         // stylesheet's @page) — its A4 pages counted, the file kept in results/NAME.pdf
    run: async function (t) {
        await t.waitFor(function () { return document.querySelector('#song-list [data-song-id="1"]'); }, 'the queue poll', 8000);
        document.querySelector('#song-list tr[data-song-id="1"] form[action="/dj/dashboard/dismiss"] button').click();
        await t.sleep(500);
        t.step('skipped once', await t.stand.count('POST /dj/dashboard/dismiss'), 1);
    }
});
```

`t`: `step(label, actual, expected)` (compared as JSON), `check(label, condition)`, `waitFor(condition, label, timeoutMs)`, `sleep(ms)`,
`stand.config(obj)`, `stand.requests('POST /path')`, `stand.count('POST /path')`, `PLAY` (`'POST /dj/dashboard/play'`).

* An uncaught error in the page fails the scenario; `console.error` / `console.warn` are listed in the verdict for information.
* **A control** is a scenario that must fail: `control: { mustFail: ['label prefix', ...] }` — it passes only if every step whose
  label starts with one of those fails, so it proves that the check can see the problem it exists for (`csp-catches-inline-code`).
* Make a new scenario **fail first**: run it against the unfixed script, see it red for the reason you expect, then fix. A scenario for
  code that already works cannot be seen red that way — **break the code instead** (in a copy, never in the repo while the app runs):
  take the line the scenario is about out of the script, and the scenario must go red for the right step. The lists and the tabs
  scenarios were checked like this (one mutation survived — removing the `scroll` listener changes nothing because Chrome's `scrollend`
  runs the same function — and a mutation that really stops the lit tab from following was killed).
* Two things that differ between machines and made an assertion wrong once: the **language of the browser** (in a Polish Chrome `ż`
  sorts after `z`, in an English one it does not — a sort test must not name the exact neighbour) and **timing** (the poll is every
  3 s: wait for the state with `waitFor`, do not sleep for it).
* **A page that loads itself again** (the standalone history page's filter and "Pokaż więcej"): a scenario that let it go would end
  with the page. Catch where it would go and stay, with the Navigation API — `navigation.addEventListener('navigate', e => {
  record(e.destination.url); e.preventDefault(); })` (`history-page-keeps-the-party`).
* **A phone's width:** a headless browser's window is never narrower than about 500 px (`--window-size=390,844` gives `innerWidth`
  496 … 504, in the old headless mode and the new, with any `--force-device-scale-factor`). So for a `viewport` under 768 px wide
  `run.py` opens the browser on `about:blank` with `--remote-debugging-port=0`, sets the size through the DevTools protocol
  (`Emulation.setDeviceMetricsOverride`, `mobile: true`: no scroll bar takes a part of the width, the page's viewport meta counts)
  and only then opens the scenario — the page is laid out at the phone's own 390 or 360 px, so the rules of `app.css` for a narrow
  phone (`max-width: 400px`, `380px`) apply (`phone-width-390`, `phone-width-360`). The DevTools connection stays open while the
  scenario runs: closing it ends the emulation. Standard library only (a small WebSocket client in `run.py`).
* **"Fits the screen" is measured against `document.documentElement.clientWidth`**, never `window.innerWidth`: on a phone (`mobile:
  true`) the browser widens `innerWidth` to the content that sticks out, so `scrollWidth <= innerWidth` held while the landing page
  moved left and right by 12 px (the owner, 2026-10-19; `landing-narrow-phone`, 320 px).

## In CI

`.github/workflows/browser-tests.yml` runs `python src/test/browser/run.py --no-sandbox` on `ubuntu-latest` (Java 21, Python 3.12, the
runner's own Chrome) for every push to `dev` / `main` and every pull request that changes what it renders or runs (the `paths` of the
workflow: `src/main` but the migrations and the repositories, the render tests, the scenarios, `pom.xml` — 2026-10-21, to save the
month's Actions minutes), and by hand; a failed run keeps the verdicts of the scenarios
(`results/*.json`) as an artifact. It needs nothing but Maven Central: no database, no secrets. Two things in `run.py` are there for it:
`mvnw` is started with `sh` (it is committed without the executable bit) and a Chrome that does not start ends the scenario after a few
seconds instead of after the whole timeout. The unit tests have their own workflow, `.github/workflows/unit-tests.yml`.

## What this does not show

The real Spring Security chain, two real devices, layout as the eye sees it (the scenarios measure positions and scrolling, not how a
row looks), the guest side beyond its CSP scenarios. Real devices remain the owner's part.
