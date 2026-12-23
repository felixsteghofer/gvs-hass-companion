from types import SimpleNamespace
from unittest.mock import AsyncMock, Mock, patch

import pytest

from homeassistant.core import HomeAssistant
from homeassistant.config_entries import ConfigEntries
from homeassistant.helpers import area_registry as ar, device_registry as dr, entity_registry as er, floor_registry as fr
from homeassistant.helpers.dispatcher import async_dispatcher_send

from custom_components.dahoam import Panel
from custom_components.dahoam.const import DOMAIN, SIGNAL
from custom_components.dahoam.deployment import KEY as DEPLOYMENT_KEY
from custom_components.dahoam.websocket import subscribe, profiles


class Connection:
    def __init__(self, user):
        self.user = user
        self.subscriptions = {}
        self.results, self.errors, self.events = [], [], []

    def send_result(self, *args): self.results.append(args)
    def send_error(self, *args): self.errors.append(args)
    def send_event(self, *args): self.events.append(args)


@pytest.mark.asyncio
async def test_real_ha_snapshot_filtered_stream_and_cleanup(tmp_path):
    hass = HomeAssistant(str(tmp_path))
    try:
        hass.config_entries = ConfigEntries(hass, {})
        await hass.config_entries.async_initialize()
        dr.async_setup(hass)
        for registry in (fr, ar, dr, er):
            await registry.async_load(hass)
        hass.states.async_set("light.allowed", "off", {"friendly_name": "Allowed"})
        hass.states.async_set("light.excluded", "off")
        hass.states.async_set("sensor.dependency", "12")
        entry = SimpleNamespace(entry_id="test-panel", title="Test panel", data={"user_id": "panel-user"},
                                options={"entities": ["light.allowed"], "dependencies": ["sensor.dependency"], "controls": ["light.allowed", "sensor.dependency"]})
        panel = Panel(hass, entry)
        hass.data[DOMAIN] = {entry.entry_id: panel}
        permissions = SimpleNamespace(check_entity=lambda entity, policy: True)
        user = SimpleNamespace(id="panel-user", is_admin=False, permissions=permissions)
        snapshot = panel.snapshot(user)
        assert {e["entity_id"] for e in snapshot["entities"]} == {"light.allowed", "sensor.dependency"}
        assert snapshot["controls"] == ["light.allowed", "sensor.dependency"]
        manager = hass.data[DEPLOYMENT_KEY] = Mock()
        manager.versions.return_value = {"installed_app_version": "1.0", "bundled_app_version": "1.1", "app_current": False}
        connection = Connection(user)
        msg = {"id": 1, "type": "dahoam/subscribe", "profile_id": entry.entry_id, "inventory": {}}
        with patch("custom_components.dahoam.websocket.mapping_review", AsyncMock(return_value={"status": "knx_not_loaded", "candidates": []})):
            # Unwrap async_response's scheduler to await the actual implementation.
            await subscribe.__wrapped__(hass, connection, msg)
        assert connection.events[0][1]["kind"] == "snapshot"
        manager.versions.assert_called_once_with(entry.entry_id)
        assert connection.events[0][1]["snapshot"]["app_update"] == "1.1"
        hass.states.async_set("light.excluded", "on")
        hass.states.async_set("light.allowed", "on")
        await hass.async_block_till_done()
        updates = [event for _, event in connection.events if event["kind"] == "state"]
        assert len(updates) == 1 and updates[0]["entity_id"] == "light.allowed"
        async_dispatcher_send(hass, SIGNAL, entry.entry_id)
        await hass.async_block_till_done()
        assert connection.events[-1][1]["kind"] == "invalidate"
        count = len(connection.events)
        hass.states.async_set("light.allowed", "off")
        await hass.async_block_till_done()
        assert len(connection.events) == count
        connection.subscriptions[1]()
        stranger = Connection(SimpleNamespace(id="stranger", is_admin=False, permissions=permissions))
        profiles(hass, stranger, {"id": 2})
        assert stranger.results == [(2, [])]
        await subscribe.__wrapped__(hass, stranger, dict(msg, id=3))
        assert stranger.errors[0][1] == "profile_unavailable" and not stranger.events
        denied = SimpleNamespace(id="panel-user", is_admin=False, permissions=SimpleNamespace(check_entity=lambda eid, policy: eid != "light.allowed"))
        assert panel.snapshot(denied)["controls"] == ["sensor.dependency"]
        read_only = SimpleNamespace(id="panel-user", is_admin=False, permissions=SimpleNamespace(check_entity=lambda eid, policy: policy == "read"))
        assert panel.snapshot(read_only)["controls"] == []
    finally:
        await hass.async_stop()


@pytest.mark.asyncio
async def test_socket_closing_during_project_load_does_not_register_listeners():
    user = SimpleNamespace(id="owner", is_admin=True)
    connection = Connection(user)
    panel = SimpleNamespace(permits=lambda user: True, inventory={}, entry=SimpleNamespace(options={}, entry_id="p"),
                            snapshot=lambda user: {"entities": [], "revision": "r"},
                            session_started=Mock(), session_ended=Mock())
    hass = SimpleNamespace(data={DOMAIN: {"p": panel}})

    async def loading(*args):
        connection.subscriptions[1]()
        return {"status": "ready", "candidates": []}

    with patch("custom_components.dahoam.websocket.mapping_review", loading):
        await subscribe.__wrapped__(hass, connection, {"id": 1, "profile_id": "p", "inventory": {}})
    assert not connection.events and not connection.results
    panel.session_started.assert_not_called()


@pytest.mark.asyncio
async def test_type_rule_refreshes_when_a_matching_state_only_entity_appears(tmp_path):
    hass = HomeAssistant(str(tmp_path))
    connection = None
    try:
        hass.config_entries = ConfigEntries(hass, {})
        await hass.config_entries.async_initialize()
        dr.async_setup(hass)
        for registry in (fr, ar, dr, er):
            await registry.async_load(hass)
        hass.states.async_set("light.existing", "off")
        entry = SimpleNamespace(entry_id="p", title="Dynamic profile", data={"user_id": "owner"},
                                options={"include_rules": [{"domains": ["light"]}], "exclude_rules": []})
        panel = Panel(hass, entry); hass.data[DOMAIN] = {"p": panel}
        user = SimpleNamespace(id="owner", is_admin=False, permissions=SimpleNamespace(check_entity=lambda eid, policy: True))
        connection = Connection(user)
        with patch("custom_components.dahoam.websocket.mapping_review", AsyncMock(return_value={"status": "ready", "candidates": []})):
            await subscribe.__wrapped__(hass, connection, {"id": 1, "profile_id": "p", "inventory": {}})
        hass.states.async_set("sensor.unrelated", "1")
        await hass.async_block_till_done()
        assert len(connection.events) == 1
        hass.states.async_set("light.new", "off")
        await hass.async_block_till_done()
        assert connection.events[-1][1] == {"kind": "invalidate"}
        assert panel.snapshot(user)["controls"] == ["light.existing", "light.new"]
    finally:
        if connection and 1 in connection.subscriptions:
            connection.subscriptions[1]()
        await hass.async_stop()


@pytest.mark.asyncio
async def test_setup_seeds_only_unconfigured_profiles_and_preserves_approvals():
    from unittest.mock import Mock
    from custom_components.dahoam import async_setup_entry
    approvals = {'light.a': {'uid': '1.1', 'fingerprint': 'keep'}}
    entry = SimpleNamespace(entry_id='p', options={'approved': approvals}, data={},
                            add_update_listener=Mock(), async_on_unload=Mock())
    def update(entry, *, options):
        entry.options = options
    updater = Mock(side_effect=update)
    hass = SimpleNamespace(config_entries=SimpleNamespace(async_update_entry=updater, async_forward_entry_setups=AsyncMock()), data={})
    panel = SimpleNamespace(load=AsyncMock(), registry=lambda: ({}, {}, {}))
    with patch('custom_components.dahoam.Panel', return_value=panel), patch('custom_components.dahoam.health.setup_panel_health', return_value=lambda: None):
        assert await async_setup_entry(hass, entry)
        assert entry.options['sync_targets'] == {}
        assert entry.options['approved'] == approvals
        assert await async_setup_entry(hass, entry)
        assert updater.call_count == 1
        entry.options = {'include_rules': [], 'exclude_rules': []}
        assert await async_setup_entry(hass, entry)
        assert updater.call_count == 2 and entry.options['sync_targets'] == {}
