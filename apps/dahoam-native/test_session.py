#!/usr/bin/env python3
"""Temporary exclusive KNX session; always restore GVS and original ADB privilege.

Requires explicit --exclusive. No physical commands unless --physical-controls.
"""
import argparse
import json
import os
import re
from pathlib import Path
import signal
import shlex
import subprocess
import time

ROOT = Path(__file__).resolve().parents[2]
PACKAGE = 'org.example.dahoam'
VENDOR = 'com.gvs.touchpanel'


def main():
    p = argparse.ArgumentParser(description=__doc__)
    p.add_argument('--serial', default=os.environ.get('GVS_ADB_SERIAL'))
    p.add_argument('--adb-port', default='5037')
    p.add_argument('--seconds', type=int, default=90)
    p.add_argument('--exclusive', action='store_true', required=True)
    p.add_argument('--all-hardware', action='store_true', help='Bounded supervised KNX, rotary/buttons and backlight ownership trial')
    p.add_argument('--physical-controls', action='store_true')
    p.add_argument('--display-only', action='store_true', help='Bounded S7 backlight/proximity trial; never opens KNX')
    p.add_argument('--backlight-helper', action='store_true', help='Use a bounded root backlight helper instead of Android sleep; requires --display-only')
    a = p.parse_args()
    if not a.serial or not 5 <= a.seconds <= 300:
        p.error('Supply serial and a bounded 5–300 second duration')
    if a.all_hardware and (a.display_only or a.backlight_helper):
        p.error('--all-hardware is a separate combined session')
    if a.backlight_helper and not a.display_only:
        p.error('--backlight-helper requires --display-only')
    if a.display_only and a.physical_controls:
        p.error('Display-only sessions never permit actuator commands')
    output = ROOT / '.local/dahoam' / time.strftime('session-%Y%m%d-%H%M%S')
    output.mkdir(parents=True)
    adb = ['adb', '-P', a.adb_port, '-s', a.serial]
    def call(*args, timeout=20, check=True):
        try:
            r = subprocess.run(adb + list(args), capture_output=True, timeout=timeout)
        except subprocess.TimeoutExpired:
            if not check:
                return b''
            raise
        if check and r.returncode:
            raise RuntimeError('ADB failed; see private session output')
        return r.stdout
    def interrupt(signum, frame):
        raise KeyboardInterrupt
    signal.signal(signal.SIGINT, interrupt)
    signal.signal(signal.SIGTERM, interrupt)
    initial_uid = call('shell', 'id', '-u').strip()
    restore = None
    watchdog = None
    backlight_restore = ''
    admin_added = False
    helper_pid = None
    helper_monitor = None
    sockets = call('shell', 'cat', '/proc/net/unix')
    if any(name in sockets for name in [b'org.example.dahoam.backlight.v1', b'org.example.dahoam.hardware.v1']):
        raise RuntimeError('Stop the existing hardware/backlight session before starting another')
    for probe in ['org.example.knxpoc', 'org.example.s7extension']:
        if call('shell', 'pidof', probe, check=False).strip():
            raise RuntimeError('Stop the independent hardware probe before starting a session')
    try:
        call('shell', 'am', 'force-stop', PACKAGE)
        if initial_uid != b'0':
            call('root')
            call('wait-for-device')
        if call('shell', 'id', '-u').strip() != b'0':
            raise RuntimeError('Temporary root ADB needed to isolate restarting GVS')
        # One local process owns this UART; refuse another known independent reader.
        if call('shell', 'pidof', 'org.example.knxpoc', check=False).strip():
            raise RuntimeError('Stop KNX probe first')
        package = call('shell', 'dumpsys', 'package', VENDOR).decode()
        (output / 'vendor-package-before.txt').write_text(package)
        match = re.search(r'User 0:.*?enabled=(\d+)', package)
        if not match or match.group(1) not in ['0', '1']:
            raise RuntimeError('GVS was not enabled normally; refusing to change its state')
        restore = 'default-state' if match.group(1) == '0' else 'enable'
        if a.display_only or a.all_hardware:
            if call('shell', 'getprop', 'ro.product.model').strip() != b'rk3326_32bit_GE2218':
                raise RuntimeError('Display hardware trial requires the observed S7 model')
            if call('shell', 'cat', '/sys/class/backlight/backlight/bl_power').strip() != b'0':
                raise RuntimeError('Wake the panel before starting a display trial')
            backlight_restore = ('echo 0 > /sys/class/backlight/backlight/bl_power; ' if a.backlight_helper else '') + 'input keyevent 224; '
            policy = call('shell', 'dumpsys', 'device_policy').decode()
            admin_added = not a.all_hardware and not a.backlight_helper and PACKAGE + '/.DisplayAdmin' not in policy and PACKAGE + '/org.example.dahoam.DisplayAdmin' not in policy
        # Set the device-side recovery watchdog BEFORE temporarily disabling GVS.
        script = 'sleep ' + str(a.seconds + 15) + '; am force-stop ' + PACKAGE + '; '
        script += backlight_restore
        if admin_added:
            script += 'am start -n ' + PACKAGE + '/.MainActivity --ez release_display_admin true >/dev/null 2>&1; '
        script += 'pm ' + restore + ' --user 0 ' + VENDOR + '; '
        script += 'monkey -p ' + VENDOR + ' -c android.intent.category.LAUNCHER 1 >/dev/null 2>&1'
        command = "nohup sh -c '" + script + "' >/dev/null 2>&1 </dev/null & echo $!"
        watchdog = call('shell', command).decode().strip()
        if not watchdog.isdigit():
            raise RuntimeError('Recovery watchdog did not start')
        if admin_added:
            result = call('shell', 'dpm', 'set-active-admin', '--user', '0', PACKAGE + '/.DisplayAdmin')
            if b'Success' not in result:
                raise RuntimeError('Temporary display admin grant failed')
        call('shell', 'pm', 'disable-user', '--user', '0', VENDOR)
        call('shell', 'am', 'force-stop', VENDOR)
        if call('shell', 'pidof', VENDOR, check=False).strip():
            raise RuntimeError('GVS is still running; exclusive session aborted')
        uptime = float(call('shell', 'cat', '/proc/uptime').decode().split()[0])
        deadline = int(uptime * 1000) + a.seconds * 1000
        if a.backlight_helper or a.all_hardware:
            if any(name in call('shell', 'cat', '/proc/net/unix') for name in [b'org.example.dahoam.backlight.v1', b'org.example.dahoam.hardware.v1']):
                raise RuntimeError('Another backlight helper is already active')
            uid = call('shell', 'stat', '-c', '%u', '/data/user/0/' + PACKAGE).decode().strip()
            apk = call('shell', 'pm', 'path', PACKAGE).decode().strip().removeprefix('package:')
            if not uid.isdigit() or not apk.startswith('/data/app/') or '\n' in apk:
                raise RuntimeError('Could not resolve installed app identity')
            entry = 'org.example.dahoam.HardwareHelper' if a.all_hardware else 'org.example.dahoam.BacklightHelper'
            arguments = uid + (' ' + restore if a.all_hardware else '') + ' ' + str(deadline)
            command = 'CLASSPATH=' + shlex.quote(apk) + ' nohup app_process /system/bin ' + entry + ' ' + arguments + ' >/data/local/tmp/dahoam-backlight.log 2>&1 </dev/null & echo $!'
            helper_pid = call('shell', command).decode().strip()
            if not helper_pid.isdigit():
                raise RuntimeError('Helper did not start')
            monitor = 'while kill -0 ' + helper_pid + ' 2>/dev/null; do sleep 1; done; echo 0 > /sys/class/backlight/backlight/bl_power'
            helper_monitor = call('shell', "nohup sh -c '" + monitor + "' >/dev/null 2>&1 </dev/null & echo $!").decode().strip()
            for _ in range(30):
                if any(name in call('shell', 'cat', '/proc/net/unix') for name in [b'org.example.dahoam.backlight.v1', b'org.example.dahoam.hardware.v1']):
                    break
                time.sleep(.1)
            else:
                (output / 'helper.txt').write_bytes(call('shell', 'cat', '/data/local/tmp/dahoam-backlight.log', check=False))
                raise RuntimeError('Helper socket unavailable; see private helper log')
        if a.all_hardware:
            call('shell', 'run-as', PACKAGE, 'rm', '-f', 'files/exclusive-lease.json', 'files/extension-lease.json')
            call('shell', 'am', 'start', '-W', '-n', PACKAGE + '/.MainActivity', '--ez', 'interaction_test', 'false' if a.physical_controls else 'true')
        elif a.display_only:
            call('shell', 'am', 'start' , '-W', '-n', PACKAGE + '/.MainActivity', '--el', 'display_hardware_until', str(deadline), '--es', 'setup_page', 'display', '--ez', 'interaction_test', 'true')
        else:
            lease = json.dumps({'expires_elapsed': deadline}).encode()
            call('shell', 'run-as', PACKAGE, 'mkdir', '-p', 'files')
            r = subprocess.run(adb + ['shell', 'run-as', PACKAGE, 'sh', '-c', "'cat > files/exclusive-lease.json'"], input=lease, capture_output=True, timeout=15)
            if r.returncode:
                raise RuntimeError('Exclusive lease could not be created')
            call('shell', 'am', 'start', '-W', '-n', PACKAGE + '/.MainActivity', '--ez', 'exclusive_knx', 'true', '--ez', 'interaction_test', 'false' if a.physical_controls else 'true')
        print('Exclusive session running; actuator commands ' + ('ENABLED' if a.physical_controls else 'SUPPRESSED') + '.', flush=True)
        for _ in range(a.seconds):
            time.sleep(1)
        for filename in ['knx-objects.json', 'config.json', 'displays.json']:
            (output / filename).write_bytes(call('exec-out', 'run-as', PACKAGE, 'cat', 'files/' + filename, check=False))
        (output / 'runtime.txt').write_bytes(call('shell', 'logcat', '-d', '-t', '150', 'AndroidRuntime:E', '*:S'))
        if a.display_only:
            if a.backlight_helper:
                (output / 'helper.txt').write_bytes(call('shell', 'cat', '/data/local/tmp/dahoam-backlight.log', check=False))
            (output / 'display-events.txt').write_bytes(call('shell', 'logcat', '-d', '-t', '400', 'DahoamDisplay:I', '*:S'))
    finally:
        call('shell', 'am', 'force-stop', PACKAGE, check=False)
        if helper_pid and helper_pid.isdigit():
            call('shell', 'kill', helper_pid, check=False)
        if backlight_restore:
            call('shell', backlight_restore, check=False)
        if admin_added:
            call('shell', 'am', 'start', '-n', PACKAGE + '/.MainActivity', '--ez', 'release_display_admin', 'true', check=False)
            for _ in range(20):
                policy = call('shell', 'dumpsys', 'device_policy', check=False)
                if PACKAGE.encode() not in policy:
                    break
                time.sleep(.25)
            else:
                print('Display admin removal needs verification; inspect private recovery output.', flush=True)
            call('shell', 'am', 'force-stop', PACKAGE, check=False)
        if helper_monitor and helper_monitor.isdigit():
            call('shell', 'kill', helper_monitor, check=False)
        if restore:
            call('shell', 'pm', restore, '--user', '0', VENDOR, check=False)
        call('shell', 'monkey', '-p', VENDOR, '-c', 'android.intent.category.LAUNCHER', '1', check=False)
        if watchdog and watchdog.isdigit():
            call('shell', 'kill', watchdog, check=False)
        if initial_uid != b'0':
            call('unroot', check=False)
            call('wait-for-device')
        (output / 'final-activity.txt').write_bytes(call('shell', 'dumpsys', 'activity', 'activities', check=False))
        print('Session ended; GVS resumed, original ADB privilege restored.', flush=True)


if __name__ == '__main__':
    main()
