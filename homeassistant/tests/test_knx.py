from types import SimpleNamespace
from unittest.mock import AsyncMock, patch

import pytest

from homeassistant.components.knx.const import KNX_MODULE_KEY

from custom_components.dahoam import Panel
from custom_components.dahoam.bell import route_choices
from custom_components.dahoam.knx import mapping_review, detect_s7
from custom_components.dahoam.panel_page import PageError, page_inventory_approve
from custom_components.dahoam.websocket import subscribe
from test_connectivity import runtime
from test_runtime import Connection


def knx_fixture():
    project = {"devices": {"1.1.10": {"manufacturer_name": "GVS", "hardware_name": "KNX Smart Touch S7",
        "channels": {"MD-7_M-21_MI-1_CH-41": {"name": "KNX Channel 1-Test", "communication_object_ids": ["switch", "feedback"]}}}},
        "communication_objects": {"switch": {"function_text": "Switch", "dpts": [{"main": 1, "sub": 1}], "group_address_links": ["0/0/1"]},
                                  "feedback": {"function_text": "Switch, status", "dpts": [{"main": 1, "sub": 1}], "group_address_links": ["0/0/2"],
                                               "flags": {"communication": True, "write": True}}}}
    config = {"platform": "light", "data": {"entity": {"name": "Test"}, "knx": {"ga_switch": {"write": "0/0/1", "state": "0/0/2"}}}}
    return SimpleNamespace(project=SimpleNamespace(get_knxproject=AsyncMock(return_value=project)),
                           config_store=SimpleNamespace(get_entity_config=lambda eid: config))


@pytest.mark.asyncio
async def test_real_ha_knx_adapter_shapes():
    hass = SimpleNamespace(data={})
    assert (await mapping_review(hass, {}, {}, {"light.test"}))["status"] == "knx_not_loaded"
    knx = knx_fixture()
    hass.data[KNX_MODULE_KEY] = knx
    with patch("custom_components.dahoam.knx.er.async_get", return_value=SimpleNamespace(entities={"other": SimpleNamespace(entity_id="switch.outside", platform="knx", disabled_by=None)})):
        report = await mapping_review(hass, {}, {"1.1": {"title": "Test", "ofun": "2"}, "3.1": {"title": "Alarm", "ofun": "46"}}, {"light.test"})
    assert len(report["knx_objects"]) == 2
    assert report["knx_objects"][0]["ets_channel"] is True
    assert report["knx_objects"][1]["ets_channel"] is False
    assert report["status"] == "ready"
    assert report["device_detection"]["address"] == "1.1.10"
    assert report["device_detection"]["status"] == "automatic"
    assert report["candidates"][0]["status"] == "exact"
    assert any(c["entity_id"] == "switch.outside" and not c["in_sync"] for c in report["candidates"])
    knx.project.get_knxproject.return_value = None
    assert (await mapping_review(hass, {}, {}, set()))["status"] == "ets_project_missing"


@pytest.mark.asyncio
async def test_fresh_profile_commissions_inventory_without_panel_admin_login(tmp_path):
    hass, panel, user = await runtime(tmp_path)
    panel.entry.options.pop("approved")
    hass.data[KNX_MODULE_KEY] = knx_fixture()
    connection = Connection(user)
    request = {"id": 1, "profile_id": "p", "inventory": {"1.1": {"title": "Original", "ofun": "2"}}}
    try:
        await subscribe.__wrapped__(hass, connection, request)
        assert panel.connected and panel.inventory == {}
        assert connection.events[-1][1]["snapshot"]["mapping_status"] == "s7_channels_missing"
        first_revision = panel.pending_inventory["revision"]
        connection.subscriptions.pop(1)()
        reported = {"1.1": {"title": "Test", "ofun": "2"}}
        await subscribe.__wrapped__(hass, connection, dict(request, inventory=reported))
        revision = panel.pending_inventory["revision"]
        with patch("custom_components.dahoam.panel_page.overview", AsyncMock(return_value={})):
            with pytest.raises(PageError, match="changed"):
                await page_inventory_approve.handler(hass, panel, {"revision": first_revision})
            assert panel.inventory == {}
            with patch.object(panel.store, "async_save", AsyncMock(side_effect=OSError)):
                with pytest.raises(PageError, match="could not be saved"):
                    await page_inventory_approve.handler(hass, panel, {"revision": revision})
            assert panel.inventory == {} and panel.pending_inventory["revision"] == revision
            await page_inventory_approve.handler(hass, panel, {"revision": revision})
        await hass.async_block_till_done()
        assert connection.events[-1][1]["kind"] == "invalidate"
        assert panel.pending_inventory is None
        reloaded = Panel(hass, panel.entry)
        await reloaded.load()
        assert reloaded.inventory == reported
        report = await mapping_review(hass, panel.entry.options, panel.inventory, {"light.allowed"})
        assert report["status"] == "ready" and report["candidates"][0]["status"] == "exact"
        assert [route["uid"] for route in route_choices(report)] == ["1.1"]
        connection.subscriptions.pop(1)()
        await subscribe.__wrapped__(hass, connection, dict(request, inventory=reported))
        assert connection.events[-1][1]["snapshot"]["mapping_status"] == "ready"
        assert panel.pending_inventory is None
    finally:
        if 1 in connection.subscriptions:
            connection.subscriptions.pop(1)()
        panel.stop_offline_timer()
        await hass.async_stop(force=True)


def test_automatic_device_detection_handles_missing_unique_multiple_and_stale_manual_address():
    assert detect_s7({'devices': {}})['status'] == 'missing'
    device = {'manufacturer_name': 'GVS', 'hardware_name': 'KNX Smart Touch S7'}
    project = {'devices': {'1.1.10': device, '1.1.9': {'manufacturer_name': 'Other', 'hardware_name': 'S7'}}}
    assert detect_s7(project, '1.1.99')['address'] == '1.1.10'
    assert detect_s7(project)['status'] == 'automatic'
    project['devices']['1.1.11'] = device
    assert detect_s7(project)['status'] == 'ambiguous'
    assert detect_s7(project, '1.1.99')['address'] is None
    assert detect_s7(project, '1.1.11')['status'] == 'selected'
    assert detect_s7(project, '1.1.11')['address'] == '1.1.11'
