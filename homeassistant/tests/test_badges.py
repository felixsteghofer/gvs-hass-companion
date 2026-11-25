"""Favoriten badges: validation, the panel-page command and read-only delivery in the profile (synthetic data only)."""
from types import SimpleNamespace
from unittest.mock import AsyncMock, Mock, patch

import pytest

from homeassistant.core import HomeAssistant
from homeassistant.config_entries import ConfigEntries
from homeassistant.helpers import area_registry as ar, device_registry as dr, entity_registry as er, floor_registry as fr

from custom_components.dahoam import Panel, badges, panel_page
from custom_components.dahoam.const import DOMAIN
from custom_components.dahoam.panel_page import PageError


def test_validation_and_stored_badges():
    assert badges.validate_badges(["sensor.a", "sensor.a", "binary_sensor.b"]) == [{"entity_id": "sensor.a"}, {"entity_id": "binary_sensor.b"}]
    assert badges.validate_badges([{"entity_id": "scene.on", "name": " Licht an "}, {"entity_id": "sensor.a", "name": ""}]) == [
        {"entity_id": "scene.on", "name": "Licht an"}, {"entity_id": "sensor.a"}]
    for bad in ("sensor.a", ["{{ x }}"], ["Sensor.A"], [1], [f"sensor.s{i}" for i in range(badges.MAX_BADGES + 1)],
                [{"entity_id": "sensor.a", "name": "x" * 41}], [{"entity_id": "sensor.a", "icon": "mdi:x"}], [{"name": "x"}]):
        with pytest.raises(ValueError):
            badges.validate_badges(bad)
    assert badges.entry_badges(SimpleNamespace(options={"favorite_badges": "broken"})) == []
    hass = SimpleNamespace(states=SimpleNamespace(get=lambda eid: SimpleNamespace(attributes={"friendly_name": "Bins"}) if eid == "sensor.bins" else None))
    entry = SimpleNamespace(options={"favorite_badges": [{"entity_id": "sensor.bins", "name": "Tonne"}, "sensor.gone"]})
    assert badges.describe(hass, entry) == [{"entity_id": "sensor.bins", "name": "Tonne", "available": True, "entity_name": "Bins"},
                                            {"entity_id": "sensor.gone", "available": False, "entity_name": "sensor.gone"}]


@pytest.mark.asyncio
async def test_page_saves_order_rejects_unknown_and_clears():
    hass = SimpleNamespace(states=SimpleNamespace(get=lambda eid: object() if eid in {"sensor.a", "sensor.b"} else None), data={})
    hass.config_entries = SimpleNamespace(async_update_entry=Mock(side_effect=lambda e, options: setattr(e, "options", options)))
    panel = SimpleNamespace(entry=SimpleNamespace(entry_id="p", options={"approved": {"x": 1}}))
    with patch.object(panel_page, "overview", AsyncMock(return_value={})):
        with pytest.raises(PageError, match="sensor.gone"):
            await panel_page.page_badges.handler(hass, panel, {"badges": ["sensor.a", "sensor.gone"]})
        with pytest.raises(PageError, match="entity IDs"):
            await panel_page.page_badges.handler(hass, panel, {"badges": ["not an id"]})
        assert panel.entry.options == {"approved": {"x": 1}}
        await panel_page.page_badges.handler(hass, panel, {"badges": [{"entity_id": "sensor.b", "name": "Bee"}, {"entity_id": "sensor.a"}]})
        assert panel.entry.options == {"approved": {"x": 1}, "favorite_badges": [{"entity_id": "sensor.b", "name": "Bee"}, {"entity_id": "sensor.a"}]}
        await panel_page.page_badges.handler(hass, panel, {"badges": []})
        assert panel.entry.options == {"approved": {"x": 1}}


@pytest.mark.asyncio
async def test_snapshot_sends_badges_read_only_and_marks_badge_only_entities(tmp_path):
    hass = HomeAssistant(str(tmp_path))
    try:
        hass.config_entries = ConfigEntries(hass, {})
        await hass.config_entries.async_initialize()
        dr.async_setup(hass)
        for registry in (fr, ar, dr, er):
            await registry.async_load(hass)
        hass.states.async_set("light.allowed", "off")
        hass.states.async_set("sensor.bins", "2", {"summary": "Restmüll", "label": "In 2 Tagen"})
        hass.states.async_set("sensor.secret", "1")
        entry = SimpleNamespace(entry_id="test-panel", title="Test panel", data={"user_id": "panel-user"},
                                options={"sync_targets": {"entity_id": ["light.allowed"]},
                                         "favorite_badges": [{"entity_id": "sensor.bins", "name": "Tonne"}, "light.allowed",
                                                             "sensor.secret", "sensor.missing"]})
        panel = Panel(hass, entry)
        hass.data[DOMAIN] = {entry.entry_id: panel}
        user = SimpleNamespace(id="panel-user", is_admin=False,
                               permissions=SimpleNamespace(check_entity=lambda eid, policy: eid != "sensor.secret"))
        snapshot = panel.snapshot(user)
        assert snapshot["badges"] == [{"entity_id": "sensor.bins", "name": "Tonne"}, {"entity_id": "light.allowed"}]
        rows = {e["entity_id"]: e for e in snapshot["entities"]}
        assert set(rows) == {"light.allowed", "sensor.bins"}
        assert rows["sensor.bins"]["dahoam_badge_only"] and not rows["light.allowed"]["dahoam_badge_only"]
        assert "sensor.bins" not in snapshot["controls"]
        assert {s["entity_id"] for s in snapshot["states"]} == {"light.allowed", "sensor.bins"}
    finally:
        await hass.async_stop()
