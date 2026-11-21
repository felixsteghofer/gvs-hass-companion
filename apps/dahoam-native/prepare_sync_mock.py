#!/usr/bin/env python3
"""Private HA registry replay plus explicitly synthetic state/control capabilities. No HA writes."""
import argparse
import json
from pathlib import Path


def payload(path):
    raw = json.loads(path.read_text())
    return raw.get('structuredContent') or json.loads(raw['content'][0]['text'])


def main():
    p = argparse.ArgumentParser(description=__doc__)
    p.add_argument('--private-dir', type=Path, required=True)
    a = p.parse_args()
    root = Path(__file__).resolve().parents[2]/'.local'
    directory = a.private_dir.resolve()
    if not directory.is_relative_to(root):
        p.error('Private fixtures must remain under ignored .local/')
    locations = payload(directory/'locations.json')
    floors, areas = [], []
    for floor in locations['floors']:
        floors.append({k: floor[k] for k in ('floor_id', 'name', 'level') if k in floor})
        areas += [dict(area, floor_id=floor['floor_id']) for area in floor['areas']]
    areas += [dict(area, floor_id=None) for area in locations['unassigned_areas']]
    entities = payload(directory/'ha-entities-capture.json')['entity_entries']
    devices = []
    device_names = {}
    for filename in sorted(directory.glob('ha-devices-page*.json')):
        captured_devices = payload(filename)['devices']
        devices += [dict(id=d['device_id'], area_id=d.get('area_id')) for d in captured_devices]
        device_names.update({d['device_id']: d.get('name') or '' for d in captured_devices})
    dashboard = payload(directory/'dashboard.json')
    registry = {'source': 'Captured area/entity/device identities; mock sync only', 'floors': floors, 'areas': areas,
                'entities': entities, 'devices': devices, 'dashboard': dashboard['config'], 'dashboard_path': dashboard['url_path']}
    (directory/'mock-ha-registry.json').write_text(json.dumps(registry, ensure_ascii=False, indent=2))
    mock = json.loads((directory/'mock-ha.json').read_text())
    actions = {'light': ['turn_on','turn_off'], 'switch': ['turn_on','turn_off'], 'input_boolean': ['turn_on','turn_off'],
               'cover': ['open_cover','close_cover','stop_cover','set_cover_position','set_cover_tilt_position'],
               'climate': ['set_temperature','set_hvac_mode','set_preset_mode'], 'select': ['select_option'], 'input_select': ['select_option'],
               'number': ['set_value'], 'input_number': ['set_value'], 'scene': ['turn_on'], 'button': ['press'], 'input_button': ['press'],
               'media_player': ['media_play','media_pause','media_stop','media_next_track','media_previous_track','volume_set'],
               'fan': ['turn_on','turn_off','set_percentage']}
    mock['services'] = {domain: {service: {} for service in services} for domain, services in actions.items()}
    registry = {entry['entity_id']: entry for entry in entities}
    for entity, state in mock['states'].items():
        attrs = state.setdefault('attributes', {})
        entry = registry.get(entity, {})
        name = entry.get('name') or entry.get('original_name') or ''
        if entry.get('uses_device_name') and not entry.get('name'):
            device_name = device_names.get(entry.get('device_id'), '')
            name = ' '.join(part for part in (device_name, name) if part)
        if name:
            attrs['friendly_name'] = name
        domain = entity.split('.')[0]
        if domain == 'light':
            attrs.update(supported_color_modes=['color_temp','hs'], brightness=128, color_temp_kelvin=3000, min_color_temp_kelvin=2200,max_color_temp_kelvin=6500)
        elif domain == 'cover':
            attrs.update(supported_features=255, current_position=50, current_tilt_position=50)
        elif domain == 'climate':
            attrs.update(supported_features=17, temperature=21.5, current_temperature=21, min_temp=7,max_temp=35,target_temp_step=.5,hvac_modes=['off','heat','cool'],preset_modes=['comfort','eco'],preset_mode='comfort',temperature_unit='°C')
        elif domain in ('select','input_select'):
            attrs['options']=['auto','manual'];state['state']='auto'
        elif domain in ('number','input_number'):
            attrs.update(min=0,max=100,step=1);state['state']='42'
        elif domain == 'media_player':
            attrs.update(supported_features=20533, volume_level=.35,media_title='AVD · Beispieltitel')
        elif domain == 'fan':
            attrs.update(supported_features=49,percentage=50,percentage_step=1)
    mock['source'] = 'Synthetic HA display states and control capabilities for AVD UI tests; not actual device capabilities or physical feedback'
    (directory/'mock-ha.json').write_text(json.dumps(mock, ensure_ascii=False, indent=2))
    print(f'Prepared private sync replay: {len(floors)} floors, {len(areas)} areas, {len(entities)} registry entities; capabilities/states synthetic. No seed locations imported.')


if __name__ == '__main__':
    main()
