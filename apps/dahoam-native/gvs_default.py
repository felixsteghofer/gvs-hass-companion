#!/usr/bin/env python3
"""Restore the owner's S7 to GVS Home without starting or clearing Dahoam."""
import argparse
import json
import os
from pathlib import Path
import re
import shlex
import subprocess
import time

ROOT = Path(__file__).resolve().parents[2]
APP = 'org.example.dahoam'
VENDOR = 'com.gvs.touchpanel'
FILES = '/data/user/0/' + APP + '/files'
MARKER = FILES + '/hardware-takeover-disabled'
HOME = ('-a', 'android.intent.action.MAIN', '-c', 'android.intent.category.HOME')


class Adb:
    def __init__(self, serial):
        self.base = ['adb', '-s', serial]

    def run(self, *args):
        result = subprocess.run(self.base + list(args), capture_output=True, timeout=40)
        if result.returncode:
            raise RuntimeError('ADB operation failed: ' + args[0])
        return result.stdout.decode().strip()

    def shell(self, *args):
        return self.run('shell', shlex.join(args))


def component(output):
    matches = re.findall(r'^[ \t]*(com\.gvs\.touchpanel/[A-Za-z0-9_.$]+)[ \t]*$', output, re.M)
    if len(matches) != 1:
        raise RuntimeError('Could not identify exactly one GVS Home activity')
    return matches[0]


def canonical(value):
    package, activity = value.split('/', 1)
    return package + '/' + (package + activity if activity.startswith('.') else activity)


def inspect(adb):
    if adb.shell('getprop', 'ro.product.model') != 'rk3326_32bit_GE2218':
        raise RuntimeError('This rollback is restricted to the observed physical S7 model')
    if not adb.shell('pm', 'path', VENDOR).startswith('package:'):
        raise RuntimeError('GVS is not installed; nothing was changed')
    return {'home_before': adb.shell('cmd', 'package', 'resolve-activity', '--brief', '--user', '0', *HOME),
            'dahoam_installed': ('package:' + APP) in adb.shell('pm', 'list', 'packages', APP).splitlines()}


def restore(adb, installed, wait=time.sleep):
    # Write the durable guard BEFORE stopping the app. No HA/config files are read.
    if installed:
        uid = adb.shell('stat', '-c', '%u', '/data/user/0/' + APP)
        if not uid.isdigit() or int(uid) < 10000:
            raise RuntimeError('Unexpected Dahoam storage owner; refusing to modify storage')
        adb.shell('mkdir', '-p', FILES)
        adb.shell('chown', uid + ':' + uid, FILES)
        adb.shell('touch', MARKER)
        adb.shell('chown', uid + ':' + uid, MARKER)
        adb.shell('chmod', '600', MARKER)
    if installed:
        adb.shell('am', 'force-stop', APP)
    if 'org.example.dahoam.hardware.v1' in adb.shell('cat', '/proc/net/unix'):
        # The independent broker must finish stop-before-restore recovery first.
        wait(12)
    adb.shell('sh', '-c', 'if [ -e /sys/class/backlight/backlight/bl_power ]; then echo 0 > /sys/class/backlight/backlight/bl_power; fi')
    adb.shell('input', 'keyevent', '224')
    adb.shell('pm', 'enable', '--user', '0', VENDOR)
    target = component(adb.shell('cmd', 'package', 'query-activities', '--brief', '--user', '0', *HOME, '-p', VENDOR))
    adb.shell('cmd', 'package', 'set-home-activity', '--user', '0', target)
    selected = component(adb.shell('cmd', 'package', 'resolve-activity', '--brief', '--user', '0', *HOME))
    if canonical(selected) != canonical(target):
        raise RuntimeError('GVS Home selection could not be verified')
    launched = adb.shell('am', 'start', '-W', '-n', target, *HOME)
    if 'Status: ok' not in launched or 'Error:' in launched or 'Exception' in launched:
        raise RuntimeError('GVS is the default, but its launch failed')
    return target


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--serial', default=os.environ.get('GVS_ADB_SERIAL'))
    mode = parser.add_mutually_exclusive_group()
    mode.add_argument('--apply', action='store_true', help='Disable takeover and restore GVS as default Home')
    mode.add_argument('--check', action='store_true', help='Read-only preflight (the default)')
    args = parser.parse_args()
    if not args.serial:
        parser.error('Supply --serial or GVS_ADB_SERIAL; no device is chosen automatically')
    adb = Adb(args.serial)
    initial_uid = None
    try:
        before = inspect(adb)
        if not args.apply:
            print('S7/GVS preflight passed. Use --apply to restore GVS; nothing changed.')
            return
        output = ROOT / '.local/dahoam' / time.strftime('gvs-rollback-%Y%m%d-%H%M%S')
        output.mkdir(parents=True, exist_ok=True)
        (output / 'before.json').write_text(json.dumps(before, indent=2))
        initial_uid = adb.shell('id', '-u')
        if initial_uid not in ('0', '2000'):
            raise RuntimeError('Unexpected ADB identity')
        if initial_uid != '0':
            adb.run('root')
            adb.run('wait-for-device')
        if adb.shell('id', '-u') != '0':
            raise RuntimeError('Root ADB is required for hardware recovery')
        target = restore(adb, before['dahoam_installed'])
        (output / 'after.json').write_text(json.dumps({'home': target, 'takeover_disabled': before['dahoam_installed']}))
    except (RuntimeError, subprocess.TimeoutExpired) as error:
        raise SystemExit(str(error) + '\nRollback incomplete; no app data was cleared.')
    finally:
        if initial_uid == '2000':
            adb.run('unroot')
            adb.run('wait-for-device')
            if adb.shell('id', '-u') != '2000':
                raise SystemExit('Original ADB shell privilege could not be restored')
    print('GVS is verified as default Home and opened. Dahoam data/sign-in retained.')


if __name__ == '__main__':
    main()
