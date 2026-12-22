import json
import os
import socket
import subprocess
import tempfile
import time
import urllib.error
import urllib.request
import zipfile
from io import BytesIO
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
JAR = ROOT / 'build/YomiNexus.jar'


def check_server(base_url, expected_ui):
    with urllib.request.urlopen(base_url, timeout=2) as response:
        if response.read() != expected_ui:
            raise AssertionError('The server did not serve the bundled WebUI')

    request = urllib.request.Request(
        f'{base_url}/api/graphql',
        data=b'{"query":"{ aboutServer { version } }"}',
        headers={'Content-Type': 'application/json'},
    )
    with urllib.request.urlopen(request, timeout=2) as response:
        result = json.load(response)
        if not result.get('data') or not result['data'].get('aboutServer'):
            raise AssertionError(f'Expected the server info query to succeed: {result}')


def main():
    with zipfile.ZipFile(JAR) as app:
        bundled_ui = app.read('WebUI.zip')
        if app.namelist().count('WebUI.zip') != 1 or bundled_ui != (ROOT / 'build/WebUI.zip').read_bytes():
            raise AssertionError('Expected exactly the WebUI built by scripts/build.sh')
    with zipfile.ZipFile(BytesIO(bundled_ui)) as ui:
        expected_ui = ui.read('index.html')

    with socket.socket() as listener:
        listener.bind(('127.0.0.1', 0))
        port = listener.getsockname()[1]

    java_home = os.environ.get('JAVA_HOME')
    java = str(Path(java_home) / 'bin/java') if java_home else 'java'
    with tempfile.TemporaryDirectory() as temp:
        root = Path(temp)
        properties = {
            'rootDir': root / 'data',
            'ip': '127.0.0.1',
            'port': port,
            'webUIChannel': 'bundled',
            'webUIUpdateCheckInterval': 0,
            'initialOpenInBrowserEnabled': 'false',
            'systemTrayEnabled': 'false',
        }
        args = [f'-Dsuwayomi.tachidesk.config.server.{key}={value}' for key, value in properties.items()]
        log_path = root / 'server.log'
        with log_path.open('wb') as log:
            server = subprocess.Popen(
                [java, f'-Djava.io.tmpdir={root}', *args, '-jar', JAR],
                stdout=log,
                stderr=subprocess.STDOUT,
            )
            try:
                for _ in range(60):
                    if server.poll() is not None:
                        raise RuntimeError(f'Server exited with status {server.returncode}')
                    try:
                        check_server(f'http://127.0.0.1:{port}', expected_ui)
                        print('Bundled WebUI and GraphQL smoke test passed')
                        return
                    except (urllib.error.URLError, TimeoutError):
                        time.sleep(1)
                raise RuntimeError('Server did not serve WebUI and GraphQL in time')
            except Exception:
                print(log_path.read_text(encoding='utf-8', errors='replace'))
                raise
            finally:
                server.terminate()
                try:
                    server.wait(timeout=15)
                except subprocess.TimeoutExpired:
                    server.kill()
                    server.wait()


if __name__ == '__main__':
    main()
