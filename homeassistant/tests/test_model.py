import copy

import pytest

from custom_components.dahoam.model import address, approved_mappings, panel_channels, review, selected_entities
from custom_components.dahoam.websocket import inventory


def test_legacy_selection_preserved_and_all_included_controlled():
    entities = {"light.room": {"device_id": "d"}, "light.override": {"device_id": "d", "area_id": "other"},
                "sensor.dependency": {}, "switch.disabled": {"disabled_by": "user"}, "light.label": {"labels": ["wall"]}}
    options = {"areas": ["room"], "labels": ["wall"], "entities": ["switch.disabled"],
               "dependencies": ["sensor.dependency"], "controls": list(entities), "exclude": ["light.label"]}
    selected, controls = selected_entities(options, entities, {"d": {"area_id": "room"}}, {})
    assert selected == {"light.room", "sensor.dependency"}
    assert controls == selected
    assert selected_entities({}, entities, {}, {}) == (set(), set())


def test_group_address_styles_and_bounds():
    assert address("1/2/3") == address("1/515") == address(2563)
    for value in (True, None, "32/0/0", "1/8/0", "1/2/256", "1/2048", -1, 65536):
        with pytest.raises((ValueError, TypeError)):
            address(value)


def channels():
    return [{"uid": "1.1", "name": "Test", "roles": {"switch": {1}, "switch_state": {2}},
             "objects": [{"number": 1, "group_address_links": ["0/0/1"]}], "unknown": [],
             "name_agrees": True, "inventory": {"ofun": "2", "title": "Test"}}]


def config():
    return {"data": {"knx": {"ga_switch": {"write": "0/0/1", "state": "0/0/2"}}}}


def test_complete_roles_and_ambiguity():
    c = channels()
    exact = review("light.test", config(), c)[0]
    assert exact["status"] == "exact"
    changed = config()
    changed["data"]["knx"]["ga_switch"]["state"] = "0/0/3"
    partial = review("light.test", changed, c)[0]
    assert partial["status"] == "partial" and partial["conflicts"] == ["switch_state"]
    assert partial["fingerprint"] != exact["fingerprint"]
    missing = config()
    del missing["data"]["knx"]["ga_switch"]["state"]
    assert review("light.test", missing, c)[0]["status"] == "partial"
    duplicate = copy.deepcopy(c[0]); duplicate["uid"] = "1.2"
    assert all(item["status"] == "ambiguous" for item in review("light.test", config(), c + [duplicate]))
    c[0]["unknown"] = ["RGB"]
    assert review("light.test", config(), c)[0]["status"] == "partial"


def test_no_name_matching_or_unsupported_conversion_approval():
    assert review("scene.test", {"data": {"knx": {"ga_scene": {"write": "0/0/1"}, "scene_number": 1}}}, channels()) == []
    c = channels();c[0]["name_agrees"] = False
    assert review("light.test", config(), c)[0]["status"] == "partial"
    changed = config();changed["data"]["knx"]["ga_switch"]["passive"] = ["0/0/4"]
    assert review("light.test", changed, channels())[0]["status"] == "partial"


def test_inventory_whitelist_and_bounds():
    assert inventory({"1.1": {"title": "Test", "ofun": 2, "private": "discard"}}) == {"1.1": {"title": "Test", "ofun": "2"}}
    with pytest.raises(ValueError):
        inventory({f"1.{i}": {} for i in range(129)})
    with pytest.raises(ValueError):
        inventory({"../../secret": {}})


def test_project_requires_observed_s7_and_exact_instance():
    p = {"devices": {"1.1.10": {"manufacturer_name": "GVS", "hardware_name": "KNX Smart Touch S7",
         "channels": {"MD-7_M-21_MI-1_CH-41": {"name": "KNX Channel 1-Test", "communication_object_ids": ["o"]}}}},
         "communication_objects": {"o": {"function_text": "Switch", "dpts": [{"main": 1, "sub": 1}], "group_address_links": ["0/0/1"]}}}
    assert panel_channels(p, "1.1.10", {}) == []
    assert panel_channels(p, "1.1.10", {"1.1": {"title": "Test", "ofun": "2"}})[0]["roles"] == {"switch": {1}}
    assert panel_channels(p, "1.1.11", {"1.1": {}}) == []


def test_brightness_dimming_alias_requires_absolute_percentage_datatype():
    p = {"devices": {"1.1.10": {"manufacturer_name": "GVS", "hardware_name": "KNX Smart Touch S7",
         "channels": {"MD-7_M-21_MI-1_CH-41": {"name": "KNX Channel 1-Test", "communication_object_ids": ["o"]}}}},
         "communication_objects": {"o": {"function_text": "Brightness dimming", "dpts": [{"main": 5, "sub": 1}], "group_address_links": ["0/0/1"]}}}
    observed = {"1.1": {"title": "Test", "ofun": "4"}}
    assert panel_channels(p, "1.1.10", observed)[0]["roles"] == {"brightness": {1}}
    p["communication_objects"]["o"]["dpts"] = [{"main": 3, "sub": 7}]
    channel = panel_channels(p, "1.1.10", observed)[0]
    assert channel["roles"] == {"relative_brightness": {1}} and not channel["unknown"]


def test_approvals_revalidate_both_directions_and_fingerprint():
    candidate = review("light.test", config(), channels())[0]
    approved = {"light.test": {"uid": "1.1", "fingerprint": candidate["fingerprint"]}}
    report = {"candidates": [candidate]}
    assert approved_mappings(report, approved) == [candidate]
    duplicate = dict(candidate, entity_id="light.duplicate")
    assert approved_mappings({"candidates": [candidate, duplicate]}, approved) == []
    approved["light.test"]["fingerprint"] = "stale"
    assert approved_mappings(report, approved) == []


def test_shared_feedback_alone_is_not_a_proposal():
    # Live case 1.3: a neighbour's light shares only the colour-temperature status address.
    channel = dict(channels()[0], roles={"switch": {9}, "switch_state": {10}, "color_temp_state": {3847}})
    neighbour = {"data": {"knx": {"ga_switch": {"write": "0/0/1", "state": "0/0/2"},
                                  "ga_color_temp": {"write": "1/6/14", "state": "1/7/7"}}}}
    assert review("light.neighbour", neighbour, [channel]) == []
    # A matching command address still produces a (partial) proposal with the differences shown.
    channel["roles"]["switch"] = {1}
    row = review("light.neighbour", neighbour, [channel])[0]
    assert row["status"] == "partial" and "switch" in row["matching"] and "switch_state" in row["conflicts"]
    # Feedback-only matches never count for switches either.
    assert review("switch.socket", {"data": {"knx": {"ga_switch": {"write": "0/0/5", "state": "0/0/2"}}}}, channels()) == []


def test_central_climate_status_alone_is_not_a_proposal():
    # Live case 1.4: every room thermostat shares the central heat/cool status 4/0/0.
    channel = {"uid": "1.4", "name": "Heizen/Kühlen", "roles": {"heat_cool": {8192}, "heat_cool_state": {8192},
               "operation_mode": {9000}, "operation_mode_state": {9004}}, "objects": [], "unknown": [],
               "name_agrees": True, "inventory": {"ofun": "19", "title": "Heizen/Kühlen"}}
    other_room = {"data": {"knx": {"ga_heat_cool": {"state": "4/0/0"}, "ga_operation_mode": {"write": "4/3/50", "state": "4/3/54"}}}}
    assert review("climate.og_bad", other_room, [channel]) == []
    same_room = {"data": {"knx": {"ga_heat_cool": {"state": "4/0/0"}, "ga_operation_mode": {"write": "4/3/40", "state": "4/3/44"}}}}
    assert [r["entity_id"] for r in review("climate.eg_kuche_wohnzimmer", same_room, [channel])] == ["climate.eg_kuche_wohnzimmer"]


def test_exceptions_only_for_optional_light_roles():
    from custom_components.dahoam.model import exceptions_for
    base = {"entity_id": "light.x", "status": "partial", "matching": ["switch", "switch_state"], "conflicts": [], "missing": [], "extra": [], "warnings": []}
    assert exceptions_for(dict(base, conflicts=["color_temp_state"])) == ["color_temp_state"]
    assert exceptions_for(dict(base, missing=["color_temp"], warnings=["colour-temperature bounds differ or are missing"])) == ["color_temp"]
    assert exceptions_for(dict(base, conflicts=["brightness_state"], warnings=["colour-temperature bounds differ or are missing"])) is None
    assert exceptions_for(dict(base, conflicts=["switch_state"])) is None
    assert exceptions_for(dict(base, matching=["switch"], conflicts=["color_temp"])) is None
    assert exceptions_for(dict(base, conflicts=["color_temp"], warnings=["S7 has additional unresolved functions"])) is None
    assert exceptions_for(dict(base, entity_id="cover.x", conflicts=["color_temp"])) is None
    assert exceptions_for(dict(base, status="exact")) is None


def test_capability_flag_does_not_change_fingerprints():
    plain = review("light.test", config(), channels())[0]
    flagged = channels(); flagged[0]["inventory"]["route_roles"] = "1"
    row = review("light.test", config(), flagged)[0]
    assert row["fingerprint"] == plain["fingerprint"] and row["supports_exceptions"] and not plain["supports_exceptions"]
