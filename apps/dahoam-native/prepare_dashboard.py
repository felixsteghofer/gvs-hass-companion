#!/usr/bin/env python3
"""Build a private read-only dashboard blueprint from retained HA tool exports.

Writes only below .local/. This does not fetch credentials or alter HA.
"""
import argparse
from pathlib import Path
import json
import re
from collections import Counter


def payload(path):
    raw = json.loads(path.read_text())
    return raw.get('structuredContent') or json.loads(raw['content'][0]['text'])


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--private-dir', type=Path, required=True)
    args = parser.parse_args()
    directory = args.private_dir.resolve()
    root = Path(__file__).resolve().parents[2]
    if not directory.is_relative_to(root / '.local'):
        parser.error('Output and input must remain below ignored .local/')
    locations = payload(directory / 'locations.json')
    floors, rooms = [], []
    for f in locations['floors']:
        floors.append({'id': 'ha:' + f['floor_id'], 'name': f['name'], 'source': 'ha', 'level': f.get('level') or 0})
        rooms.extend({'id': 'ha:' + a['area_id'], 'name': a['name'], 'floor': 'ha:' + f['floor_id'], 'source': 'ha'} for a in f['areas'])
    rooms.extend({'id': 'ha:' + a['area_id'], 'name': a['name'], 'floor': '', 'source': 'ha'} for a in locations['unassigned_areas'])
    config = {'version': 1, 'floors': floors, 'rooms': rooms, 'bindings': {}}
    # Explicit room matching by exact dashboard title only; never infer actuator identity.
    name_to_room = {r['name'].casefold(): r['id'] for r in rooms}
    advanced = {'picture-glance', 'picture-entity', 'picture-elements', 'calendar', 'custom:calendar-card-pro', 'history-graph', 'statistics-graph', 'energy-usage-graph', 'energy-solar-graph', 'custom:power-flow-card-plus', 'custom:navimower-map-card', 'custom:dahoam-vacuum-card', 'custom:dahoam-dreame-card'}
    cards, views, report = [], [], []
    for filename in ['dashboard.json', 'linked-power.json']:
        dashboard = payload(directory / filename)
        for index, view in enumerate(dashboard.get('config', {}).get('views', [])):
            path = dashboard['url_path'] + '/' + view.get('path', str(index))
            title = view.get('title') or ('Zuhause' if index == 0 else str(index))
            room = name_to_room.get(title.casefold(), '')
            types = Counter()
            entities = {}
            section = ['Status']
            def walk(node):
                if isinstance(node, dict):
                    kind = node.get('type')
                    if isinstance(kind, str):
                        types[kind] += 1
                    if kind == 'heading':
                        section[0] = node.get('heading') or node.get('title') or 'Status'
                    entity = node.get('entity')
                    if isinstance(entity, str) and re.fullmatch(r'[a-z_]+\.[a-z0-9_]+', entity):
                        entities.setdefault(entity, {'name': node.get('name') if isinstance(node.get('name'), str) else entity.replace('_', ' ').split('.', 1)[1], 'section': section[0]})
                    for k, value in node.items():
                        if k == 'entities' and isinstance(value, list):
                            for e in value:
                                if isinstance(e, str) and re.fullmatch(r'[a-z_]+\.[a-z0-9_]+', e):
                                    entities.setdefault(e, {'name': e.replace('_', ' ').split('.', 1)[1], 'section': section[0]})
                        walk(value)
                elif isinstance(node, list):
                    for item in node:
                        walk(item)
            walk(view)
            deferred = sorted(set(types) & advanced)
            views.append({'id': path, 'name': title, 'room': room, 'pending': deferred})
            for entity, info in entities.items():
                # Camera/robot entities have status only; no stream, map or controls.
                cards.append({'entity_id': entity, 'name': info['name'], 'room': room, 'section': info['section'], 'view': path})
            report.append({'path': path, 'title': title, 'types': dict(types), 'entity_count': len(entities), 'pending': deferred})
    (directory / 'config.json').write_text(json.dumps(config, ensure_ascii=False, indent=2))
    (directory / 'displays.json').write_text(json.dumps({'cards': cards, 'views': views}, ensure_ascii=False, indent=2))
    (directory / 'card-audit.json').write_text(json.dumps(report, ensure_ascii=False, indent=2))
    print(f'Private blueprint: {len(floors)} floors, {len(rooms)} rooms, {len(views)} dashboard views, {len(cards)} display references. No actuator mappings inferred.')


if __name__ == '__main__':
    main()
