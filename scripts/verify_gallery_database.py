"""Exercise actual migration SQL and generated Room schema against a populated v2 database."""
from pathlib import Path
import re
import sqlite3
from tempfile import TemporaryDirectory

root = Path(__file__).resolve().parents[1]
source = (root / 'app/src/main/java/com/dcimgallery/raw/data/db/AppDatabase.kt').read_text(encoding='utf-8')
generated = (root / 'app/build/generated/ksp/release/java/com/dcimgallery/raw/data/db/AppDatabase_Impl.java').read_text(encoding='utf-8')
sql = re.findall(r'\.execSQL\("([^"\n]+)"\)', generated)
tables = [s for s in sql if s.startswith('CREATE TABLE') and 'room_master_table' not in s]
indices = [s for s in sql if s.startswith(('CREATE INDEX', 'CREATE UNIQUE INDEX'))]
assert len(tables) == 7 and len(indices) == 3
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
for name in ('photos', 'photo_formats', 'favorite_photos', 'trashed_photo_ids', 'albums', 'album_photos', 'photo_cities'):
    assert db.execute(f'PRAGMA table_info({name})').fetchall() == expected.execute(f'PRAGMA table_info({name})').fetchall()
    assert db.execute(f'PRAGMA index_list({name})').fetchall() == expected.execute(f'PRAGMA index_list({name})').fetchall()
    assert db.execute(f'PRAGMA foreign_key_list({name})').fetchall() == expected.execute(f'PRAGMA foreign_key_list({name})').fetchall()
query = 'SELECT * FROM photos ORDER BY takenAt DESC, displayName DESC, uri DESC'
plan = ' '.join(str(r) for r in db.execute('EXPLAIN QUERY PLAN ' + query))
assert 'index_photos_takenAt_displayName_uri' in plan and 'TEMP B-TREE' not in plan, plan
db.executemany('INSERT INTO photo_formats VALUES (?,?,?,?)', [('photo-1', 40000000, 1000, 'CR3'), ('missing', 1, 1, 'JPEG')])
dao = (root / 'app/src/main/java/com/dcimgallery/raw/data/db/PhotoFormatDao.kt').read_text(encoding='utf-8')
cleanup = re.search(r'@Query\("(DELETE FROM photo_formats[^"\n]+)"\)', dao).group(1)
db.execute(cleanup)
assert db.execute('SELECT uri FROM photo_formats').fetchall() == [('photo-1',)]
assert db.execute('PRAGMA integrity_check').fetchone()[0] == 'ok'
print('PASS: v2->v9 preserves 50,000 rows; migration matches generated Room schema; ordered query and format cache cleanup verified')

city_dao = (root / 'app/src/main/java/com/dcimgallery/raw/data/db/PhotoCityDao.kt').read_text(encoding='utf-8')
city_queries = {
    name: statement for statement, name in re.findall(r'@Query\("""(.*?)"""\)\s+(?:suspend )?fun (\w+)', city_dao, re.S)
}
assert city_queries.keys() == {'pending', 'save', 'observeCity', 'observeCovers'}
with TemporaryDirectory() as folder:
    path = Path(folder) / 'gallery.db'
    city_db = sqlite3.connect(path)
    city_db.row_factory = sqlite3.Row
    city_db.execute('PRAGMA foreign_keys = ON')
    for statement in tables + indices:
        if 'photo_cities' not in statement:
            city_db.execute(statement)

    def add_photo(uri, order, media_source='local', video_mime=None):
        city_db.execute(
            f'INSERT INTO photos ({legacy_columns}, videoMimeType) VALUES (?,?,?,?,?,?,?,?)',
            (uri, uri + '.jpg', 10000, 1000, order, 'Camera', media_source, video_mime),
        )

    for i in range(5):
        add_photo(f'shenzhen-{i}', i)
    add_photo('chengdu', 7)
    add_photo('no-gps', 10)
    add_photo('video', 11, video_mime='video/mp4')
    add_photo('tree-a/document/photo', 12, 'external')
    add_photo('tree-b/document/photo', 13, 'external')
    city_db.execute("INSERT INTO favorite_photos VALUES ('shenzhen-0')")
    city_db.execute("INSERT INTO albums VALUES (1, 'local', 'Saved', 'saved')")
    city_db.execute("INSERT INTO album_photos VALUES (1, 0, 'shenzhen-0')")
    migration = source.split('private val MIGRATION_8_9', 1)[1]
    for statement in re.findall(r'db\.execSQL\("([^"\n]+)"\)', migration):
        city_db.execute(statement)
    assert city_db.execute('SELECT uri FROM favorite_photos').fetchone()[0] == 'shenzhen-0'
    assert city_db.execute('SELECT uri FROM album_photos').fetchone()[0] == 'shenzhen-0'

    def query_city(name, **values):
        args = {'source': 'local', 'uriPrefix': '', 'afterUri': '', **values}
        return city_db.execute(city_queries[name], args).fetchall()

    def save_city(uri, city, modified=1000):
        query_city('save', uri=uri, city=city, sizeBytes=10000, lastModified=modified)

    pending = query_city('pending')
    assert len(pending) == 7 and all(row['uri'] != 'video' for row in pending)
    for photo in pending:
        uri = photo['uri']
        save_city(uri, '深圳市' if uri.startswith('shenzhen') else '成都市' if uri == 'chengdu' else None)
    save_city('tree-a/document/photo', '成都市')
    save_city('tree-b/document/photo', '深圳市')
    city_db.commit()
    city_db.close()

    # Start with the persisted records in a new connection and verify unchanged files aren't pending.
    city_db = sqlite3.connect(path)
    city_db.row_factory = sqlite3.Row
    city_db.execute('PRAGMA foreign_keys = ON')
    assert query_city('pending') == []
    covers = query_city('observeCovers')
    assert [(row['city'], row['uri'], row['photoCount']) for row in covers] == [
        ('深圳市', f'shenzhen-{i}', 5) for i in (4, 3, 2, 1)
    ] + [('成都市', 'chengdu', 1)]
    assert len(query_city('observeCity', city='深圳市')) == 5
    external = query_city('observeCovers', source='external', uriPrefix='tree-a/document/')
    assert [(row['city'], row['photoCount']) for row in external] == [('成都市', 1)]

    city_db.execute("UPDATE photos SET lastModified = 2000 WHERE uri = 'shenzhen-4'")
    add_photo('new-photo', 20)
    save_city('shenzhen-4', '成都市')  # A read of the old version finished late.
    assert len(query_city('observeCity', city='深圳市')) == 4
    assert [row['uri'] for row in query_city('pending')] == ['new-photo', 'shenzhen-4']
    save_city('shenzhen-4', '成都市', modified=2000)
    assert len(query_city('observeCity', city='成都市')) == 2
    city_db.execute("DELETE FROM photos WHERE uri = 'chengdu'")
    save_city('chengdu', '成都市')  # A read finished after deletion.
    assert len(query_city('observeCity', city='成都市')) == 1
    assert city_db.execute("SELECT * FROM photo_cities WHERE uri = 'chengdu'").fetchone() is None
    assert city_db.execute('PRAGMA foreign_key_check').fetchall() == []
    city_db.close()
print('PASS: v8->v9 preserves saved albums and favorites; city index survives reopening, limits covers, and handles scope, updates, and deletions')
