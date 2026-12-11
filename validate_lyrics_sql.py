"""Exercise SQL literals in the Kotlin adapter using Python SQLite, not a JDBC runtime claim."""
from pathlib import Path
import re, sqlite3, tempfile
source=(Path(__file__).parent/'payload/DesktopLyricDatabase.kt').read_text()
sql=re.findall(r'"((?:CREATE (?:TABLE|INDEX)|PRAGMA user_version=1|INSERT OR REPLACE INTO|DELETE FROM|SELECT songId|SELECT v FROM)[^"\n]*)"',source)
find=lambda prefix:next(x for x in sql if x.startswith(prefix))
with tempfile.TemporaryDirectory() as tmp:
    p=Path(tmp)/'lyrics.sqlite3'
    with sqlite3.connect(p) as db:
        for s in sql:
            if s.startswith(('CREATE ','PRAGMA user_version=')):db.execute(s)
        put=find('INSERT OR REPLACE INTO lyrics(')
        db.execute(put,('track','USER',1,'[00:01.00]Fixture',123))
        db.execute(put,('track','YTMUSIC',0,'',124))
        db.execute(put,('track','USER',1,'[00:02.00]Fixture',125))
        db.execute(find('INSERT OR REPLACE INTO lyric_preferences('),('choice','track','USER'))
    db=sqlite3.connect(p)
    assert db.execute('PRAGMA user_version').fetchone()==(1,)
    assert db.execute(find('SELECT songId,source,synced,content,fetchedAt FROM lyrics WHERE songId=? AND source=?'),('track','USER')).fetchone()==('track','USER',1,'[00:02.00]Fixture',125)
    assert db.execute(find("SELECT songId,COUNT(*),MAX(fetchedAt)" )).fetchall()==[('track',1,125)]
    assert db.execute(find('SELECT v FROM lyric_preferences'),('choice','track')).fetchone()==('USER',)
    db.execute(find("DELETE FROM lyrics WHERE content=''") )
    assert db.execute('SELECT count(*) FROM lyrics').fetchone()==(1,)
    db.execute(find('DELETE FROM lyric_preferences WHERE namespace=? AND k=?'),('choice','track'));db.commit()
    assert db.execute(find('SELECT v FROM lyric_preferences'),('choice','track')).fetchone() is None
    db.close()
print('Lyrics SQLite schema, replacement, miss deletion, namespace persistence and reopen: passed')
