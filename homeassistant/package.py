#!/usr/bin/env python3
"""Package only the reusable integration, never the workspace or private data."""

from pathlib import Path
import argparse
import hashlib
import json
import zipfile

ROOT = Path(__file__).resolve().parents[1]
SOURCE = ROOT / "homeassistant/custom_components/dahoam"
OUTPUT = ROOT / ".local/companion/gvs-hass-companion.zip"


def app_version(apk, record):
    """Version of the APK being bundled; only trusted when its digest matches."""
    try:
        data = json.loads(record.read_text())
    except (OSError, ValueError):
        print(f'warning: {record} missing; the panel app will be identified by digest only')
        return None
    if data.get('sha256') != hashlib.sha256(apk.read_bytes()).hexdigest():
        raise SystemExit(f'{record} does not describe {apk}; rebuild the app')
    return data


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--apk', type=Path, default=ROOT / '.local/dahoam/build/dahoam.apk')
    parser.add_argument('--integration-only', action='store_true', help='Developer package without panel installation payload')
    parser.add_argument('--app-version-file', type=Path, default=None,
                        help='Version record written by build.py (default: app-version.json next to the APK)')
    parser.add_argument('--output', type=Path, default=OUTPUT)
    args = parser.parse_args()
    output = args.output
    deployment = ROOT / 'apps/dahoam-native/deployment'
    files = {name: deployment / name for name in ('transaction.sh', 'dahoam-hardware.sh', 'dahoam-hardware.rc')}
    files['dahoam.apk'] = args.apk
    files['remount-system'] = ROOT / '.local/dahoam/build/remount-system'
    if not args.integration_only and any(not p.is_file() or p.is_symlink() for p in files.values()):
        parser.error('Build the retained-key APK first, or explicitly use --integration-only')
    app = None
    if not args.integration_only:
        app = app_version(args.apk, args.app_version_file or args.apk.parent / 'app-version.json')
    output.parent.mkdir(parents=True, exist_ok=True)
    temporary = output.with_suffix('.zip.tmp')
    with zipfile.ZipFile(temporary, "w", zipfile.ZIP_DEFLATED) as archive:
        for path in sorted(SOURCE.rglob("*")):
            if path.is_file() and not path.is_symlink() and (path.suffix in (".py", ".json", ".js") or path.name == "camera_idle.jpg"
                                                           or (path.parent.name == "brand" and path.suffix == ".png")):
                if path.suffix == ".json":
                    json.loads(path.read_text())
                archive.write(path, "custom_components/dahoam/" + path.relative_to(SOURCE).as_posix())
        if not args.integration_only:
            manifest = {'package': 'org.example.dahoam', 'broker_protocol': 2,
                        'release': json.loads((SOURCE / 'manifest.json').read_text())['version'],
                        'files': {name: hashlib.sha256(path.read_bytes()).hexdigest() for name, path in files.items()}}
            if app:
                manifest.update(app_version=app['version_name'], app_version_code=app['version_code'])
            for name, path in files.items():
                archive.write(path, 'custom_components/dahoam/deployment/' + name)
            archive.writestr('custom_components/dahoam/deployment/payload.json', json.dumps(manifest, indent=2))
    temporary.replace(output)
    print(output)


if __name__ == "__main__":
    main()
