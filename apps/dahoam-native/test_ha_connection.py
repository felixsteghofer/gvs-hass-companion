#!/usr/bin/env python3
"""Test the production HA client over loopback only, with host Android storage/clock stubs.

Run after build.py. No ADB, HA credentials, fixture smoke scripts or owner devices.
"""
from pathlib import Path
import os
import subprocess

ROOT = Path(__file__).resolve().parents[2]
HERE = Path(__file__).resolve().parent
WORK = Path(os.environ.get('NEXTFLOOR_WORKDIR', ROOT / '.local/rea-gvs-s7'))
JDK = Path(os.environ.get('NEXTFLOOR_JDK', '/opt/homebrew/opt/openjdk@21'))
OUT = ROOT / '.local/dahoam/ha-connection-tests'


def main():
    OUT.mkdir(parents=True, exist_ok=True)
    tools = WORK / 'toolchain'
    android = next((tools / 'platform').glob('*/android.jar'))
    dependencies = [ROOT / '.local/dahoam/build/classes', tools / 'json.jar',
                    tools / 'okhttp.jar', tools / 'okio.jar', android]
    classpath = os.pathsep.join(map(str, dependencies))
    subprocess.run([str(JDK / 'bin/javac'), '--release', '8', '-cp', classpath,
                    '-d', str(OUT), *map(str, sorted((HERE / 'tests/ha_host').rglob('*.java'))),
                    str(HERE / 'src/org/example/dahoam/Ha.java')], check=True)
    subprocess.run([str(JDK / 'bin/java'), '-cp', str(OUT) + os.pathsep + classpath,
                    'org.example.dahoam.HaReconnectTest'], check=True, timeout=60)


if __name__ == '__main__':
    main()
