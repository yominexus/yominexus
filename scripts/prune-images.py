#!/usr/bin/env python3
"""Delete container images of old dev releases.

Keeps every stable release, the newest KEEP_DEV dev releases, and the platform manifests they refer
to. Prints what it would delete unless --delete is passed.
"""
import json
import os
import re
import subprocess
import sys
from datetime import datetime, timedelta, timezone

KEEP_DEV = 3
# Images are pushed untagged before they are combined, so a parallel release may still need them.
UNTAGGED_GRACE = timedelta(days=1)
DEV_TAG = re.compile(r'(\d+)\.(\d+)\.(\d+)-dev\.(\d+)')

owner, name = os.environ['GITHUB_REPOSITORY'].lower().split('/')
api = f'orgs/{owner}/packages/container/{name}/versions'


def run(*args):
    return subprocess.run(args, check=True, stdout=subprocess.PIPE, text=True).stdout


def dev_release(tag):
    match = DEV_TAG.fullmatch(tag)
    return tuple(map(int, match.groups())) if match else None


def children(digest):
    manifest = json.loads(run('docker', 'buildx', 'imagetools', 'inspect', '--raw', f'ghcr.io/{owner}/{name}@{digest}'))
    return {child['digest'] for child in manifest.get('manifests', [])}


def main():
    pages = json.loads(run('gh', 'api', '--paginate', '--slurp', f'{api}?per_page=100'))
    versions = [version for page in pages for version in page]
    tags = {version['name']: version['metadata']['container']['tags'] for version in versions}

    releases = {dev_release(tag) for names in tags.values() for tag in names} - {None}
    kept_releases = set(sorted(releases)[-KEEP_DEV:])
    keep = {
        digest
        for digest, names in tags.items()
        if any(dev_release(tag) is None or dev_release(tag) in kept_releases for tag in names)
    }
    if not keep:
        sys.exit('No image to keep was found, nothing deleted')
    for digest in list(keep):
        keep |= children(digest)

    now = datetime.now(timezone.utc)
    for version in versions:
        digest = version['name']
        age = now - datetime.fromisoformat(version['created_at'].replace('Z', '+00:00'))
        if digest in keep or (not tags[digest] and age < UNTAGGED_GRACE):
            continue
        print('delete', digest, *tags[digest], flush=True)
        if '--delete' in sys.argv:
            run('gh', 'api', '-X', 'DELETE', f'{api}/{version["id"]}')
    print('kept', *sorted(tag for digest in keep for tag in tags.get(digest, [])))


if __name__ == '__main__':
    main()
