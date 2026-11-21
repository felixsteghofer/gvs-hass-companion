from custom_components.dahoam.selection import migrate_sync_targets, selected_entities, default_profile_options

ENTITIES = {
    'light.room': {'device_id': 'lamp'},
    'sensor.room': {'area_id': 'room', 'entity_category': 'diagnostic'},
    'switch.avent': {'area_id': 'room', 'platform': 'philips_avent'},
    'button.room': {'area_id': 'room'},
    'light.disabled': {'area_id': 'room', 'disabled_by': 'user'},
    'light.other': {'area_id': 'other'},
}
DEVICES = {'lamp': {'area_id': 'room'}}
AREAS = {'room': {'name': 'Room'}, 'other': {'name': 'Other'}}


def test_native_target_is_the_only_selection_source():
    options = {'sync_targets': {'area_id': ['room']},
               'exclude_rules': [{'domains': ['sensor','switch','button']}],
               'selection_domains': ['cover'], 'exclude': ['light.room']}
    chosen, controls = selected_entities(options, ENTITIES, DEVICES, AREAS)
    assert chosen == controls == {'light.room','sensor.room','switch.avent','button.room'}
    assert selected_entities(default_profile_options(), ENTITIES, DEVICES, AREAS)[0] == set()
    options['sync_targets'] = {'area_id': ['room'], 'entity_id': ['light.other'], 'exclude': {'entity_id': ['button.room']}}
    assert selected_entities(options, ENTITIES, DEVICES, AREAS)[0] == {'light.room','sensor.room','switch.avent','light.other'}


def test_migration_keeps_positive_scopes_and_removes_old_exclusion_layers():
    options = {'include_rules': [{'targets': {'area_id': ['room'], 'exclude': {'entity_id': ['light.room']}}}],
               'exclude_rules': [{'domains': ['sensor']}], 'selection_domains': ['cover'],
               'approved': {'a': {'uid': 'keep'}}, 'knx_device': '1.1.10', 'user_id': 'owner'}
    migrated = migrate_sync_targets(options, ENTITIES, DEVICES, AREAS)
    assert migrated['sync_targets'] == {'area_id': ['room']}
    assert not {'include_rules','exclude_rules','selection_domains'} & migrated.keys()
    for key in ('approved','knx_device','user_id'): assert migrated[key] == options[key]
    assert 'sync_targets' not in options
    assert migrate_sync_targets(migrated, ENTITIES, DEVICES, AREAS) == migrated


def test_assigned_area_default_becomes_visible_native_area_targets():
    migrated = migrate_sync_targets({'include_rules':[{'area_assigned':True}], 'exclude_rules':[{'domains':['sensor']}]}, ENTITIES, DEVICES, AREAS)
    assert migrated == {'sync_targets': {'area_id': ['room', 'other']}}
    custom = {'sync_targets': {'area_id': ['room'], 'exclude': {'entity_id': ['button.room']}}}
    assert migrate_sync_targets(custom, ENTITIES, DEVICES, AREAS) == custom
