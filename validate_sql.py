#!/usr/bin/env python3
"""Check actual schema/UPSERT statements extracted from DesktopLibrary.kt with Python SQLite.
This verifies the SQL contract, not Kotlin, JDBC, Gradle or platform runtime.
"""
from pathlib import Path
import re, sqlite3, tempfile, textwrap

source=(Path(__file__).parent/'payload/DesktopLibrary.kt').read_text()
schema=re.findall(r's\.executeUpdate\("(CREATE [^"]+)"\)',source)
assert len(schema)==5, schema
upsert=textwrap.dedent(re.search(r'prepareStatement\("""\s*(INSERT INTO playlists.+?)\s*"""\.trimIndent\(\)\)',source,re.S).group(1))
track=re.search(r'prepareStatement\("(INSERT INTO playlist_tracks[^\"]+)"\)',source).group(1)
play=re.search(r'prepareStatement\("(INSERT OR IGNORE INTO listening_events[^\"]+)"\)',source).group(1)

def migrate(c,fail=False):
    c.execute('BEGIN')
    try:
        for stmt in schema:c.execute(stmt)
        c.execute(upsert,('p','Original',1,2))
        c.executemany(track,[('p',i,t) for i,t in enumerate(['a','C:\\Music\\song.mp3','a'])])
        c.execute(play,('abcdefghijk',100,3500))
        if fail:raise RuntimeError('simulated migration failure')
        c.execute('PRAGMA user_version=1')
        c.commit()
    except BaseException:
        c.rollback();raise

with tempfile.TemporaryDirectory() as d:
    db=Path(d)/'lib.sqlite3'
    with sqlite3.connect(db) as c:
        c.execute('PRAGMA foreign_keys=ON')
        try:migrate(c,True)
        except RuntimeError:pass
        else:raise AssertionError('expected rollback')
        assert c.execute('PRAGMA user_version').fetchone()==(0,)
        assert c.execute("SELECT count(*) FROM sqlite_master WHERE name='playlists'").fetchone()==(0,)
        migrate(c)
        assert c.execute('PRAGMA user_version').fetchone()==(1,)
        assert c.execute('SELECT track FROM playlist_tracks ORDER BY ordinal').fetchall()==[('a',),('C:\\Music\\song.mp3',),('a',)]
        assert c.execute(upsert,('p','same',1,2)).rowcount==0
        assert c.execute(upsert,('p','older',1,1)).rowcount==0
        assert c.execute(upsert,('p','newer',1,3)).rowcount==1
        assert c.execute('SELECT title FROM playlists').fetchone()==('newer',)
        c.execute(play,('abcdefghijk',100,9000))
        assert c.execute('SELECT played_ms FROM listening_events').fetchone()==(3500,)
        c.execute('DELETE FROM playlists WHERE id=?',('p',))
        assert c.execute('SELECT count(*) FROM playlist_tracks').fetchone()==(0,)
    with sqlite3.connect(db) as c:
        assert c.execute('PRAGMA user_version').fetchone()==(1,)
        assert c.execute('SELECT count(*) FROM playlists').fetchone()==(0,)
        assert c.execute('SELECT count(*) FROM listening_events').fetchone()==(1,)
print('PASS: 5 actual schema statements, transactional rollback/retry, ordered tracks, timestamp conflict rules, listening deduplication, cascade and restart persistence')
