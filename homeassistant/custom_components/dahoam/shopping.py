"""The panel's shopping list: one Home Assistant ``todo.*`` list per panel profile.

``options["shopping_list"]`` names the list. The panel reads, adds and checks off
items through these commands, which call HA's own todo services with the panel
account's context, so HA's permission checks apply. After subscribing, a current
panel app sends ``dahoam/shopping/watch``; HA then pushes the full list as a
``shopping`` event on that subscription whenever it changes, also for edits made
elsewhere (HA app, voice, automations). Older apps never send ``watch`` and so
never receive the event kind they would reject.
"""
import logging
import re

import probatio as vol
from homeassistant.components import websocket_api
from homeassistant.core import callback
from homeassistant.helpers.event import async_track_state_change_event

from .const import DOMAIN

_LOGGER = logging.getLogger(__name__)
ENTITY = re.compile(r"todo\.[a-z0-9_]+")
CREATE, DELETE, UPDATE = 1, 2, 4  # TodoListEntityFeature
REQUIRED = CREATE | UPDATE
MAX_ITEMS = 300


def list_entity(entry):
    value = entry.options.get("shopping_list") or ""
    return value if ENTITY.fullmatch(value) else ""


def features(hass, entity_id):
    state = hass.states.get(entity_id) if entity_id else None
    try:
        return None if state is None else int(state.attributes.get("supported_features") or 0)
    except (TypeError, ValueError):
        return 0


def name_of(hass, entity_id):
    state = hass.states.get(entity_id)
    if state is not None and state.attributes.get("friendly_name"):
        return str(state.attributes["friendly_name"])[:60]
    return entity_id.split(".", 1)[1].replace("_", " ").capitalize()


def panel_info(hass, entry, user=None):
    """What the panel needs to show the list; None hides its sidebar entry."""
    entity_id = list_entity(entry)
    flags = features(hass, entity_id)
    if flags is None or user is not None and not user.permissions.check_entity(entity_id, "read"):
        return None
    control = user is None or user.permissions.check_entity(entity_id, "control")
    return {"name": name_of(hass, entity_id), "can_add": control and bool(flags & CREATE),
            "can_check": control and bool(flags & UPDATE), "can_clear": control and bool(flags & DELETE)}


def describe(hass, entry):
    """Admin page view of the configured list."""
    entity_id = list_entity(entry)
    if not entity_id:
        return None
    flags = features(hass, entity_id)
    state = hass.states.get(entity_id)
    return {"entity_id": entity_id, "name": name_of(hass, entity_id), "available": flags is not None,
            "can_add": bool((flags or 0) & CREATE), "can_check": bool((flags or 0) & UPDATE),
            "can_clear": bool((flags or 0) & DELETE),
            "open": int(state.state) if state is not None and state.state.isdigit() else None}


def check_list(hass, entity_id):
    """ValueError with an admin-facing reason unless the panel can use this list."""
    if not ENTITY.fullmatch(entity_id or ""):
        raise ValueError("Choose a to-do list.")
    flags = features(hass, entity_id)
    if flags is None:
        raise ValueError("This list is not available in Home Assistant.")
    if flags & REQUIRED != REQUIRED:
        raise ValueError("This list can’t be edited from the panel: it must allow adding items and checking them off.")


def rows(items):
    """Bounded rows for the panel: uid, text and whether it is done."""
    result = []
    for item in items or ():
        get = item.get if isinstance(item, dict) else lambda key, obj=item: getattr(obj, key, None)
        uid, summary, status = get("uid"), get("summary"), get("status")
        if not uid or not summary:
            continue
        result.append({"uid": str(uid)[:200], "summary": str(summary).strip()[:200], "done": str(status) == "completed"})
        if len(result) >= MAX_ITEMS:
            break
    return result


def _panel(hass, connection, msg):
    panel = hass.data.get(DOMAIN, {}).get(msg["profile_id"])
    if panel is None or not panel.permits(connection.user):
        connection.send_error(msg["id"], "profile_unavailable", "Panel profile is unavailable for this user")
        return None, ""
    entity_id = list_entity(panel.entry)
    if not entity_id or hass.states.get(entity_id) is None:
        connection.send_error(msg["id"], "no_list", "No shopping list is configured")
        return None, ""
    return panel, entity_id


async def _items(hass, entity_id):
    response = await hass.services.async_call("todo", "get_items", {"entity_id": entity_id},
                                              blocking=True, return_response=True)
    return rows((response or {}).get(entity_id, {}).get("items", []))


@websocket_api.websocket_command({vol.Required("type"): "dahoam/shopping/items", vol.Required("profile_id"): str})
@websocket_api.async_response
async def shopping_items(hass, connection, msg):
    panel, entity_id = _panel(hass, connection, msg)
    if panel is None:
        return
    if not connection.user.permissions.check_entity(entity_id, "read"):
        connection.send_error(msg["id"], "unauthorized", "The panel account can’t read this list")
        return
    connection.send_result(msg["id"], {"name": name_of(hass, entity_id), "items": await _items(hass, entity_id)})


async def _write(hass, connection, msg, service, data):
    panel, entity_id = _panel(hass, connection, msg)
    if panel is None:
        return
    try:
        await hass.services.async_call("todo", service, {"entity_id": entity_id, **data}, blocking=True,
                                       context=connection.context(msg))
    except Exception as error:  # Permission, missing item or a provider error: the panel shows a short note.
        _LOGGER.debug("Shopping list %s failed for %s: %s", service, panel.entry.title, error)
        connection.send_error(msg["id"], "rejected", "The list rejected the change")
        return
    connection.send_result(msg["id"], {"items": await _items(hass, entity_id)})


@websocket_api.websocket_command({vol.Required("type"): "dahoam/shopping/add", vol.Required("profile_id"): str,
                                  vol.Required("summary"): vol.All(str, vol.Length(min=1, max=200))})
@websocket_api.async_response
async def shopping_add(hass, connection, msg):
    summary = msg["summary"].strip()
    if not summary:
        connection.send_error(msg["id"], "invalid_item", "Empty item")
        return
    await _write(hass, connection, msg, "add_item", {"item": summary})


@websocket_api.websocket_command({vol.Required("type"): "dahoam/shopping/check", vol.Required("profile_id"): str,
                                  vol.Required("uid"): vol.All(str, vol.Length(min=1, max=200)),
                                  vol.Required("done"): bool})
@websocket_api.async_response
async def shopping_check(hass, connection, msg):
    await _write(hass, connection, msg, "update_item",
                 {"item": msg["uid"], "status": "completed" if msg["done"] else "needs_action"})


@websocket_api.websocket_command({vol.Required("type"): "dahoam/shopping/clear", vol.Required("profile_id"): str})
@websocket_api.async_response
async def shopping_clear(hass, connection, msg):
    await _write(hass, connection, msg, "remove_completed_items", {})


@websocket_api.websocket_command({vol.Required("type"): "dahoam/shopping/watch", vol.Required("profile_id"): str,
                                  vol.Required("subscription"): int})
@callback
def shopping_watch(hass, connection, msg):
    """Push the list on the profile subscription whenever it changes, until that subscription ends."""
    panel, entity_id = _panel(hass, connection, msg)
    if panel is None:
        return
    subscription = msg["subscription"]
    cancel = connection.subscriptions.get(subscription)
    if cancel is None:
        connection.send_error(msg["id"], "invalid_subscription", "An active profile subscription is required")
        return
    if not connection.user.permissions.check_entity(entity_id, "read"):
        connection.send_error(msg["id"], "unauthorized", "The panel account can’t read this list")
        return

    @callback
    def push(items):
        if subscription in connection.subscriptions:
            connection.send_event(subscription, {"kind": "shopping", "items": rows(items)})

    entity = None
    try:
        from homeassistant.components.todo.const import DATA_COMPONENT
        entity = hass.data[DATA_COMPONENT].get_entity(entity_id)
    except (ImportError, KeyError):
        entity = None
    async def refresh(_event):
        push(await _items(hass, entity_id))

    if entity is not None:
        stop = entity.async_subscribe_updates(push)
    else:  # Fallback: the open-item count changes with most edits.
        stop = async_track_state_change_event(hass, [entity_id], lambda event: hass.async_create_task(refresh(event)))

    @callback
    def stop_all():
        stop()
        cancel()

    # Preserve the original stream's identity when wrapping its cancellation handler.
    stop_all.sip_panel = getattr(cancel, "sip_panel", None)
    connection.subscriptions[subscription] = stop_all
    connection.send_result(msg["id"])
    if entity is not None:
        push(entity.todo_items)  # Current list right away; later changes follow as they happen.
    else:
        hass.async_create_task(refresh(None))


@callback
def register_shopping(hass):
    for handler in (shopping_items, shopping_add, shopping_check, shopping_clear, shopping_watch):
        websocket_api.async_register_command(hass, handler)
