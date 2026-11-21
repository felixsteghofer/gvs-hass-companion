#!/usr/bin/env python3
"""Run a bounded probe, collect private results, and restore GVS after exclusive tests."""
import argparse
import json
import os
from pathlib import Path
import subprocess
import time

ROOT = Path(__file__).resolve().parents[2]
OUT = ROOT / '.local/knx-poc'
PACKAGE = 'org.example.knxpoc'
VENDOR = 'com.gvs.touchpanel'


def main():
    p = argparse.ArgumentParser(description=__doc__)
    p.add_argument('mode', choices=['inspect', 'open', 'listen', 'discover', 'control'])
    p.add_argument('--serial', default=os.environ.get('GVS_ADB_SERIAL'))
    p.add_argument('--adb-port', default=os.environ.get('ADB_SERVER_PORT', '5037'))
    p.add_argument('--duration', type=int, default=20)
    p.add_argument('--exclusive', action='store_true')
    p.add_argument('--suspend-vendor', action='store_true', help='Use temporary SIGSTOP/SIGCONT isolation; requires root ADB')
    p.add_argument('--physical-test', action='store_true')
    p.add_argument('--target-file', type=Path, help='Private JSON with uid, ofun and value (0 or 1)')
    p.add_argument('--label', default=None)
    a = p.parse_args()
    if not a.serial:
        p.error('Set GVS_ADB_SERIAL or pass --serial')
    if a.mode == 'discover' and not a.exclusive:
        p.error('Configuration discovery requires --exclusive')
    if a.suspend_vendor and not a.exclusive:
        p.error('--suspend-vendor requires --exclusive')
    if a.mode == 'control' and (not a.physical_test or not a.target_file):
        p.error('Control requires --physical-test and a verified --target-file')
    if not 1 <= a.duration <= 60:
        p.error('Duration must be 1–60 seconds')
    if a.mode == 'listen' and not a.exclusive and a.duration > 5:
        p.error('Competing-reader observation is limited to 5 seconds')
    label = a.label or (time.strftime('%Y%m%d-%H%M%S') + '-' + a.mode)
    if Path(label).name != label:
        p.error('Label must be a single directory name')
    directory = OUT / label
    directory.mkdir(parents=True, exist_ok=False)
    adb = ['adb', '-P', str(a.adb_port), '-s', a.serial]

    def call(*args, check=True, output=None):
        r = subprocess.run(adb + list(args), capture_output=True, timeout=20)
        if output:
            (directory / output).write_bytes(r.stdout + r.stderr)
        if check and r.returncode:
            raise RuntimeError('ADB operation failed; inspect private artifacts')
        return r.stdout

    call('shell', 'am', 'force-stop', PACKAGE)
    call('shell', 'pidof', VENDOR, check=False, output='vendor-before.txt')
    call('shell', 'logcat', '-d', '-t', '500', 'KNXDataBusiness:V', '*:S', output='vendor-log-before.txt')
    touched_vendor = False
    suspended = []
    try:
        if a.exclusive:
            if a.suspend_vendor:
                if call('shell', 'id', '-u').strip() != b'0':
                    raise RuntimeError('Process suspension requires root ADB; no isolation attempted')
                for pid in call('shell', 'pidof', VENDOR, check=False).decode().split():
                    if not pid.isdigit():
                        raise RuntimeError('Unexpected process identity')
                    call('shell', 'kill', '-STOP', pid)
                    suspended.append(pid)
                    state = call('shell', 'cat', '/proc/' + pid + '/status')
                    if not any(line.startswith(b'State:') and b'T' in line for line in state.splitlines()):
                        raise RuntimeError('Vendor suspension could not be verified')
                current = set(call('shell', 'pidof', VENDOR, check=False).decode().split())
                if current != set(suspended):
                    raise RuntimeError('Vendor process set changed during isolation')
                call('shell', 'ps', '-A', output='processes-suspended.txt')
            else:
                touched_vendor = True
                call('shell', 'am', 'force-stop', VENDOR)
                if call('shell', 'pidof', VENDOR, check=False).strip():
                    raise RuntimeError('Vendor process did not stop; exclusive test aborted')
        extras = ['--es', 'mode', a.mode, '--ei', 'duration', str(a.duration), '--ez', 'interaction_test', 'true']
        if a.mode == 'control':
            target = json.loads(a.target_file.read_text())
            if str(target['value']) not in ['0', '1']:
                raise ValueError('Target value must be binary')
            extras = ['--es', 'mode', 'control', '--ei', 'duration', str(a.duration), '--ez', 'interaction_test', 'false', '--ez', 'physical_test', 'true']
            for field, extra in [('uid', 'target_uid'), ('ofun', 'target_ofun'), ('value', 'value')]:
                value = str(target[field])
                if not all(c.isdigit() or c == '.' for c in value):
                    raise ValueError('Invalid target field')
                extras += ['--es', extra, value]
        call('shell', 'am', 'start', '-W', '-n', PACKAGE + '/.ProbeActivity', *extras, output='start.txt')
        time.sleep(2 if a.mode in ['inspect', 'open'] else a.duration + 1)
        for name in ['report.json', 'capture.txt', 'objects.json']:
            call('exec-out', 'run-as', PACKAGE, 'cat', 'files/' + name, check=False, output=name)
        call('shell', 'pidof', VENDOR, check=False, output='vendor-during.txt')
        call('shell', 'logcat', '-d', '-t', '500', 'KNXDataBusiness:V', '*:S', output='vendor-log-after.txt')
        call('shell', 'logcat', '-d', '-t', '100', 'AndroidRuntime:E', '*:S', output='runtime.txt')
    finally:
        call('shell', 'am', 'force-stop', PACKAGE, check=False)
        for pid in suspended:
            call('shell', 'kill', '-CONT', pid, check=False)
        if touched_vendor:
            call('shell', 'monkey', '-p', VENDOR, '-c', 'android.intent.category.LAUNCHER', '1', check=False, output='vendor-restore.txt')
        call('shell', 'pidof', VENDOR, check=False, output='vendor-after.txt')
    report = json.loads((directory / 'report.json').read_text())
    print(json.dumps({k: report.get(k) for k in ['mode', 'uid', 'transport', 'opened', 'finished', 'status', 'error', 'cause', 'rx_frames', 'tx_frames', 'bad_frames', 'ack_frames', 'configuration_complete', 'physical_command_sent']}))
    print('Configured object count:', len(report.get('objects', {})))
    print('Artifacts retained privately under .local/knx-poc/' + label)


if __name__ == '__main__':
    main()
