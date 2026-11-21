"""Command equivalence tests using isolated ETS/HA configurations."""
import copy

import pytest

from custom_components.dahoam.model import entity_roles, panel_channels, review


def project(function="14", objects=None):
    objects = objects or [
        ("Up/Down", 1, 8), ("Stop/Slat adj.", 1, 7),
        ("Blind position", 5, 1), ("Blind position, status", 5, 1),
        ("Slat position", 5, 1), ("Slat position, status", 5, 1),
    ]
    p = {"devices": {"1.1.10": {"manufacturer_name": "GVS", "hardware_name": "S7", "application": "M-0085_A-0092-12-8192", "channels": {
        "MD-7_M-21_MI-1_CH-41": {"name": "KNX Channel 1-Test", "communication_object_ids": [str(i) for i in range(len(objects))]}}}},
        "communication_objects": {str(i): {"function_text": name, "dpts": [{"main": main, "sub": sub}],
            "group_address_links": [f"0/0/{i+1}"]} for i, (name, main, sub) in enumerate(objects)}}
    return p, {"1.1": {"title": "Test", "ofun": function, "route_adapter": "2"}}


def cover_config():
    return {"data": {"knx": {
        "ga_up_down": {"write": "0/0/1"}, "ga_step": {"write": "0/0/2"},
        "ga_position_set": {"write": "0/0/3"}, "ga_position_state": {"state": "0/0/4"},
        "ga_angle": {"write": "0/0/5", "state": "0/0/6"},
        "travelling_time_up": 25, "travelling_time_down": 25}}}


def cover_review(c=None, p=None, observed=None):
    if p is None:
        p, observed = project()
    return review("cover.test", c or cover_config(), panel_channels(p, "1.1.10", observed))[0]


def test_cover_exact_requires_all_roles_and_receives_passive_feedback():
    exact = cover_review()
    assert exact["status"] == "exact" and len(exact["matching"]) == 6
    c = cover_config()
    k = c["data"]["knx"]
    k["ga_position_state"] = {"state": None, "passive": ["0/0/4"]}
    k["ga_angle"] = {"write": "0/0/5", "state": None, "passive": ["0/0/6"]}
    assert cover_review(c)["status"] == "exact"
    k["ga_angle"]["passive"].append("0/0/7")
    assert cover_review(c)["conflicts"] == ["tilt_state"]


@pytest.mark.parametrize("key", ["invert_updown", "invert_position", "invert_angle"])
def test_cover_inversion_is_never_silently_ignored(key):
    c = cover_config()
    c["data"]["knx"][key] = True
    result = cover_review(c)
    assert result["status"] == "partial" and any(key in w for w in result["warnings"])
    assert result["fingerprint"] != cover_review()["fingerprint"]


def test_stop_is_distinct_from_step_and_estimation_is_not_feedback():
    c = cover_config()
    k = c["data"]["knx"]
    k["ga_stop"] = k.pop("ga_step")
    result = cover_review(c)
    assert result["status"] == "partial" and "stop" in result["missing"] and "step" in result["extra"]
    del k["ga_position_state"]
    assert cover_review(c)["status"] == "partial"
    p, observed = project()
    p["communication_objects"]["3"]["group_address_links"] = []
    assert cover_review(c, p, observed)["status"] == "partial"


def test_step_move_garage_stays_blocked_until_dispatch_is_verified():
    p, observed = project("10", [("Up/Down", 1, 8), ("Stop", 1, 7), ("Blind position, status", 5, 1)])
    c = {"data": {"knx": {"ga_up_down": {"write": "0/0/1"}, "ga_stop": {"write": "0/0/2"},
                           "ga_position_state": {"passive": ["0/0/3"]}}}}
    assert cover_review(c, p, observed)["status"] == "partial"
    assert any("full-travel" in warning for warning in cover_review(c, p, observed)["warnings"])
    c["data"]["knx"]["ga_up_down"]["passive"] = ["0/0/9"]
    assert cover_review(c, p, observed)["status"] == "partial"


def test_wrong_or_ambiguous_datatypes_fail_closed():
    p, observed = project()
    p["communication_objects"]["0"]["dpts"] = [{"main": 1, "sub": 1}]
    assert cover_review(p=p, observed=observed)["status"] == "partial"
    p["communication_objects"]["0"]["dpts"].append({"main": 1, "sub": 8})
    assert cover_review(p=p, observed=observed)["status"] == "partial"
    c = cover_config()
    c["data"]["knx"]["ga_angle"]["dpt"] = "5.010"
    assert cover_review(c)["status"] == "partial"


def test_climate_nested_shift_is_not_an_absolute_target_and_modes_are_compared():
    p, observed = project("19", [("Current setpoint adjustment", 9, 1),
        ("Current setpoint adjustment, status", 9, 1), ("Operation mode", 20, 102),
        ("Operation mode, status", 20, 102), ("Heating/Cooling mode", 1, 100)])
    c = {"data": {"knx": {"target_temperature": {
        "ga_setpoint_shift": {"write": "0/0/1", "state": "0/0/2", "dpt": "9.002"},
        "ga_temperature_target": {"state": "0/0/8"}, "temperature_step": .5},
        "ga_operation_mode": {"write": "0/0/3", "state": "0/0/4"},
        "ga_heat_cool": {"write": "0/0/5"}}}}
    roles, warnings = entity_roles(c, "climate")
    assert roles["setpoint_shift"] == {1} and "target_temperature" not in roles
    result = review("climate.test", c, panel_channels(p, "1.1.10", observed))[0]
    assert result["status"] == "partial"
    assert "operation_mode" in result["matching"] and "setpoint_adjustment" in result["extra"]
    assert any("base" in warning for warning in result["warnings"])
    changed = copy.deepcopy(c)
    changed["data"]["knx"]["target_temperature"]["ga_setpoint_shift"]["dpt"] = "6.010"
    assert review("climate.test", changed, panel_channels(p, "1.1.10", observed))[0]["fingerprint"] != result["fingerprint"]


def test_relative_dimming_is_typed_and_never_equals_absolute_brightness():
    p, observed = project("3", [("Switch", 1, 1), ("Switch, status", 1, 1), ("Relative dimming", 3, 7)])
    c = {"data": {"knx": {"ga_switch": {"write": "0/0/1", "state": "0/0/2"}, "ga_brightness": {"write": "0/0/3"}}}}
    result = review("light.test", c, panel_channels(p, "1.1.10", observed))[0]
    assert result["status"] == "partial" and "brightness" in result["missing"]
    assert "relative_brightness" in result["extra"] and any("3.007" in w for w in result["warnings"])


def test_old_apk_cannot_receive_new_cover_approvals():
    p, observed = project()
    del observed["1.1"]["route_adapter"]
    result = cover_review(p=p, observed=observed)
    assert result["status"] == "partial" and any("Update the APK" in w for w in result["warnings"])


def test_direct_position_cover_does_not_need_a_separate_movement_address():
    p, observed = project("12", [("Blind position", 5, 1), ("Blind position, status", 5, 1), ("Stop", 1, 7)])
    c = {"data": {"knx": {"ga_position_set": {"write": "0/0/1"},
                           "ga_position_state": {"state": "0/0/2"}, "ga_stop": {"write": "0/0/3"}}}}
    assert cover_review(c, p, observed)["status"] == "exact"
