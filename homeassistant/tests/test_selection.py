import copy

import pytest

from custom_components.dahoam.selection import default_profile_options, normalize_rules, profile_rules, selected_entities


ENTITIES = {
    "light.kitchen": {"device_id": "kitchen-device", "registry_id": "uuid-kitchen"},
    "cover.kitchen": {"area_id": "kitchen"},
    "sensor.kitchen": {"area_id": "kitchen"},
    "light.office": {"device_id": "kitchen-device", "area_id": "office"},
    "light.labelled": {"labels": ["panel"]},
    "light.disabled": {"area_id": "kitchen", "disabled_by": "user"},
    "light.child": {"device_id": "child"},
}
DEVICES = {"kitchen-device": {"area_id": "kitchen"}, "child": {"area_id": "kitchen", "parent_device_id": "parent"}}
AREAS = {"kitchen": {"floor_id": "ground", "labels": ["downstairs"]}, "office": {"floor_id": "upper"}}


def select(include, exclude=None, entities=None):
    chosen, controls = selected_entities({"include_rules": include, "exclude_rules": exclude or [], "controls": []}, entities or ENTITIES, DEVICES, AREAS)
    assert chosen == controls
    return chosen


def test_types_and_area_are_intersected_and_rules_are_unioned():
    assert select([{"domains": ["light", "cover"], "targets": {"area_id": ["kitchen"]}},
                   {"targets": {"entity_id": ["sensor.kitchen"]}}]) == {"light.kitchen", "light.child", "cover.kitchen", "sensor.kitchen"}
    assert "light.office" not in select([{"targets": {"area_id": ["kitchen"]}}])


def test_types_alone_match_everywhere_and_include_future_entities():
    rule = [{"domains": ["light"]}]
    old = select(rule)
    entities = copy.deepcopy(ENTITIES); entities["light.new"] = {}
    assert select(rule, entities=entities) == old | {"light.new"}
    assert "light.disabled" not in old


def test_exclusions_can_combine_types_and_targets_and_always_win():
    include = [{"targets": {"area_id": ["kitchen"]}}, {"targets": {"entity_id": ["light.kitchen", "light.office"]}}]
    exclude = [{"domains": ["light"], "targets": {"floor_id": ["ground"]}}, {"targets": {"entity_id": ["sensor.kitchen"]}}]
    assert select(include, exclude) == {"light.office", "cover.kitchen"}


def test_target_picker_floor_labels_devices_and_registry_ids():
    assert select([{"domains": ["cover"], "targets": {"floor_id": "ground"}}]) == {"cover.kitchen"}
    assert select([{"targets": {"label_id": ["panel"]}}]) == {"light.labelled"}
    assert select([{"domains": ["cover"], "targets": {"label_id": ["downstairs"]}}]) == {"cover.kitchen"}
    assert select([{"targets": {"device_id": ["parent"]}}]) == {"light.child"}
    assert select([{"targets": {"entity_id": ["uuid-kitchen"]}}]) == {"light.kitchen"}


def test_target_picker_nested_exceptions_work_in_both_rule_sets():
    assert select([{"targets": {"area_id": "kitchen", "exclude": {"entity_id": "sensor.kitchen"}}}]) == {"light.kitchen", "light.child", "cover.kitchen"}
    assert select([{"targets": {"area_id": "kitchen"}}],
                  [{"domains": ["light"], "targets": {"area_id": "kitchen", "exclude": {"entity_id": "light.kitchen"}}}]) == {"light.kitchen", "sensor.kitchen", "cover.kitchen"}


def test_empty_inclusion_never_means_everything_and_blank_rules_are_rejected():
    assert select([], [{"domains": ["sensor"]}]) == set()
    for invalid in ([{}], [{"name": "Only a name"}], [{"targets": {"exclude": {"entity_id": "light.kitchen"}}}],
                    [{"targets": {"area_id": "{{ unsafe }}"}}], [{"domains": ["light.*"]}], [{"targets": {"url": "invalid"}}]):
        with pytest.raises(ValueError): normalize_rules(invalid)


def test_legacy_rules_roundtrip_without_mutation_or_membership_changes():
    options = {"entities": ["light.office"], "dependencies": ["sensor.kitchen"], "areas": ["kitchen"], "labels": ["panel"],
               "exclude": ["light.child"], "controls": [], "approved": {"light.kitchen": {"uid": "1.1", "fingerprint": "keep"}}}
    original = copy.deepcopy(options)
    include, exclude = profile_rules(options)
    selected, controls = selected_entities(options, ENTITIES, DEVICES, AREAS)
    assert selected == controls == select(include, exclude)
    assert selected == {"light.kitchen", "light.office", "light.labelled", "sensor.kitchen", "cover.kitchen"}
    assert options == original


def test_metadata_criteria_intersect_with_targets_and_domain_exceptions():
    entities = {'sensor.a': {'area_id': 'kitchen', 'platform': 'sonos'},
                'media_player.a': {'area_id': 'kitchen', 'platform': 'sonos'},
                'sensor.b': {'area_id': 'office', 'platform': 'sonos'},
                'sensor.c': {'area_id': 'kitchen', 'platform': 'knx'}}
    assert select([{'integrations': ['sonos'], 'excluded_domains': ['media_player'],
                    'entity_categories': ['primary'], 'targets': {'area_id': ['kitchen']}}], entities=entities) == {'sensor.a'}
    for rule in ({'area_assigned': 'true'}, {'entity_categories': ['unknown']},
                 {'integrations': ['{{ unsafe }}']}, {'device_classes': ['power.*']}):
        with pytest.raises(ValueError): normalize_rules([rule])
