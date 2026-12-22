#!/usr/bin/env python3
"""Check that YomiNexus takes over the data of an official Suwayomi-Server.

usage: upgrade.py <Suwayomi-Server.jar> [setting=value ...]

Settings are passed to both servers, for example to test with PostgreSQL.
"""
import json
import os
import socket
import subprocess
import sys
import tempfile
import time
import urllib.error
import urllib.request
import zipfile
from contextlib import contextmanager
from io import BytesIO
from pathlib import Path

YOMINEXUS = Path(__file__).parents[1] / 'build' / 'YomiNexus.jar'
LOCAL_SOURCE = '0'
STATE = '''{
  mangas(condition: {inLibrary: true}) { nodes { title inLibraryAt categories { nodes { name } } } }
  chapters(condition: {isRead: true}) { nodes { name lastPageRead isBookmarked } }
  categories { nodes { name } }
}'''


@contextmanager
def server(jar, root, settings):
    with socket.socket() as sock:
        sock.bind(('127.0.0.1', 0))
        port = sock.getsockname()[1]
    config = {
        'rootDir': root / 'data', 'ip': '127.0.0.1', 'port': port, 'kcefEnabled': 'false',
        'initialOpenInBrowserEnabled': 'false', 'systemTrayEnabled': 'false', **settings,
    }
    java = Path(os.environ['JAVA_HOME'], 'bin', 'java') if 'JAVA_HOME' in os.environ else 'java'
    options = [f'-Dsuwayomi.tachidesk.config.server.{key}={value}' for key, value in config.items()]
    log = root / f'{jar.stem}.log'
    with log.open('wb') as output:
        process = subprocess.Popen(
            [java, f'-Djava.io.tmpdir={root}', *options, '-jar', jar], stdout=output, stderr=subprocess.STDOUT
        )

    def query(text):
        request = urllib.request.Request(
            f'http://127.0.0.1:{port}/api/graphql', json.dumps({'query': text}).encode(),
            {'Content-Type': 'application/json'},
        )
        with urllib.request.urlopen(request, timeout=30) as response:
            result = json.load(response)
        assert not result.get('errors'), result['errors']
        return result['data']

    try:
        for _ in range(120):
            assert process.poll() is None, f'{jar.name} stopped:\n{log.read_text(errors="replace")[-6000:]}'
            try:
                query('{ aboutServer { version } }')
                break
            except OSError:
                time.sleep(1)
        else:
            raise AssertionError(f'{jar.name} did not start')
        yield query, f'http://127.0.0.1:{port}/'
    finally:
        process.terminate()
        process.wait(30)


def add_library(root, query):
    for chapter in ('Chapter 1', 'Chapter 2'):
        folder = root / 'data' / 'local' / 'Example' / chapter
        folder.mkdir(parents=True)
        (folder / '001.png').write_bytes(b'')
    manga = query(
        f'mutation {{ fetchSourceManga(input: {{source: "{LOCAL_SOURCE}", type: POPULAR, page: 1}}) {{ mangas {{ id }} }} }}'
    )['fetchSourceManga']['mangas'][0]['id']
    chapters = query(f'mutation {{ fetchChapters(input: {{mangaId: {manga}}}) {{ chapters {{ id }} }} }}')
    chapter = chapters['fetchChapters']['chapters'][0]['id']
    category = query('mutation { createCategory(input: {name: "Reading"}) { category { id } } }')
    category = category['createCategory']['category']['id']
    query(f'mutation {{ updateManga(input: {{id: {manga}, patch: {{inLibrary: true}}}}) {{ manga {{ id }} }} }}')
    query(
        f'mutation {{ updateMangaCategories(input: {{id: {manga}, patch: {{addToCategories: [{category}]}}}})'
        ' { manga { id } } }'
    )
    query(
        f'mutation {{ updateChapter(input: {{id: {chapter}, patch: {{isRead: true, isBookmarked: true}}}})'
        ' { chapter { id } } }'
    )


def check_web_interface(url):
    with zipfile.ZipFile(YOMINEXUS) as jar, zipfile.ZipFile(BytesIO(jar.read('WebUI.zip'))) as bundle:
        expected = bundle.read('index.html')
    for _ in range(60):
        try:
            with urllib.request.urlopen(url, timeout=30) as response:
                if response.read() == expected:
                    return
        except urllib.error.HTTPError:
            pass  # not extracted yet
        time.sleep(1)
    raise AssertionError('YomiNexus does not serve its own web interface')


def main():
    official = Path(sys.argv[1]).resolve()
    settings = dict(setting.split('=', 1) for setting in sys.argv[2:])
    with tempfile.TemporaryDirectory(ignore_cleanup_errors=True) as folder:
        root = Path(folder)
        with server(official, root, settings) as (query, _):
            add_library(root, query)
            time.sleep(3)  # Windows cannot stop the server gracefully, so give H2 time to write
        with server(official, root, settings) as (query, _):
            before = query(STATE)
        assert before['mangas']['nodes'] and before['chapters']['nodes'], before
        for _ in range(2):
            with server(YOMINEXUS, root, settings) as (query, url):
                check_web_interface(url)
                after = query(STATE)
                assert after == before, f'{before}\n{after}'
                title = before['mangas']['nodes'][0]['title']
                manga = query(f'{{ mangas(condition: {{title: "{title}"}}) {{ nodes {{ id acquisitionPolicy }} }} }}')
                manga = manga['mangas']['nodes'][0]
                assert manga['acquisitionPolicy'] == 'MANUAL', manga
                query(
                    f'mutation {{ updateManga(input: {{id: {manga["id"]}, patch: {{acquisitionPolicy: MANUAL}}}})'
                    ' { manga { id } } }'
                )
        if settings.get('databaseType', 'H2') == 'H2':
            assert (root / 'data' / 'database-before-yominexus.zip').stat().st_size > 0
    print(f'{official.name}: library, categories and read chapters kept')


if __name__ == '__main__':
    main()
