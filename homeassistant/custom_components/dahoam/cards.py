"""HA-owned typed panel cards and bounded server-side lighting actions."""
import asyncio
import copy
import math
import logging
import re

import probatio as vol
from homeassistant.components import websocket_api
from homeassistant.core import callback

from .const import DOMAIN
from .model import digest

_LOGGER = logging.getLogger(__name__)


def validate_cards(value):
    if not isinstance(value, list) or len(value) > 32:
        raise ValueError("Invalid cards")
    ids = set()
    for card in value:
        if not isinstance(card, dict) or set(card) - {"id", "type", "name", "room", "favorite", "scene_on", "scene_off", "areas", "exclude_entities", "relative_dimming"}:
            raise ValueError("Invalid card fields")
        if card.get("type") != "room_lighting" or not re.fullmatch(r"[a-z0-9_]{1,64}", card.get("id", "")) or card["id"] in ids:
            raise ValueError("Invalid card identity or type")
        ids.add(card["id"])
        if not isinstance(card.get("name"), str) or not 1 <= len(card["name"]) <= 100:
            raise ValueError("Invalid card name")
        if not isinstance(card.get("room"), str) or type(card.get("favorite", False)) is not bool:
            raise ValueError("Invalid placement")
        for field in ("scene_on", "scene_off"):
            if not re.fullmatch(r"scene\.[a-z0-9_]+", card.get(field, "")):
                raise ValueError("Choose both scenes")
        for field in ("areas", "exclude_entities"):
            entries = card.get(field, [])
            if not isinstance(entries, list) or len(entries) > 128 or any(not isinstance(e, str) or not e for e in entries):
                raise ValueError("Invalid light selection")
        routes = card.get("relative_dimming", {})
        if not isinstance(routes, dict) or len(routes) > 128 or any(not re.fullmatch(r"light\.[a-z0-9_]+", e) or not isinstance(o, (str, list)) or (isinstance(o, str) and len(o) > 255) or (isinstance(o, list) and (not 1 <= len(o) <= 16 or any(not isinstance(i, str) or len(i) > 255 for i in o))) for e, o in routes.items()):
            raise ValueError("Invalid relative dimming routes")
    return copy.deepcopy(value)


CARD = "card"


def entry_cards(entry):
    """Cards live in options; card subentries (0.1.30 only) count until migrated."""
    cards = [dict(sub.data) for sub in getattr(entry, "subentries", {}).values() if sub.subentry_type == CARD]
    return list(entry.options.get("cards", [])) + cards


def profile_options(entry):
    """Options as the panel sees them, independent of where cards are stored, so
    moving cards between subentries and options never changes the revision."""
    options = dict(entry.options)
    cards = entry_cards(entry)
    if cards or "cards" in options:
        options["cards"] = cards
    return options


def members(card, entities, devices):
    return sorted(eid for eid, e in entities.items() if eid.startswith("light.") and not e.get("disabled_by")
                  and e.get("entity_category") != "config" and eid not in card.get("exclude_entities", [])
                  and (e.get("area_id") or devices.get(e.get("device_id"), {}).get("area_id")) in card["areas"])


def dependencies(cards, entities, devices):
    return {eid for c in cards for eid in [c["scene_on"], c["scene_off"], *members(c, entities, devices)]
            if eid in entities and not entities[eid].get("disabled_by")}


def resolved_cards(cards, entities, devices, selected, controls, areas):
    result = []
    for card in cards:
        lights = [e for e in members(card, entities, devices) if e in selected]
        # Do not expose references that the connected account may not read.
        if card["scene_on"] not in selected or card["scene_off"] not in selected:
            continue
        result.append({k: copy.deepcopy(v) for k, v in card.items() if k != "relative_dimming"} | {
            "lights": lights, "controllable": sorted(set(lights) & controls),
            "scene_on_allowed": card["scene_on"] in controls, "scene_off_allowed": card["scene_off"] in controls,
            "room": card["room"] if card["room"] in areas else "", "revision": digest(card)})
    return result


async def relative_routes(hass, card, light_ids):
    """Only explicitly selected ETS objects; no address arithmetic/name guessing."""
    from .scene_capture import async_project
    from homeassistant.components.knx.const import KNX_MODULE_KEY
    knx = hass.data.get(KNX_MODULE_KEY)
    if knx is None or not card.get("relative_dimming"):
        return {}
    project = await async_project(hass)
    objects = (project or {}).get("communication_objects", {})
    routes = {}
    for eid in light_ids:
        chosen = card.get("relative_dimming", {}).get(eid, [])
        chosen = [chosen] if isinstance(chosen, str) else chosen
        if not chosen:
            continue
        try:
            config = knx.config_store.get_entity_config(eid)["data"]["knx"]
            anchor = config.get("ga_brightness", {}).get("write")
        except Exception:
            continue
        destinations = None
        for key in chosen:
            obj = objects.get(key, {})
            if obj.get("dpts") != [{"main": 3, "sub": 7}] or not obj.get("flags", {}).get("write") or not obj.get("flags", {}).get("communication"):
                destinations = set()
                break
            anchors = [o for o in objects.values() if anchor and anchor in o.get("group_address_links", [])
                       and o.get("flags", {}).get("write") and o.get("dpts") == [{"main": 5, "sub": 1}]
                       and o.get("device_address") == obj.get("device_address") and o.get("text") == obj.get("text")]
            if not anchors:
                destinations = set()
                break
            addresses = set(obj.get("group_address_links", []))
            destinations = addresses if destinations is None else destinations & addresses
        for ga in sorted(destinations or []):
            receivers = {key for key, o in objects.items() if ga in o.get("group_address_links", []) and o.get("flags", {}).get("write")}
            if receivers == set(chosen):
                routes[eid] = ga
                break
    return routes


async def plan(hass, panel, user, card_id, action, value=None):
    cards = validate_cards(entry_cards(panel.entry))
    card = next((c for c in cards if c["id"] == card_id), None)
    if card is None:
        raise ValueError("Card no longer exists")
    snapshot = panel.snapshot(user)
    view = next((c for c in snapshot.get("cards", []) if c["id"] == card_id), None)
    if view is None:
        raise ValueError("Card is unavailable")
    allowed = set(snapshot["controls"])
    if action in ("on", "off"):
        eid = card["scene_" + action]
        state = hass.states.get(eid)
        if eid not in allowed or state is None or state.state == "unavailable":
            raise ValueError("Scene is unavailable")
        return [{"domain": "scene", "service": "turn_on", "target": {"entity_id": eid}, "data": {}}]
    lights = [eid for eid in view["lights"] if eid in allowed and (s := hass.states.get(eid)) is not None and s.state == "on"]
    if action in ("brighter", "darker"):
        routes = await relative_routes(hass, card, lights)
        lights = [eid for eid in lights if (state := hass.states.get(eid)) is not None and state.state == "on"]
        routes = {eid: ga for eid, ga in routes.items() if eid in lights}
        # Every dimmable light gets an individual relative adjustment. True KNX
        # pulses take precedence; HA steps preserve differences for other lights.
        calls = [{"domain": "knx", "service": "send", "data": {"address": ga, "payload": 9 if action == "brighter" else 1}, "stop": {"address": ga, "payload": 0}}
                 for ga in dict.fromkeys(routes.values())]
        for eid in lights:
            modes = hass.states.get(eid).attributes.get("supported_color_modes", [])
            if eid in routes or not set(modes) - {"onoff", "unknown"}:
                continue
            if eid in card.get("relative_dimming", {}):
                raise ValueError("A configured KNX relative route could not be validated")
            brightness = hass.states.get(eid).attributes.get("brightness")
            if not isinstance(brightness, (int, float)) or isinstance(brightness, bool) or not math.isfinite(brightness):
                continue
            calls.append({"domain": "light", "service": "turn_on", "target": {"entity_id": eid},
                          "data": {"brightness_step_pct": 5 if action == "brighter" else -5}})
    elif action == "temperature":
        if type(value) not in (int, float) or not math.isfinite(value) or not 1000 <= value <= 10000:
            raise ValueError("Invalid temperature")
        calls = []
        for eid in lights:
            attrs = hass.states.get(eid).attributes
            if "color_temp" in attrs.get("supported_color_modes", []) and attrs.get("min_color_temp_kelvin", 1000) <= value <= attrs.get("max_color_temp_kelvin", 10000):
                calls.append({"domain": "light", "service": "turn_on", "target": {"entity_id": eid}, "data": {"color_temp_kelvin": value}})
    else:
        raise ValueError("Unsupported card action")
    if not calls:
        raise ValueError("No currently lit compatible lights")
    return calls


async def execute(hass, calls):
    """Each pulse owns its stop; other targets cannot prolong it."""
    async def one(call):
        try:
            await hass.services.async_call(call["domain"], call["service"], copy.deepcopy(call["data"]), target=call.get("target"), blocking=True)
            if "stop" in call:
                await asyncio.sleep(.25)
        finally:
            if "stop" in call:
                await asyncio.shield(hass.services.async_call("knx", "send", copy.deepcopy(call["stop"]), blocking=True))
    results = await asyncio.gather(*(one(call) for call in calls), return_exceptions=True)
    for result in results:
        if isinstance(result, BaseException):
            raise result


def register(hass):
    websocket_api.async_register_command(hass, card_action)


@websocket_api.websocket_command({vol.Required("type"): "dahoam/cards/action", vol.Required("profile_id"): str,
    vol.Required("card_id"): str, vol.Required("revision"): str,
    vol.Required("action"): vol.In(["on", "off", "brighter", "darker", "temperature"]),
    vol.Optional("value"): vol.Any(int, float), vol.Optional("interaction_test", default=True): bool})
@websocket_api.async_response
async def card_action(hass, connection, msg):
    from .websocket import panel_for
    panel = panel_for(hass, connection, msg)
    if panel is None:
        return
    if getattr(panel, "card_action_busy", False):
        connection.send_error(msg["id"], "busy", "A card action is already running")
        return
    panel.card_action_busy = True
    try:
        stamp = digest(profile_options(panel.entry))
        card = next((c for c in entry_cards(panel.entry) if c["id"] == msg["card_id"]), None)
        if card is None or digest(card) != msg["revision"]:
            raise ValueError("Card changed; refresh before using it")
        calls = await plan(hass, panel, connection.user, msg["card_id"], msg["action"], msg.get("value"))
        if stamp != digest(profile_options(panel.entry)) or hass.data.get(DOMAIN, {}).get(panel.entry.entry_id) is not panel or not panel.permits(connection.user):
            raise ValueError("Profile changed while preparing the action")
        # Revalidate membership and user control permissions after project I/O.
        fresh = panel.snapshot(connection.user)
        permitted = set(fresh["controls"])
        if any(call.get("target", {}).get("entity_id") not in permitted for call in calls if "target" in call):
            raise ValueError("Control permission changed")
        if not msg["interaction_test"]:
            await execute(hass, calls)
        connection.send_result(msg["id"], {"interaction_test": msg["interaction_test"], "calls": calls})
    except ValueError as err:
        connection.send_error(msg["id"], "invalid_card_action", str(err))
    except Exception as err:
        _LOGGER.error("Room lighting action failed (%s): %s", msg["action"], type(err).__name__, exc_info=True)
        connection.send_error(msg["id"], "knx_send_failed" if msg["action"] in ("brighter", "darker") else "card_action_failed", "Action failed; state is unconfirmed")
    finally:
        panel.card_action_busy = False
