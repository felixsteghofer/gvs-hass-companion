"""Connected sensor follows the profile stream with a resubscribe grace period."""
from datetime import timedelta
from types import SimpleNamespace
from unittest.mock import AsyncMock, patch

import pytest
from homeassistant.core import HomeAssistant
from homeassistant.config_entries import ConfigEntries
from homeassistant.helpers import area_registry as ar, device_registry as dr, entity_registry as er, floor_registry as fr
from homeassistant.util import dt as dt_util

from custom_components.dahoam import Panel
from custom_components.dahoam.binary_sensor import PanelConnected
from custom_components.dahoam.const import DOMAIN, OFFLINE_GRACE
from custom_components.dahoam.diagnostics import async_get_config_entry_diagnostics
from custom_components.dahoam.websocket import subscribe
from test_runtime import Connection


async def runtime(tmp_path):
    hass = HomeAssistant(str(tmp_path))
    hass.config_entries = ConfigEntries(hass, {})
    await hass.config_entries.async_initialize()
    dr.async_setup(hass)
    for registry in (fr, ar, dr, er):
        await registry.async_load(hass)
    hass.states.async_set("light.allowed", "off")
    entry = SimpleNamespace(entry_id="p", title="Hall", version=1, data={"user_id": "owner"},
                            options={"user_id": "owner", "sync_targets": {"entity_id": ["light.allowed"]},
                                     "approved": {"light.allowed": {"uid": "1.1", "fingerprint": "f"}}})
    panel = Panel(hass, entry)
    hass.data[DOMAIN] = {"p": panel}
    user = SimpleNamespace(id="owner", is_admin=False, permissions=SimpleNamespace(check_entity=lambda *_: True))
    return hass, panel, user


async def open_stream(hass, user, request):
    connection = Connection(user)
    with patch("custom_components.dahoam.websocket.mapping_review", AsyncMock(return_value={"status": "knx_not_loaded", "candidates": []})):
        await subscribe.__wrapped__(hass, connection, {"id": request, "type": "dahoam/subscribe", "profile_id": "p", "inventory": {}})
    return connection


@pytest.mark.asyncio
async def test_connected_survives_resubscribe_and_turns_off_after_grace(tmp_path):
    hass, panel, user = await runtime(tmp_path)
    try:
        sensor = PanelConnected(panel)
        assert sensor.is_on is False and sensor.entity_category == "diagnostic"
        first = await open_stream(hass, user, 1)
        assert sensor.is_on is True
        first.subscriptions.pop(1)()
        assert sensor.is_on is True  # grace period: APK resubscribes after invalidate
        second = await open_stream(hass, user, 2)
        assert sensor.is_on is True and panel._offline_timer is None
        second.subscriptions.pop(2)()
        assert sensor.is_on is True and panel._offline_timer is not None
        panel.stop_offline_timer()
    finally:
        await hass.async_stop(force=True)


@pytest.mark.asyncio
async def test_offline_after_grace_and_unloaded_timer(tmp_path):
    hass, panel, user = await runtime(tmp_path)
    try:
        connection = await open_stream(hass, user, 1)
        connection.subscriptions.pop(1)()
        assert panel.connected
        panel._went_offline(dt_util.utcnow() + timedelta(seconds=OFFLINE_GRACE))
        assert not panel.connected
        # A cancelled stream that never started does not affect connectivity.
        panel.session_ended(object())
        assert not panel.connected and panel._offline_timer is None
    finally:
        await hass.async_stop(force=True)


@pytest.mark.asyncio
async def test_diagnostics_redact_account_and_omit_tokens(tmp_path):
    hass, panel, user = await runtime(tmp_path)
    try:
        await open_stream(hass, user, 1)
        result = await async_get_config_entry_diagnostics(hass, panel.entry)
        assert result["entry"]["options"]["user_id"] == "**REDACTED**"
        assert result["connected"] is True and result["approvals"] == 1
        assert result["selected_entities"] == 1 and result["domains"] == ["light"]
        assert set(result["receivers"]) == {"audio", "leds", "camera", "bell"}
        assert "owner" not in repr(result)
    finally:
        await hass.async_stop(force=True)
