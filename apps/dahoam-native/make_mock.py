#!/usr/bin/env python3
"""Derive private replay data from previously captured KNX traffic; no device access."""
import argparse
import hashlib
import json
from pathlib import Path
import re


def main():
    p = argparse.ArgumentParser(description=__doc__)
    p.add_argument('--objects', type=Path, required=True)
    p.add_argument('--capture', type=Path, action='append', required=True, help='Oldest to newest retained capture')
    p.add_argument('--output-dir', type=Path, required=True)
    a = p.parse_args()
    root = Path(__file__).resolve().parents[2] / '.local'
    if any(not path.resolve().is_relative_to(root) for path in [a.objects, *a.capture, a.output_dir]):
        p.error('Private input and output must remain under ignored .local/')
    objects = json.loads(a.objects.read_text())
    states, configuration, sources = {}, [], []
    for path in a.capture:
        sources.append({'path': str(path.relative_to(root.parent)), 'sha256': hashlib.sha256(path.read_bytes()).hexdigest()})
        for raw in re.findall(r'#[^#*\r\n]+\*', path.read_text(errors='replace')):
            fields = raw[1:-1].split(';')
            if len(fields) != 4:
                continue
            body = ';'.join(fields[:3]) + ';'
            crc = 0
            for byte in body.encode():
                crc ^= byte
                for _ in range(8):
                    crc = (crc >> 1) ^ 0x8c if crc & 1 else crc >> 1
            if f'{crc ^ 255:02x}' != fields[3]:
                continue
            values = dict(x.split('=', 1) for x in fields[2].split(',') if '=' in x)
            if fields[1] in ['gset', 'pset', 'oset', 'init']:
                configuration.append({'command': fields[1], 'values': values})
            if fields[1] == 'octrl' and values.get('uid') in objects:
                feedback = {k: v for k, v in values.items() if re.fullmatch(r'a\d+', k)}
                if feedback:
                    states.setdefault(values['uid'], {}).update(feedback)
    fixture = {'version': 1, 'source': 'Retained observed S7 module configuration and historical feedback',
               'state_semantics': 'Historical mock data, never current live device state',
               'objects': objects, 'states': states}
    a.output_dir.mkdir(parents=True, exist_ok=True)
    (a.output_dir / 'mock-knx.json').write_text(json.dumps(fixture, ensure_ascii=False, indent=2))
    (a.output_dir / 'module-snapshot.json').write_text(json.dumps(dict(fixture, configuration_records=configuration, provenance=sources), ensure_ascii=False, indent=2))
    print(f'Private mock: {len(objects)} objects, {len(states)} with observed feedback. No device accessed.')


if __name__ == '__main__':
    main()
