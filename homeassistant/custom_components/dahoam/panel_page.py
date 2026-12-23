"""Admin page per panel: overview, setup checklist and the panel's settings in one place.

The page is a Home Assistant custom panel at /dahoam/<entry_id>, reached from the
panel's device page or Configure. It is not shown in the sidebar. Writes
validate their inputs before changing configuration.
"""
import uuid
from pathlib import Path

import probatio as vol
from homeassistant.components import panel_custom, websocket_api
from homeassistant.components.http import StaticPathConfig
from homeassistant.exceptions import HomeAssistantError

from .calendars import MAX_SOURCES, birthday_name, entry_birthdays, check_feed, describe, entry_calendars, validate_calendars, writable
from .cards import entry_cards, profile_options, validate_cards
from .shopping import check_list, describe as describe_shopping
from .const import DOMAIN
from .deployment import KEY as DEPLOYMENT
from .knx import async_s7_detection
from .mapping_workspace import VERSION, WorkspaceError, prepare, view
from .panel_settings import HOLIDAYS, HOLIDAY_KEYS
from .review_ui import STATUS_HELP
from .sip import exchange
from .selection import normalize_target

URL_PATH = "dahoam"


class PageError(ValueError):
    """User-facing validation message; nothing was written."""


def panel_of(hass, profile_id):
    panel = hass.data.get(DOMAIN, {}).get(profile_id)
    if panel is None:
        raise PageError("This panel profile is not loaded.")
    return panel


def write(hass, panel, options):
    hass.config_entries.async_update_entry(panel.entry, options=options)


def save_card(panel, value, card_id=""):
    """Validated options with ``value`` saved as a room lighting card (new if no id)."""
    options = profile_options(panel.entry)
    cards = list(options.get("cards", []))
    value = {k: v for k, v in value.items() if k not in ("id", "type", "advanced")} | dict(value.get("advanced") or {})
    value.update(id=card_id or uuid.uuid4().hex, type="room_lighting")
    others = [c for c in cards if c["id"] != value["id"]]
    position = next((i for i, c in enumerate(cards) if c["id"] == value["id"]), len(others))
    try:
        options["cards"] = validate_cards(others[:position] + [value] + others[position:])
        entities, _, areas = panel.registry()
        if any(a not in areas for a in value["areas"] + [value["room"]]) or any(
                e not in entities for e in [value["scene_on"], value["scene_off"]]):
            raise ValueError("Missing references")
    except (ValueError, KeyError, TypeError):
        raise PageError("Check the scenes, rooms and card settings.") from None
    return options


def checklist(state):
    """Setup steps in the order an owner does them; optional ones never block 'done'."""
    dep, mapping = state["deployment"], state["mapping"]
    managed = dep.get("mode") in {"test", "active", "gvs"}
    project = state.get("project") or {}
    installed = bool(state["connected"] or dep.get("app_installed") or dep.get("app_sha256"))
    mapping_status = mapping.get("status")
    project_done = bool(project.get("source")) or mapping_status in {
        "ready", "s7_device_missing", "s7_device_ambiguous", "s7_channels_missing"}
    knx_optional = not project_done or mapping_status == "knx_not_loaded"
    mapping_detail = (f"{mapping.get('approved', 0)} approved · {mapping.get('ready', 0)} ready to review"
                      + (f" · {mapping['outdated']} outdated" if mapping.get("outdated") else "")
                      + (f" · {mapping['attention']} need attention" if mapping.get("attention") else "")
                      + (f" · {mapping['unresolved']} without a proposal" if mapping.get("unresolved") else ""))
    if state.get("inventory", {}).get("pending"):
        mapping_detail = "Review the panel account’s reported inventory on the KNX tab."
    elif mapping_status != "ready":
        mapping_detail = STATUS_HELP.get(mapping_status, "Check the KNX tab for the current prerequisites.")
    cards = len(state["cards"])
    # Each step says what to do while open and what was achieved once done.
    items = [
        {"id": "install", "title": "Install the app on the panel", "tab": "maintenance", "done": installed,
         "detail": (f"Panel app {dep['installed_app_version']} installed." if installed and dep.get("installed_app_version")
                    else "Panel app installed." if installed and dep.get("app_sha256")
                    else "Installed." if installed else "Open Install & update to get started.")},
        {"id": "signin", "title": "Sign in on the panel and choose this profile", "tab": "overview",
         "done": bool(state["connected"] or state["last_seen"]),
         "detail": ("Signed in and connected." if state["connected"] else "Signed in; not connected right now." if state["last_seen"]
                    else f"On the panel: Settings → Home Assistant → choose “{state['title']}”.")},
        {"id": "entities", "title": "Choose what the panel shows", "tab": "display",
         "done": state["entities"] > 0,
         "detail": f"{state['entities']} entities configured for this panel." if state["entities"] else "No entities are configured for this panel yet."},
        {"id": "project", "title": "Import the ETS project", "tab": "knx", "done": project_done, "optional": knx_optional,
         "detail": ((f"“{project['name']}” imported." if project.get("name") else "Imported.") if project_done and project.get("source") == "dahoam"
                    else "Read from the KNX integration." if project_done else "Needed for KNX mappings and the doorbell trigger.")},
        {"id": "mappings", "title": "Review KNX mappings", "tab": "knx",
         "optional": knx_optional,
         "done": mapping_status == "ready" and not mapping.get("ready") and not mapping.get("outdated"),
         "detail": mapping_detail},
        {"id": "activate", "title": "Preview and use the panel app", "tab": "maintenance",
         "done": dep.get("mode") == "active", "skipped": not managed,
         "detail": ("Panel app selected as Home." if dep.get("mode") == "active"
                    else "Preview the panel in test mode with commands suppressed, then select the panel app as Home.")},
        {"id": "doorbell", "title": "Set up the doorbell", "tab": "doorbell", "optional": True,
         "done": state["bell"]["status"] == "saved",
         "detail": ("Configured and saved on the panel." if state["bell"]["status"] == "saved"
                    else "Waiting for the panel to save it." if state["bell"]["status"] == "pending"
                    else "Choose when the doorbell rings and its sound.")},
        {"id": "cards", "title": "Add custom cards", "tab": "display", "optional": True, "done": cards > 0,
         "detail": f"{cards} custom card{'s' if cards != 1 else ''}." if cards else "Optional: room lighting cards."},
        {"id": "calendar", "title": "Add calendars", "tab": "calendar", "optional": True, "done": bool(state.get("calendars")),
         "detail": (f"{len(state['calendars'])} calendar{'s' if len(state['calendars']) != 1 else ''} on the panel’s Calendar page."
                    if state.get("calendars") else "Optional: Home Assistant calendars or ICS links.")},
        {"id": "shopping", "title": "Choose a shopping list", "tab": "shopping", "optional": True, "done": bool(state.get("shopping")),
         "detail": (f"“{state['shopping']['name']}” on the panel." if state.get("shopping")
                    else "Optional: one Home Assistant to-do list, kept in sync with the panel.")},
    ]
    if mapping.get("detection", {}).get("status") == "ambiguous":
        items.insert(4, {"id": "s7", "title": "Choose the S7 in the ETS project", "tab": "knx", "done": False,
                         "detail": "The project contains several GVS S7 devices."})
    required = [i for i in items if not i.get("optional") and not i.get("skipped")]
    return {"items": items, "done": sum(i["done"] for i in required), "total": len(required),
            "next": next((i["id"] for i in required if not i["done"]), None)}


def command_mode(panel):
    """Use live, profile-scoped receiver reports. Older/offline panels may have no report."""
    reported = {receiver.state.get("test_mode") for receiver in (panel.leds, panel.camera)
                if receiver.connection is not None and panel.permits(receiver.user)} if panel.connected else set()
    reported.discard(None)
    return "test" if reported == {True} else "normal" if reported == {False} else "unknown"


async def overview(hass, panel):
    entry = panel.entry
    snapshot = panel.snapshot(None)
    manager = hass.data.get(DEPLOYMENT)
    dep = manager.view(entry.entry_id) if manager else {}
    mapping = {}
    try:
        result = view(await prepare(hass, panel))
        saved = [a for o in result["objects"] for a in o["saved"]]
        mapping = {"status": result["status"], "detection": result.get("detection", {}),
                   "approved": result["counts"].get("approved", 0), "ready": result["counts"].get("ready", 0),
                   "attention": result["counts"].get("attention", 0), "unresolved": result["counts"].get("unresolved", 0),
                   "outdated": sum(not a["valid"] for a in saved)}
    except WorkspaceError:
        mapping = {"status": None, "changed": True}
    from .scene_capture import KEY as CAPTURE
    capture = hass.data.get(CAPTURE)
    own = (capture.value or {}).get("project") if capture else None
    info = (own or {}).get("info", {})
    detection = await async_s7_detection(hass, dict(entry.options))
    seen = mapping.get("detection") or {}
    if seen.get("address") and not detection["address"]:
        # Same source as the Mappings view, so both always name the same S7.
        detection = dict(detection, status=seen.get("status", "automatic"), address=seen["address"],
                         candidates=seen.get("candidates") or detection["candidates"] or [{"address": seen["address"], "name": "GVS S7"}])
    owner = panel.account_id
    user = await hass.auth.async_get_user(owner) if owner else None
    users = [{"value": "", "label": "Administrators only"}] + [
        {"value": u.id, "label": (u.name or u.id) + (" (administrator)" if u.is_admin else "")}
        for u in sorted(await hass.auth.async_get_users(), key=lambda u: (u.name or "").casefold())
        if u.is_active and not u.system_generated and (not u.is_admin or u.id == owner)]
    state = {
        "profile_id": entry.entry_id, "title": entry.title, "connected": panel.connected, "last_seen": panel.last_seen,
        "receivers": {name: getattr(panel, name).connection is not None for name in ("audio", "leds", "camera", "bell")},
        "receiver_readiness": {"audio": panel.audio.available and panel.audio.state.get("test_mode") is False,
                               "leds": panel.leds.available,
                               "camera": panel.camera.available, "bell": panel.bell.online},
        "command_mode": command_mode(panel),
        "entities": len(snapshot["entities"]), "controls": len(snapshot["controls"]),
        "sync_targets": entry.options.get("sync_targets", {}), "cards": entry_cards(entry),
        "birthdays": entry_birthdays(entry),
        "holidays": {name: panel.settings.value(f"display.holiday_{name}") for name in HOLIDAYS
                     if f"display.holiday_{name}" in panel.settings.reported},
        "holiday_preview": panel.settings.holiday_preview_supported,
        "holidays_pending": bool(HOLIDAY_KEYS.intersection(panel.settings.pending)),
        "screensaver": panel.settings.value("display.screensaver"),
        "calendars": [describe(hass, source, entry.options.get("default_calendar")) for source in entry_calendars(entry)],
        "shopping": describe_shopping(hass, entry),
        "deployment": {k: dep.get(k) for k in ("status", "mode", "running", "app_installed", "app_sha256", "bundled_app",
                                                 "installed_app_version", "bundled_app_version", "app_current",
                                                 "host", "action", "error")},
        "mapping": mapping, "bell": {k: panel.bell.view()[k] for k in ("status", "online")},
        "project": {"source": "dahoam" if own else "knx" if detection["status"] != "unavailable" else None,
                    "name": info.get("name", ""), "modified": info.get("last_modified", "")},
        "s7": {"status": detection["status"], "address": detection["address"], "candidates": detection["candidates"],
               "selected": entry.options.get("knx_device", "")},
        "account": {"user_id": owner, "name": user.name if user else "", "options": users,
                    "non_admin": bool(user and user.is_active and not user.system_generated and not user.is_admin)},
    }
    from homeassistant.helpers import device_registry as dr
    device = dr.async_get(hass).async_get_device_by_identifier((DOMAIN, entry.entry_id), entry.entry_id)
    state["device_id"] = device.id if device else None
    state["panel_settings"] = {"available": panel.settings.available, "count": len(panel.settings.reported),
                               "pending": len(panel.settings.pending)}
    request = panel.pending_inventory
    state["inventory"] = {"count": len(panel.inventory), "pending": None if request is None else {
        "revision": request["revision"],
        "objects": [{"uid": uid, "title": obj.get("title", ""), "function": obj.get("ofun", "")}
                    for uid, obj in sorted(request["objects"].items(), key=lambda row: tuple(map(int, row[0].split("."))))],
    }}
    state["checklist"] = checklist(state)
    return state


def command(schema):
    """Admin websocket command with uniform error reporting."""
    def wrap(handler):
        @websocket_api.require_admin
        @websocket_api.websocket_command(schema)
        @websocket_api.async_response
        async def run(hass, connection, msg):
            try:
                connection.send_result(msg["id"], await handler(hass, panel_of(hass, msg["profile_id"]), msg))
            except (PageError, WorkspaceError) as error:
                connection.send_error(msg["id"], "invalid", str(error))
        run.handler = handler  # The undecorated implementation, for tests.
        return run
    return wrap


@command({vol.Required("type"): "dahoam/page/sip", vol.Required("profile_id"): str, vol.Optional("config"): dict})
async def page_sip(hass, panel, msg):
    try:
        return await exchange(panel.settings, msg.get("config"))
    except ValueError as error:
        raise PageError(str(error)) from None


@command({vol.Required("type"): "dahoam/page/get", vol.Required("profile_id"): str})
async def page_get(hass, panel, msg):
    return await overview(hass, panel)


@command({vol.Required("type"): "dahoam/page/targets", vol.Required("profile_id"): str, vol.Required("sync_targets"): dict})
async def page_targets(hass, panel, msg):
    try:
        targets = normalize_target(msg["sync_targets"])
    except ValueError:
        raise PageError("Choose valid areas, devices, entities or labels.") from None
    write(hass, panel, dict(panel.entry.options, sync_targets=targets))
    return await overview(hass, panel)


@command({vol.Required("type"): "dahoam/page/card", vol.Required("profile_id"): str, vol.Required("card"): dict,
          vol.Optional("card_id", default=""): str})
async def page_card(hass, panel, msg):
    if msg["card_id"] and msg["card_id"] not in {c["id"] for c in entry_cards(panel.entry)}:
        raise PageError("This card no longer exists. Reload the page.")
    write(hass, panel, save_card(panel, msg["card"], msg["card_id"]))
    return await overview(hass, panel)


@command({vol.Required("type"): "dahoam/page/card_delete", vol.Required("profile_id"): str, vol.Required("card_id"): str})
async def page_card_delete(hass, panel, msg):
    options = profile_options(panel.entry)
    cards = options.get("cards", [])
    if msg["card_id"] not in {c["id"] for c in cards}:
        raise PageError("This card no longer exists. Reload the page.")
    options["cards"] = [c for c in cards if c["id"] != msg["card_id"]]
    write(hass, panel, options)
    return await overview(hass, panel)


@command({vol.Required("type"): "dahoam/page/holiday", vol.Required("profile_id"): str,
          vol.Required("holiday"): vol.In(HOLIDAYS), vol.Required("enabled"): bool})
async def page_holiday(hass, panel, msg):
    key = f"display.holiday_{msg['holiday']}"
    if not panel.settings.available or key not in panel.settings.reported:
        raise PageError("Connect a panel running app 0.1.90 or later to change holiday animations.")
    try:
        panel.settings.request(key, msg["enabled"])
    except ValueError as error:
        raise PageError(str(error)) from None
    return await overview(hass, panel)


@command({vol.Required("type"): "dahoam/page/holiday_preview", vol.Required("profile_id"): str,
          vol.Required("holiday"): vol.In(HOLIDAYS)})
async def page_holiday_preview(hass, panel, msg):
    try:
        await panel.settings.preview_holiday(msg["holiday"])
    except ValueError as error:
        raise PageError(str(error)) from None
    return await overview(hass, panel)


@command({vol.Required("type"): "dahoam/page/birthday_preview", vol.Required("profile_id"): str,
          vol.Required("name"): str, vol.Required("theme"): str})
async def page_birthday_preview(hass, panel, msg):
    rule = next((r for r in entry_birthdays(panel.entry)
                 if r["name"] == msg["name"] and r["theme"] == msg["theme"]), None)
    if rule is None:
        raise PageError("This birthday changed. Reload the page.")
    try:
        await panel.settings.preview_birthday(rule)
    except ValueError as error:
        raise PageError(str(error)) from None
    return await overview(hass, panel)


@command({vol.Required("type"): "dahoam/page/birthday", vol.Required("profile_id"): str,
          vol.Optional("previous", default=""): str, vol.Optional("birthday"): dict,
          vol.Optional("remove", default=False): bool})
async def page_birthday(hass, panel, msg):
    rules = entry_birthdays(panel.entry)
    previous = msg.get("previous", "")
    index = next((i for i, rule in enumerate(rules) if rule["name"] == previous), None)
    if previous and index is None:
        raise PageError("This birthday changed. Reload the page.")
    if msg.get("remove"):
        if index is None:
            raise PageError("Choose a birthday to remove.")
        rules.pop(index)
    else:
        value = msg.get("birthday", {})
        name = birthday_name(value.get("name"))
        if not name or len(name) > 80 or name.startswith("🎂"):
            raise PageError("Enter the name after 🎂, up to 80 characters.")
        if value.get("theme") not in ("fireworks", "teddy"):
            raise PageError("Choose an animation.")
        if any(i != index and r["name"].casefold() == name.casefold() for i, r in enumerate(rules)):
            raise PageError("This name already has an animation. Edit it instead.")
        rule = {"name": name, "theme": value["theme"]}
        if index is None:
            rules.append(rule)
        else:
            rules[index] = rule
    write(hass, panel, dict(panel.entry.options, birthdays=rules))
    return await overview(hass, panel)


@command({vol.Required("type"): "dahoam/page/calendar", vol.Required("profile_id"): str, vol.Required("calendar"): dict,
          vol.Optional("calendar_id", default=""): str})
async def page_calendar(hass, panel, msg):
    """Add or replace one calendar source; links are fetched once so mistakes show immediately."""
    current = entry_calendars(panel.entry)
    existing = next((c for c in current if c["id"] == msg["calendar_id"]), None)
    if msg["calendar_id"] and existing is None:
        raise PageError("This calendar no longer exists. Reload the page.")
    if existing is None and len(current) >= MAX_SOURCES:
        raise PageError(f"A panel shows up to {MAX_SOURCES} calendars.")
    value = {k: v for k, v in msg["calendar"].items() if k in ("type", "entity_id", "url", "name", "color")}
    value["id"] = msg["calendar_id"] or None
    # The page never receives a saved link (it may hold a private token); empty keeps it.
    if existing and existing["type"] == "ics" and value.get("type") == "ics" and not str(value.get("url") or "").strip():
        value["url"] = existing["url"]
    try:
        source = validate_calendars([value])[0]
    except ValueError as error:
        raise PageError(f"{error}.") from None
    if source["type"] == "entity" and hass.states.get(source["entity_id"]) is None:
        raise PageError("This calendar entity is not available in Home Assistant.")
    if source["type"] == "ics" and (existing is None or existing.get("url") != source["url"]):
        try:
            await check_feed(hass, source["url"])
        except Exception:
            # Never reflect fetch or parser text: it can echo the private link.
            raise PageError("The calendar link could not be read. Use the ICS (iCal) address of the calendar.") from None
    options = dict(panel.entry.options)
    if msg["calendar"].get("default"):
        # Checked on setup: the panel can only add events where HA supports creating them.
        if not writable(hass, source):
            raise PageError("This calendar can’t take new events. Choose a Home Assistant calendar that supports "
                            "creating events (for example a Local Calendar or Google Calendar) as the default.")
        options["default_calendar"] = source["id"]
    elif options.get("default_calendar") == source["id"]:
        options.pop("default_calendar")
    calendars = [source if c["id"] == source["id"] else c for c in current]
    if existing is None:
        calendars.append(source)
    options["calendars"] = calendars
    write(hass, panel, options)
    return await overview(hass, panel)


@command({vol.Required("type"): "dahoam/page/calendar_delete", vol.Required("profile_id"): str,
          vol.Required("calendar_id"): str})
async def page_calendar_delete(hass, panel, msg):
    current = entry_calendars(panel.entry)
    if msg["calendar_id"] not in {c["id"] for c in current}:
        raise PageError("This calendar no longer exists. Reload the page.")
    options = dict(panel.entry.options, calendars=[c for c in current if c["id"] != msg["calendar_id"]])
    if options.get("default_calendar") == msg["calendar_id"]:
        options.pop("default_calendar")
    write(hass, panel, options)
    return await overview(hass, panel)


@command({vol.Required("type"): "dahoam/page/calendar_default", vol.Required("profile_id"): str,
          vol.Required("calendar_id"): str})
async def page_calendar_default(hass, panel, msg):
    """Choose where the panel creates events; empty clears it. Write support is checked now."""
    options = dict(panel.entry.options)
    if msg["calendar_id"]:
        source = next((c for c in entry_calendars(panel.entry) if c["id"] == msg["calendar_id"]), None)
        if source is None:
            raise PageError("This calendar no longer exists. Reload the page.")
        if not writable(hass, source):
            raise PageError("This calendar can’t take new events. Choose a Home Assistant calendar that supports "
                            "creating events (for example a Local Calendar or Google Calendar) as the default.")
        options["default_calendar"] = source["id"]
    else:
        options.pop("default_calendar", None)
    write(hass, panel, options)
    return await overview(hass, panel)


@command({vol.Required("type"): "dahoam/page/shopping", vol.Required("profile_id"): str, vol.Required("entity_id"): str})
async def page_shopping(hass, panel, msg):
    """Choose the panel's shopping list (one HA to-do list), or clear it with an empty value."""
    options = dict(panel.entry.options)
    if msg["entity_id"]:
        try:
            check_list(hass, msg["entity_id"])
        except ValueError as error:
            raise PageError(str(error)) from None
        options["shopping_list"] = msg["entity_id"]
    else:
        options.pop("shopping_list", None)
    write(hass, panel, options)
    return await overview(hass, panel)


@command({vol.Required("type"): "dahoam/page/project", vol.Required("profile_id"): str, vol.Required("file_id"): str,
          vol.Optional("password", default=""): str})
async def page_project(hass, panel, msg):
    from .scene_capture import KEY as CAPTURE
    try:
        await hass.data[CAPTURE].import_project(msg["file_id"], msg["password"])
    except Exception:
        # Never reflect parser exception text or retain a supplied password.
        raise PageError("The ETS project could not be imported. Check the file and password. The current project is unchanged.") from None
    return await overview(hass, panel)


@command({vol.Required("type"): "dahoam/page/s7", vol.Required("profile_id"): str, vol.Required("address"): str})
async def page_s7(hass, panel, msg):
    options = dict(panel.entry.options)
    detection = await async_s7_detection(hass, options)
    if len(detection["candidates"]) > 1:
        if msg["address"] not in {c["address"] for c in detection["candidates"]}:
            raise PageError("Choose one of the detected S7 devices.")
        options["knx_device"] = msg["address"]
    else:
        options.pop("knx_device", None)
    write(hass, panel, options)
    return await overview(hass, panel)


@command({vol.Required("type"): "dahoam/page/account", vol.Required("profile_id"): str, vol.Required("user_id"): str})
async def page_account(hass, panel, msg):
    if msg["user_id"]:
        user = await hass.auth.async_get_user(msg["user_id"])
        if user is None or user.system_generated or not user.is_active:
            raise PageError("Choose an active Home Assistant user.")
    write(hass, panel, dict(panel.entry.options, user_id=msg["user_id"]))
    return await overview(hass, panel)


@command({vol.Required("type"): "dahoam/page/inventory_approve", vol.Required("profile_id"): str,
          vol.Required("revision"): str})
async def page_inventory_approve(hass, panel, msg):
    try:
        accepted = await panel.approve_inventory(msg["revision"])
    except (OSError, HomeAssistantError):
        raise PageError("The KNX inventory could not be saved. Try again.") from None
    if not accepted:
        raise PageError("The reported KNX inventory changed. Refresh the page before approving it.")
    return await overview(hass, panel)


@websocket_api.require_admin
@websocket_api.websocket_command({vol.Required("type"): "dahoam/page/list"})
@websocket_api.async_response
async def page_list(hass, connection, msg):
    """All panels with their setup progress, for the /dahoam overview."""
    rows = []
    for profile_id, panel in list(hass.data.get(DOMAIN, {}).items()):
        state = await overview(hass, panel)
        check = state["checklist"]
        nxt = next((i for i in check["items"] if i["id"] == check["next"]), None)
        rows.append({"profile_id": profile_id, "title": state["title"], "connected": state["connected"],
                     "last_seen": state["last_seen"], "mode": state["deployment"].get("mode"),
                     "host": state["deployment"].get("host"), "done": check["done"], "total": check["total"],
                     "next": nxt and {"title": nxt["title"], "tab": nxt["tab"], "detail": nxt["detail"]}})
    connection.send_result(msg["id"], sorted(rows, key=lambda r: r["title"].casefold()))


def page_url(entry_id):
    return f"homeassistant://{URL_PATH}/{entry_id}"


async def async_register_page(hass):
    folder = Path(__file__).parent / "frontend"
    await hass.http.async_register_static_paths([StaticPathConfig("/dahoam/panel.js", str(folder / "panel.js"), cache_headers=True)])
    await panel_custom.async_register_panel(hass, frontend_url_path=URL_PATH, webcomponent_name="dahoam-panel",
                                            module_url=f"/dahoam/panel.js?v={VERSION}", require_admin=True,
                                            config={"version": VERSION})
    for handler in (page_list, page_get, page_sip, page_targets, page_card, page_card_delete, page_calendar, page_calendar_delete, page_calendar_default, page_birthday, page_birthday_preview, page_holiday, page_holiday_preview, page_shopping,
                    page_project, page_s7, page_account, page_inventory_approve):
        websocket_api.async_register_command(hass, handler)
