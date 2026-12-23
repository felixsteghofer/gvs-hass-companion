"""Panel shopping list: list choice, permissions, writes and live updates (synthetic data only)."""
from types import SimpleNamespace
from unittest.mock import AsyncMock, Mock, patch

import pytest

from custom_components.dahoam import panel_page, shopping
from custom_components.dahoam.panel_page import PageError
from tests.test_runtime import Connection

ALLOW = SimpleNamespace(check_entity=lambda eid, policy: True)
READ_ONLY = SimpleNamespace(check_entity=lambda eid, policy: policy == "read")


def hass_with(lists, items=None):
    def get(eid):
        if eid not in lists:
            return None
        return SimpleNamespace(state="2", attributes={"friendly_name": eid.split(".")[1].title(), "supported_features": lists[eid]})
    response = {eid: {"items": items or []} for eid in lists}
    hass = SimpleNamespace(states=SimpleNamespace(get=get), data={},
                           services=SimpleNamespace(async_call=AsyncMock(side_effect=lambda *a, **k: response if k.get("return_response") else None)))
    hass.config_entries = SimpleNamespace(async_update_entry=Mock(side_effect=lambda e, options: setattr(e, "options", options)))
    return hass


ITEMS = [{"uid": "1", "summary": "Milch", "status": "needs_action"}, {"uid": "2", "summary": " Brot ", "status": "completed"},
         {"uid": "", "summary": "no uid"}, {"uid": "3", "summary": ""}]


def test_rows_and_panel_info_respect_features_and_permissions():
    assert shopping.rows(ITEMS) == [{"uid": "1", "summary": "Milch", "done": False}, {"uid": "2", "summary": "Brot", "done": True}]
    assert len(shopping.rows([{"uid": str(i), "summary": "x", "status": "needs_action"} for i in range(400)])) == shopping.MAX_ITEMS
    hass = hass_with({"todo.einkauf": 7, "todo.readonly": 0})
    entry = SimpleNamespace(options={"shopping_list": "todo.einkauf"})
    assert shopping.panel_info(hass, entry) == {"name": "Einkauf", "can_add": True, "can_check": True, "can_clear": True}
    assert shopping.panel_info(hass, entry, SimpleNamespace(permissions=READ_ONLY))["can_add"] is False
    assert shopping.panel_info(hass, entry, SimpleNamespace(permissions=SimpleNamespace(check_entity=lambda e, p: False))) is None
    assert shopping.panel_info(hass, SimpleNamespace(options={"shopping_list": "todo.gone"})) is None
    assert shopping.panel_info(hass, SimpleNamespace(options={"shopping_list": "light.x"})) is None
    assert shopping.panel_info(hass, SimpleNamespace(options={})) is None


@pytest.mark.asyncio
async def test_page_accepts_only_editable_lists_and_can_clear():
    hass = hass_with({"todo.einkauf": 5, "todo.readonly": 0})
    panel = SimpleNamespace(entry=SimpleNamespace(entry_id="p", options={"approved": {"x": 1}}))
    with patch.object(panel_page, "overview", AsyncMock(return_value={})):
        for bad, reason in (("todo.readonly", "adding items and checking them off"), ("todo.gone", "not available"),
                            ("light.kitchen", "Choose a to-do list")):
            with pytest.raises(PageError, match=reason):
                await panel_page.page_shopping.handler(hass, panel, {"entity_id": bad})
        await panel_page.page_shopping.handler(hass, panel, {"entity_id": "todo.einkauf"})
        assert panel.entry.options == {"approved": {"x": 1}, "shopping_list": "todo.einkauf"}
        await panel_page.page_shopping.handler(hass, panel, {"entity_id": ""})
        assert panel.entry.options == {"approved": {"x": 1}}


def setup(features=5, permissions=ALLOW):
    hass = hass_with({"todo.einkauf": features}, ITEMS)
    user = SimpleNamespace(id="u", permissions=permissions)
    entry = SimpleNamespace(title="Hall", options={"shopping_list": "todo.einkauf"})
    hass.data["dahoam"] = {"p": SimpleNamespace(permits=lambda u: u is user, entry=entry)}
    connection = Connection(user)
    connection.context = lambda msg: "ctx"
    return hass, connection, entry


@pytest.mark.asyncio
async def test_items_and_writes_use_ha_services_as_the_panel_user():
    hass, connection, entry = setup()
    await shopping.shopping_items.__wrapped__(hass, connection, {"id": 1, "profile_id": "p"})
    assert connection.results[-1] == (1, {"name": "Einkauf", "items": shopping.rows(ITEMS)})
    await shopping.shopping_add.__wrapped__(hass, connection, {"id": 2, "profile_id": "p", "summary": " Eier "})
    call = hass.services.async_call.await_args_list[-2]
    assert call.args == ("todo", "add_item", {"entity_id": "todo.einkauf", "item": "Eier"}) and call.kwargs["context"] == "ctx"
    await shopping.shopping_check.__wrapped__(hass, connection, {"id": 3, "profile_id": "p", "uid": "1", "done": True})
    assert hass.services.async_call.await_args_list[-2].args[2] == {"entity_id": "todo.einkauf", "item": "1", "status": "completed"}
    await shopping.shopping_clear.__wrapped__(hass, connection, {"id": 4, "profile_id": "p"})
    assert hass.services.async_call.await_args_list[-2].args[1] == "remove_completed_items"
    assert [r[0] for r in connection.results] == [1, 2, 3, 4] and "items" in connection.results[-1][1]
    await shopping.shopping_add.__wrapped__(hass, connection, {"id": 5, "profile_id": "p", "summary": "   "})
    hass.services.async_call.side_effect = RuntimeError("Unauthorized")
    await shopping.shopping_check.__wrapped__(hass, connection, {"id": 6, "profile_id": "p", "uid": "1", "done": False})
    assert [e[1] for e in connection.errors] == ["invalid_item", "rejected"]
    entry.options = {}
    await shopping.shopping_items.__wrapped__(hass, connection, {"id": 7, "profile_id": "p"})
    await shopping.shopping_items.__wrapped__(hass, Connection(object()), {"id": 8, "profile_id": "p"})
    assert connection.errors[-1][1] == "no_list"


@pytest.mark.asyncio
async def test_unreadable_list_is_refused():
    hass, connection, _ = setup(permissions=SimpleNamespace(check_entity=lambda e, p: False))
    await shopping.shopping_items.__wrapped__(hass, connection, {"id": 1, "profile_id": "p"})
    shopping.shopping_watch(hass, connection, {"id": 2, "profile_id": "p", "subscription": 9})
    connection.subscriptions[9] = Mock()
    shopping.shopping_watch(hass, connection, {"id": 3, "profile_id": "p", "subscription": 9})
    assert [e[1] for e in connection.errors] == ["unauthorized", "invalid_subscription", "unauthorized"]


def test_watch_pushes_full_list_and_stops_with_the_subscription():
    hass, connection, _ = setup()
    listeners = []
    entity = SimpleNamespace(async_subscribe_updates=lambda fn: listeners.append(fn) or (lambda: listeners.remove(fn)),
                             todo_items=[SimpleNamespace(uid="1", summary="Milch", status="needs_action")])
    from homeassistant.components.todo.const import DATA_COMPONENT
    hass.data[DATA_COMPONENT] = SimpleNamespace(get_entity=lambda eid: entity if eid == "todo.einkauf" else None)
    original = Mock(sip_panel=object())
    connection.subscriptions[9] = original
    shopping.shopping_watch(hass, connection, {"id": 2, "profile_id": "p", "subscription": 9})
    assert connection.subscriptions[9].sip_panel is original.sip_panel
    assert connection.results == [(2,)] and len(listeners) == 1
    assert connection.events == [(9, {"kind": "shopping", "items": [{"uid": "1", "summary": "Milch", "done": False}]})]
    listeners[0]([SimpleNamespace(uid="1", summary="Milch", status="completed")])
    assert connection.events[-1] == (9, {"kind": "shopping", "items": [{"uid": "1", "summary": "Milch", "done": True}]})
    # Ending the profile subscription stops the list listener and the original stream.
    connection.subscriptions.pop(9)()
    assert listeners == [] and original.call_count == 1
