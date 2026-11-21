#!/usr/bin/env python3
"""AVD-only inline location ordering with synthetic data and config recovery."""
import json
import re
from ui_smoke import adb, snapshot, tap, text, config, PKG, OUT
from light_smoke import write, launch


def bounds(node):
    return list(map(int, re.findall(r'\d+', node.get('bounds'))))


def drag(root, name, target, floor=False):
    prefix = 'Etage verschieben: ' if floor else 'Raum verschieben: '
    x1, y1, x2, y2 = bounds(text(root, prefix+name))
    tx1, ty1, tx2, ty2 = bounds(text(root, prefix+target))
    if floor:
        parents = {child: parent for parent in root.iter() for child in parent}
        panel = parents[parents[text(root, prefix+target)]]
        px1, py1, px2, py2 = bounds(panel)
        end_x, end_y = px1+20, (ty1+ty2)//2
    else:
        end_x, end_y = (tx1+tx2)//2, ty1+3
    adb('shell', 'input', 'swipe', str((x1+x2)//2), str((y1+y2)//2), str(end_x), str(end_y), '1100')


def ids(key):
    return [item['id'] for item in config()[key]]


def editor():
    launch()
    root = snapshot('inline-order-home');tap(text(root, '⚙  Einstellungen'))
    root = snapshot('inline-order-settings')
    assert not any(n.get('text') == 'Reihenfolge ändern' for n in root.iter('node'))
    adb('shell', 'input', 'swipe', '280', '650', '280', '430', '2000')
    return snapshot('inline-order-overview')


def main():
    assert adb('shell', 'getprop', 'ro.kernel.qemu').strip() == b'1'
    OUT.mkdir(parents=True, exist_ok=True)
    previous = adb('exec-out', 'run-as', PKG, 'cat', 'files/config.json')
    (OUT/'inline-order-backup-config.json').write_bytes(previous)
    fixture = {'version': 1, 'bindings': {}, 'ha_entities': {},
               'floors': [{'id': 'up', 'name': 'Obergeschoss'}, {'id': 'g', 'name': 'Erdgeschoss'}, {'id': 'b', 'name': 'Keller'}],
               'rooms': [{'id': 'k', 'name': 'Küche', 'floor': 'g'}, {'id': 'bed', 'name': 'Schlafzimmer', 'floor': 'up'},
                         {'id': 'l', 'name': 'Wohnzimmer', 'floor': 'g'}, {'id': 'tech', 'name': 'Technik', 'floor': 'b'},
                         {'id': 'o', 'name': 'Büro', 'floor': 'g'}, {'id': 'child', 'name': 'Kinderzimmer', 'floor': 'up'},
                         {'id': 'guest', 'name': 'Gästezimmer', 'floor': 'up'}, {'id': 'bath', 'name': 'Bad', 'floor': 'up'}]}
    try:
        adb('shell', 'am', 'force-stop', PKG);write('config.json', json.dumps(fixture).encode())
        root = editor();drag(root, 'Erdgeschoss', 'Obergeschoss', floor=True)
        root = snapshot('inline-order-floor-dropped');assert ids('floors') == ['g', 'up', 'b']
        # Dropping on the page header is cancellation, not a save.
        x1, y1, x2, y2 = bounds(text(root, 'Etage verschieben: Erdgeschoss'))
        adb('shell', 'input', 'swipe', str((x1+x2)//2), str((y1+y2)//2), '720', '40', '900')
        root = snapshot('inline-order-cancelled');assert ids('floors') == ['g', 'up', 'b']
        drag(root, 'Büro', 'Küche');root = snapshot('inline-order-room-dropped')
        assert [r['id'] for r in config()['rooms'] if r.get('floor') == 'g'] == ['o', 'k', 'l']
        # Another floor's room is not a valid reorder destination.
        drag(root, 'Büro', 'Schlafzimmer');root = snapshot('inline-order-cross-floor-rejected')
        assert [r['id'] for r in config()['rooms'] if r.get('floor') == 'g'] == ['o', 'k', 'l']
        assert {r['id']:r['floor'] for r in config()['rooms']} == {r['id']:r['floor'] for r in fixture['rooms']}
        tap(text(root, 'Raum verschieben: Büro'));root = snapshot('inline-order-alternative');tap(text(root, 'Nach unten'))
        root = snapshot('inline-order-room-step');assert [r['id'] for r in config()['rooms'] if r.get('floor') == 'g'] == ['k', 'o', 'l']
        # The room row still opens its ordinary editor away from the grip.
        tap(text(root, 'Raum bearbeiten: Küche'));root = snapshot('inline-order-room-editor');tap(text(root, 'ABBRECHEN'))
        launch();assert ids('floors') == ['g', 'up', 'b']
        assert [r['id'] for r in config()['rooms'] if r.get('floor') == 'g'] == ['k', 'o', 'l']
        root = snapshot('inline-order-home-persisted')
        ground, upstairs = (bounds(text(root, name)) for name in ['Erdgeschoss', 'Obergeschoss'])
        assert ground[0] < upstairs[0]  # Count-based sorting would put upstairs first.
        assert config()['bindings'] == {} and config()['ha_entities'] == {}
        fixture['rooms']=[{'id':'room'+str(i), 'name':'Raum '+str(i+1), 'floor':'g'} for i in range(12)]
        adb('shell','am','force-stop',PKG);write('config.json',json.dumps(fixture).encode());root=editor()
        x1,y1,x2,y2=bounds(text(root,'Raum verschieben: Raum 1'))
        viewport=next(n for n in root.iter('node') if n.get('class')=='android.widget.ScrollView')
        end_y=bounds(viewport)[3]-14
        adb('shell','input','swipe',str((x1+x2)//2),str((y1+y2)//2),str((x1+x2)//2),str(end_y),'4500')
        root=snapshot('inline-order-edge-scrolled')
        moved=ids('rooms');(OUT/'inline-order-edge-config.json').write_text(json.dumps(config(),indent=2));assert moved.index('room0')>=4, 'Drag with edge scroll left source at index '+str(moved.index('room0'));assert sorted(moved)==sorted(r['id'] for r in fixture['rooms'])
        print('Passed inline floor/room drag, cancelled/cross-floor drop, tap alternative, room editing, dashboard order, restart persistence and edge scrolling. AVD only; no controls.')
    finally:
        adb('shell', 'am', 'force-stop', PKG);write('config.json', previous);launch()


if __name__ == '__main__':
    main()
