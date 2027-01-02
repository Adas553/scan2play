#!/usr/bin/env python3
"""Runs the browser tests (see README.md): the REAL scripts of the DJ dashboard on the REAL rendered dashboard.html, in headless Chrome.

    python src/test/browser/run.py                    all scenarios
    python src/test/browser/run.py boundary           one (or several) by name
    python src/test/browser/run.py --list

What it does, in this order — and it never runs Maven inside the repo (the app runs from IntelliJ out of target/classes, and
devtools restarts it whenever that changes; CLAUDE.md):
  1. mirrors the repo, without target/ .git/ .idea/, into a work directory (default: <temp>/scan2play-browser-tests) — a second
     run only copies what changed, so Maven there builds incrementally;
  2. runs DashboardPageRenderTest (and GuestPageRenderTest, QrPrintPageTest, StaffPageRenderTest, ForWhomPagesWebTest, SummaryPageTest…) there with the copy's mvnw — they render the real
     dashboard.html, the guest page and the QR print page, and write the real Content-Security-Policy, into target/browser-harness/;
  3. starts the stand-in server (server.py) on a free port of 127.0.0.1 — one for each scenario running at once (--jobs): a
     scenario sets the server's state, so two at a time need two servers;
  4. for every scenario opens /dj/dashboard?scenario=NAME in a headless Chrome with a fresh profile; the page runs the scenario and
     POSTs its verdict to the stand-in server; the browser is closed when it has arrived (or after --timeout seconds);
  5. prints the verdicts (the failing steps with what was expected and what happened; a scenario's lines together), the slowest
     scenarios and the time of the whole run, and exits with 1 if any scenario failed.

Needs: Python 3 (standard library only), Java (the same one mvnw uses), Chrome or Edge. No Node, no new dependency.
"""
import argparse
import base64
import json
import os
import queue
import re
import socket
import shutil
import subprocess
import sys
import tempfile
import threading
import time
import urllib.request
from pathlib import Path

HERE = Path(__file__).resolve().parent
REPO = HERE.parents[2]
sys.dont_write_bytecode = True   # no __pycache__ next to the scripts: this is a directory of the repo
sys.path.insert(0, str(HERE))
import server  # noqa: E402  (the stand-in server, next to this file)

# What is left out of the copy: the build output (a running app may be restarting on it), git, the IDE.
NOT_COPIED = {'target', '.git', '.idea'}


def mirror(src, dst):
    """Makes dst a copy of src without the top-level NOT_COPIED. A file that has not changed (size, mtime) is not copied again,
    a file that is gone from src is removed from dst, and dst's own target/ stays — so Maven builds incrementally."""
    dst.mkdir(parents=True, exist_ok=True)
    wanted = set()
    for root, dirs, files in os.walk(src):
        root = Path(root)
        if root == src:
            dirs[:] = [d for d in dirs if d not in NOT_COPIED]
        target_dir = dst / root.relative_to(src)
        target_dir.mkdir(parents=True, exist_ok=True)
        wanted.add(target_dir)
        for name in files:
            source, target = root / name, target_dir / name
            wanted.add(target)
            if not target.exists() or target.stat().st_size != source.stat().st_size \
                    or int(target.stat().st_mtime) != int(source.stat().st_mtime):
                shutil.copy2(source, target)
    for root, dirs, files in os.walk(dst, topdown=False):
        root = Path(root)
        if root == dst:
            continue
        if root.relative_to(dst).parts[0] == 'target':
            continue
        for name in files:
            if root / name not in wanted:
                (root / name).unlink()
        if root not in wanted:
            shutil.rmtree(root, ignore_errors=True)
    # top-level files that are gone
    for entry in dst.iterdir():
        if entry.is_file() and entry not in wanted:
            entry.unlink()


def render(work):
    """The render tests in the copy: write target/browser-harness/dashboard*.html, guest.html, qr-print-*.html and csp.txt."""
    wrapper = work / ('mvnw.cmd' if os.name == 'nt' else 'mvnw')
    command = [str(wrapper), '-B', '-ntp', '-q', 'test', '-Dtest=DashboardPageRenderTest,GuestPageRenderTest,QrPrintPageTest,StaffPageRenderTest,SettingsPageRenderTest,GuidePageRenderTest,ProPageRenderTest,LegalPageRenderTest,TvScreenWebTest,KioskWebTest,DemoPageRenderTest,ForWhomPagesWebTest,SummaryPageTest,EmailStopWebTest,WishWebTest,WishesPageRenderTest,PasswordLoginSessionWebTest,PasswordLoginWebTest,GuestPollWebTest,PollsPageRenderTest,GuestBingoWebTest,BingoPageRenderTest,EventPlanHostWebTest,EventPlanPageRenderTest,NewPartyPageRenderTest', '-Dsurefire.failIfNoSpecifiedTests=false']
    if os.name != 'nt':
        command.insert(0, 'sh')   # mvnw is committed without the executable bit (mode 100644): a checkout on Linux could not run it directly
    print('rendering the dashboard in the copy: ' + ' '.join(command[1 if os.name == 'nt' else 2:]), flush=True)
    result = subprocess.run(command, cwd=work)
    if result.returncode != 0:
        sys.exit('A render test failed (see above) — nothing to run the scenarios on')


def find_chrome(explicit):
    candidates = [explicit, os.environ.get('S2P_CHROME')]
    if os.name == 'nt':
        for base in filter(None, (os.environ.get('ProgramFiles'), os.environ.get('ProgramFiles(x86)'), os.environ.get('LOCALAPPDATA'))):
            candidates += [os.path.join(base, 'Google', 'Chrome', 'Application', 'chrome.exe'),
                           os.path.join(base, 'Microsoft', 'Edge', 'Application', 'msedge.exe')]
    else:
        candidates += [shutil.which(n) for n in ('google-chrome', 'chromium', 'chromium-browser', 'chrome', 'microsoft-edge')]
        candidates += ['/Applications/Google Chrome.app/Contents/MacOS/Google Chrome']
    for candidate in candidates:
        if candidate and os.path.isfile(candidate):
            return candidate
    sys.exit('No Chrome or Edge found: pass --chrome PATH or set S2P_CHROME')


def scenario_names():
    """The names the scenario files register (S2P.scenario({ name: '...' })), in file order."""
    names = []
    for path in sorted((HERE / 'scenarios').glob('*.js')):
        names += re.findall(r"S2P\.scenario\(\{\s*name:\s*'([^']+)'", path.read_text(encoding='utf-8'))
    return names


def scenario_viewports():
    """The window size a scenario asks for (S2P.scenario({ name: '...', viewport: '390,844', ... })) — a phone's screen; the others
    run at the default size."""
    sizes = {}
    for path in sorted((HERE / 'scenarios').glob('*.js')):
        for block in re.split(r'S2P\.scenario\(\{', path.read_text(encoding='utf-8'))[1:]:
            name = re.match(r"\s*name:\s*'([^']+)'", block)
            # anywhere in the block: "page: 'x', viewport: '390,844', run: phone })" on one line ran at the default size unseen
            size = re.search(r"\bviewport:\s*'(\d+,\d+)'", block)
            if name and size:
                sizes[name.group(1)] = size.group(1)
    return sizes


def scenario_pdfs():
    """The pages a scenario's print must take (S2P.scenario({ name: '...', pdf: 1, ... })): once the page has given its verdict, it is
    printed to a PDF as Chrome prints it (DevTools Page.printToPDF, the page size of the stylesheet's @page) and its pages counted."""
    pages = {}
    for path in sorted((HERE / 'scenarios').glob('*.js')):
        for block in re.split(r'S2P\.scenario\(\{', path.read_text(encoding='utf-8'))[1:]:
            name = re.match(r"\s*name:\s*'([^']+)'", block)
            count = re.search(r"^\s*pdf:\s*(\d+)", block, re.M)
            if name and count:
                pages[name.group(1)] = int(count.group(1))
    return pages


def judge(verdict):
    """Whether a verdict passes, as harness.js judges it: every step, or — a control — every step it must fail failed."""
    steps, control = verdict['steps'], verdict.get('control')
    if control:
        return all(any(s['label'].startswith(p) and not s['pass'] for s in steps) for p in control['mustFail']) and not verdict.get('errors')
    return bool(steps) and all(s['pass'] for s in steps) and not verdict.get('errors')


def print_pdf(devtools, stand, name, verdict, pages):
    """Prints the page as it is now — the scenario's words and look — to results/NAME.pdf, and adds a step to the verdict: its pages,
    each A4 (595 × 842 pt). The screen's measures of "one A4 page" are the stylesheet's; this is what a printer gets."""
    printed = base64.b64decode(devtools.call('Page.printToPDF', preferCSSPageSize=True, printBackground=True)['data'])
    with open(os.path.join(stand.results, name + '.pdf'), 'wb') as f:
        f.write(printed)
    count = len(re.findall(rb'/Type\s*/Page(?![s\w])', printed))
    boxes = [(float(w), float(h)) for w, h in re.findall(rb'/MediaBox\s*\[\s*0\s+0\s+([\d.]+)\s+([\d.]+)\s*\]', printed)]
    a4 = bool(boxes) and all(abs(w - 595) < 2 and abs(h - 842) < 2 for w, h in boxes)
    verdict['steps'].append({'label': 'the print: %d A4 page%s' % (pages, '' if pages == 1 else 's'),
                             'actual': [count, a4], 'expected': [pages, True], 'pass': count == pages and a4})
    verdict['pass'] = judge(verdict)


DEFAULT_WINDOW = '1280,900'
# Scenarios at once (--jobs). Each is a browser of its own; more than the cores slows every one of them, and a scenario waiting
# for a page's timer then misses its time. Three on four cores: the whole suite about 2.7 times faster than one at a time, with a
# core to spare (the app in IntelliJ beside it, a slower runner); --jobs 1 for a run to compare with.
DEFAULT_JOBS = 3
SLOWEST_SHOWN = 15

# A headless browser's window is never narrower than about 500 px (measured: --window-size=390,844 gives innerWidth 496 … 504, in the
# old headless mode and the new, with any scale factor) — a phone's width is set through the DevTools protocol instead.
PHONE_WIDTH = 768


class DevTools:
    """The least of the Chrome DevTools protocol over its WebSocket (the standard library has no WebSocket client): one page's
    session, a command, its answer. The session must stay open while the page runs — closing it ends the emulation it set."""

    def __init__(self, profile, deadline):
        # the browser writes the port it picked (--remote-debugging-port=0) into the profile; on Windows the file may be locked while
        # it is being written (PermissionError: a scenario without a verdict, twice in some 500 runs), so it is read again until it is in
        port_file = Path(profile) / 'DevToolsActivePort'
        port = None
        while port is None:
            try:
                port = int(port_file.read_text().split()[0])
            except (OSError, ValueError, IndexError):
                if time.monotonic() > deadline:
                    raise RuntimeError('the browser did not open its DevTools port')
                time.sleep(0.1)
        page = None
        while page is None:
            try:
                pages = json.load(urllib.request.urlopen('http://127.0.0.1:%d/json/list' % port, timeout=5))
                page = next((p for p in pages if p.get('type') == 'page'), None)
            except (OSError, ValueError):
                pass
            if page is None:
                if time.monotonic() > deadline:
                    break
                time.sleep(0.1)
        if not page:
            raise RuntimeError('the browser has no page')
        path = page['webSocketDebuggerUrl'].split(str(port), 1)[1]
        self.sock = socket.create_connection(('127.0.0.1', port), timeout=10)
        key = base64.b64encode(os.urandom(16)).decode()
        self.sock.sendall(('GET %s HTTP/1.1\r\nHost: 127.0.0.1:%d\r\nUpgrade: websocket\r\nConnection: Upgrade\r\n'
                           'Sec-WebSocket-Key: %s\r\nSec-WebSocket-Version: 13\r\n\r\n' % (path, port, key)).encode())
        answer = b''
        while b'\r\n\r\n' not in answer:
            chunk = self.sock.recv(4096)
            if not chunk:
                raise RuntimeError('the DevTools WebSocket closed')
            answer += chunk
        if b' 101 ' not in answer.split(b'\r\n', 1)[0]:
            raise RuntimeError('the DevTools WebSocket refused: ' + answer.split(b'\r\n', 1)[0].decode(errors='replace'))
        self.buffer = answer.split(b'\r\n\r\n', 1)[1]
        self.last_id = 0

    def _read(self, n):
        while len(self.buffer) < n:
            chunk = self.sock.recv(65536)
            if not chunk:
                raise RuntimeError('the DevTools WebSocket closed')
            self.buffer += chunk
        data, self.buffer = self.buffer[:n], self.buffer[n:]
        return data

    def _message(self):
        """The next whole message (the browser sends unmasked frames; a long one may come in several)."""
        parts = []
        while True:
            head = self._read(2)
            length = head[1] & 0x7f
            if length == 126:
                length = int.from_bytes(self._read(2), 'big')
            elif length == 127:
                length = int.from_bytes(self._read(8), 'big')
            parts.append(self._read(length))
            if head[0] & 0x80:
                return b''.join(parts)

    def call(self, method, **params):
        self.last_id += 1
        payload = json.dumps({'id': self.last_id, 'method': method, 'params': params}).encode()
        mask = os.urandom(4)
        length = len(payload)
        header = bytes([0x81]) + (bytes([0x80 | length]) if length < 126 else bytes([0x80 | 126]) + length.to_bytes(2, 'big'))
        self.sock.sendall(header + mask + bytes(b ^ mask[i % 4] for i, b in enumerate(payload)))
        while True:
            message = json.loads(self._message())
            if message.get('id') == self.last_id:
                if 'error' in message:
                    raise RuntimeError('%s: %s' % (method, message['error']))
                return message.get('result')

    def close(self):
        try:
            self.sock.close()
        except OSError:
            pass


def kill(process):
    if process.poll() is not None:
        return
    if os.name == 'nt':
        subprocess.run(['taskkill', '/PID', str(process.pid), '/T', '/F'], capture_output=True)
    else:
        process.terminate()
    try:
        process.wait(15)
    except subprocess.TimeoutExpired:
        process.kill()


def new_profile():
    """A fresh profile directory for one browser (delete_profile). Its own name is always the same, only its parent's is new: on
    Windows every Chrome leaves "Chrome.<the profile directory's name>.Default" in the table of global atoms, which has 16384 places
    for all the user's programs and is emptied only by a sign-out or a restart. A new name per scenario fills it in some twenty whole
    runs, and then no program can copy a picture."""
    profile = os.path.join(tempfile.mkdtemp(prefix='s2p-chrome-'), 's2p-tests')
    os.mkdir(profile)
    return profile


def delete_profile(profile):
    """On Windows a Chrome just killed may hold its files a moment longer: a file in use is not deleted, so again until it is."""
    folder = os.path.dirname(profile)
    for _ in range(30):
        shutil.rmtree(folder, ignore_errors=True)
        if not os.path.exists(folder):
            return
        time.sleep(0.1)


def run_scenario(stand, port, name, chrome, timeout, no_sandbox=False, window=DEFAULT_WINDOW, pdf=None):
    """Opens the scenario in a fresh headless Chrome and waits for its verdict; None when none came (or the browser is gone). With
    pdf, the page is printed once it has its verdict (print_pdf)."""
    event = stand.event(name)
    event.clear()
    stand.result_data.pop(name, None)
    profile = new_profile()
    flags = ['--headless=new', '--disable-gpu', '--no-first-run', '--no-default-browser-check', '--disable-extensions',
             '--disable-background-networking', '--disable-component-update', '--disable-sync', '--mute-audio',
             '--window-size=' + window, '--user-data-dir=' + profile]
    if no_sandbox:
        flags.append('--no-sandbox')   # a CI runner may forbid the sandbox's user namespaces; the browser opens only pages of this stand-in
    # Nothing here needs the network: Bootstrap comes from the stand-in (its webjar), and the guest page's song suggestions may fail
    # (the CSP check of a request comes before the network). YouTube stays blocked: no page may reach it.
    blocked = ['www.youtube.com', 'i.ytimg.com', 'itunes.apple.com']
    flags.append('--host-resolver-rules=' + ', '.join('MAP %s ~NOTFOUND' % host for host in blocked))
    url = 'http://127.0.0.1:%d/dj/dashboard?scenario=%s' % (port, name)
    width, height = (int(n) for n in window.split(','))
    phone = width < PHONE_WIDTH
    if phone or pdf:
        flags.append('--remote-debugging-port=0')   # the page's width set before it loads, or its print after the verdict (DevTools)
    process = subprocess.Popen([chrome] + flags + ['about:blank' if phone or pdf else url], stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)
    devtools = None
    try:
        if phone or pdf:
            devtools = DevTools(profile, time.monotonic() + 30)
            if phone:
                # a phone's screen: this width and height, no scroll bar taking a part of it (mobile), the page's own viewport meta
                devtools.call('Emulation.setDeviceMetricsOverride', width=width, height=height, deviceScaleFactor=1, mobile=True)
            devtools.call('Page.navigate', url=url)
        # Wait for the verdict — but not the whole timeout for a browser that never started (a runner without a usable Chrome would
        # otherwise spend it on every scenario): once the process is gone, give the page a few seconds more and stop.
        deadline, gone_since = time.monotonic() + timeout, None
        while time.monotonic() < deadline and not event.wait(0.5):
            if process.poll() is not None:
                gone_since = gone_since or time.monotonic()
                if time.monotonic() - gone_since > 5:
                    print('      the browser exited with code %s before the scenario finished' % process.returncode, flush=True)
                    break
        if pdf and event.is_set():
            print_pdf(devtools, stand, name, stand.result_data[name], pdf)
    except (OSError, RuntimeError, ValueError, KeyError) as e:
        print('      the browser could not be driven (DevTools: the phone\'s width, the print): %s' % e, flush=True)
    finally:
        if devtools:
            devtools.close()
        kill(process)
        delete_profile(profile)
    return stand.result_data.get(name)


class PerThreadOutput:
    """sys.stdout that a worker thread can take for itself while it runs a scenario, so that the scenario's lines are printed
    together — never between the lines of another scenario running at the same time."""

    def __init__(self, real):
        self.real = real
        self.local = threading.local()

    def write(self, text):
        taken = getattr(self.local, 'lines', None)
        if taken is None:
            return self.real.write(text)
        taken.append(text)
        return len(text)

    def flush(self):
        if getattr(self.local, 'lines', None) is None:
            self.real.flush()

    def __getattr__(self, name):
        return getattr(self.real, name)


def run_all(wanted, stands, chrome, args, viewports, pdfs):
    """Runs the scenarios, as many at once as there are stand-in servers; returns {name: (passed, seconds)}."""
    output = sys.stdout
    todo = queue.Queue()
    for name in wanted:
        todo.put(name)
    done = {}
    lock = threading.Lock()

    def worker(stand, port):
        while True:
            try:
                name = todo.get_nowait()
            except queue.Empty:
                return
            output.local.lines = []
            started = time.monotonic()
            try:
                passed = show(name, run_scenario(stand, port, name, chrome, args.timeout, args.no_sandbox,
                                                 viewports.get(name, DEFAULT_WINDOW), pdfs.get(name)))
            except Exception as e:   # one scenario's runner failing must not stop the others, nor be taken for a pass
                print('FAIL  %s  (the runner failed: %r)' % (name, e))
                passed = False
            lines, output.local.lines = output.local.lines, None
            with lock:
                output.real.write(''.join(lines))
                output.real.flush()
                done[name] = (passed, time.monotonic() - started)

    workers = [threading.Thread(target=worker, args=(stand, port), daemon=True) for stand, port in stands]
    for thread in workers:
        thread.start()
    for thread in workers:
        thread.join()
    return done


def show(name, verdict):
    """Prints one verdict; returns whether the scenario passed."""
    if verdict is None:
        print('FAIL  %s  (no verdict: the page did not finish — a script error before the scenario, or too slow)' % name)
        return False
    steps, control = verdict['steps'], verdict.get('control')
    title = verdict.get('title') or ''
    failed = [s for s in steps if not s['pass']]
    if verdict['pass']:
        if control:
            print('ok    %s  — %s\n      the control fails as it must (%d of %d steps failed: %s)'
                  % (name, title, len(failed), len(steps), '; '.join(s['label'][:60] for s in failed if any(s['label'].startswith(p) for p in control['mustFail']))))
        else:
            print('ok    %s  — %s  (%d steps)' % (name, title, len(steps)))
        return True
    print('FAIL  %s  — %s' % (name, title))
    if control:
        missed = [p for p in control['mustFail'] if not any(s['label'].startswith(p) and not s['pass'] for s in steps)]
        print('      the control should have failed on: %s — but it did not, so the check cannot see the problem' % ', '.join(missed))
    for s in failed if not control else []:
        print('      x %s' % s['label'])
        if 'expected' in s:
            # an `undefined` actual value is left out of the JSON
            print('          expected %s\n          actual   %s' % (s['expected'], s.get('actual', 'undefined')))
    for error in verdict.get('errors', []):
        print('      uncaught error in the page: %s' % error)
    if verdict.get('consoleErrors'):
        print('      console: ' + ' | '.join(verdict['consoleErrors'][:5]))
    print('      loads: %s' % ' '.join(verdict.get('loads', [])))
    return False


def main():
    if hasattr(sys.stdout, 'reconfigure'):
        sys.stdout.reconfigure(encoding='utf-8', errors='replace')   # the labels have ⏮ ⏭ and Polish letters; a Windows console may not
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument('scenarios', nargs='*', help='names of scenarios (default: all)')
    parser.add_argument('--list', action='store_true', help='list the scenarios and exit')
    parser.add_argument('--work', default=os.path.join(tempfile.gettempdir(), 'scan2play-browser-tests'), help='the work directory (a copy of the repo)')
    parser.add_argument('--clean', action='store_true', help='delete the work directory first (a full build)')
    parser.add_argument('--no-render', action='store_true', help='copy the repo but do not run Maven: reuse the pages rendered by an earlier run (a quick loop while editing scenarios)')
    parser.add_argument('--chrome', help='path of chrome.exe / msedge.exe (else S2P_CHROME, else looked for)')
    parser.add_argument('--timeout', type=int, default=90, help='seconds to wait for one scenario')
    parser.add_argument('--no-sandbox', action='store_true', help="start Chrome with --no-sandbox (for a CI runner that forbids the sandbox; it only opens this stand-in's pages)")
    parser.add_argument('--jobs', type=int, default=DEFAULT_JOBS,
                        help='scenarios at once, each in its own browser on its own stand-in server (default %(default)s)')
    args = parser.parse_args()

    known = scenario_names()
    viewports = scenario_viewports()
    pdfs = scenario_pdfs()
    if args.list:
        print('\n'.join(known))
        return 0
    wanted = args.scenarios or known
    unknown = [n for n in wanted if n not in known]
    if unknown:
        sys.exit('unknown scenario: %s (known: %s)' % (', '.join(unknown), ', '.join(known)))

    work = Path(args.work).resolve()
    if work == REPO or REPO in work.parents:
        sys.exit('the work directory must not be inside the repo: ' + str(work))
    if args.clean and work.exists():
        shutil.rmtree(work)
    print('copying the repo to %s' % work, flush=True)
    mirror(REPO, work)
    rendered = work / 'target' / 'browser-harness'
    if args.no_render and (rendered / 'dashboard.html').is_file():
        print('reusing the pages rendered earlier')
    else:
        render(work)
    if not (rendered / 'dashboard.html').is_file():
        sys.exit('no rendered dashboard.html in ' + str(rendered))

    chrome = find_chrome(args.chrome)
    jobs = max(1, min(args.jobs, len(wanted)))
    servers, stands = [], []
    for _ in range(jobs):
        stand = server.Stand(str(work), rendered=str(rendered))
        httpd = server.make_server(stand)
        threading.Thread(target=httpd.serve_forever, daemon=True).start()
        servers.append(httpd)
        stands.append((stand, httpd.server_address[1]))
    print('%d stand-in server(s) on 127.0.0.1:%s — %d scenario(s) at once; browser: %s\n'
          % (jobs, ','.join(str(port) for _, port in stands), jobs, chrome), flush=True)

    started = time.monotonic()
    sys.stdout = PerThreadOutput(sys.stdout)
    try:
        done = run_all(wanted, stands, chrome, args, viewports, pdfs)
    finally:
        sys.stdout = sys.stdout.real
    for httpd in servers:
        httpd.shutdown()
    passed = all(done.get(name, (False, 0))[0] for name in wanted)
    slowest = sorted(done.items(), key=lambda item: -item[1][1])[:SLOWEST_SHOWN]
    print('\nthe slowest: ' + ', '.join('%s %.0f s' % (name, seconds) for name, (_, seconds) in slowest))
    print('%d scenario(s) in %.0f s, %d at once' % (len(done), time.monotonic() - started, jobs))
    print('%s — results: %s' % ('all scenarios passed' if passed else 'SOME SCENARIOS FAILED', stands[0][0].results))
    return 0 if passed else 1


if __name__ == '__main__':
    sys.exit(main())
