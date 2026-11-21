from copy import deepcopy

from custom_components.dahoam.panel_metadata import channel_metadata
from custom_components.dahoam.model import panel_channels


def channel():
    return {"uid": "1.7", "name": "KNX Channel 7-Bell", "inventory": {"ofun": "2", "title": " "},
            "application": "identified", "unknown": [], "objects": [{"function_text": "Switch, status",
            "dpts": [{"main": 1, "sub": 1}], "group_address_links": ["9/2/1"],
            "flags": {"communication": True, "write": True, "transmit": True}}]}


def test_ets_name_and_exact_receive_role_flags_and_type():
    c = channel(); raw = deepcopy(c)
    metadata = channel_metadata(c)
    assert metadata["name"] == "Bell" and metadata["receive_addresses"] == [18945]
    assert len(metadata["fingerprint"]) == 64 and c == raw
    for change in [lambda c: c["objects"][0].update(function_text="Switch"),
                   lambda c: c["objects"][0]["flags"].update(write=False),
                   lambda c: c["objects"][0]["flags"].update(communication=False),
                   lambda c: c["objects"][0].update(dpts=[{"main": 1, "sub": 2}]),
                   lambda c: c["inventory"].update(ofun="4"),
                   lambda c: c.update(unknown=["unresolved"])]:
        changed = deepcopy(raw); change(changed)
        assert channel_metadata(changed)["receive_addresses"] == []
        assert channel_metadata(changed)["fingerprint"] != metadata["fingerprint"] or changed.get("unknown")


def test_group_address_aliases_deduplicated_and_changed_route_invalidates():
    c = channel(); original = channel_metadata(c)
    c["objects"][0]["group_address_links"] = ["9/2/1", 18945]
    assert channel_metadata(c)["receive_addresses"] == [18945]
    c["objects"][0]["group_address_links"] = ["9/2/2"]
    assert channel_metadata(c)["fingerprint"] != original["fingerprint"]


async def _review_label():
    from types import SimpleNamespace
    from unittest.mock import AsyncMock, patch
    from homeassistant.components.knx.const import KNX_MODULE_KEY
    from custom_components.dahoam.knx import mapping_review
    project = {"devices": {"1.1.10": {"manufacturer_name": "GVS", "hardware_name": "S7", "application": "identified",
        "channels": {"MD-7_M-21_MI-7_CH-41": {"name": "KNX Channel 7-Bell", "communication_object_ids": ["status"]}}}},
        "communication_objects": {"status": channel()["objects"][0]}}
    hass = SimpleNamespace(data={KNX_MODULE_KEY: SimpleNamespace(
        project=SimpleNamespace(get_knxproject=AsyncMock(return_value=project)),
        config_store=SimpleNamespace(get_entity_config=lambda eid: {}))})
    with patch("custom_components.dahoam.knx.er.async_get", return_value=SimpleNamespace(entities={})):
        report = await mapping_review(hass, {}, {"1.7": {"ofun": "2", "title": " "}}, set())
    obj = report["knx_objects"][0]
    assert obj["name"] == "Bell" and obj["module_name"] == "" and obj["receive_addresses"] == [18945]
    assert report["candidates"] == []  # Receiving a bell never approves a switch action.


import pytest

@pytest.mark.asyncio
async def test_mapper_uses_ets_name_without_creating_actuator_approvals():
    await _review_label()
