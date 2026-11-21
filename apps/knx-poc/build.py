#!/usr/bin/env python3
"""Build a standalone S7 KNX probe using the retained local Android toolchain."""
from pathlib import Path
import os
import subprocess
import zipfile

HERE = Path(__file__).resolve().parent
ROOT = HERE.parents[1]
WORK = Path(os.environ.get('NEXTFLOOR_WORKDIR', ROOT / '.local/rea-gvs-s7'))
OUT = ROOT / '.local/knx-poc/build'
JDK = Path(os.environ.get('NEXTFLOOR_JDK', '/opt/homebrew/opt/openjdk@21'))


def run(*args):
    subprocess.run(list(map(str, args)), check=True)


def main():
    tools = WORK / 'toolchain'
    bt = next((tools / 'build-tools').glob('*/aapt2')).parent
    android = next((tools / 'platform').glob('*/android.jar'))
    for p in ['classes', 'dex', 'tests']:
        (OUT / p).mkdir(parents=True, exist_ok=True)
    run(JDK / 'bin/javac', '--release', '8', '-encoding', 'UTF-8', '-classpath', android,
        '-d', OUT / 'classes', *sorted(HERE.glob('src/**/*.java')))
    run(JDK / 'bin/javac', '--release', '8', '-classpath', OUT / 'classes',
        '-d', OUT / 'tests', HERE / 'tests/ProtocolTest.java')
    run(JDK / 'bin/java', '-cp', os.pathsep.join(map(str, [OUT / 'classes', OUT / 'tests'])),
        'org.example.knxpoc.ProtocolTest')
    with zipfile.ZipFile(OUT / 'classes.jar', 'w') as z:
        for p in (OUT / 'classes').rglob('*.class'):
            z.write(p, p.relative_to(OUT / 'classes'))
    run(JDK / 'bin/java', '-cp', bt / 'lib/d8.jar', 'com.android.tools.r8.D8',
        '--min-api', '26', '--lib', android, '--output', OUT / 'dex', OUT / 'classes.jar')
    for n in ['aapt2', 'zipalign']:
        (bt / n).chmod(0o755)
    run(bt / 'aapt2', 'link', '-I', android, '--manifest', HERE / 'AndroidManifest.xml',
        '-o', OUT / 'unsigned.apk', '--version-code', '1', '--version-name', '0.1.0')
    with zipfile.ZipFile(OUT / 'unsigned.apk', 'a', zipfile.ZIP_DEFLATED) as z:
        for p in (OUT / 'dex').glob('*.dex'):
            z.write(p, p.name)
    run(bt / 'zipalign', '-f', '4', OUT / 'unsigned.apk', OUT / 'aligned.apk')
    key = WORK / 'native-debug.keystore'
    if not key.is_file():
        raise SystemExit('Restore the retained signing keystore; this build never generates one')
    if not os.environ.get('NEXTFLOOR_KEYSTORE_PASSWORD'):
        raise SystemExit('Set NEXTFLOOR_KEYSTORE_PASSWORD locally')
    os.environ.setdefault('NEXTFLOOR_KEY_PASSWORD', os.environ['NEXTFLOOR_KEYSTORE_PASSWORD'])
    apk = OUT / 'knx-poc.apk'
    run(JDK / 'bin/java', '-jar', bt / 'lib/apksigner.jar', 'sign', '--ks', key,
        '--ks-pass', 'env:NEXTFLOOR_KEYSTORE_PASSWORD', '--key-pass', 'env:NEXTFLOOR_KEY_PASSWORD',
        '--out', apk, OUT / 'aligned.apk')
    run(JDK / 'bin/java', '-jar', bt / 'lib/apksigner.jar', 'verify', apk)
    print('Built and signature-verified standalone probe under ignored .local/knx-poc/build/')


if __name__ == '__main__':
    main()
