#!/usr/bin/env python3
"""Install/provision Dahoam with mocked KNX and live HA on emulator-5580 only. Never touches the panel."""
import argparse
import json
from pathlib import Path
import subprocess
from datetime import datetime, timezone

ROOT = Path(__file__).resolve().parents[2]
SERIAL = 'emulator-5580'


def main():
    p = argparse.ArgumentParser(description=__doc__)
    p.add_argument('--interaction-test', action='store_true', help='Suppress HA commands for automated UI validation')
    p.add_argument('--private-dir', type=Path, default=ROOT / '.local/dahoam')
    layout = p.add_mutually_exclusive_group()
    layout.add_argument('--seed', action='store_true', help='Replace emulator local layout with private blueprint')
    layout.add_argument('--empty-locations', action='store_true', help='Back up and reset mock/emulator locations, synced HA preferences and room assignments')
    a = p.parse_args()
    if not a.private_dir.resolve().is_relative_to(ROOT / '.local'):
        p.error('Fixtures must remain under ignored .local/')
    def adb(*args, data=None):
        r = subprocess.run(['adb', '-s', SERIAL, *args], input=data, capture_output=True, timeout=30)
        if r.returncode:
            raise RuntimeError('Emulator operation failed: ' + r.stderr.decode(errors='replace'))
        return r.stdout
    if adb('shell', 'getprop', 'ro.kernel.qemu').strip() != b'1':
        raise RuntimeError('Refusing a non-emulator device')
    adb('install', '-r', str(ROOT / '.local/dahoam/build/dahoam.apk'))
    adb('shell', 'am', 'force-stop', 'org.example.dahoam')
    adb('shell', 'run-as', 'org.example.dahoam', 'mkdir', '-p', 'files')
    files = ['mock-knx.json']
    if a.seed:
        files += ['config.json', 'displays.json']
    for filename in files:
        data = (a.private_dir / filename).read_bytes()
        json.loads(data)
        adb('shell', 'run-as', 'org.example.dahoam', 'sh', '-c', "'cat > files/" + filename + "'", data=data)
    if a.empty_locations:
        backup = a.private_dir / 'location-reset-backups' / datetime.now(timezone.utc).strftime('%Y%m%dT%H%M%S%fZ')
        backup.mkdir(parents=True)
        for filename in ['config.json', 'displays.json']:
            fixture = a.private_dir / filename
            fixture_data = fixture.read_bytes()
            (backup / ('fixture-' + filename)).write_bytes(fixture_data)
            current = subprocess.run(['adb', '-s', SERIAL, 'exec-out', 'run-as', 'org.example.dahoam', 'cat', 'files/' + filename], capture_output=True, timeout=30)
            emulator_data = current.stdout if current.returncode == 0 else fixture_data
            (backup / ('emulator-' + filename)).write_bytes(emulator_data)
            def clear_locations(raw):
                data = json.loads(raw)
                if filename == 'config.json':
                    data['floors'], data['rooms'] = [], []
                    data['ha_entities'] = {}
                    for binding in data.get('bindings', {}).values():
                        binding['room'] = ''
                else:
                    for key in ['cards', 'views']:
                        for item in data.get(key, []):
                            item['room'] = ''
                return json.dumps(data, ensure_ascii=False, indent=2).encode()
            fixture.write_bytes(clear_locations(fixture_data))
            adb('shell', 'run-as', 'org.example.dahoam', 'sh', '-c', "'cat > files/" + filename + "'", data=clear_locations(emulator_data))
        print('Mock fixtures and emulator locations cleared; previous layouts backed up under ignored .local/. KNX objects and HA display states retained.')
    adb('shell', 'am', 'start', '-W', '-n', 'org.example.dahoam/.MainActivity', '--ez', 'interaction_test', 'true' if a.interaction_test else 'false', '--ez', 'mock_knx', 'true', '--ez', 'mock_ha', 'false')
    print('Dahoam running in emulator-5580 with KNX simulation and live HA connection/sign-in. No physical panel accessed.')


if __name__ == '__main__':
    main()
