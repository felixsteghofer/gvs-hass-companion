#!/usr/bin/env python3
"""Exercise native UI and mock controls on emulator-5580 only; no real HA/KNX."""
from pathlib import Path
import json
import re
import subprocess
import xml.etree.ElementTree as ET

ROOT = Path(__file__).resolve().parents[2]
OUT = ROOT / '.local/dahoam/avd'
ADB = ['adb', '-s', 'emulator-5580']
PKG = 'org.example.dahoam'


def adb(*args):
    r = subprocess.run(ADB + list(args), capture_output=True, timeout=25)
    if r.returncode:
        raise RuntimeError('AVD operation failed; inspect private UI artifacts')
    return r.stdout


def snapshot(name):
    adb('shell', 'uiautomator', 'dump', '/data/local/tmp/dahoam-test.xml')
    data = adb('exec-out', 'cat', '/data/local/tmp/dahoam-test.xml')
    (OUT / (name + '.xml')).write_bytes(data)
    (OUT / (name + '.png')).write_bytes(adb('exec-out', 'screencap', '-p'))
    return ET.fromstring(data)


def tap(node):
    coords = list(map(int, re.findall(r'\d+', node.get('bounds'))))
    adb('shell', 'input', 'tap', str((coords[0] + coords[2]) // 2), str((coords[1] + coords[3]) // 2))


def text(root, value):
    return next(n for n in root.iter('node') if n.get('text') == value or n.get('content-desc') == value)


def config():
    return json.loads(adb('exec-out', 'run-as', PKG, 'cat', 'files/config.json'))


def main():
    OUT.mkdir(parents=True, exist_ok=True)
    assert adb('shell', 'getprop', 'ro.kernel.qemu').strip() == b'1'
    adb('shell', 'am', 'force-stop', PKG)
    adb('shell', 'run-as', PKG, 'rm', '-f', 'files/mock-actions.json')
    adb('shell', 'am', 'start', '-W', '-n', PKG + '/.MainActivity', '--ez', 'interaction_test', 'true', '--ez', 'mock_knx', 'true', '--ez', 'mock_ha', 'true')
    root = snapshot('01-home')
    assert any('SIMULATION' in n.get('text', '') for n in root.iter('node'))
    assert all(n.get('class') != 'android.webkit.WebView' for n in root.iter('node'))
    tap(text(root, '☷  Geräte'))
    root = snapshot('02-devices')
    # A mapped light can be beyond the first inventory page; open its native detail directly.
    fixture=json.loads(adb('exec-out','run-as',PKG,'cat','files/mock-knx.json'))
    owners=[entity for entity,model in config().get('ha_entities',{}).items() if model.get('source')=='knx' and fixture.get('states',{}).get(model.get('knx_uid'),{}).get('a01') in ('0','1') and fixture.get('objects',{}).get(model.get('knx_uid'),{}).get('ofun') in ('1','2','3','4','5','6','7','8','9')]
    if owners:
        adb('shell','am','force-stop',PKG)
        adb('shell','am','start','-W','-n',PKG+'/.MainActivity','--ez','interaction_test','true','--ez','mock_knx','true','--ez','mock_ha','true','--es','detail_entity',owners[0])
        root=snapshot('02-mapped-light-detail')
    # Captured objects without power feedback are intentionally disabled; find one with feedback.
    power=None
    for attempt in range(20):
        power=next((n for device in root.iter('node') if device.get('content-desc','').startswith('KNX-Gerät:') for n in device.iter('node') if n.get('content-desc') in ('Licht einschalten','Licht ausschalten') and n.get('enabled')=='true'),None)
        if power is not None:break
        adb('shell','input','swipe','280','610','280','260','350');root=snapshot('02-devices-scroll-'+str(attempt))
    assert power is not None, 'No visible KNX light with captured power feedback'
    tap(power)
    root = snapshot('03-simulated-command')
    action = json.loads(adb('exec-out', 'run-as', PKG, 'cat', 'files/mock-actions.json'))
    assert action['physical_transmission'] is False and action['key'] == 'c01'
    uid=action['uid']
    tap(text(root, '⚙  Einstellungen'));root=snapshot('04-settings');tap(text(root,'Einstellungen: Geräte'));root=snapshot('04-device-settings');tap(text(root,'Geräte suchen'));adb('shell','input','text',uid);adb('shell','input','keyevent','4');root=snapshot('04-filtered');tap(text(root,'Gerät einrichten: '+uid))
    root = snapshot('04-binding-dialog')
    edited_uid = re.search(r'KNX-Objekt ([0-9.]+)', next(n.get('text') for n in root.iter('node') if n.get('text', '').startswith('KNX-Objekt '))).group(1)
    tap(next(n for n in root.iter('node') if n.get('class') == 'android.widget.Spinner'))
    root = snapshot('05-room-choice')
    first_room = next(room for room in config()['rooms'] if any(n.get('text')==room['name'] for n in root.iter('node')))
    tap(text(root, first_room['name']))
    root = snapshot('06-binding-ready')
    tap(text(root, 'SPEICHERN'))
    root = snapshot('07-binding-saved')
    saved = config()
    assert saved['bindings'][edited_uid]['room'] == first_room['id']
    assert 'control_enabled' not in saved['bindings'][edited_uid]
    adb('shell', 'am', 'force-stop', PKG)
    adb('shell', 'am', 'start', '-W', '-n', PKG + '/.MainActivity', '--ez', 'interaction_test', 'true', '--ez', 'mock_knx', 'true', '--ez', 'mock_ha', 'true')
    root = snapshot('08-restarted')
    assert config()['bindings'][edited_uid]['room'] == first_room['id']
    tap(text(root, '⚙  Einstellungen'))
    root = snapshot('09-settings')
    tap(text(root, 'KNX & Sicherung'))
    root = snapshot('09-system-settings')
    tap(text(root, 'Offline simulieren'))
    root = snapshot('10-offline')
    assert any('SIMULATION · offline' in n.get('text', '') for n in root.iter('node'))
    tap(text(root, '☷  Geräte'))
    root = snapshot('11-offline-controls')
    assert next(n for n in root.iter('node') if n.get('content-desc') in ('Licht einschalten', 'Licht ausschalten')).get('enabled') == 'false'
    tap(text(root, '⌂  Zuhause'))
    root = snapshot('12-readonly-ha')
    assert not any(n.get('text') in ('HA','HA · KNX','KNX lokal · kein HA-Fallback') for n in root.iter('node'))
    tap(text(root, '⚙  Einstellungen'))
    root = snapshot('13-settings-crud')
    tap(text(root, 'Räume & Etagen'))
    root = snapshot('13-room-settings')
    tap(text(root, '+ Etage'))
    root = snapshot('14-create-floor')
    tap(next(n for n in root.iter('node') if n.get('class') == 'android.widget.EditText'))
    adb('shell', 'input', 'text', 'UI_Smoke_Test')
    adb('shell', 'input', 'keyevent', '4')
    root = snapshot('15-floor-name')
    tap(text(root, 'SPEICHERN'))
    root = snapshot('16-floor-created')
    assert any(f['name'] == 'UI_Smoke_Test' for f in config()['floors'])
    tap(text(root, 'Etagen filtern'))
    root = snapshot('17-floor-filter')
    tap(text(root, 'UI_Smoke_Test'))
    root = snapshot('17-filtered-floor')
    tap(text(root, 'Etage bearbeiten: UI_Smoke_Test'))
    root = snapshot('18-floor-edit')
    tap(text(root, 'ENTFERNEN'))
    root = snapshot('18-confirm-floor-delete')
    tap(text(root, 'ENTFERNEN'))
    root = snapshot('19-floor-removed')
    assert not any(f['name'] == 'UI_Smoke_Test' for f in config()['floors'])
    tap(text(root, 'KNX & Sicherung'))
    root = snapshot('19-system-settings')
    tap(text(root, 'Online simulieren'))
    root = snapshot('20-online')
    tap(text(root, '⌂  Zuhause'))
    snapshot('21-home-final')
    pid = adb('shell', 'pidof', PKG).decode().strip()
    log = adb('shell', 'logcat', '-d', '-t', '300', '--pid=' + pid, 'AndroidRuntime:E', '*:S').decode()
    (OUT / 'runtime.txt').write_text(log)
    assert 'FATAL EXCEPTION' not in log
    result = {'simulation_badge': True, 'native_views': True, 'mock_command_no_physical_transmission': True,
              'binding_edit_and_restart_persistence': True, 'offline_controls_disabled': True,
              'card_source_labels_hidden': True, 'floor_create_delete': True, 'fatal_exceptions': 0,
              'physical_device_accessed': False}
    (OUT / 'result.json').write_text(json.dumps(result, indent=2))
    print(json.dumps(result))


if __name__ == '__main__':
    main()
