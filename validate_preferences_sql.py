from pathlib import Path
import re,sqlite3,tempfile
source=(Path(__file__).parent/'payload/DesktopPreferencesDatabase.kt').read_text()
schema=re.findall(r's\.executeUpdate\("(CREATE TABLE [^"]+)"\)',source)
assert len(schema)==3
commands=re.findall(r'prepareStatement\("([^"]+)"\)',source)
assert len(commands)==4,commands
list_key,delete,insert,scalar=commands
with tempfile.TemporaryDirectory() as d:
    file=Path(d)/'prefs.sqlite3'
    with sqlite3.connect(file) as db:
        db.execute('BEGIN')
        for sql in schema:db.execute(sql)
        db.execute(list_key,('library',));db.execute(list_key,('favorites',));db.executemany(insert,[('library',i,t) for i,t in enumerate(['a','b','a'])]);db.execute(scalar,('glass_blur','0.2'));db.execute('PRAGMA user_version=1');db.commit()
        db.execute('BEGIN');db.execute(delete,('library',));db.execute(insert,('library',0,'b'));db.execute(scalar,('glass_blur','0.6'));db.commit()
        db.execute('BEGIN');db.execute(delete,('library',));db.execute(scalar,('glass_blur','0.8'));db.rollback()
    with sqlite3.connect(file) as db:
        assert db.execute('PRAGMA user_version').fetchone()==(1,)
        assert db.execute('SELECT name FROM desktop_list_keys ORDER BY name').fetchall()==[('favorites',),('library',)]
        assert db.execute('SELECT value FROM desktop_list_items WHERE name=? ORDER BY ordinal',('library',)).fetchall()==[('b',)]
        assert db.execute('SELECT value FROM desktop_values WHERE name=?',('glass_blur',)).fetchone()==('0.6',)
print('PASS: preferences schema, list order/empty list identity, scalar UPSERT, rollback, restart')
