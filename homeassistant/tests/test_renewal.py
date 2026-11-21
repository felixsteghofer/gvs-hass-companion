"""Automatic renewal after ETS/HA configuration changes (synthetic data only)."""
from types import SimpleNamespace
from unittest.mock import AsyncMock, Mock, patch

import pytest
from homeassistant.core import HomeAssistant
from homeassistant.helpers import issue_registry as ir

from custom_components.dahoam.const import DOMAIN
from custom_components.dahoam.health import async_check_panel, renewals


def exact(eid, uid, fp, status="exact", **extra):
    return dict({"entity_id": eid, "uid": uid, "fingerprint": fp, "status": status, "exceptions": None, "supports_exceptions": True}, **extra)


def test_only_unchanged_pairs_that_still_match_are_renewed():
    report = {"candidates": [exact("scene.on", "1.122", "new"), exact("light.a", "1.1", "same"),
                             exact("light.moved", "1.7", "new"),
                             exact("light.ct", "1.3", "new2", status="partial", exceptions=["color_temp_state"]),
                             exact("light.ct2", "1.4", "new3", status="partial", exceptions=["color_temp"]),
                             exact("light.contested", "1.5", "n"), exact("light.other", "1.5", "n2")]}
    approved = {"scene.on": {"uid": "1.122", "fingerprint": "old"}, "light.a": {"uid": "1.1", "fingerprint": "same"},
                "light.moved": {"uid": "1.6", "fingerprint": "old"},
                "light.ct": {"uid": "1.3", "fingerprint": "old", "exceptions": ["color_temp_state"]},
                "light.ct2": {"uid": "1.4", "fingerprint": "old", "exceptions": ["color_temp_state"]},
                "light.contested": {"uid": "1.5", "fingerprint": "old"}}
    assert renewals(report, approved) == {
        "scene.on": {"uid": "1.122", "fingerprint": "new"},
        "light.ct": {"uid": "1.3", "fingerprint": "new2", "exceptions": ["color_temp_state"]}}


@pytest.mark.asyncio
async def test_health_check_renews_writes_once_and_notifies(tmp_path):
    hass = HomeAssistant(str(tmp_path))
    await ir.async_load(hass)
    try:
        entry = SimpleNamespace(entry_id="p", title="Hall", options={"approved": {"scene.on": {"uid": "1.122", "fingerprint": "old"}}})
        panel = SimpleNamespace(entry=entry, inventory={"1.122": {}}, snapshot=lambda user: {"entities": []})
        hass.data[DOMAIN] = {"p": panel}
        def update(e, options): e.options = options
        hass.config_entries = SimpleNamespace(async_update_entry=Mock(side_effect=update))
        report = {"status": "ready", "candidates": [exact("scene.on", "1.122", "new")]}
        with patch("custom_components.dahoam.health.mapping_review", AsyncMock(return_value=report)), \
             patch("custom_components.dahoam.health.persistent_notification.async_create") as notify:
            await async_check_panel(hass, panel)
            assert entry.options["approved"]["scene.on"] == {"uid": "1.122", "fingerprint": "new"}
            assert hass.config_entries.async_update_entry.call_count == 1 and "scene.on" in notify.call_args.args[1]
            assert not [i for (d, i) in ir.async_get(hass).issues if d == DOMAIN]
            await async_check_panel(hass, panel)
            assert hass.config_entries.async_update_entry.call_count == 1
    finally:
        await hass.async_stop(force=True)
