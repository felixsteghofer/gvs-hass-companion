#!/usr/bin/env python3
"""Cut a GVS Hass Companion release: one version for the integration and its panel app.

    source .local/dahoam/build.env && python3 tools/release.py 0.1.45

The integration manifest version is the product version. The panel app is rebuilt
with that version only when its sources changed since the previous release;
otherwise the previous release's APK is bundled unchanged, keeping its version,
so an integration-only release never offers a panel update.

Steps: check the tree and changelog, run the HA tests, bump the version, build or
reuse the APK, package the integration, retain everything under
.local/releases/<version>/, then commit and tag v<version> locally. Nothing is
pushed or deployed.
"""
from pathlib import Path
import sys
sys.dont_write_bytecode = True
import argparse
import datetime
import hashlib
import json
import os
import re
import shutil
import subprocess

ROOT = Path(__file__).resolve().parents[1]
MANIFEST = ROOT / 'homeassistant/custom_components/dahoam/manifest.json'
FRONTEND = ROOT / 'homeassistant/custom_components/dahoam/frontend'
CHANGELOG = ROOT / 'CHANGELOG.md'
RELEASES = ROOT / '.local/releases'
BUILD = ROOT / '.local/dahoam/build'
VENV_PYTHON = ROOT / '.local/companion/venv/bin/python'
# The per-job transaction runs from the HA payload on every install. It is
# never compiled into the APK or installed as a persistent boot file.
TRANSACTION = 'apps/dahoam-native/deployment/transaction.sh'
APP_PATHS = ['apps/dahoam-native']
# Released content; never allowed to carry uncommitted changes.
RELEASED_PATHS = [*APP_PATHS, 'homeassistant', 'CHANGELOG.md']
VERSION = re.compile(r'(\d+)\.(\d+)\.(\d+)')


def git(*args, capture=True):
    result = subprocess.run(['git', '-C', str(ROOT), *args], check=True, capture_output=capture, text=True)
    return result.stdout.strip() if capture else None


def parse(version):
    match = VERSION.fullmatch(version)
    if not match:
        raise SystemExit(f'Release versions are X.Y.Z, got {version!r}')
    return tuple(map(int, match.groups()))


def sha256(path):
    return hashlib.sha256(path.read_bytes()).hexdigest()


def previous_release():
    """Latest v-tag by version, or None before the first tagged release."""
    tags = [t for t in git('tag', '--list', 'v*').splitlines() if VERSION.fullmatch(t[1:])]
    return max(tags, key=lambda t: parse(t[1:]), default=None)


def unreleased_notes():
    text = CHANGELOG.read_text()
    match = re.search(r'^## Unreleased\n(.*?)(?=^## |\Z)', text, re.M | re.S)
    if not match or not match.group(1).strip():
        raise SystemExit('Add release notes under "## Unreleased" in CHANGELOG.md first')
    return match.group(1).strip()


def stamp_changelog(version, app_version):
    text = CHANGELOG.read_text()
    today = datetime.date.today().isoformat()
    app = f'Panel app {app_version}' + ('' if app_version == version else ' (unchanged)')
    heading = f'## Unreleased\n\n## {version} — {today}\n\n_{app}._\n'
    CHANGELOG.write_text(text.replace('## Unreleased\n', heading, 1))


def bump(version):
    data = json.loads(MANIFEST.read_text())
    data['version'] = version
    MANIFEST.write_text(json.dumps(data, indent=2) + '\n')
    # Cache-busting query on frontend module imports must follow the release.
    for path in FRONTEND.glob('*.js'):
        text = path.read_text()
        updated = re.sub(r'(\.js\?v=)\d+\.\d+\.\d+', r'\g<1>' + version, text)
        if updated != text:
            path.write_text(updated)


def app_for_release(version, previous, rebuild):
    """Build the APK for this release, or reuse the previous release's unchanged APK."""
    if previous and not rebuild:
        changed = git('diff', '--name-only', previous, 'HEAD', '--', *APP_PATHS, f':(exclude){TRANSACTION}',
                      ':(exclude)apps/dahoam-native/README.md')
        record = RELEASES / previous[1:] / 'app-version.json'
        apk = RELEASES / previous[1:] / 'dahoam.apk'
        if not changed and record.is_file() and apk.is_file():
            data = json.loads(record.read_text())
            if data.get('sha256') != sha256(apk):
                raise SystemExit(f'Retained APK for {previous} does not match its version record')
            print(f'Panel app unchanged since {previous}: reusing {data["version_name"]}')
            return apk, record
        if not changed:
            print(f'Panel app unchanged since {previous}, but its APK is not retained under '
                  f'{apk.parent.relative_to(ROOT)}; rebuilding as {version}')
    if not os.environ.get('NEXTFLOOR_KEYSTORE_PASSWORD'):
        raise SystemExit('Source .local/dahoam/build.env first; the APK must use the retained signing key')
    subprocess.run([sys.executable, str(ROOT / 'apps/dahoam-native/build.py'), '--version', version], check=True)
    return BUILD / 'dahoam.apk', BUILD / 'app-version.json'


def run_tests():
    if not VENV_PYTHON.is_file():
        raise SystemExit(f'Missing {VENV_PYTHON.relative_to(ROOT)}; see homeassistant/README.md, or pass --skip-tests')
    env = dict(os.environ, PYTHONDONTWRITEBYTECODE='1')
    subprocess.run([str(VENV_PYTHON), '-m', 'pytest', 'homeassistant/tests', '-q', '-p', 'no:cacheprovider',
                    '-o', 'asyncio_default_fixture_loop_scope=function'], cwd=ROOT, env=env, check=True)


def main():
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument('version', help='New release version X.Y.Z')
    parser.add_argument('--rebuild-app', action='store_true', help='Build a new panel app even if its sources are unchanged')
    parser.add_argument('--skip-tests', action='store_true', help='Skip the HA test suite (the Java suite always runs in a build)')
    parser.add_argument('--allow-dirty', action='store_true', help='Release with unrelated uncommitted changes (they are not committed)')
    parser.add_argument('--no-commit', action='store_true', help='Leave the version bump uncommitted and untagged')
    args = parser.parse_args()

    version = args.version.removeprefix('v')
    current = json.loads(MANIFEST.read_text())['version']
    if parse(version) <= parse(current):
        raise SystemExit(f'{version} must be newer than the current version {current}')
    tag = 'v' + version
    if git('tag', '--list', tag):
        raise SystemExit(f'Tag {tag} already exists')
    if git('status', '--porcelain', '--', *RELEASED_PATHS):
        raise SystemExit('Commit the app, integration and changelog changes first')
    if git('status', '--porcelain') and not args.allow_dirty:
        raise SystemExit('Commit or stash your changes first (or pass --allow-dirty for unrelated files)')
    out = RELEASES / version
    if out.exists():
        raise SystemExit(f'{out.relative_to(ROOT)} already exists')
    notes = unreleased_notes()
    previous = previous_release()

    if not args.skip_tests:
        run_tests()
    originals = {path: path.read_text() for path in [MANIFEST, CHANGELOG, *FRONTEND.glob('*.js')]}
    head = git('rev-parse', 'HEAD')
    try:
        release(args, version, tag, out, notes, previous)
    except BaseException:
        # Leave the tree as it was; a partial release is never retained.
        if git('rev-parse', 'HEAD') == head:
            for path, text in originals.items():
                path.write_text(text)
            shutil.rmtree(out, ignore_errors=True)
        raise


def release(args, version, tag, out, notes, previous):
    bump(version)
    apk, record = app_for_release(version, previous, args.rebuild_app)
    app = json.loads(record.read_text())
    if app.get('sha256') != sha256(apk):
        raise SystemExit('APK and version record differ; rebuild the app')

    out.mkdir(parents=True)
    shutil.copy2(apk, out / 'dahoam.apk')
    shutil.copy2(record, out / 'app-version.json')
    archive = out / f'gvs-hass-companion-{version}.zip'
    subprocess.run([sys.executable, str(ROOT / 'homeassistant/package.py'), '--apk', str(out / 'dahoam.apk'),
                    '--app-version-file', str(out / 'app-version.json'), '--output', str(archive)], check=True)
    # Existing deployment instructions use the fixed archive path.
    latest = ROOT / '.local/companion/gvs-hass-companion.zip'
    latest.parent.mkdir(parents=True, exist_ok=True)
    shutil.copy2(archive, latest)
    (out / 'SHA256SUMS').write_text(''.join(f'{sha256(p)}  {p.name}\n' for p in (archive, out / 'dahoam.apk')))
    stamp_changelog(version, app['version_name'])
    commit = None
    if not args.no_commit:
        paths = [MANIFEST, CHANGELOG, *FRONTEND.glob('*.js')]
        git('add', '--', *map(str, paths))
        git('commit', '-q', '-m', f'Release {version}', '-m', notes)
        commit = git('rev-parse', 'HEAD')
        git('tag', '-a', tag, '-m', f'GVS Hass Companion {version}\n\nPanel app {app["version_name"]} '
            f'(versionCode {app["version_code"]}, sha256 {app["sha256"]})\n\n{notes}')
    (out / 'release.json').write_text(json.dumps({
        'version': version, 'tag': tag if commit else None, 'commit': commit, 'previous': previous,
        'app_version': app['version_name'], 'app_version_code': app['version_code'], 'app_sha256': app['sha256'],
        'archive': archive.name, 'archive_sha256': sha256(archive)}, indent=2) + '\n')

    print(f'\nReleased {version} with panel app {app["version_name"]}')
    print(f'  {archive.relative_to(ROOT)}')
    print('  Tagged ' + tag + ' locally (not pushed)' if commit else '  Not committed (--no-commit)')
    print(f'Deploy: python3 tools/deploy_ha.py {version} --check-only, then without --check-only. '
          'Update the panel from the "Panel app" update entity or the panel page → Maintenance.')


if __name__ == '__main__':
    main()
