"""Exercise actual migration SQL and generated Room schema against a populated v2 database."""
from pathlib import Path
import re
import sqlite3

root = Path(__file__).resolve().parents[1]
source = (root / 'app/src/main/java/com/dcimgallery/raw/data/db/AppDatabase.kt').read_text(encoding='utf-8')
generated = (root / 'app/build/generated/ksp/release/java/com/dcimgallery/raw/data/db/AppDatabase_Impl.java').read_text(encoding='utf-8')
sql = re.findall(r'\.execSQL\("([^"\n]+)"\)', generated)
tables = [s for s in sql if s.startswith('CREATE TABLE') and 'room_master_table' not in s]
indices = [s for s in sql if s.startswith('CREATE INDEX')]
assert len(tables) == 4 and len(indices) == 1
old_schema = '''CREATE TABLE photos (
    uri TEXT NOT NULL PRIMARY KEY,
    displayName TEXT NOT NULL,
    sizeBytes INTEGER NOT NULL,
    lastModified INTEGER NOT NULL,
    takenAt INTEGER NOT NULL,
    folder TEXT NOT NULL,
    source TEXT NOT NULL
)'''
legacy_columns = 'uri, displayName, sizeBytes, lastModified, takenAt, folder, source'
legacy_query = f'SELECT {legacy_columns} FROM photos ORDER BY uri'
db = sqlite3.connect(':memory:')
db.execute(old_schema)
rows = [(f'photo-{i}', f'IMG_{i}.CR3', 40000000, i * 1000, i * 2000, 'DCIM', 'external') for i in range(50000)]
db.executemany(f'INSERT INTO photos ({legacy_columns}) VALUES (?,?,?,?,?,?,?)', rows)
before = db.execute(legacy_query).fetchall()
for statement in re.findall(r'db\.execSQL\("([^"\n]+)"\)', source):
    db.execute(statement)
assert db.execute(legacy_query).fetchall() == before
expected = sqlite3.connect(':memory:')
for statement in tables + indices:
    expected.execute(statement)
for name in ('photos', 'photo_formats', 'favorite_photos', 'trashed_photo_ids'):
    assert db.execute(f'PRAGMA table_info({name})').fetchall() == expected.execute(f'PRAGMA table_info({name})').fetchall()
    assert db.execute(f'PRAGMA index_list({name})').fetchall() == expected.execute(f'PRAGMA index_list({name})').fetchall()
query = 'SELECT * FROM photos ORDER BY takenAt DESC, displayName DESC, uri DESC'
plan = ' '.join(str(r) for r in db.execute('EXPLAIN QUERY PLAN ' + query))
assert 'index_photos_takenAt_displayName_uri' in plan and 'TEMP B-TREE' not in plan, plan
db.executemany('INSERT INTO photo_formats VALUES (?,?,?,?)', [('photo-1', 40000000, 1000, 'CR3'), ('missing', 1, 1, 'JPEG')])
dao = (root / 'app/src/main/java/com/dcimgallery/raw/data/db/PhotoFormatDao.kt').read_text(encoding='utf-8')
cleanup = re.search(r'@Query\("(DELETE FROM photo_formats[^"\n]+)"\)', dao).group(1)
db.execute(cleanup)
assert db.execute('SELECT uri FROM photo_formats').fetchall() == [('photo-1',)]
assert db.execute('PRAGMA integrity_check').fetchone()[0] == 'ok'
print('PASS: v2->v7 preserves 50,000 rows; migration matches generated Room schema; ordered query uses index; format cache orphan cleanup verified')
