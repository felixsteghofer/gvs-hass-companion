"""Authenticated, bounded profile protocol. No actuator or ADB commands."""

import re

import probatio as vol

from homeassistant.components import websocket_api
from homeassistant.core import callback
from homeassistant.helpers.dispatcher import async_dispatcher_connect
from homeassistant.helpers.event import async_track_state_change_event
from homeassistant.helpers import entity_registry as er
from homeassistant.util import dt as dt_util

from .const import DOMAIN, MAX_OBJECTS, SIGNAL
from .deployment import KEY as DEPLOYMENT_KEY
from .knx import mapping_review
from .model import approved_mappings, selected_entities


def register(hass):
    for handler in (profiles, subscribe, review):
        websocket_api.async_register_command(hass, handler)


def panel_for(hass, connection, msg):
    panel = hass.data.get(DOMAIN, {}).get(msg["profile_id"])
    if panel is None or not panel.permits(connection.user):
        connection.send_error(msg["id"], "profile_unavailable", "Panel profile is unavailable for this user")
        return None
    return panel


def inventory(value):
    if not isinstance(value, dict) or len(value) > MAX_OBJECTS:
        raise ValueError("Invalid panel inventory")
    clean = {}
    for uid, obj in value.items():
        if not re.fullmatch(r"[1-3]\.\d{1,3}", uid) or not isinstance(obj, dict):
            raise ValueError("Invalid object identity")
        clean[uid] = {k: str(obj[k])[:160] for k in ("title", "ofun", "ocfg", "ospmin", "ospmax", "route_adapter", "route_roles") if k in obj}
    return clean


@websocket_api.websocket_command({vol.Required("type"): "dahoam/profiles"})
@callback
def profiles(hass, connection, msg):
    connection.send_result(msg["id"], [{"profile_id": p.entry.entry_id, "name": p.entry.title}
                           for p in hass.data.get(DOMAIN, {}).values() if p.permits(connection.user)])


@websocket_api.websocket_command({vol.Required("type"): "dahoam/subscribe", vol.Required("profile_id"): str,
                                  vol.Optional("inventory", default={}): dict})
@websocket_api.async_response
async def subscribe(hass, connection, msg):
    panel = panel_for(hass, connection, msg)
    if panel is None:
        return
    try:
        objects = inventory(msg["inventory"])
    except ValueError:
        connection.send_error(msg["id"], "invalid_inventory", "Invalid panel inventory")
        return
    unsubscribers = []
    cancelled = False
    session = object()

    @callback
    def cancel():
        nonlocal cancelled
        cancelled = True
        bell = getattr(panel, "bell", None)
        if bell is not None and bell.connection is connection:
            bell.disconnect()
        for unsubscribe in unsubscribers:
            unsubscribe()
        panel.session_ended(session)

    # Register cancellation before any I/O; a socket can close while storage or
    # the ETS project is loading, before state listeners have been registered.
    connection.subscriptions[msg["id"]] = cancel
    # Only administrators may replace the address-matching evidence.
    if objects and connection.user.is_admin:
        await panel.inventory_update(objects)
    snapshot = panel.snapshot(connection.user)
    report = await mapping_review(hass, panel.entry.options, panel.inventory, {e["entity_id"] for e in snapshot["entities"]})
    if cancelled:
        return
    if hass.data.get(DOMAIN, {}).get(panel.entry.entry_id) is not panel or not panel.permits(connection.user):
        connection.subscriptions.pop(msg["id"], cancel)()
        connection.send_error(msg["id"], "profile_unavailable", "Panel profile changed while loading")
        return
    if objects and not connection.user.is_admin:
        panel.stage_inventory(connection.user, objects)
    # No await between the final snapshot and listener registration: changes
    # during KNX project I/O must appear in the initial state snapshot.
    revision = snapshot["revision"]
    snapshot = panel.snapshot(connection.user)
    approved = panel.entry.options.get("approved", {})
    selected_ids = {e["entity_id"] for e in snapshot["entities"]}
    snapshot["mappings"] = [c for c in approved_mappings(report, approved) if c["entity_id"] in selected_ids] if revision == snapshot["revision"] else []
    # Share only the update label for this profile, never deployment details.
    manager = hass.data.get(DEPLOYMENT_KEY)
    if manager and manager.bundled_app():
        versions = manager.versions(panel.entry.entry_id)
        if versions["installed_app_version"] and not versions["app_current"]:
            snapshot["app_update"] = versions["bundled_app_version"]
    snapshot["mapping_status"] = report["status"]
    snapshot["knx_channels"] = [{"uid": obj["uid"], "name": obj.get("ets_name", ""),
        "receive_addresses": obj.get("receive_addresses", []), "fingerprint": obj["fingerprint"]}
        for obj in report.get("knx_objects", []) if obj.get("ets_channel") and obj.get("fingerprint")]
    panel.last_seen = dt_util.utcnow().isoformat()
    entity_ids = {e["entity_id"] for e in snapshot["entities"]}
    stale = False

    @callback
    def invalidate(*args):
        nonlocal stale
        if stale:
            return
        stale = True
        connection.send_event(msg["id"], {"kind": "invalidate"})

    @callback
    def profile_changed(entry_id):
        if entry_id == panel.entry.entry_id:
            invalidate()

    @callback
    def state_changed(event):
        if stale:
            return
        eid = event.data["entity_id"]
        if not panel.permits(connection.user) or not connection.user.permissions.check_entity(eid, "read"):
            invalidate()
            return
        state = event.data.get("new_state")
        connection.send_event(msg["id"], {"kind": "state", "entity_id": eid, "state": state.as_dict() if state else None})

    @callback
    def state_membership_changed(event):
        # Registry-backed additions already invalidate through registry events.
        # State-only entities need the same treatment, without rebuilding a full
        # registry snapshot for every unrelated state update.
        if stale:
            return
        eid = event.data["entity_id"]
        old, new = event.data.get("old_state"), event.data.get("new_state")
        if old is not None and new is not None and old.attributes.get("device_class") != new.attributes.get("device_class"):
            invalidate()
            return
        if old is not None and new is not None or (new is None and eid not in entity_ids) or (old is None and new is not None and eid in entity_ids):
            return
        if er.async_get(hass).async_get(eid) is not None:
            return
        if new is None and eid in entity_ids:
            invalidate()
        elif old is None and new is not None and eid not in entity_ids:
            matched, _ = selected_entities(panel.entry.options, {eid: {"entity_id": eid, "device_class": new.attributes.get("device_class")}}, {}, {})
            if matched and connection.user.permissions.check_entity(eid, "read"):
                invalidate()

    unsubscribers.append(async_dispatcher_connect(hass, SIGNAL, profile_changed))
    if entity_ids:
        unsubscribers.append(async_track_state_change_event(hass, entity_ids, state_changed))
    unsubscribers.append(hass.bus.async_listen("state_changed", state_membership_changed))
    for event_type in ("entity_registry_updated", "device_registry_updated", "area_registry_updated", "floor_registry_updated", "label_registry_updated"):
        unsubscribers.append(hass.bus.async_listen(event_type, invalidate))

    # Sensitive live edits must be sent only to a subscription for this exact profile.
    cancel.sip_panel = panel
    connection.send_result(msg["id"])
    connection.send_event(msg["id"], {"kind": "snapshot", "snapshot": snapshot})
    panel.session_started(session)


@websocket_api.require_admin
@websocket_api.websocket_command({vol.Required("type"): "dahoam/review", vol.Required("profile_id"): str})
@websocket_api.async_response
async def review(hass, connection, msg):
    panel = panel_for(hass, connection, msg)
    if panel:
        snapshot = panel.snapshot(connection.user)
        connection.send_result(msg["id"], await mapping_review(hass, panel.entry.options, panel.inventory, {e["entity_id"] for e in snapshot["entities"]}))
