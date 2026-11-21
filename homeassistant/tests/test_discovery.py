"""DHCP discovery, adoption of existing panels and guided setup (synthetic data only)."""
from types import SimpleNamespace
from unittest.mock import AsyncMock, Mock

import pytest
from homeassistant.data_entry_flow import AbortFlow
from homeassistant.helpers.service_info.dhcp import DhcpServiceInfo

from custom_components.dahoam.config_flow import DahoamConfigFlow
from custom_components.dahoam.deployment import KEY

MAC = "1c:87:76:8a:00:01"


class Entries:
    def __init__(self, entries=()):
        self.entries = list(entries)
        self.flow = SimpleNamespace(async_progress_by_handler=lambda *a, **k: [])
    def async_entries(self, domain=None, include_ignore=True, include_disabled=True):
        return self.entries
    def async_entry_for_domain_unique_id(self, domain, unique_id):
        return next((e for e in self.entries if e.unique_id == unique_id), None)
    def async_update_entry(self, entry, **changes):
        changed = any(getattr(entry, k) != v for k, v in changes.items())
        for k, v in changes.items():
            setattr(entry, k, v)
        return changed


def flow(entries=(), records=None, source="dhcp"):
    hass = SimpleNamespace(config_entries=Entries(entries), data={"dahoam": {}, KEY: SimpleNamespace(records=records or {})},
                           auth=SimpleNamespace(async_get_users=AsyncMock(return_value=[])))
    f = DahoamConfigFlow(); f.hass = hass; f.handler = "dahoam"; f.flow_id = "x"; f.context = {"source": source}
    return f, hass


def entry(entry_id="e1", unique_id=None, host=None):
    return SimpleNamespace(entry_id=entry_id, unique_id=unique_id, data={"user_id": "", **({"host": host} if host else {})},
                           source="user", domain="dahoam", state=None, update_listeners=[], pref_disable_discovery=False)


def info(ip="10.0.0.5", mac="1c8776 8a0001".replace(" ", "")):
    return DhcpServiceInfo(ip=ip, hostname="android-1234", macaddress=mac)


@pytest.mark.asyncio
async def test_new_panel_is_offered_with_its_address_and_mac():
    f, hass = flow()
    form = await f.async_step_dhcp(info())
    assert form["step_id"] == "discovery_confirm" and form["description_placeholders"] == {"host": "10.0.0.5"}
    assert f.context["title_placeholders"] == {"host": "10.0.0.5"} and f.unique_id == MAC
    fields = {k.schema for k in form["data_schema"].schema}
    assert "host" not in fields and form["data_schema"]({"name": "GVS Smart Touch S7"})["name"] == "GVS Smart Touch S7"
    created = await f.async_step_discovery_confirm({"name": "Hall"})
    assert created["type"] == "create_entry" and created["data"] == {"user_id": "", "host": "10.0.0.5", "port": 5555}


@pytest.mark.asyncio
async def test_known_panel_follows_ip_changes_and_old_entries_are_adopted():
    known = entry(unique_id=MAC, host="10.0.0.4")
    f, hass = flow([known])
    with pytest.raises(AbortFlow, match="already_configured"):
        await f.async_step_dhcp(info(ip="10.0.0.9"))
    assert known.data["host"] == "10.0.0.9"
    # An entry from before discovery is matched by the installer's address and gets the MAC.
    old = entry(entry_id="old")
    f, hass = flow([old], records={"old": {"host": "10.0.0.5"}})
    result = await f.async_step_dhcp(info())
    assert result["type"] == "abort" and old.unique_id == MAC and old.data["host"] == "10.0.0.5"
    # An unrelated entry at another address is never adopted.
    other = entry(entry_id="other", host="10.0.0.77")
    f, hass = flow([other])
    form = await f.async_step_dhcp(info())
    assert form["step_id"] == "discovery_confirm" and other.unique_id is None


@pytest.mark.asyncio
async def test_manual_setup_validates_an_optional_address():
    f, hass = flow(source="user")
    form = await f.async_step_user()
    assert "host" in {k.schema for k in form["data_schema"].schema}
    bad = await f.async_step_user({"name": "Hall", "host": "http://panel:5555"})
    assert bad["errors"] == {"host": "invalid_host"}
    created = await f.async_step_user({"name": "Hall", "host": "Panel.Example.Invalid"})
    assert created["data"]["host"] == "panel.example.invalid" and created["data"]["port"] == 5555
    plain = await f.async_step_user({"name": "Avd"})
    assert "host" not in plain["data"]


@pytest.mark.asyncio
async def test_installer_adopts_addresses_without_touching_running_jobs():
    from custom_components.dahoam.deployment import DeploymentManager
    from unittest.mock import patch
    hass = SimpleNamespace(config=SimpleNamespace(path=lambda *p: "/tmp/x"), data={})
    with patch("custom_components.dahoam.deployment.Store"):
        manager = DeploymentManager(hass)
    manager.store = SimpleNamespace(async_save=AsyncMock())
    with patch("custom_components.dahoam.deployment.async_dispatcher_send"):
        await manager.adopt_host("p", "10.0.0.5")
        assert manager.records["p"]["host"] == "10.0.0.5"
        manager.records["p"].update(identity="i", running=True)
        await manager.adopt_host("p", "10.0.0.9")
        assert manager.records["p"]["host"] == "10.0.0.5"
        manager.records["p"].update(running=False, status="interrupted")
        manager.apply_next_endpoint(manager.records["p"])
        assert manager.records["p"]["host"] == "10.0.0.5"
        manager.records["p"]["status"] = "recovered"
        manager.apply_next_endpoint(manager.records["p"])
        assert manager.records["p"]["host"] == "10.0.0.9" and manager.records["p"]["identity"] == "i"


def test_manifest_matches_the_gvs_mac_block_and_registered_devices():
    import json
    from pathlib import Path
    manifest = json.loads((Path(__file__).resolve().parents[1] / "custom_components/dahoam/manifest.json").read_text())
    assert {"macaddress": "1C87768*"} in manifest["dhcp"] and {"registered_devices": True} in manifest["dhcp"]


def test_discovered_panels_expose_their_mac_to_the_device_registry():
    from custom_components.dahoam.const import panel_device_info
    assert panel_device_info(SimpleNamespace(entry=SimpleNamespace(entry_id="e", title="Hall", unique_id=MAC)))["connections"] == {("mac", MAC)}
    assert panel_device_info(SimpleNamespace(entry=SimpleNamespace(entry_id="e", title="Hall", unique_id=None)))["connections"] == set()
