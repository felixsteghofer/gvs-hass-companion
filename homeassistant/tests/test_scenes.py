import copy
from types import SimpleNamespace

import pytest

from custom_components.dahoam.model import panel_channels, review, approved_mappings
from custom_components.dahoam.scene_parameters import APPLICATION, extract_parameters, validate_evidence


def fixture():
    oid = "1.1.10/MD-9_M-23_MI-2_O-2-0_R-1"
    project = {"devices": {"1.1.10": {"manufacturer_name": "GVS", "hardware_name": "KNX Smart Touch S7",
        "application": APPLICATION, "channels": {"CH-42": {"communication_object_ids": [oid]}}}},
        "communication_objects": {oid: {"function_text": "Scene ", "dpts": [{"main": 18, "sub": 1}], "group_address_links": ["5/0/1"]}}}
    parameters = [{"RefId": APPLICATION + "_MD-9_M-23_MI-2_P-1_R-1", "Value": "Lights on"},
                  {"RefId": APPLICATION + "_MD-9_M-23_MI-2_P-2_R-2", "Value": "18"},
                  {"RefId": APPLICATION + "_MD-9_M-23_MI-2_P-28_R-28", "Value": "20"}]
    inventory = {"1.122": {"title": "Lights on", "ofun": "44"}}
    config = {"data": {"knx": {"ga_scene": {"write": "5/0/1"}, "scene_number": 20}}}
    return project, parameters, inventory, config


def test_scene_address_and_number_required_with_distinct_shared_address_scenes():
    project, parameters, inventory, config = fixture()
    evidence = extract_parameters(project, "1.1.10", parameters)
    assert evidence["scenes"]["1.122"]["number"] == 20  # Not the icon, 18.
    channels = panel_channels(project, "1.1.10", inventory, evidence)
    candidate = review("scene.lights_on", config, channels)[0]
    assert candidate["status"] == "exact" and candidate["scene_number"] == {"ha": 20, "knx": 20}
    approved = {"scene.lights_on": {"uid": "1.122", "fingerprint": candidate["fingerprint"]}}
    assert approved_mappings({"candidates": [candidate]}, approved) == [candidate]
    duplicate = copy.deepcopy(channels[0]); duplicate["uid"] = "1.123"
    assert all(row["status"] == "ambiguous" for row in review("scene.test", config, channels + [duplicate]))
    for other in (21, 0, 65):
        # Same shared scene address, different scene number: a different scene, not a candidate.
        changed = copy.deepcopy(config); changed["data"]["knx"]["scene_number"] = other
        assert review("scene.other", changed, channels) == []
    for invalid in (True, "20", None):
        changed = copy.deepcopy(config); changed["data"]["knx"]["scene_number"] = invalid
        partial = review("scene.other", changed, channels)[0]
        assert partial["status"] == "partial"
        assert partial["fingerprint"] != candidate["fingerprint"]
    # Only this slot's evidence counts: a re-import that changes nothing for this
    # scene (other parameters, new source hash) keeps its approval valid.
    reimported = copy.deepcopy(channels)
    for channel in reimported:
        channel["scene_source"] = "f" * 64
    assert review("scene.lights_on", copy.deepcopy(config), reimported)[0]["fingerprint"] == candidate["fingerprint"]
    config["data"]["knx"]["ga_scene"]["write"] = "5/0/2"
    assert review("scene.wrong_address", config, channels) == []


def test_scene_payload_is_visible_in_workspace():
    from custom_components.dahoam.mapping_workspace import view
    project, parameters, inventory, config = fixture()
    channels = panel_channels(project, "1.1.10", inventory, extract_parameters(project, "1.1.10", parameters))
    candidate = review("scene.test", config, channels)[0]
    context = {"panel": SimpleNamespace(entry=SimpleNamespace(entry_id="p", title="Panel")), "options": {}, "revision": "r",
               "snapshot": {"entities": [{"entity_id": "scene.test", "name": "Lights on"}]},
               "report": {"status": "ready", "device_detection": {}, "candidates": [candidate], "unresolved": [],
                          "knx_objects": [{"uid": "1.122", "name": "Lights on", "function": "44", "ets_channel": True, "roles": ["scene"], "unknown": []}]}}
    row = view(context)["objects"][0]["candidates"][0]
    assert row["can_approve"] and row["scene_number"] == {"ha": 20, "knx": 20}


def test_scene_evidence_missing_stale_wrong_device_and_unknown_dpt_fail_closed():
    project, parameters, inventory, config = fixture()
    evidence = extract_parameters(project, "1.1.10", parameters)
    stale = dict(evidence, project_fingerprint="stale")
    for supplement in (None, stale, dict(evidence, device_address="1.1.11")):
        channels = panel_channels(project, "1.1.10", inventory, supplement)
        row = review("scene.test", config, channels)[0]
        assert row["status"] == "partial" and any("Scene details are unavailable" in w for w in row["warnings"])
    inventory["1.122"]["title"] = "Changed label"
    assert review("scene.test", config, panel_channels(project, "1.1.10", inventory, evidence))[0]["status"] == "partial"
    next(iter(project["communication_objects"].values()))["dpts"] = [{"main": 1, "sub": 1}]
    assert review("scene.test", config, panel_channels(project, "1.1.10", inventory, evidence)) == []


def test_scene_defaults_bounds_and_application_identity():
    project, parameters, _, _ = fixture()
    assert extract_parameters(project, "1.1.10", parameters[:2])["scenes"]["1.122"]["number"] == 1
    for value in ("0", "65", "20.5", True, None):
        changed = copy.deepcopy(parameters); changed[-1]["Value"] = value
        with pytest.raises(ValueError): extract_parameters(project, "1.1.10", changed)
    with pytest.raises(ValueError): extract_parameters(project, "1.1.10", parameters + parameters[:1])
    evidence = extract_parameters(project, "1.1.10", parameters)
    evidence["scenes"]["1.122"]["number"] = True
    with pytest.raises(ValueError): validate_evidence(evidence, project, "1.1.10")
    project["devices"]["1.1.10"]["application"] = "unidentified"
    with pytest.raises(ValueError): extract_parameters(project, "1.1.10", parameters)
