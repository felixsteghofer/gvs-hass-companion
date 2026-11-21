from types import SimpleNamespace
from unittest.mock import AsyncMock

import pytest

from custom_components.dahoam.config_flow import DahoamConfigFlow

USERS = [SimpleNamespace(id="owner", name="Panel Hall", is_admin=False, is_active=True, system_generated=False),
         SimpleNamespace(id="admin", name="Felix", is_admin=True, is_active=True, system_generated=False),
         SimpleNamespace(id="sys", name="Supervisor", is_admin=True, is_active=True, system_generated=True)]


@pytest.mark.asyncio
async def test_configuration_defaults_to_administrators_and_empty_targets():
    flow = DahoamConfigFlow()
    flow.context = {"user_id": "owner"}
    flow.hass = SimpleNamespace(data={}, auth=SimpleNamespace(async_get_users=AsyncMock(return_value=USERS)))
    form = await flow.async_step_user()
    fields = {key.schema: key for key in form["data_schema"].schema}
    assert "user_id" not in fields and fields["allow_non_admin"].default() is False
    result = await flow.async_step_user({"name": "Hall panel"})
    assert result["data"] == {"user_id": ""}
    assert result["options"] == {"sync_targets": {}}
    flow.hass.auth.async_get_users.assert_not_awaited()


@pytest.mark.asyncio
async def test_opt_in_shows_only_regular_users_and_keeps_the_initial_fields():
    flow = DahoamConfigFlow()
    flow.context = {}
    flow.hass = SimpleNamespace(data={}, auth=SimpleNamespace(async_get_users=AsyncMock(return_value=USERS)))
    form = await flow.async_step_user({"name": "Hall", "host": "panel.example.invalid", "allow_non_admin": True})
    assert form["step_id"] == "non_admin"
    field = next(iter(form["data_schema"].schema.values()))
    assert field.serialize()["selector"]["select"]["options"] == [
        {"value": "", "label": "Administrators only"},
        {"value": "owner", "label": "Panel Hall"},
    ]
    for user_id in ("admin", "sys", "gone"):
        result = await flow.async_step_non_admin({"user_id": user_id})
        assert result["errors"] == {"user_id": "invalid_panel_user"}
    result = await flow.async_step_non_admin({"user_id": "owner"})
    assert result["data"] == {"host": "panel.example.invalid", "port": 5555, "user_id": "owner"}


@pytest.mark.asyncio
async def test_add_flow_shows_next_steps_and_copies_cards_with_ids():
    flow = DahoamConfigFlow()
    flow.context = {}
    result = await flow.async_step_user({"name": "Hall"})
    assert result["description_placeholders"] == {"panel": "Hall"}
    card = {"id": "living", "type": "room_lighting", "name": "Living"}
    source_entry = SimpleNamespace(options={"sync_targets": {}, "cards": [card]}, data={"user_id": "owner"}, subentries={})
    source = SimpleNamespace(entry=source_entry, inventory={}, bell=SimpleNamespace(desired=None))
    flow.hass = SimpleNamespace(data={"dahoam": {"src": source}})
    result = await flow.async_step_user({"name": "AVD", "copy_from": "src"})
    assert result["options"]["cards"] == [card] and result["options"]["cards"][0] is not card
    assert not result.get("subentries")
