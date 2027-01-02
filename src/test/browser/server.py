"""A stand-in for the DJ dashboard's server, for the browser tests (see README.md). Standard library only.

It serves the REAL rendered dashboard.html (target/browser-harness/dashboard.html, written by DashboardPageRenderTest) with
the REAL static js and css of the repo, and answers the few endpoints the dashboard's scripts call.

  /dj/dashboard                      the page; ?scenario=NAME also adds the runner; sent with the real Content-Security-Policy
                                     (csp.txt), enforced
  POST /csp-report                   204 (the page's violations are caught by harness.js)
  /js/*, /css/*, /images/*, /fonts/*, /sw.js   src/main/resources/static (the service worker as a script: sw-window.js loads it into the page)
  /webjars/bootstrap/*               Bootstrap from its webjar in the local Maven repository (the version the pom names), as
                                     the real server serves it — so the policy is checked against Bootstrap's CSS and script too
  /harness/*                         this directory (harness.js, scenarios/*.js)
  POST /__reset                      the default answers, an empty request log
  POST /__config  {json}             merged into the state (see default_state for the keys)
  GET  /dj/history-view/fragment     the REAL history fragment (rendered by DashboardPageRenderTest: history-<filter>.html, and
                                     history-<filter>-more.html when the request has a limit — "Show more")
  GET  /p/ABC12/queue                the REAL list of the guest page alone (guest-queue.html, GuestPageRenderTest: the list of guest-many)
  GET  /p/ABC12/played               the REAL "Co to było?" list (state 'guestPlayed': guest-played*.html, GuestPageRenderTest), or 'guestPlayedStatus'
  GET  /p/ABC12/queue/more           the REAL folded rest of the guest's list (guest-queue-more.html, GuestPageRenderTest)
  GET  /p/ABC12/tv/list              the REAL list of the screen for a TV (state 'tvList': tv-list.html, tv-list-next.html,
                                     tv-list-empty.html, tv-list-ended.html — TvScreenWebTest), or the status 'tvListStatus'
  GET  /w/<token>/songs[/more]       the REAL list of the guests' songs of an event and its folded rest (wish-vote-*.html, WishWebTest)
  POST /w/<token>/vote               a 👍 on one of them: the REAL answer, that song's row (state 'wishVoteAnswer')
  POST /p/ABC12/vote                 a guest's 👍 (guest-party.js): the REAL answer, that song's row (state 'voteAnswer':
                                     guest-vote-answer.html, or guest-vote-gone.html — GuestPageRenderTest); the X-Requested-With
                                     header is logged with the form's fields
  GET  /p/ABC12/poll                 the REAL card of the DJ's question alone (V74, guest-poll.js: state 'guestPoll' —
                                     guest-poll-card-ended.html, GuestPollWebTest)
  POST /p/ABC12/poll/5               a guest's answer (guest-poll.js): the REAL card with the results (state 'pollAnswer':
                                     guest-poll-answer.html); the X-Requested-With header is logged with the form's fields
  GET  /dj/polls/3/results           the REAL results of the question asked (V74, polls.js: state 'pollResults' — polls-results.html,
                                     polls-results-next.html, PollsPageRenderTest)
  GET  /p/ABC12/bingo                the REAL bingo card alone (V88, guest-bingo.js: state 'guestBingo' — guest-bingo-card-won.html,
                                     GuestBingoWebTest)
  POST /p/ABC12/bingo/swap           "⇄ Wymień" of a bingo field (V90, guest-bingo.js): the REAL card with the field swapped (state
                                     'bingoSwap': guest-bingo-card-swapped.html); the X-Requested-With header is logged with the fields
  GET  /dj/bingo/5/live              the REAL live part of the game running (V88, bingo.js: state 'bingoLive' — bingo-live.html,
                                     bingo-live-next.html, BingoPageRenderTest)
  GET  /__log                        {"requests": [{"m", "p", "q"}...], "state": {...}}
  POST /__result?name=NAME           a scenario's verdict: written to <results>/NAME.json and handed to the runner

By hand:  python server.py [--root <repo>] [--port 8765]   and open  http://127.0.0.1:8765/dj/dashboard
"""
import argparse
import html
import json
import os
import re
import sys
import threading
import time
import zipfile
import zlib
from email.parser import BytesParser
from email.policy import HTTP
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from urllib.parse import urlparse, parse_qs


def png(width, height):
    """A real PNG of one colour, width × height: the DJ's logo the pages show."""
    def chunk(kind, data):
        return len(data).to_bytes(4, 'big') + kind + data + zlib.crc32(kind + data).to_bytes(4, 'big')
    rows = b''.join(b'\x00' + b'\x20\x60\xc0\xff' * width for _ in range(height))
    return (b'\x89PNG\r\n\x1a\n' + chunk(b'IHDR', width.to_bytes(4, 'big') + height.to_bytes(4, 'big') + b'\x08\x06\x00\x00\x00')
            + chunk(b'IDAT', zlib.compress(rows)) + chunk(b'IEND', b''))


def png_size(body):
    """[width, height] of a PNG body, or None for anything else."""
    if body[:8] != b'\x89PNG\r\n\x1a\n' or len(body) < 24:
        return None
    return [int.from_bytes(body[16:20], 'big'), int.from_bytes(body[20:24], 'big')]


LOGO_PNG = png(240, 240)

HERE = os.path.dirname(os.path.abspath(__file__))
TYPES = {'.js': 'application/javascript; charset=utf-8', '.css': 'text/css; charset=utf-8',
         '.html': 'text/html; charset=utf-8', '.json': 'application/json; charset=utf-8', '.svg': 'image/svg+xml',
         '.woff2': 'font/woff2', '.webp': 'image/webp'}


def default_state():
    """What the stand-in answers until a scenario says otherwise."""
    return {
        # Seconds to wait before answering a path, e.g. {'/dj/dashboard/updates': 2.5}: an answer that arrives late.
        # (The request is logged at once, and the answer says what the state was when the request came.)
        'delays': {},
        # The rows of the queue table that poll answers with: [{id, name, url}] (accepted songs; url = the song's link) — {library:
        # 'have' | 'similar' | 'missing'} the mark of the DJ's library (V42) — and,
        # optional, the song's number and the DJ's tips (V28): {number, tips} make the row's data-song-number and its "💸" form;
        # {card: true} adds what a phone's card folds (cards.js): the guest's words, the AI's comment, the votes and the "▾".
        # The rendered page itself has two rows, but the first poll replaces them with these.
        'queue': [],
        # What the rows say of the next night's clearing (data-clearing, e.g. "34 prośby znikną dziś w nocy …"); None: it takes none
        'clearing': None,
        # …and of the last one (data-cleared, data-cleared-day): ["W nocy 30.12 zniknęły z kolejki 152 prośby.", "2026-12-30"]; None: nothing
        # to put back. Not in the version, as in the real server.
        'cleared': None,
        # More wait than the table shows (data-over, data-waiting): ["Pokazujemy 400 z 430 …", 430]; None: it shows them all
        'over': None,
        # The X-Guest-Limits header of every poll answer: 'none', or the server limits that stop guest songs now, e.g.
        # 'party-full' (the dashboard shows a warning for each)
        'guestLimits': 'none',
        # The X-Guest-Limits-Use header of every poll answer: '<busiest network>,<party>' — the requests used of each server limit
        'guestLimitsUse': '0,0',
        # The X-Party-Active header of every poll answer: false = the DJ ended the party (in any window)
        'partyActive': True,
        # The venue's kiosk (V56): what its list's fetch (/k/<token>/list) and its 👍 (/k/<token>/vote) are answered with — rendered
        # kiosk-list*.html; a status in place of the 👍's answer (e.g. 403: the turn's session ran out)
        'kioskList': 'kiosk-list',
        'kioskVoteAnswer': 'kiosk-list-voted',
        'kioskVoteStatus': None,
        # POST /dj/dashboard/restore: the line the real server answers when the same song waits already, nothing put back (None: put back,
        # with the line that says so); its type — 'text/html' stands for a Wi-Fi login page in its place
        'restoreWaits': None,
        'restoreWaitsType': 'text/plain',
        # POST /dj/dashboard/vibe and /party-words: the line the real server answers when the change ended the DJ's "✓ Przyjmij" (None: 204)
        'vibeSaid': None,
        'historyPage': None,           # another rendered history for the History tab (e.g. 'history-cleared.html') than its filter's
        # what the kiosk's own page (/k/<token>, and /k by its cookie) answers: kiosk.js asks for it before it loads it (None: 200, a page)
        'kioskPageStatus': None,
        # whether the tablet has the kiosk's cookie: without it /k is a 404 (the real KioskController.kioskByCookie)
        'kioskCookie': True,
        # what the kiosk's card on the settings page is answered with when sent in the background (cards-in-place.js)
        'kioskLinkAnswer': 'settings-kiosk-answer',
        # what the hosts' link sent in the background is answered with: the settings page the real server redirects to
        'hostLinkAnswer': 'settings-host-link-answer',
        # The X-Party-Schedule header of every poll answer (V55): the planned moments, "open:<epoch s>,close:<epoch s>" — None: no header
        'partySchedule': None,
        # what "Godziny imprezy" sent in the background is answered with (V55): a rendered card, settings-hours-answer-*.html
        'scheduleAnswer': 'settings-hours-answer-saved',
        # "Motyw dla gości" (V59): the rendered card the real server answers a picked theme with
        'guestThemeAnswer': 'settings-guest-theme-answer',
        # "Poranne podsumowanie" (V64): the rendered card the real server answers the switch with
        'morningAnswer': 'settings-morning-answer',
        # "Nowości mailem" (V80): the rendered card the real server answers the switch with
        'newsAnswer': 'settings-news-answer',
        # what "Podpowiedzi gości" sent in the background is answered with (V58): the settings page its redirect leads to
        'libraryHintsAnswer': 'settings-library-hints-answer',
        # The poll's own answer (V32): e.g. 403 — the organiser took the person's access away (the page loads itself again)
        'updatesStatus': None,
        # The poll's body instead of the queue, answered 200 without the queue's version: e.g. a Wi-Fi login page that took the request over
        'updatesBody': None,
        # The X-Panel-Access header of every poll answer (V32): what the person may do ('owner', or the permissions' names); None = no
        # header. Another value than the page was made with: the organiser changed it, the page loads itself again
        'panelAccess': None,
        'historyStatus': None,         # e.g. 500: GET history-view/fragment fails (the History tab and its buttons must cope)
        'pushStatus': 204,             # what POST /dj/push/subscribe answers (400: the server refuses the browser's subscription)
        'djLinksStatus': 302,          # what POST /dj/dashboard/dj-links answers (400: one of the DJ's profiles is not a profile there)
        # What POST /dj/library answers (V41): its status and the server's one sentence (422: not a library, 413: too large)
        # "Program na komputerze" (V78): the party's computers GET /dj/devices answers, [{id, name, createdAt, lastSeenAt}, and since
        # V81 lastPlayAt, program, state ('OK', 'WAITING', 'SILENT', 'OFFLINE'; none: 'OK') and warn] — and "Ostrzeż po"'s minutes
        'devices': [],
        'silenceMinutes': 20,
        'nowPlayingShown': True,       # "Pokazuj na TV i kiosku, co teraz leci" (V84), as GET /dj/devices says it
        'setKept': True,               # "Zapisuj set wieczoru" (V83), as GET /dj/devices says it and POST /dj/devices/set keeps it
        'devicesStatus': None,         # e.g. 500 or 403: GET /dj/devices fails (the card says its lines are old)
        'libraryStatus': 200,
        'libraryAnswer': 'Gotowe — utwory w bibliotece: 3.',
        # ... and its type: a proxy's own page (Cloudflare's 413 for more than 100 MB) is 'text/html'
        'libraryType': 'text/plain; charset=utf-8',
        # What POST /dj/logo answers (V45): its status and the server's one sentence (422: not an image, 413: too large)
        'logoStatus': 200,
        'logoAnswer': 'Gotowe — logo zapisane.',
        # The status a POST path answers with instead of its usual answer, e.g. {'/dj/dashboard/host-lists': 403}: the server
        # refused it (the session ran out — CSRF —, the plan, the access); null = the usual answer again
        'postStatus': {},
        'wishQueueList': 'wishes-queue-list',   # the rendered list of the guests' songs to pick from (or 'wishes-queue-list-picked')
        'wishesLeft': None,            # how many are left to add after some were added; None: as the rendered answer says
        'wishQueueStatus': None,       # e.g. 403: GET /dj/wishes/<id>/queue (the wishes to pick from, V92) fails; 302: to the login page
        # What GET /p/ABC12/queue ("↻ Odśwież" of the guest page) answers instead of the list (the vote's answer file), e.g. 500
        'guestQueueStatus': None,
        # What GET /p/ABC12/tv/list (the screen for a TV, tv.js) answers: the rendered list of that name, or the status instead
        # "Co to było?" (V83): what GET /p/ABC12/played answers — the rendered list of that name, or the status instead
        'guestPlayed': 'guest-played',
        'guestPlayedStatus': None,
        'tvList': 'tv-list',
        'tvListStatus': None,
        # "Pytanie do gości" (V74): what GET /p/ABC12/poll (the card fetched again), POST /p/ABC12/poll/<id> (an answer) and
        # GET /dj/polls/<id>/results (the DJ's live results) answer — rendered files of target/browser-harness
        'guestPoll': 'guest-poll-card-ended',
        'pollAnswer': 'guest-poll-answer',
        'pollResults': 'polls-results',
        # "Bingo muzyczne" (V88): what GET /p/ABC12/bingo (the card fetched again) and GET /dj/bingo/<id>/live answer
        'guestBingo': 'guest-bingo-card-won',
        # … and what POST /p/ABC12/bingo/swap answers ("⇄ Wymień", V90): the card with the swapped field (GuestBingoWebTest)
        'bingoSwap': 'guest-bingo-card-swapped',
        'bingoLive': 'bingo-live',
        'wishVoteAnswer': 'wish-vote-answer',   # what POST /w/<token>/vote answers
        # The CSRF token of the guest's session now: the lists fetched again carry it in every form, and a 👍 sent with another one is a
        # 403 (the page was open longer than the session lives). None: no token is asked for, as the pages are rendered
        'guestToken': None,
        'voteAnswer': 'guest-vote-answer',   # what POST /p/ABC12/vote answers ('guest-vote-gone': the song was played meanwhile)
        'requests': [],
    }


def merge(target, patch):
    for key, value in patch.items():
        if isinstance(value, dict) and isinstance(target.get(key), dict):
            merge(target[key], value)
        else:
            target[key] = value


class Stand:
    """The state and the pieces of the server that both the handler and the runner use."""

    def __init__(self, root, rendered=None, results=None):
        self.root = os.path.abspath(root)
        self.static = os.path.join(self.root, 'src', 'main', 'resources', 'static')
        self.browser = os.path.join(self.root, 'src', 'test', 'browser')
        self.rendered = rendered or os.path.join(self.root, 'target', 'browser-harness')
        self.results = results or os.path.join(self.rendered, 'results')
        os.makedirs(self.results, exist_ok=True)
        self.lock = threading.Lock()
        self.state = default_state()
        self.result_events = {}
        self.result_data = {}
        self._webjar = None

    def event(self, name):
        with self.lock:
            return self.result_events.setdefault(name, threading.Event())

    def webjar_file(self, rel):
        """A file of the Bootstrap webjar ('css/bootstrap.min.css'), or None. The jar is the one Maven fetched for the pom's version
        (~/.m2, or M2_REPO); the real server leaves the version out of the URL the same way (webjars-locator-lite)."""
        if self._webjar is None:
            with open(os.path.join(self.root, 'pom.xml'), encoding='utf-8') as f:
                found = re.search(r'<groupId>org\.webjars</groupId>\s*<artifactId>bootstrap</artifactId>\s*<version>([^<]+)</version>', f.read())
            repo = os.environ.get('M2_REPO') or os.path.join(os.path.expanduser('~'), '.m2', 'repository')
            version = found.group(1) if found else '?'
            self._webjar = (os.path.join(repo, 'org', 'webjars', 'bootstrap', version, 'bootstrap-%s.jar' % version), version)
        jar, version = self._webjar
        if not os.path.isfile(jar):
            return None
        with zipfile.ZipFile(jar) as z:
            try:
                return z.read('META-INF/resources/webjars/bootstrap/%s/%s' % (version, rel))
            except KeyError:
                return None

    def csp(self):
        """The real server's Content-Security-Policy (csp.txt, written by DashboardPageRenderTest), or None before a render."""
        path = os.path.join(self.rendered, 'csp.txt')
        if not os.path.isfile(path):
            return None
        with open(path, encoding='utf-8') as f:
            return f.read().strip()

    def page(self, which, scenario):
        with open(os.path.join(self.rendered, which + '.html'), encoding='utf-8') as f:
            text = f.read()
        text = text.replace('<head>', '<head><script src="/harness/harness.js"></script>', 1)
        if scenario:
            files = sorted(os.listdir(os.path.join(self.browser, 'scenarios')))
            tags = ''.join('<script src="/harness/scenarios/%s"></script>' % n for n in files if n.endswith('.js'))
            text = text.replace('</body>', tags + '</body>', 1)
        return text

    def nomatch_row(self):
        """The "nothing matches" row of the queue table, as the REAL template renders it. It is part of the polled <tbody> (the
        fragment dashboard :: songTableBody), so an answer to the poll that lacked it would make the search box look different
        from the real page after the first poll. Taken from the rendered page, so its markup and text are not copied by hand."""
        if not hasattr(self, '_nomatch'):
            with open(os.path.join(self.rendered, 'dashboard.html'), encoding='utf-8') as f:
                found = re.search(r'<tr data-nomatch[^>]*>.*?</tr>', f.read(), re.S)
            self._nomatch = found.group(0) if found else ''
        return self._nomatch

    def config(self, patch):
        with self.lock:
            merge(self.state, patch)
            return len(self.state['requests'])


class Handler(BaseHTTPRequestHandler):
    protocol_version = 'HTTP/1.1'
    stand = None   # set by make_server
    _delay = 0     # seconds _send waits first; set per request by _note (a connection is reused, so it is reset in do_GET / do_POST)

    def log_message(self, fmt, *args):
        pass

    # ---- helpers ----

    def _send(self, status, body=b'', ctype='application/json; charset=utf-8', headers=None):
        if isinstance(body, str):
            body = body.encode('utf-8')
        if self._delay:
            time.sleep(self._delay)
            self._delay = 0
        no_body = status in (204, 304)
        self.send_response(status)
        if not no_body:
            self.send_header('Content-Type', ctype)
        self.send_header('Content-Length', '0' if no_body else str(len(body)))
        self.send_header('Cache-Control', 'no-store')
        for k, v in (headers or {}).items():
            self.send_header(k, v)
        self.end_headers()
        if not no_body:
            self.wfile.write(body)

    def _refuse(self, status):
        """The refusal a scenario asked for; 302 as Spring Security answers without a login: to the login page, itself a 200."""
        self._send(status, headers={'Location': '/login'} if status == 302 else None)

    def _list(self, name):
        """A rendered list of a guest's page, its forms with the session's token as Spring puts it there (state 'guestToken')."""
        with open(os.path.join(self.stand.rendered, name + '.html'), encoding='utf-8') as f:
            text = f.read()
        token = self.stand.state['guestToken']
        if token:
            field = '<input type="hidden" name="_csrf" value="%s"/>' % html.escape(token, True)
            text = re.sub(r'(<form [^>]*method="post"[^>]*>)', lambda form: form.group(1) + field, text)
        self._send(200, text, 'text/html; charset=utf-8')

    def _json(self, value, status=200, headers=None):
        self._send(status, json.dumps(value), headers=headers)

    def _file(self, root, rel):
        full = os.path.normpath(os.path.join(root, rel))
        if not full.startswith(os.path.normpath(root)) or not os.path.isfile(full):
            return self._send(404, b'not found', 'text/plain')
        with open(full, 'rb') as f:
            data = f.read()
        self._send(200, data, TYPES.get(os.path.splitext(full)[1], 'application/octet-stream'))

    def _note(self, method, path, fields):
        """Logs a request to one of the DJ endpoints (and says whether its answer is to be delayed)."""
        with self.stand.lock:
            self.stand.state['requests'].append({'m': method, 'p': path, 'q': fields})
            self._delay = self.stand.state['delays'].get(path, 0)

    @staticmethod
    def _fields(query, body, content_type):
        """Query and form fields (urlencoded, multipart as FormData sends them, or a JSON object) as one dict; the last value wins."""
        fields = {k: v[-1] for k, v in query.items()}
        content_type = content_type or ''
        if body and 'application/x-www-form-urlencoded' in content_type:
            fields.update({k: v[-1] for k, v in parse_qs(body.decode('utf-8')).items()})
        elif body and 'application/json' in content_type:   # the switch of notifications sends the browser's subscription as JSON
            fields.update(json.loads(body.decode('utf-8')))
        elif body and 'application/octet-stream' in content_type:   # a file sent as it is (library.js, V41; logo.js, V45)
            fields['__contentType'] = content_type
            fields['__body'] = body.decode('utf-8', 'replace')
            fields['__head'] = body[:8].hex()   # a picture's first bytes: a PNG starts 89504e470d0a1a0a
            fields['__size'] = png_size(body)
        elif body and 'multipart/form-data' in content_type:
            message = BytesParser(policy=HTTP).parsebytes(b'Content-Type: ' + content_type.encode('ascii') + b'\r\n\r\n' + body)
            for part in message.iter_parts():
                field = part.get_param('name', header='content-disposition')
                if field and part.get_filename() is None:
                    # the browser sends a field's text as UTF-8 with no charset of its part: read as such ("Wilki – Baśka")
                    fields[field] = part.get_payload(decode=True).decode('utf-8')
        return fields

    # ---- GET ----

    def do_GET(self):
        stand = self.stand
        self._delay = 0
        url = urlparse(self.path)
        path, query = url.path, parse_qs(url.query)
        if path in ('/', '/dj/dashboard'):
            # the real policy, ENFORCED (the real server only reports until CSP_ENFORCE=true): harness.js fails a scenario on a violation
            policy = stand.csp()
            return self._send(200, stand.page(query.get('page', ['dashboard'])[0], 'scenario' in query), 'text/html; charset=utf-8',
                              {'Content-Security-Policy': policy} if policy else None)
        if path.startswith(('/js/', '/css/', '/images/', '/fonts/')) or path == '/sw.js':
            return self._file(stand.static, path[1:])
        if path.startswith('/harness/'):
            return self._file(stand.browser, path[len('/harness/'):])
        if path.startswith('/webjars/bootstrap/'):
            data = stand.webjar_file(path[len('/webjars/bootstrap/'):])
            if data is None:
                return self._send(404, b'not found', 'text/plain')
            return self._send(200, data, TYPES.get(os.path.splitext(path)[1], 'application/octet-stream'))
        if path == '/favicon.ico':
            return self._send(204)
        if path == '/__log':
            with stand.lock:
                return self._json(stand.state)
        fields = self._fields(query, b'', '')
        if path in ('/dj/dashboard/updates', '/demo/updates'):
            fields['X-Queue-Version'] = self.headers.get('X-Queue-Version')
        self._note('GET', path, fields)
        state = stand.state
        if re.match(r'/dj/wishes/\d+/queue$', path):   # tonight's wishes to pick from (V92, wishes-card.js)
            if state['wishQueueStatus']:
                return self._refuse(state['wishQueueStatus'])
            with open(os.path.join(stand.rendered, state['wishQueueList'] + '.html'), encoding='utf-8') as f:
                return self._send(200, f.read(), 'text/html; charset=utf-8')
        if path == '/login':
            with open(os.path.join(stand.rendered, 'login.html'), encoding='utf-8') as f:
                return self._send(200, f.read(), 'text/html; charset=utf-8')
        if path == '/dj/devices':                      # the party's computers paired with it (V78), "Ostrzeż po" (V81)
            if state['devicesStatus']:
                return self._send(state['devicesStatus'])
            computers = [dict({'state': 'OK', 'warn': False}, **d) for d in state['devices']]
            return self._json({'computers': computers, 'silenceMinutes': state['silenceMinutes'], 'setKept': state['setKept'],
                               'nowPlayingShown': state['nowPlayingShown']})
        if path.startswith('/p/') and path.endswith('/logo.png'):   # the DJ's logo (V45): a square one — the tallest a box lets it be —, as a real PNG
            return self._send(200, LOGO_PNG, 'image/png')
        if path.startswith('/p/') and path.endswith('/played'):   # "Co to było?" (V83), as the real server renders it
            if state['guestPlayedStatus']:
                return self._send(state['guestPlayedStatus'])
            with open(os.path.join(stand.rendered, state['guestPlayed'] + '.html'), encoding='utf-8') as f:
                return self._send(200, f.read(), 'text/html; charset=utf-8')
        if path.startswith('/w/') and path.endswith(('/songs', '/songs/more')):   # the guests' songs of an event (V94)
            name = 'wish-vote-more.html' if path.endswith('/more') else 'wish-vote-songs.html'
            with open(os.path.join(stand.rendered, name), encoding='utf-8') as f:
                return self._send(200, f.read(), 'text/html; charset=utf-8')
        if path.startswith('/p/') and path.endswith('/queue/more'):   # the folded rest of the guest's list, as the real server renders it
            with open(os.path.join(stand.rendered, 'guest-queue-more.html'), encoding='utf-8') as f:
                return self._send(200, f.read(), 'text/html; charset=utf-8')
        if path == '/k':   # the kiosk's page by its cookie: kiosk.js's way back, asked for before it is loaded
            if state['kioskPageStatus']:
                return self._send(state['kioskPageStatus'])
            if not state['kioskCookie']:
                return self._send(404, b'<!DOCTYPE html><title>404</title>', 'text/html; charset=utf-8')
            return self._send(200, b'<!DOCTYPE html><title>kiosk</title>', 'text/html; charset=utf-8')
        if path.startswith('/k/') and path.count('/') == 2:   # the kiosk's own page, asked for by kiosk.js before it is loaded
            if state['kioskPageStatus']:
                return self._send(state['kioskPageStatus'])
            return self._send(200, b'<!DOCTYPE html><title>kiosk</title>', 'text/html; charset=utf-8')
        if path.startswith('/k/') and path.endswith('/list'):   # the kiosk fetches its list again (kiosk.js): logged, may be delayed
            self._note('GET', path, {})
            with open(os.path.join(stand.rendered, state['kioskList'] + '.html'), encoding='utf-8') as f:
                return self._send(200, f.read(), 'text/html; charset=utf-8')
        if path.startswith('/p/') and path.endswith('/tv/list'):   # the screen for a TV fetches its list again (tv.js)
            if state['tvListStatus']:
                return self._send(state['tvListStatus'])
            with open(os.path.join(stand.rendered, state['tvList'] + '.html'), encoding='utf-8') as f:
                return self._send(200, f.read(), 'text/html; charset=utf-8')
        if path.startswith('/p/') and path.endswith('/poll'):   # the DJ's question fetched again (V74, guest-poll.js)
            with open(os.path.join(stand.rendered, state['guestPoll'] + '.html'), encoding='utf-8') as f:
                return self._send(200, f.read(), 'text/html; charset=utf-8')
        if path.startswith('/p/') and path.endswith('/bingo'):   # the guest's bingo card fetched again (V88, guest-bingo.js)
            with open(os.path.join(stand.rendered, state['guestBingo'] + '.html'), encoding='utf-8') as f:
                return self._send(200, f.read(), 'text/html; charset=utf-8')
        if path.startswith('/dj/bingo/') and path.endswith('/live'):   # the DJ's running game (V88, bingo.js)
            with open(os.path.join(stand.rendered, state['bingoLive'] + '.html'), encoding='utf-8') as f:
                return self._send(200, f.read(), 'text/html; charset=utf-8')
        if path.startswith('/dj/polls/') and path.endswith('/results'):   # the DJ's live results (V74, polls.js)
            with open(os.path.join(stand.rendered, state['pollResults'] + '.html'), encoding='utf-8') as f:
                return self._send(200, f.read(), 'text/html; charset=utf-8')
        if path.startswith('/p/') and path.endswith('/queue'):   # the guest's list fetched again: as the real server renders it
            if state['guestQueueStatus']:
                return self._send(state['guestQueueStatus'])
            return self._list('guest-queue')
        if path in ('/dj/dashboard/updates', '/demo/updates'):   # the demo's panel polls its own (DemoController), the same rows
            with stand.lock:
                if state['updatesStatus']:
                    return self._send(state['updatesStatus'])
                if state['updatesBody'] is not None:
                    return self._send(200, state['updatesBody'], 'text/html; charset=utf-8')
                queue = list(state['queue'])
                clearing = state['clearing']
                cleared = state['cleared']
                over = state['over']
                limits = {'X-Guest-Limits': state['guestLimits'], 'X-Guest-Limits-Use': state['guestLimitsUse'],
                          'X-Party-Active': 'true' if state['partyActive'] else 'false'}
                if state['panelAccess'] is not None:
                    limits['X-Panel-Access'] = state['panelAccess']
                if state['partySchedule'] is not None:
                    limits['X-Party-Schedule'] = state['partySchedule']
            # Like the real server: the version stands for the guest queue only, and X-Guest-Limits(-Use) is on every answer, a 204 too. No
            # ETag: the proxies in front of the real server take it off.
            limits['X-Queue-Version'] = 'q-%08x' % zlib.crc32(json.dumps([queue, clearing], sort_keys=True).encode('utf-8'))
            if self.headers.get('X-Queue-Version') == limits['X-Queue-Version']:
                return self._send(204, headers=limits)
            # a row has the song cell that the column sort reads (data-sort-value / data-val) and, after the rows, the real
            # "nothing matches" row that the search box shows and hides
            rows = ''.join('<tr data-song-id="%d" data-song-name="%s" data-track-url="%s"%s><td class="song-cell" data-sort-value="song" data-val="%s"><span class="song-title">%s</span>%s%s</td>%s%s</tr>'
                           % (r['id'], html.escape(r['name'], True), html.escape(r['url'], True),
                              ' data-song-number="%d"' % r['number'] if 'number' in r else '',
                              html.escape(r['name'], True), html.escape(r['name']),
                              # library: the mark of the DJ's library (V41, V42) — 'have', 'similar' or 'missing'
                              '<span class="badge s2p-library" data-library="%s">%s</span>' % (r['library'], r['library'])
                              if r.get('library') else '',
                              # card: what a phone's card folds (cards.js) — the guest's words, the AI's comment, the "▾"
                              ('<span class="guest-text">Gość: „%s”</span><span class="s2p-queue-comment">AI: ok</span>'
                               % html.escape(r['name'])) if r.get('card') else '',
                              ('<td data-sort-value="votes" data-val="1"><span class="badge">1</span>'
                               '<button type="button" class="btn btn-sm d-md-none s2p-card-toggle" aria-expanded="false"></button></td>')
                              if r.get('card') else '',
                              ('<td><form action="/dj/dashboard/tip-count" method="post" class="m-0"><input type="hidden" name="id" value="%d">'
                               '<button type="submit" class="btn btn-sm s2p-btn-tip">%s</button></form></td>'
                               % (r['id'], '💸 %d' % r.get('tips', 0) if r.get('tips', 0) else '💸')) if 'number' in r else '')
                           for r in queue)
            says = {'data-clearing': clearing, 'data-cleared': cleared and cleared[0], 'data-cleared-day': cleared and cleared[1],
                    'data-over': over and over[0], 'data-waiting': over and over[1]}
            body = '<tbody id="song-list"%s>%s%s</tbody>' % (''.join(' %s="%s"' % (name, html.escape(str(said), True))
                                                                     for name, said in says.items() if said), rows, stand.nomatch_row())
            return self._send(200, body, 'text/html; charset=utf-8', limits)
        if path == '/dj/history-view/fragment':
            # the REAL history fragment as DashboardPageRenderTest renders it through the real controller: one file per filter
            # (all, played, rejected) — the first page — and a "-more" one for "Show more" (a request with a limit)
            with stand.lock:
                if state['historyStatus']:
                    return self._send(state['historyStatus'])
            name = 'history-%s%s.html' % (re.sub(r'[^a-z]', '', query.get('filter', ['all'])[0].lower()) or 'all', '-more' if 'limit' in query else '')
            name = state['historyPage'] or name
            listing = os.path.join(stand.rendered, name)
            if not os.path.isfile(listing):
                return self._send(404, ('no rendered ' + name).encode('utf-8'), 'text/plain')
            with open(listing, encoding='utf-8') as f:
                return self._send(200, f.read(), 'text/html; charset=utf-8')
        return self._send(404, b'not found', 'text/plain')

    # ---- POST ----

    def do_POST(self):
        stand = self.stand
        self._delay = 0
        url = urlparse(self.path)
        path, query = url.path, parse_qs(url.query)
        length = int(self.headers.get('Content-Length') or 0)
        body = self.rfile.read(length) if length else b''
        if path == '/csp-report':        # the browser's report of a violation (harness.js has seen it already)
            return self._send(204)
        if path == '/__reset':
            with stand.lock:
                stand.state = default_state()
            return self._json({})
        if path == '/__config':
            # 'mark' = how many requests had been logged when this took effect: the ones after it were answered with the new state
            return self._json({'mark': stand.config(json.loads(body.decode('utf-8') or '{}'))})
        if path == '/__result':
            name = query.get('name', ['unnamed'])[0]
            with open(os.path.join(stand.results, name + '.json'), 'wb') as f:
                f.write(body)
            stand.result_data[name] = json.loads(body.decode('utf-8'))
            stand.event(name).set()
            return self._json({})
        fields = self._fields(query, body, self.headers.get('Content-Type'))
        # as Tomcat: a multipart form of more than 50 parts, or of more than max-http-form-post-size (application.properties) in its
        # names and values, is refused whole
        parts = re.findall(rb'form-data; name="([^"]*)"\r\n\r\n(.*?)\r\n--', body, re.S)
        if len(parts) > 50 or sum(len(name) + len(value) + 2 for name, value in parts) > 32 * 1024:
            self._note('POST', path, fields)
            return self._send(413)
        if path in ('/dj/library', '/dj/library/delete', '/dj/logo', '/dj/logo/delete', '/dj/qr-print/settings',
                    '/dj/dashboard/welcome-dismiss', '/dj/dashboard/news-dismiss'):   # a fetch() with the CSRF token in its header
            fields['X-CSRF-TOKEN'] = self.headers.get('X-CSRF-TOKEN')
        if path.startswith('/p/') and (path.endswith('/vote') or '/poll/' in path or path.endswith('/bingo/swap')):   # a 👍, an answer (V74), a bingo swap (V90)
            fields['X-Requested-With'] = self.headers.get('X-Requested-With')
        if path.startswith(('/k/', '/w/')) and path.endswith('/vote'):   # a 👍 at the kiosk (V56) or on a wish (V94), sent by fetch
            fields['X-Requested-With'] = self.headers.get('X-Requested-With')
        if path == '/dj/dashboard/host-link':         # the hosts' link: sent by fetch (cards-in-place.js) or as a page load
            fields['X-Requested-With'] = self.headers.get('X-Requested-With')
        if path == '/dj/dashboard/kiosk-link':        # the kiosk's link sent by fetch (V56): with its headers
            fields['X-Requested-With'] = self.headers.get('X-Requested-With')
        if path in ('/dj/devices/code', '/dj/devices/remove', '/dj/devices/silence', '/dj/devices/set', '/dj/devices/now-playing'):   # "Połącz komputer", "Odłącz" (V78), "Ostrzeż po" (V81), "Zapisuj set" (V83)
            fields['X-CSRF-TOKEN'] = self.headers.get('X-CSRF-TOKEN')
        if path in ('/dj/dashboard/schedule', '/dj/dashboard/guest-theme', '/dj/dashboard/morning-summary',
                    '/dj/library/hints', '/dj/dashboard/news-emails'):   # by fetch (V55, V59, V64, V58, V80)
            fields['X-Requested-With'] = self.headers.get('X-Requested-With')
            fields['X-CSRF-TOKEN'] = self.headers.get('X-CSRF-TOKEN')
        if re.match(r'/dj/wishes/\d+/star$', path):   # ☆ sent by fetch (wishes-list.js)
            fields['X-Requested-With'] = self.headers.get('X-Requested-With')
        if re.match(r'/dj/wishes/\d+/queue$', path):   # by fetch; the songs ticked are many fields of one name: their number
            fields['X-CSRF-TOKEN'] = self.headers.get('X-CSRF-TOKEN')
            fields['songs'] = str(body.count(b'name="song"'))
        self._note('POST', path, fields)
        state = stand.state
        refused = state['postStatus'].get(path)
        if refused:
            return self._refuse(refused)
        if state['guestToken'] and path.startswith(('/p/', '/w/')) and path.endswith('/vote') and fields.get('_csrf') != state['guestToken']:
            return self._send(403)
        if path.startswith('/p/') and '/poll/' in path:   # an answer to the DJ's question (V74): the card with the results
            with open(os.path.join(stand.rendered, state['pollAnswer'] + '.html'), encoding='utf-8') as f:
                return self._send(200, f.read(), 'text/html; charset=utf-8')
        if path.startswith('/p/') and path.endswith('/bingo/swap'):   # "⇄ Wymień" of a bingo field (V90): the card back, unfolded
            with open(os.path.join(stand.rendered, state['bingoSwap'] + '.html'), encoding='utf-8') as f:
                return self._send(200, f.read(), 'text/html; charset=utf-8')
        if path.startswith('/w/') and path.endswith('/vote'):   # a 👍 on another guest's wish (V94)
            with open(os.path.join(stand.rendered, state['wishVoteAnswer'] + '.html'), encoding='utf-8') as f:
                return self._send(200, f.read(), 'text/html; charset=utf-8')
        if path.startswith('/p/') and path.endswith('/vote'):   # a guest's 👍: the list as the real server renders it after the vote
            with open(os.path.join(stand.rendered, state['voteAnswer'] + '.html'), encoding='utf-8') as f:
                return self._send(200, f.read(), 'text/html; charset=utf-8')
        if path in ('/dj/dashboard/play', '/dj/dashboard/dismiss'):   # the song leaves the queue, as on the real server
            with stand.lock:
                leaving = [r for r in state['queue'] if str(r['id']) == str(fields.get('id'))]
                state['queue'] = [r for r in state['queue'] if str(r['id']) != str(fields.get('id'))]
                # either can be put back ("Cofnij", "↩ Przywróć" — a "Zagrane" too since 2026-10-10)
                state.setdefault('skipped', []).extend(leaving)
            return self._json({})
        if re.match(r'/dj/wishes/\d+/star$', path):   # ☆ or ★ of an event's song: kept, nothing to load
            return self._send(204)
        if path == '/dj/devices/code':                 # a new pairing code (V78)
            return self._json({'code': 'K7RM4XQP', 'minutes': '10'})
        if path == '/dj/devices/silence':              # "Ostrzeż po" (V81): kept, as the real server
            with stand.lock:
                state['silenceMinutes'] = int(fields.get('minutes'))
            return self._send(204)
        if path == '/dj/devices/now-playing':          # "Pokazuj na TV i kiosku, co teraz leci" (V84): kept, as the real server
            with stand.lock:
                state['nowPlayingShown'] = fields.get('shown') == 'true'
            return self._send(204)
        if path == '/dj/devices/set':                  # "Zapisuj set wieczoru" (V83): kept, as the real server
            with stand.lock:
                state['setKept'] = fields.get('kept') == 'true'
            return self._send(204)
        if path == '/dj/devices/remove':               # "Odłącz": the computer forgotten
            with stand.lock:
                state['devices'] = [d for d in state['devices'] if str(d['id']) != str(fields.get('id'))]
            return self._send(204)
        if path == '/dj/dashboard/tip-count':         # the DJ counts a tip (V28), or takes one back (add=false), as the real server
            with stand.lock:
                for r in state['queue']:
                    if str(r['id']) == str(fields.get('id')) and 'number' in r:
                        r['tips'] = max(0, r.get('tips', 0) + (-1 if fields.get('add') == 'false' else 1))
            return self._send(302, headers={'Location': '/dj/dashboard'})
        if path == '/dj/dashboard/restore':           # a skipped or played request back in the queue ("Cofnij", "↩ Przywróć")
            if state.get('restoreWaits'):
                return self._send(200, state['restoreWaits'], state['restoreWaitsType'] + '; charset=utf-8')
            with stand.lock:
                back = [r for r in state.get('skipped', []) if str(r['id']) == str(fields.get('id'))]
                state['skipped'] = [r for r in state.get('skipped', []) if str(r['id']) != str(fields.get('id'))]
                state['queue'] = sorted(state['queue'] + back, key=lambda r: int(r['id']))
            return self._send(200, '%s: w kolejce.' % (back[0]['name'] if back else 'Rejected Golf (#28)'), 'text/plain; charset=utf-8')
        if path == '/dj/dashboard/restore-day':       # all that the app cleared on a day back in the queue ("↩ Przywróć wszystkie"): how many
            with stand.lock:
                state['cleared'] = None
            return self._send(200, 'Wróciło do kolejki: 34.', 'text/plain; charset=utf-8')
        if path == '/dj/dashboard/keep-queue':        # "Zostaw na kolejną dobę": the next night takes nothing, and how many stay
            with stand.lock:
                state['clearing'] = None
            return self._send(200, 'Zostają na kolejną dobę: 152. Dziś w nocy nic nie zniknie.', 'text/plain; charset=utf-8')
        if path == '/dj/dashboard/clear-history':     # the history gone, and with it what the night took; a redirect, as the real server
            with stand.lock:
                state['cleared'] = None
            return self._send(302, headers={'Location': '/dj/history-view'})
        if path == '/dj/dashboard/add-song':          # a song the DJ added (V44): at the end of the queue, and a redirect, as the real server
            with stand.lock:
                taken = [int(r['id']) for r in state['queue'] + state.get('skipped', [])]
                state['queue'].append({'id': max(taken + [900]) + 1, 'name': fields.get('song', ''), 'url': ''})
            return self._send(302, headers={'Location': '/dj/dashboard'})
        if re.match(r'/dj/wishes/\d+/queue$', path):   # the ticked wishes into the queue (V92): what it did, one of them waiting now
            with stand.lock:
                state['queue'].append({'id': 950, 'name': 'Artysta 1 - Piosenka 1', 'url': ''})
            with open(os.path.join(stand.rendered, 'wishes-queue-done.html'), encoding='utf-8') as f:
                done = f.read()
            if state['wishesLeft'] is not None:
                done = re.sub(r'data-wishes-left="\d+"', 'data-wishes-left="%d"' % state['wishesLeft'], done)
            return self._send(200, done, 'text/html; charset=utf-8')
        if path == '/dj/dashboard/clear-queue':       # every waiting request leaves the queue (as rejected, on the real server)
            with stand.lock:
                state['queue'] = []
            return self._json({})
        if path == '/dj/dashboard/guest-limit-reset':  # the organiser starts the party's day again (W4): no limit reached now
            with stand.lock:
                state['guestLimits'] = 'none'
                state['guestLimitsUse'] = '0,0'
            return self._send(302, headers={'Location': '/dj/dashboard'})
        if path == '/dj/dashboard/clear-history':     # the history cleared (the History tab fetches it again)
            return self._json({})
        if path == '/dj/push/subscribe':               # the browser's subscription to notifications (push.js)
            return self._send(state.get('pushStatus', 204))
        if path == '/dj/dashboard/dj-links':           # the DJ's profiles: a redirect when saved, as the real server, or 400
            status = state.get('djLinksStatus', 302)
            return self._send(status, headers={'Location': '/dj/dashboard'}) if status == 302 else self._send(status)
        if path == '/dj/dashboard/host-link' and fields.get('X-Requested-With') == 'fetch':
            # the hosts' link sent in the background: the settings page the real server's redirect leads to (the box taken from it)
            with open(os.path.join(stand.rendered, state['hostLinkAnswer'] + '.html'), encoding='utf-8') as f:
                return self._send(200, f.read(), 'text/html; charset=utf-8')
        if path in ('/dj/dashboard/host-lists', '/dj/dashboard/host-link', '/dj/panel'):
            # the hosts' lists and link (V29), the panel switcher (V30): a redirect
            return self._send(302, headers={'Location': '/dj/dashboard'})
        if path in ('/dj/staff/link', '/dj/staff/remove', '/dj/staff/permissions', '/dj/staff/invite', '/dj/staff/invitation/cancel'):
            # the owner's page "Obsługa" (V32, V34): back to it
            return self._send(302, headers={'Location': '/dj/staff'})
        if path == '/dj/library':                     # the DJ's library (V41): the server's sentence, plain text
            return self._send(state['libraryStatus'], state['libraryAnswer'].encode('utf-8'), state['libraryType'])
        if path == '/dj/qr-print/settings':           # the QR print as the DJ sets it (V46): saved, nothing to say
            return self._send(state['postStatus'].get(path) or 204)
        if path == '/dj/logo':                        # the DJ's logo (V45): the server's sentence, plain text
            return self._send(state['logoStatus'], state['logoAnswer'].encode('utf-8'), 'text/plain; charset=utf-8')
        if path == '/dj/logo/delete':                 # back to the settings, as the real server
            return self._send(302, headers={'Location': '/dj/settings'})
        if path == '/dj/library/delete':              # back to the settings, as the real server
            return self._send(302, headers={'Location': '/dj/settings'})
        if path == '/dj/push/unsubscribe':
            return self._send(204)
        if path == '/dj/dashboard/welcome-dismiss':   # the welcome card closed for good (V48): nothing to say
            return self._send(204)
        if path == '/dj/dashboard/news-dismiss':      # the news card closed for good (V80): nothing to say
            return self._send(204)
        if path == '/dj/dashboard/news-emails':       # "Nowości mailem" (V80): the card alone, as the real server answers a fetch
            with open(os.path.join(stand.rendered, state['newsAnswer'] + '.html'), encoding='utf-8') as f:
                return self._send(200, f.read(), 'text/html; charset=utf-8')
        if path == '/dj/dashboard/kiosk-link':        # the kiosk's link (V56): the card alone, as the real server answers a fetch
            with open(os.path.join(stand.rendered, state['kioskLinkAnswer'] + '.html'), encoding='utf-8') as f:
                return self._send(200, f.read(), 'text/html; charset=utf-8')
        if path == '/dj/dashboard/schedule':           # "Godziny imprezy" (V55): the card alone, as the real server answers a fetch
            with open(os.path.join(stand.rendered, state['scheduleAnswer'] + '.html'), encoding='utf-8') as f:
                return self._send(200, f.read(), 'text/html; charset=utf-8')
        if path == '/dj/dashboard/morning-summary':    # "Poranne podsumowanie" (V64): the card alone, as the real server answers a fetch
            with open(os.path.join(stand.rendered, state['morningAnswer'] + '.html'), encoding='utf-8') as f:
                return self._send(200, f.read(), 'text/html; charset=utf-8')
        if path == '/dj/library/hints':                # "Podpowiedzi gości" (V58): the settings page the real server's redirect leads to
            with open(os.path.join(stand.rendered, state['libraryHintsAnswer'] + '.html'), encoding='utf-8') as f:
                return self._send(200, f.read(), 'text/html; charset=utf-8')
        if path == '/dj/dashboard/guest-theme':        # "Motyw dla gości" (V59): the card alone, as the real server answers a fetch
            with open(os.path.join(stand.rendered, state['guestThemeAnswer'] + '.html'), encoding='utf-8') as f:
                return self._send(200, f.read(), 'text/html; charset=utf-8')
        if path.startswith('/k/') and path.endswith('/next'):   # "Następny gość" sent by fetch (V56): the real server's redirect leads
            return self._send(200, b'<!DOCTYPE html><title>kiosk</title>', 'text/html; charset=utf-8')   # to the kiosk's page
        if path.startswith('/k/') and path.endswith('/vote'):   # the kiosk's 👍 (V56): the list as the real server renders it
            if state['kioskVoteStatus']:
                return self._send(state['kioskVoteStatus'])
            with open(os.path.join(stand.rendered, state['kioskVoteAnswer'] + '.html'), encoding='utf-8') as f:
                return self._send(200, f.read(), 'text/html; charset=utf-8')
        if path == '/dj/dashboard/schedule/cancel':   # a planned moment taken away on the panel (V55): the plan without it, a redirect
            with stand.lock:
                if state['partySchedule'] is not None:
                    state['partySchedule'] = ','.join(k for k in state['partySchedule'].split(',')
                                                      if k and not k.startswith(fields.get('event', '') + ':'))
            return self._send(302, headers={'Location': '/dj/dashboard'})
        if path == '/dj/dashboard/party-code':        # a new party code (V49): the page "Ustawienia imprezy" again, as the real server
            return self._send(302, headers={'Location': '/dj/settings'})
        if path in ('/dj/dashboard/vibe', '/dj/dashboard/party-words'):
            return self._send(200, state['vibeSaid'], 'text/plain; charset=utf-8') if state['vibeSaid'] else self._send(204)
        if path in ('/dj/dashboard/limits', '/dj/dashboard/comment-style',
                    '/dj/end-party', '/dj/start-party'):
            return self._json({})
        return self._send(404, b'not found', 'text/plain')


class QuietServer(ThreadingHTTPServer):
    daemon_threads = True

    def handle_error(self, request, client_address):
        # the browser is closed while a keep-alive connection is open: a reset is not worth a traceback
        if isinstance(sys.exc_info()[1], (ConnectionError, TimeoutError)):
            return
        super().handle_error(request, client_address)


def make_server(stand, port=0):
    """A server on 127.0.0.1 (port 0 = any free one) — start it with serve_forever() in a thread."""
    handler = type('BoundHandler', (Handler,), {'stand': stand})
    return QuietServer(('127.0.0.1', port), handler)


if __name__ == '__main__':
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument('--root', default=os.path.abspath(os.path.join(HERE, '..', '..', '..')), help='the repo (or a copy of it)')
    parser.add_argument('--port', type=int, default=8765)
    args = parser.parse_args()
    server = make_server(Stand(args.root), args.port)
    print('stand-in server on http://127.0.0.1:%d/dj/dashboard  (Ctrl+C to stop)' % server.server_address[1])
    try:
        server.serve_forever()
    except KeyboardInterrupt:
        pass
