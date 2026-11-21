#!/usr/bin/env python3
"""Build the GVS Hass Companion panel app using the retained local Android toolchain."""
from pathlib import Path
import sys
sys.dont_write_bytecode = True
import argparse
import hashlib
import json
import os
import re
import subprocess
import shutil
import zipfile
from media import prepare as prepare_media
from sip import prepare as prepare_sip, package as package_sip
from remount import build as build_remount

HERE = Path(__file__).resolve().parent
ROOT = HERE.parents[1]
WORK = Path(os.environ.get('NEXTFLOOR_WORKDIR', ROOT / '.local/rea-gvs-s7'))
OUT = ROOT / '.local/dahoam/build'
JDK = Path(os.environ.get('NEXTFLOOR_JDK', '/opt/homebrew/opt/openjdk@21'))


MANIFEST = ROOT / 'homeassistant/custom_components/dahoam/manifest.json'
RELEASE = re.compile(r'(\d+)\.(\d+)\.(\d+)')


def run(*args):
    subprocess.run(list(map(str, args)), check=True)


def version_code(version):
    """Monotonic Android versionCode for X.Y.Z (minor and patch below 1000)."""
    match = RELEASE.match(version)
    if not match:
        raise SystemExit(f'Version must start with X.Y.Z: {version}')
    major, minor, patch = map(int, match.groups())
    if minor >= 1000 or patch >= 1000:
        raise SystemExit('Minor and patch versions must stay below 1000')
    return major * 1_000_000 + minor * 1_000 + patch


def dev_version():
    """Development builds: last integration version plus Git build metadata."""
    base = json.loads(MANIFEST.read_text())['version']
    try:
        commit = subprocess.run(['git', '-C', ROOT, 'rev-parse', '--short=7', 'HEAD'], check=True,
                                capture_output=True, text=True).stdout.strip()
        dirty = subprocess.run(['git', '-C', ROOT, 'status', '--porcelain', '--', 'apps/dahoam-native'],
                               check=True, capture_output=True, text=True).stdout.strip()
    except (OSError, subprocess.CalledProcessError):
        return base + '+dev'
    return f'{base}+dev.{commit}' + ('.dirty' if dirty else '')


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--version', help='Release version X.Y.Z (default: manifest version with +dev metadata)')
    args = parser.parse_args()
    version = args.version or dev_version()
    code = version_code(version)
    build_remount()
    tools = WORK / 'toolchain'
    bt = next((tools / 'build-tools').glob('*/aapt2')).parent
    android = next((tools / 'platform').glob('*/android.jar'))
    media_jars, media_resources, media_packages = prepare_media(ROOT)
    sip_jar, sip_resources, sip_artifact = prepare_sip(ROOT)
    media_jars.append(sip_jar)
    media_resources.append(sip_resources)
    media_packages.append("org.linphone.core")
    for p in ['classes', 'dex', 'tests', 'generated']:
        if (OUT / p).exists():
            shutil.rmtree(OUT / p)
        (OUT / p).mkdir(parents=True, exist_ok=True)
    for n in ['aapt2', 'zipalign']:
        (bt / n).chmod(0o755)
    run(bt / 'aapt2', 'compile', '--dir', HERE / 'res', '-o', OUT / 'resources.zip')
    overlays = []
    for index, resource in enumerate(media_resources):
        compiled = OUT / ('media-resources-' + str(index) + '.zip')
        run(bt / 'aapt2', 'compile', '--dir', resource, '-o', compiled)
        overlays.extend(['-R', compiled])
    run(bt / 'aapt2', 'link', OUT / 'resources.zip', *overlays, '--auto-add-overlay',
        '-I', android, '--manifest', HERE / 'AndroidManifest.xml', '--java', OUT / 'generated',
        '--extra-packages', ':'.join(media_packages), '-o', OUT / 'unsigned.apk',
        '--version-code', code, '--version-name', version)
    run(JDK / 'bin/javac', '--release', '8', '-encoding', 'UTF-8', '-classpath', os.pathsep.join(map(str,[android,tools/'okhttp.jar',tools/'okio.jar', *media_jars])),
        '-d', OUT / 'classes', *sorted(HERE.glob('src/**/*.java')), *sorted((OUT/'generated').glob('**/*.java')))
    run(JDK / 'bin/javac', '--release', '8', '-classpath', os.pathsep.join(map(str,[OUT/'classes',tools/'json.jar',tools/'okhttp.jar',tools/'okio.jar'])),
        '-d', OUT / 'tests', *sorted(HERE.glob('tests/*.java')))
    run(JDK / 'bin/java', '-cp', os.pathsep.join(map(str, [OUT / 'classes', OUT / 'tests',tools/'json.jar',tools/'okhttp.jar',tools/'okio.jar'])),
        'org.example.dahoam.ModelTest')
    with zipfile.ZipFile(OUT / 'classes.jar', 'w') as z:
        for p in (OUT / 'classes').rglob('*.class'):
            z.write(p, p.relative_to(OUT / 'classes'))
    run(JDK / 'bin/java', '-cp', bt / 'lib/d8.jar', 'com.android.tools.r8.D8',
        '--min-api', '26', '--lib', android, '--output', OUT / 'dex', OUT / 'classes.jar', tools / 'okhttp.jar', tools / 'okio.jar', *media_jars)
    with zipfile.ZipFile(OUT / 'unsigned.apk', 'a', zipfile.ZIP_DEFLATED) as z:
        for p in (OUT / 'dex').glob('*.dex'):
            z.write(p, p.name)
        z.write(HERE / 'THIRD_PARTY_NOTICES.txt', 'assets/third-party-notices.txt')
    package_sip(OUT / 'unsigned.apk', sip_artifact)
    run(bt / 'zipalign', '-f', '4', OUT / 'unsigned.apk', OUT / 'aligned.apk')
    key = WORK / 'native-debug.keystore'
    if not key.is_file():
        raise SystemExit('Restore the retained signing keystore; this build never generates one')
    if not os.environ.get('NEXTFLOOR_KEYSTORE_PASSWORD'):
        raise SystemExit('Set NEXTFLOOR_KEYSTORE_PASSWORD locally')
    os.environ.setdefault('NEXTFLOOR_KEY_PASSWORD', os.environ['NEXTFLOOR_KEYSTORE_PASSWORD'])
    apk = OUT / 'dahoam.apk'
    run(JDK / 'bin/java', '-jar', bt / 'lib/apksigner.jar', 'sign', '--ks', key,
        '--ks-pass', 'env:NEXTFLOOR_KEYSTORE_PASSWORD', '--key-pass', 'env:NEXTFLOOR_KEY_PASSWORD',
        '--out', apk, OUT / 'aligned.apk')
    run(JDK / 'bin/java', '-jar', bt / 'lib/apksigner.jar', 'verify', apk)
    shutil.copy2(apk, OUT / 'gvs-hass-companion.apk')
    # package.py and the release tool read the version from here, matched by digest.
    (OUT / 'app-version.json').write_text(json.dumps({
        'version_name': version, 'version_code': code,
        'sha256': hashlib.sha256(apk.read_bytes()).hexdigest()}, indent=2) + '\n')
    print(f'Built and signature-verified GVS Hass Companion {version} ({code}): .local/dahoam/build/gvs-hass-companion.apk')


if __name__ == '__main__':
    main()
