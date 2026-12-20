"""Update entity, doorbell config entities and repair issues (synthetic data only)."""
import asyncio
from pathlib import Path
from types import SimpleNamespace
from unittest.mock import AsyncMock, patch

import pytest
from homeassistant.config_entries import SIGNAL_CONFIG_ENTRY_CHANGED, ConfigEntryChange, ConfigEntryState
from homeassistant.helpers.dispatcher import async_dispatcher_send
from homeassistant.core import HomeAssistant
from homeassistant.exceptions import HomeAssistantError
from homeassistant.helpers import issue_registry as ir

from custom_components.dahoam.const import DOMAIN
from custom_components.dahoam.deployment import KEY
from custom_components.dahoam.health import async_check_panel, check_installations, setup_panel_health
from custom_components.dahoam.number import BellVolume
from custom_components.dahoam.switch import BellEnabled
from custom_components.dahoam.update import PanelAppUpdate
from homeassistant.components.update import UpdateEntityFeature
from test_bell import ROUTE, SETTINGS, setup as bell_setup

APK = "a" * 64


def fake_panel(entry_id="p", inventory=None, approved=None):
    entry = SimpleNamespace(entry_id=entry_id, title="Hall", options={"approved": approved or {}})
    return SimpleNamespace(entry=entry, inventory={"1.1": {"title": "Lamp"}} if inventory is None else inventory,
                           snapshot=lambda user: {"entities": [{"entity_id": "light.lamp"}]})


def test_update_entity_compares_digests():
    panel = fake_panel()
    manager = SimpleNamespace(records={}, bundled_app=lambda: APK, bundled_version=lambda: None)
    entity = PanelAppUpdate(panel)
    entity.hass = SimpleNamespace(data={KEY: manager})
    assert entity.supported_features & UpdateEntityFeature.INSTALL and entity.entity_category == "config"
    assert entity.available and entity.latest_version == "a" * 12
    assert entity.installed_version is None and not entity.has_update and entity.state is None
    manager.records["p"] = {"app_sha256": "b" * 64}
    assert entity.installed_version == "b" * 12 and entity.has_update and entity.state == "on"
    manager.records["p"] = {"app_sha256": APK}
    assert not entity.has_update and entity.state == "off"
    manager.records["p"] = {"running": True, "action": "update", "phases": [["connecting", 1], ["transferring", 2], ["installing", 9]]}
    assert entity.in_progress and entity.update_percentage == 64
    manager.bundled_app = lambda: None
    assert not entity.available


def test_update_entity_shows_release_versions_and_keeps_digest_identity():
    panel = fake_panel()
    manager = SimpleNamespace(records={}, bundled_app=lambda: APK, bundled_version=lambda: "0.1.45")
    entity = PanelAppUpdate(panel)
    entity.hass = SimpleNamespace(data={KEY: manager})
    assert entity.latest_version == "0.1.45" and entity.installed_version is None and entity.state is None
    # Pre-release panel build: labelled by digest until updated.
    manager.records["p"] = {"app_sha256": "b" * 64}
    assert entity.installed_version == "b" * 12 and entity.state == "on"
    # Older release installed; a downgrade is offered just the same (the panel follows HA).
    manager.records["p"] = {"app_sha256": "c" * 64, "app_version": "0.1.44"}
    assert entity.installed_version == "0.1.44" and entity.state == "on"
    manager.records["p"] = {"app_sha256": "c" * 64, "app_version": "0.1.46"}
    assert entity.state == "on"
    manager.records["p"] = {"app_sha256": APK, "app_version": "0.1.45"}
    assert entity.installed_version == "0.1.45" and not entity.has_update and entity.state == "off"
    # Same version name, different build (e.g. a dev APK): still an update.
    manager.records["p"] = {"app_sha256": "d" * 64, "app_version": "0.1.45"}
    assert entity.installed_version == "0.1.45 (build ddddddd)" and entity.state == "on"


@pytest.mark.asyncio
async def test_update_entity_install_chooses_update_and_reports_failures():
    import asyncio
    panel = fake_panel()
    starts = []
    async def finish(status):
        manager.records["p"].update(status=status, running=False, error="" if status == "activated" else "Rolled back")
    async def start(profile, action, host=None, port=5555, confirm=False):
        starts.append((profile, action, confirm))
        manager.records["p"].update(running=True, action=action)
        manager.tasks["p"] = asyncio.ensure_future(finish(manager.outcome))
    manager = SimpleNamespace(records={}, tasks={}, bundled_app=lambda: APK, bundled_version=lambda: None, start=start, outcome="activated")
    entity = PanelAppUpdate(panel)
    entity.hass = SimpleNamespace(data={KEY: manager})
    with pytest.raises(HomeAssistantError, match="Check connection"):
        await entity.async_install(None, False)
    manager.records["p"] = {"host": "panel.example.invalid", "app_installed": True, "app_sha256": "b" * 64}
    await entity.async_install(None, False)
    assert starts == [("p", "update", True)]
    manager.records["p"] = {"host": "panel.example.invalid"}
    manager.outcome = "recovered"
    with pytest.raises(HomeAssistantError, match="Rolled back"):
        await entity.async_install(None, False)
    assert starts[-1] == ("p", "install", True)


@pytest.mark.asyncio
async def test_doorbell_entities_reflect_desired_and_save_through_checked_path(tmp_path):
    hass = HomeAssistant(str(tmp_path))
    try:
        panel, bell, context, owner = bell_setup(hass)
        switch, volume = BellEnabled(panel), BellVolume(panel)
        assert not switch.available and not volume.available
        with pytest.raises(HomeAssistantError, match="Configure"):
            await switch.async_turn_on()
        bell.desired = dict(ROUTE, enabled=False, volume=.5, asset={"sha256": "d" * 64, "name": "bell.mp3", "size": 1})
        assert switch.available and switch.is_on is False and volume.native_value == 50
        assert switch.entity_category == "config" and switch.extra_state_attributes == {"panel_status": "pending"}
        with patch("custom_components.dahoam.bell.prepare", AsyncMock(return_value=context)), \
             patch.object(bell, "save", AsyncMock()) as save:
            await switch.async_turn_on()
            save.assert_awaited_once_with(bell.revision, context["revision"], dict(SETTINGS, enabled=True, volume=.5))
            save.reset_mock()
            await volume.async_set_native_value(80)
            assert save.await_args.args[2] == dict(SETTINGS, enabled=False, volume=.8)
            save.side_effect = ValueError("The receive route changed while saving")
            with pytest.raises(HomeAssistantError, match="receive route"):
                await switch.async_turn_off()
    finally:
        await hass.async_stop(force=True)


async def issue_hass(tmp_path):
    hass = HomeAssistant(str(tmp_path))
    await ir.async_load(hass)
    return hass


def issues(hass):
    return {issue_id: value.translation_key for (domain, issue_id), value in ir.async_get(hass).issues.items() if domain == DOMAIN}


@pytest.mark.asyncio
async def test_repairs_follow_review_status_and_clear_when_resolved(tmp_path):
    hass = await issue_hass(tmp_path)
    try:
        approved = {"light.lamp": {"uid": "1.1", "fingerprint": "f"}, "light.gone": {"uid": "1.2", "fingerprint": "g"}}
        panel = fake_panel(approved=approved)
        hass.data[DOMAIN] = {"p": panel}
        report = {"status": "ets_project_missing", "candidates": []}
        with patch("custom_components.dahoam.health.mapping_review", AsyncMock(side_effect=lambda *a: report)):
            await async_check_panel(hass, panel)
            assert issues(hass) == {"ets_project_missing": "ets_project_missing"}
            report = {"status": "s7_device_ambiguous", "candidates": []}
            await async_check_panel(hass, panel)
            assert issues(hass) == {"s7_p": "s7_device_ambiguous"}
            exact = {"entity_id": "light.lamp", "uid": "1.1", "fingerprint": "f", "status": "exact"}
            report = {"status": "ready", "candidates": [exact]}
            await async_check_panel(hass, panel)
            assert issues(hass) == {"approvals_p": "approvals_invalid"}
            placeholders = ir.async_get(hass).async_get_issue(DOMAIN, "approvals_p").translation_placeholders
            assert placeholders == {"panel": "Hall", "count": "1", "entities": "light.gone"}
            panel.entry.options = {"approved": {"light.lamp": approved["light.lamp"]}}
            await async_check_panel(hass, panel)
            assert issues(hass) == {}
            # A panel that never connected has no inventory to compare against yet.
            uncommissioned = fake_panel("q", inventory={}, approved=approved)
            hass.data[DOMAIN]["q"] = uncommissioned
            report = {"status": "s7_channels_missing", "candidates": []}
            await async_check_panel(hass, uncommissioned)
            assert issues(hass) == {}
    finally:
        await hass.async_stop(force=True)


@pytest.mark.asyncio
async def test_installation_issue_only_while_a_job_needs_attention(tmp_path):
    hass = await issue_hass(tmp_path)
    try:
        hass.data[DOMAIN] = {"p": fake_panel()}
        hass.data[KEY] = SimpleNamespace(records={"p": {"status": "recovery_failed", "running": False}})
        check_installations(hass)
        assert issues(hass) == {"installation_p": "installation_attention"}
        assert ir.async_get(hass).async_get_issue(DOMAIN, "installation_p").severity == ir.IssueSeverity.ERROR
        hass.data[KEY].records["p"] = {"status": "interrupted", "running": True}
        check_installations(hass)
        assert issues(hass) == {}
        hass.data[KEY].records["p"] = {"status": "activated", "running": False}
        check_installations(hass)
        assert issues(hass) == {}
    finally:
        await hass.async_stop(force=True)


def test_every_issue_key_has_translated_text():
    import json, re
    root = Path(__file__).resolve().parents[1] / "custom_components/dahoam"
    strings = json.loads((root / "strings.json").read_text())["issues"]
    used = set(re.findall(r'"(ets_project_missing|knx_not_loaded|s7_not_found|s7_device_ambiguous|approvals_invalid|installation_attention)"',
                          (root / "health.py").read_text()))
    assert used == set(strings) and all({"title", "description"} <= set(v) for v in strings.values())

@pytest.mark.asyncio
@pytest.mark.parametrize("status", ["ready", "ets_project_missing"])
async def test_late_knx_load_rechecks_repair(tmp_path, status):
    hass = await issue_hass(tmp_path)
    panel = fake_panel()
    hass.data[DOMAIN] = {"p": panel}

    async def update(domain, state):
        entry = SimpleNamespace(domain=domain, state=state)
        async_dispatcher_send(hass, SIGNAL_CONFIG_ENTRY_CHANGED, ConfigEntryChange.UPDATED, entry)
        await hass.async_block_till_done()

    try:
        with patch("custom_components.dahoam.health.mapping_review", new_callable=AsyncMock) as review:
            loaded = asyncio.Event()

            async def resolved(*args):
                loaded.set()
                return {"status": status, "candidates": []}

            review.return_value = {"status": "knx_not_loaded"}
            await async_check_panel(hass, panel)
            assert issues(hass) == {"knx_not_loaded": "knx_not_loaded"}
            stop = setup_panel_health(hass, panel)
            await update("mqtt", ConfigEntryState.LOADED)
            await update("knx", ConfigEntryState.SETUP_RETRY)
            assert review.await_count == 1
            review.side_effect = resolved
            await update("knx", ConfigEntryState.LOADED)
            await asyncio.wait_for(loaded.wait(), timeout=8)
            await hass.async_block_till_done()
            assert review.await_count == 2
            assert issues(hass) == ({} if status == "ready" else {status: status})
            stop()
            await update("knx", ConfigEntryState.LOADED)
            assert review.await_count == 2
    finally:
        await hass.async_stop(force=True)
