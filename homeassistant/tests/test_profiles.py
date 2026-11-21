"""Independent profile copies, one-time initialization and failure recovery."""
import copy
from types import SimpleNamespace
from unittest.mock import AsyncMock

import pytest
from homeassistant.core import HomeAssistant
from homeassistant.exceptions import ConfigEntryNotReady

from custom_components.dahoam import Panel
from custom_components.dahoam.bell import copy_asset
from custom_components.dahoam.config_flow import DahoamConfigFlow
from custom_components.dahoam.profiles import initialize_copy


def flow_for(source):
    flow = DahoamConfigFlow()
    flow.context = {}
    user = SimpleNamespace(id="new-user", name="Dedicated panel user", is_active=True, system_generated=False, is_admin=False)
    flow.hass = SimpleNamespace(data={"dahoam": {"source": source}},
                                auth=SimpleNamespace(async_get_users=AsyncMock(return_value=[user])))
    return flow


@pytest.mark.asyncio
async def test_copy_duplicates_settings_and_starts_with_independent_access():
    options = {"user_id": "permitted-user", "sync_targets": {"area_id": ["kitchen"]},
               "approved": {"light.test": {"uid": "1.1", "fingerprint": "proof"}},
               "cards": [{"id": "card", "name": "Room"}], "scene_parameters": {"proof": [1]}}
    source = SimpleNamespace(entry=SimpleNamespace(title="Panel", options=options, data={"user_id": "owner"}),
                             inventory={"1.1": {"title": "Test"}}, bell=SimpleNamespace(desired={"enabled": False}))
    flow = flow_for(source)
    form = await flow.async_step_user()
    assert "copy_from" in {key.schema for key in form["data_schema"].schema}
    result = await flow.async_step_user({"name": "AVD", "copy_from": "source"})
    assert result["options"] == {key: value for key, value in options.items() if key != "user_id"}
    assert result["data"]["user_id"] == ""
    result["options"]["cards"][0]["name"] = "AVD edit"
    result["data"]["initial_copy"]["inventory"]["1.1"]["title"] = "AVD object"
    result["data"]["initial_copy"]["bell"]["enabled"] = True
    assert source.entry.options["cards"][0]["name"] == "Room"
    assert source.inventory["1.1"]["title"] == "Test" and source.bell.desired == {"enabled": False}
    step = await flow.async_step_user({"name": "AVD", "copy_from": "source", "allow_non_admin": True})
    assert step["step_id"] == "non_admin"
    override = await flow.async_step_non_admin({"user_id": "new-user"})
    assert override["data"]["user_id"] == "new-user" and "user_id" not in override["options"]
    missing = await flow.async_step_user({"name": "AVD", "copy_from": "gone"})
    assert missing["errors"] == {"copy_from": "profile_unavailable"}


@pytest.mark.asyncio
@pytest.mark.parametrize("missing_asset", [False, True])
async def test_copy_durable_independent_bell_asset_and_no_reinitialization(tmp_path, missing_asset):
    hass = HomeAssistant(str(tmp_path))
    try:
        entry = SimpleNamespace(entry_id="source", data={"user_id": "owner"}, options={})
        source = Panel(hass, entry)
        clip = tmp_path / "bell.mp3"
        clip.write_bytes(b"synthetic audio")
        asset = copy_asset(clip, source.bell.directory, clip.name)
        desired = {"enabled": True, "asset": asset, "volume": .5}
        source.bell.desired = copy.deepcopy(desired)
        source.bell.acknowledged = "source-ack"
        inventory = {"1.1": {"title": "Bell"}}
        target_entry = SimpleNamespace(entry_id="avd", options={}, data={"user_id": "owner", "initial_copy": {
            "source": "source", "bell": copy.deepcopy(desired), "inventory": copy.deepcopy(inventory)}})
        target = Panel(hass, target_entry)
        hass.data["dahoam"] = {"source": source}
        updates = []
        def update(entry, **changes):
            updates.append(changes)
            for key, value in changes.items(): setattr(entry, key, value)
        hass.config_entries = SimpleNamespace(async_update_entry=update)
        if missing_asset:
            (source.bell.directory / asset["sha256"]).unlink()
            with pytest.raises(ConfigEntryNotReady): await initialize_copy(hass, target)
            assert "initial_copy" in target_entry.data and not updates and target.bell.desired is None
            copy_asset(clip, source.bell.directory, clip.name)
        await initialize_copy(hass, target)
        assert target.bell.desired == desired and target.bell.acknowledged == ""
        assert target.inventory == inventory and "initial_copy" not in target_entry.data
        assert source.bell.desired == desired and source.bell.acknowledged == "source-ack"
        assert (target.bell.directory / asset["sha256"]).read_bytes() == b"synthetic audio"
        target.bell.desired["volume"] = .1
        assert source.bell.desired["volume"] == .5
        await initialize_copy(hass, target)
        assert target.bell.desired["volume"] == .1 and len(updates) == 1
        reloaded = Panel(hass, target_entry)
        await reloaded.load()
        assert reloaded.bell.desired == desired and reloaded.inventory == inventory
    finally:
        # Real storage is exercised; the minimal config-entry double has no shutdown API.
        hass.config_entries = None
        await hass.async_stop()
