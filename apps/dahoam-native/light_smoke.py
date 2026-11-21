#!/usr/bin/env python3
"""Emulator-only light gestures with synthetic entities; restore previous layout/fixtures."""
import json
import re
import subprocess
from ui_smoke import adb, snapshot, tap, text, PKG, OUT

ENTITY = 'light.touch_demo'


def write(name, value):
    result = subprocess.run(['adb', '-s', 'emulator-5580', 'shell', 'run-as', PKG,
                             'sh', '-c', "'cat > files/" + name + "'"],
                            input=value, capture_output=True, timeout=25)
    assert result.returncode == 0


def launch(detail=False):
    adb('shell', 'am', 'force-stop', PKG)
    adb('shell', 'am', 'start', '-W', '-n', PKG+'/.MainActivity',
        '--ez', 'mock_knx', 'true', '--ez', 'mock_ha', 'true',
        '--ez', 'interaction_test', 'true', *(['--es', 'detail_entity', ENTITY] if detail else []))


def request():
    action = json.loads(adb('exec-out', 'run-as', PKG, 'cat', 'files/mock-ha-actions.json'))
    assert action['physical_transmission'] is False
    assert action['request']['target'] == {'entity_id': ENTITY}
    return action['request']


def strip(root, label):
    return next(n for n in root.iter('node') if n.get('content-desc', '').startswith(label+' ·'))


def drag(node, fraction):
    x1, y1, x2, y2 = map(int, re.findall(r'\d+', node.get('bounds')))
    start = x1+16+(x2-x1-32)//4
    end = round(x1+16+(x2-x1-32)*fraction)
    adb('shell', 'input', 'swipe', str(start), str((y1+y2)//2), str(end), str((y1+y2)//2), '450')


def main():
    assert adb('shell', 'getprop', 'ro.kernel.qemu').strip() == b'1'
    OUT.mkdir(parents=True, exist_ok=True)
    names = ['config.json', 'displays.json', 'mock-ha.json']
    backup = {name: adb('exec-out', 'run-as', PKG, 'cat', 'files/'+name) for name in names}
    # Recovery copies contain layout only, never auth preferences.
    for name, data in backup.items():
        (OUT/('light-backup-'+name)).write_bytes(data)
    attributes = {'friendly_name': 'Leselicht', 'brightness': 153,
                  'supported_color_modes': ['color_temp', 'hs'],
                  'color_temp_kelvin': 3000, 'min_color_temp_kelvin': 2200,
                  'max_color_temp_kelvin': 6500}
    fixture = {'states': {ENTITY: {'state': 'on', 'attributes': attributes}},
               'services': {'light': {'turn_on': {}, 'turn_off': {}}}}
    config = {'version': 1, 'floors': [], 'rooms': [{'id': 'demo', 'name': 'Lichtstudio'}],
              'bindings': {}, 'ha_entities': {ENTITY: {'source': 'ha', 'room': 'demo'}}}
    try:
        adb('shell', 'am', 'force-stop', PKG)
        for name, value in [('config.json', config), ('displays.json', {'views': [], 'cards': [{'entity_id': ENTITY, 'room': 'demo'}]}), ('mock-ha.json', fixture)]:
            write(name, json.dumps(value).encode())
        launch()
        root = snapshot('light-01-home');tap(text(root, 'Lichtstudio'))
        root = snapshot('light-02-card')
        assert text(root, 'Licht ausschalten').get('enabled') == 'true'
        assert sum('SIMULATION' in n.get('text', '') for n in root.iter('node')) == 1
        assert not any(n.get('text') in ('HA', 'HA · KNX', 'Anzeige') or n.get('content-desc', '').startswith('Quelle:') for n in root.iter('node'))
        assert not any('HA-Fallback' in n.get('text', '') or 'Zuordnung bearbeiten' in n.get('text', '') for n in root.iter('node'))
        drag(strip(root, 'Helligkeit'), .75)
        root = snapshot('light-03-dimmed');action = request()
        assert action['service'] == 'turn_on' and abs(action['service_data']['brightness_pct']-75) <= 2
        drag(strip(root, 'Weißton'), .6)
        root = snapshot('light-04-white');action = request()
        assert 4600 <= action['service_data']['color_temp_kelvin'] <= 4900
        tap(text(root, 'Licht ausschalten'))
        root = snapshot('light-05-off');assert request()['service'] == 'turn_off'
        assert strip(root, 'Helligkeit').get('content-desc').endswith('0 %')
        tap(text(root, 'Licht einschalten'))
        root = snapshot('light-06-on');assert request()['service'] == 'turn_on'
        tap(text(root, '◉  Lichtfarbe wählen'))
        root = snapshot('light-07-color');tap(text(root, 'ABBRECHEN'))
        launch(detail=True);root=snapshot('light-07-details')
        assert text(root, 'Quelle: Home Assistant') is not None
        assert not any(n.get('content-desc', '').startswith(('Gerät einrichten:', 'Gerätequelle:')) for n in root.iter('node'))
        # On/off-only devices must not show dimming or colour controls.
        fixture['states'][ENTITY]['attributes'] = {'supported_color_modes': ['onoff']}
        adb('shell', 'am', 'force-stop', PKG);write('mock-ha.json', json.dumps(fixture).encode());launch()
        root = snapshot('light-08-home');tap(text(root, 'Lichtstudio'))
        root = snapshot('light-09-onoff-only')
        assert not any(n.get('content-desc', '').startswith(('Helligkeit ·', 'Weißton ·')) for n in root.iter('node'))
        fixture['states'][ENTITY]['state'] = 'unavailable'
        adb('shell', 'am', 'force-stop', PKG);write('mock-ha.json', json.dumps(fixture).encode());launch()
        root = snapshot('light-10-home');tap(text(root, 'Lichtstudio'))
        root = snapshot('light-11-unavailable');assert text(root, 'Licht einschalten').get('enabled') == 'false'
        print('Passed light power, dimming, white tone, colour dialog, capability and unavailable checks; no physical transmission.')
    finally:
        adb('shell', 'am', 'force-stop', PKG)
        for name, data in backup.items():
            write(name, data)
        launch()


if __name__ == '__main__':
    main()
