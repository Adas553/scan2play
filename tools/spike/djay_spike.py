#!/usr/bin/env python3
"""
A risk spike for reading djay Pro (Algoriddim) on the DJ's computer, like dj_history_spike.py for VirtualDJ and Serato.

djay keeps its library and its history in an SQLite file, MediaLibrary.db, whose layout no one documents (What's Now Playing reads
it, "basic" support). This script does not guess the layout: it copies the file (with its -wal / -shm, so nothing is ever opened
in djay's own folder but for reading) to a temporary folder and prints what is in it, or watches it and prints each row that
appears or changes while the DJ loads and plays songs — what tells which table says "played" and when. It sends nothing and
writes nothing outside the temporary folder. Standard library only (Windows' or macOS' own Python 3.9+).

Usage:
  python tools/spike/djay_spike.py find                  where MediaLibrary.db (and NowPlaying.txt) are
  python tools/spike/djay_spike.py dump  [MediaLibrary.db] the tables, their columns and row counts, the last rows of each
  python tools/spike/djay_spike.py watch [MediaLibrary.db] every 2 s: the rows added or changed since the last look (Ctrl+C ends)

The trial for `watch`: start it, then in djay (1) load a song on deck 1 and wait 30 s without playing it, (2) play it 60 s,
(3) load and play a second one on deck 2, crossfade, (4) a song from TIDAL inside djay. Note the clock time of each step.
Without a path the file is looked for in the usual places (`find`).
"""

import datetime
import hashlib
import os
import pathlib
import re
import shutil
import sqlite3
import sys
import tempfile
import time

HOME = pathlib.Path.home()
CANDIDATES = [
    HOME / "Music" / "djay" / "djay Media Library" / "MediaLibrary.db",                     # Windows
    HOME / "Music" / "djay" / "djay Media Library.djayMediaLibrary" / "MediaLibrary.db",    # macOS
]
SEARCH_ROOTS = [HOME / "Music" / "djay", HOME / "Library" / "Containers", HOME / "OneDrive" / "Music" / "djay"]
FULL_TABLE_ROWS = 20000   # a table up to this size is compared row by row; a bigger one only by its last LAST_ROWS rows
LAST_ROWS = 500


def find_files():
    found = [p for p in CANDIDATES if p.is_file()]
    for root in SEARCH_ROOTS:
        if root.is_dir():
            for pattern in ("MediaLibrary.db", "NowPlaying.txt", "*.djayMediaLibrary"):
                for p in root.rglob(pattern):
                    if "algoriddim" in str(p).lower() or "djay" in str(p).lower():
                        if p not in found:
                            found.append(p)
    return found


def default_db():
    for p in find_files():
        if p.name == "MediaLibrary.db":
            return p
    sys.exit("MediaLibrary.db not found — give its path (`find` lists what was seen).")


def snapshot_connection(db: pathlib.Path, tmp: pathlib.Path):
    """A copy of the database with its WAL, so the latest rows djay wrote are seen and its own files are only read."""
    for suffix in ("", "-wal", "-shm"):
        src = pathlib.Path(str(db) + suffix)
        dst = tmp / ("copy.db" + suffix)
        if src.is_file():
            shutil.copyfile(src, dst)
        elif dst.exists():
            dst.unlink()
    con = sqlite3.connect(str(tmp / "copy.db"))
    con.text_factory = bytes
    return con


STRING_RUN = re.compile(rb"[\x20-\x7e\xc2-\xf4][\x20-\x7e\x80-\xbf\xc2-\xf4]{2,}")


def blob_strings(b: bytes, limit=10):
    """The readable texts inside a binary value (an archived object keeps its titles as UTF-8 runs)."""
    out = []
    for m in STRING_RUN.finditer(b):
        s = m.group().decode("utf-8", "ignore").strip()
        if len(s) >= 3 and not s.isdigit():
            out.append(s[:60])
        if len(out) >= limit:
            break
    return out


def show_value(v):
    if v is None:
        return "NULL"
    if isinstance(v, bytes):
        try:
            s = v.decode("utf-8")
            if s.isprintable():
                return repr(s[:80])
        except UnicodeDecodeError:
            pass
        return f"<{len(v)} B: {' | '.join(blob_strings(v))}>"
    if isinstance(v, (int, float)):
        when = as_time(v)
        return f"{v} ({when})" if when else str(v)
    return repr(v)


def as_time(v):
    """A number that looks like a moment: Unix seconds or Apple's seconds since 2001 (Core Data, NSDate)."""
    try:
        if 1.5e9 < v < 2.2e9:
            return datetime.datetime.fromtimestamp(v).strftime("%Y-%m-%d %H:%M:%S unix")
        if 5.0e8 < v < 1.2e9:
            return datetime.datetime.fromtimestamp(v + 978307200).strftime("%Y-%m-%d %H:%M:%S apple")
    except (OverflowError, OSError, ValueError):
        pass
    return None


def tables(con):
    rows = con.execute("SELECT name, sql FROM sqlite_master WHERE type='table' ORDER BY name").fetchall()
    return [(n.decode(), (s or b"").decode()) for n, s in rows]


def columns(con, table):
    return [r[1].decode() if isinstance(r[1], bytes) else r[1] for r in con.execute(f'PRAGMA table_info("{table}")')]


def has_rowid(con, table):
    try:
        con.execute(f'SELECT rowid FROM "{table}" LIMIT 1').fetchall()
        return True
    except sqlite3.OperationalError:
        return False


def dump(db):
    with tempfile.TemporaryDirectory(prefix="djay_spike_") as tmp:
        con = snapshot_connection(db, pathlib.Path(tmp))
        print(f"{db}  ({db.stat().st_size} B, changed {datetime.datetime.fromtimestamp(db.stat().st_mtime):%Y-%m-%d %H:%M:%S})")
        for name, sql in tables(con):
            count = con.execute(f'SELECT COUNT(*) FROM "{name}"').fetchone()[0]
            print(f"\n== {name}  ({count} rows)\n   {sql}")
            cols = columns(con, name)
            if "collection" in cols:   # a key-value store (YapDatabase-like): what kinds of objects it holds
                for coll, n in con.execute(f'SELECT collection, COUNT(*) FROM "{name}" GROUP BY collection ORDER BY 2 DESC LIMIT 40'):
                    print(f"   collection {show_value(coll)}: {n}")
            order = "ORDER BY rowid DESC" if has_rowid(con, name) else ""
            for row in con.execute(f'SELECT * FROM "{name}" {order} LIMIT 3'):
                print("   - " + ", ".join(f"{c}={show_value(v)}" for c, v in zip(cols, row)))
        con.close()


def fingerprint(con):
    state = {}
    for name, _ in tables(con):
        if not has_rowid(con, name):
            continue
        count = con.execute(f'SELECT COUNT(*) FROM "{name}"').fetchone()[0]
        query = f'SELECT rowid, * FROM "{name}"' if count <= FULL_TABLE_ROWS else \
            f'SELECT rowid, * FROM "{name}" ORDER BY rowid DESC LIMIT {LAST_ROWS}'
        rows = {}
        for row in con.execute(query):
            rows[row[0]] = (hashlib.sha1(repr(row[1:]).encode()).hexdigest(), row[1:])
        state[name] = (columns(con, name), rows)
    return state


def watch(db):
    files = [pathlib.Path(str(db) + s) for s in ("", "-wal")]
    with tempfile.TemporaryDirectory(prefix="djay_spike_") as tmp:
        tmp = pathlib.Path(tmp)
        con = snapshot_connection(db, tmp)
        before = fingerprint(con)
        con.close()
        stamp = [f.stat().st_mtime if f.exists() else 0 for f in files]
        print(f"Watching {db} — {sum(len(r) for _, r in before.values())} rows. Load / play songs in djay; Ctrl+C ends.")
        while True:
            time.sleep(2)
            now_stamp = [f.stat().st_mtime if f.exists() else 0 for f in files]
            if now_stamp == stamp:
                continue
            stamp = now_stamp
            try:
                con = snapshot_connection(db, tmp)
                after = fingerprint(con)
                con.close()
            except (sqlite3.DatabaseError, OSError) as e:   # caught mid-write: the next look will have it
                print(f"{datetime.datetime.now():%H:%M:%S}  (not readable this time: {e})")
                continue
            print(f"\n{datetime.datetime.now():%H:%M:%S}  the file changed")
            for name, (cols, rows) in after.items():
                old = before.get(name, (cols, {}))[1]
                for rowid, (h, values) in rows.items():
                    if rowid not in old:
                        kind = "NEW"
                    elif old[rowid][0] != h:
                        kind = "CHANGED"
                    else:
                        continue
                    shown = values if kind == "NEW" else \
                        [v if v != ov else "…" for v, ov in zip(values, old[rowid][1])]
                    print(f"  {kind:7} {name} #{rowid}: " +
                          ", ".join(f"{c}={show_value(v) if v != '…' else '…'}" for c, v in zip(cols, shown)))
                for rowid in old.keys() - rows.keys():
                    if len(rows) < LAST_ROWS or rowid > min(rows, default=0):
                        print(f"  GONE    {name} #{rowid}")
            before = after


def main():
    if len(sys.argv) < 2 or sys.argv[1] not in ("find", "dump", "watch"):
        sys.exit(__doc__)
    if sys.argv[1] == "find":
        found = find_files()
        for p in found:
            print(p, f"({p.stat().st_size} B)" if p.is_file() else "(folder)")
        if not found:
            print("Nothing found under", ", ".join(str(r) for r in SEARCH_ROOTS))
        return
    db = pathlib.Path(sys.argv[2]) if len(sys.argv) > 2 else default_db()
    if sys.argv[1] == "dump":
        dump(db)
    else:
        try:
            watch(db)
        except KeyboardInterrupt:
            print("\nEnded.")


if __name__ == "__main__":
    if os.name == "nt":
        sys.stdout.reconfigure(encoding="utf-8", errors="replace")
    main()
