"""Calendars shown on the panel's Calendar page.

Each panel profile lists up to ``MAX_SOURCES`` sources in ``options["calendars"]``:
a Home Assistant ``calendar.*`` entity or an ICS/webcal link. HA reads every source
and sends the panel only merged, bounded event rows in HA's time zone. ICS links
can carry private tokens, so they never leave HA: the panel snapshot names sources
by id, name and colour only, and diagnostics redact ``url``.
"""
import asyncio
import datetime as dt
import logging
import re
import time
import uuid
import unicodedata
from urllib.parse import urlsplit, urlunsplit

import probatio as vol
from homeassistant.components import websocket_api
from homeassistant.core import callback
from homeassistant.helpers.aiohttp_client import async_get_clientsession
from homeassistant.util import dt as dt_util

from .const import DOMAIN

_LOGGER = logging.getLogger(__name__)
KEY = "dahoam_calendar_feeds"
MAX_SOURCES = 8
MAX_DAYS = 62
MAX_EVENTS = 400
MAX_ICS_BYTES = 4 * 1024 * 1024
ICS_TTL = 15 * 60  # seconds a fetched feed is reused
ICS_TIMEOUT = 20
CREATE_EVENT = 1  # CalendarEntityFeature.CREATE_EVENT
COLORS = ("cyan", "amber", "green", "blue", "rose", "violet")
ENTITY = re.compile(r"calendar\.[a-z0-9_]+")


def normalize_url(value):
    """https URL for an http(s)/webcal link; ValueError otherwise."""
    text = str(value or "").strip()
    parts = urlsplit(text)
    scheme = {"webcal": "https", "webcals": "https"}.get(parts.scheme.lower(), parts.scheme.lower())
    if scheme not in ("http", "https") or not parts.hostname or len(text) > 2048 or any(c.isspace() for c in text):
        raise ValueError("Enter an https:// or webcal:// calendar link")
    return urlunsplit((scheme, parts.netloc, parts.path or "/", parts.query, ""))


def validate_source(value):
    """One clean source; raises ValueError for anything the panel page must reject."""
    if not isinstance(value, dict):
        raise ValueError("Invalid calendar")
    kind = value.get("type")
    name = str(value.get("name") or "").strip()[:60]
    color = value.get("color") or COLORS[0]
    if color not in COLORS:
        raise ValueError("Invalid colour")
    source_id = str(value.get("id") or uuid.uuid4().hex)
    if not re.fullmatch(r"[0-9a-f]{32}", source_id):
        raise ValueError("Invalid calendar id")
    if kind == "entity":
        entity_id = str(value.get("entity_id") or "")
        if not ENTITY.fullmatch(entity_id):
            raise ValueError("Choose a calendar entity")
        return {"id": source_id, "type": "entity", "entity_id": entity_id, "name": name, "color": color}
    if kind == "ics":
        if not name:
            raise ValueError("Name the calendar")
        return {"id": source_id, "type": "ics", "url": normalize_url(value.get("url")), "name": name, "color": color}
    raise ValueError("Invalid calendar type")


def validate_calendars(values):
    if not isinstance(values, list) or len(values) > MAX_SOURCES:
        raise ValueError(f"Up to {MAX_SOURCES} calendars")
    clean = [validate_source(v) for v in values]
    if len({c["id"] for c in clean}) != len(clean):
        raise ValueError("Duplicate calendar")
    return clean


def entry_calendars(entry):
    """Saved sources; a corrupt option shows no calendars rather than failing the profile."""
    try:
        return validate_calendars(list(entry.options.get("calendars", [])))
    except (ValueError, TypeError):
        return []


def writable(hass, source):
    """True if the panel can add events to this source (HA calendars that support it)."""
    if source is None or source["type"] != "entity":
        return False
    state = hass.states.get(source["entity_id"])
    try:
        return state is not None and bool(int(state.attributes.get("supported_features") or 0) & CREATE_EVENT)
    except (TypeError, ValueError):
        return False


def default_source(entry):
    wanted = entry.options.get("default_calendar")
    return next((s for s in entry_calendars(entry) if s["id"] == wanted), None) if wanted else None


def can_create(hass, entry, user):
    """The default calendar, if this panel account may add events to it now."""
    source = default_source(entry)
    if not writable(hass, source):
        return None
    if user is not None and not user.permissions.check_entity(source["entity_id"], "control"):
        return None
    return source


def display_name(hass, source):
    if source["name"]:
        return source["name"]
    if source["type"] == "entity":
        state = hass.states.get(source["entity_id"])
        if state is not None and state.attributes.get("friendly_name"):
            return str(state.attributes["friendly_name"])[:60]
        return source["entity_id"].split(".", 1)[1].replace("_", " ").capitalize()
    return urlsplit(source["url"]).hostname or "Calendar"


def panel_sources(hass, entry, user=None):
    """What the panel may know about its calendars: no links, only readable entities."""
    target = can_create(hass, entry, user)
    return [{"id": s["id"], "name": display_name(hass, s), "color": s["color"], "default": target is not None and s["id"] == target["id"]}
            for s in entry_calendars(entry)
            if s["type"] == "ics" or user is None or user.permissions.check_entity(s["entity_id"], "read")]


def describe(hass, source, default_id=None):
    """Admin page row: never the full link (it may contain a private token)."""
    row = {k: source[k] for k in ("id", "type", "name", "color")}
    row["writable"] = writable(hass, source)
    row["default"] = source["id"] == default_id
    row["label"] = display_name(hass, source)
    if source["type"] == "entity":
        row["entity_id"] = source["entity_id"]
        row["detail"] = source["entity_id"] + ("" if hass.states.get(source["entity_id"]) else " · unavailable")
    else:
        row["detail"] = "ICS link · " + (urlsplit(source["url"]).hostname or "")
    return row


# --- Event rows -------------------------------------------------------------

def birthday_name(value):
    """Match the complete name after the sync script's cake marker."""
    return unicodedata.normalize("NFC", " ".join(value.split())) if isinstance(value, str) else ""


def entry_birthdays(entry):
    return [rule for rule in entry.options.get("birthdays", []) if isinstance(rule, dict)
            and birthday_name(rule.get("name")) and rule.get("theme") in ("fireworks", "teddy")]


def mark_birthdays(rows, entry):
    rules = {birthday_name(r["name"]).casefold(): r for r in entry_birthdays(entry)}
    if not rules:
        return
    for row in rows:
        if not row["all_day"] or not row["title"].startswith("🎂"):
            continue
        name = birthday_name(row["title"][1:].removeprefix("\ufe0f"))
        rule = rules.get(name.casefold())
        if rule:
            row["birthday"] = {"name": rule["name"].split()[0], "theme": rule["theme"]}


def _local(value, tz):
    """(naive local datetime, all_day) for a date, datetime or ISO string."""
    if isinstance(value, str):
        if len(value) == 10:
            return dt.datetime.combine(dt.date.fromisoformat(value), dt.time()), True
        value = dt.datetime.fromisoformat(value)
    if isinstance(value, dt.datetime):
        if value.tzinfo is None:
            value = value.replace(tzinfo=tz)
        return value.astimezone(tz).replace(tzinfo=None), False
    if isinstance(value, dt.date):
        return dt.datetime.combine(value, dt.time()), True
    raise ValueError("Invalid event time")


def event_row(source_id, summary, start, end, location, tz):
    begin, all_day = _local(start, tz)
    finish, _ = _local(end, tz) if end is not None else (begin + (dt.timedelta(days=1) if all_day else dt.timedelta()), all_day)
    if finish < begin:
        finish = begin
    fmt = "%Y-%m-%d" if all_day else "%Y-%m-%dT%H:%M"
    return {"source": source_id, "title": str(summary or "").strip()[:160] or "Termin",
            "start": begin.strftime(fmt), "end": finish.strftime(fmt), "all_day": all_day,
            "location": str(location or "").strip()[:160]}


def _sort_key(row):
    return (row["start"][:10], not row["all_day"], row["start"], row["title"].casefold())


# --- ICS feeds --------------------------------------------------------------

def _parse_ics(text):
    from ical.calendar_stream import IcsCalendarStream
    from ical.compat import enable_compat_mode
    with enable_compat_mode(text) as compat:
        return IcsCalendarStream.calendar_from_ics(compat)


def _ics_events(calendar, start, end, tz):
    rows = []
    for event in calendar.timeline_tz(tz).overlapping(start, end):
        rows.append((event.summary, event.dtstart, event.end, event.location))
        if len(rows) >= MAX_EVENTS:
            break
    return rows


class Feeds:
    """Shared, short-lived cache of parsed ICS feeds; one fetch per link at a time."""

    def __init__(self, hass):
        self.hass = hass
        self.cache = {}
        self.locks = {}

    async def calendar(self, url, fresh=False):
        lock = self.locks.setdefault(url, asyncio.Lock())
        async with lock:
            cached = self.cache.get(url)
            if cached and not fresh and time.monotonic() - cached[0] < ICS_TTL:
                return cached[1]
            text = await self._fetch(url)
            parsed = await self.hass.async_add_executor_job(_parse_ics, text)
            self.cache[url] = (time.monotonic(), parsed)
            for stale in [u for u, (at, _) in self.cache.items() if time.monotonic() - at > 4 * ICS_TTL]:
                self.cache.pop(stale, None)
            return parsed

    async def _fetch(self, url):
        session = async_get_clientsession(self.hass)
        async with asyncio.timeout(ICS_TIMEOUT):
            async with session.get(url, headers={"Accept": "text/calendar, */*;q=0.5"}) as response:
                if response.status != 200:
                    raise ValueError(f"HTTP {response.status}")
                body = await response.content.read(MAX_ICS_BYTES + 1)
        if len(body) > MAX_ICS_BYTES:
            raise ValueError("Calendar feed too large")
        text = body.decode(response.charset or "utf-8", errors="replace")
        if "BEGIN:VCALENDAR" not in text[:4096].upper():
            raise ValueError("Not an ICS calendar")
        return text


def feeds(hass):
    if KEY not in hass.data:
        hass.data[KEY] = Feeds(hass)
    return hass.data[KEY]


async def check_feed(hass, url):
    """Fetch and parse a link once, for immediate feedback when an admin saves it."""
    await feeds(hass).calendar(url, fresh=True)


async def source_events(hass, source, start, end, tz):
    if source["type"] == "ics":
        calendar = await feeds(hass).calendar(source["url"])
        raw = await hass.async_add_executor_job(_ics_events, calendar, start, end, tz)
        return [event_row(source["id"], *values, tz) for values in raw]
    if hass.states.get(source["entity_id"]) is None:
        raise ValueError("Calendar entity unavailable")
    response = await hass.services.async_call(
        "calendar", "get_events", {"entity_id": source["entity_id"], "start_date_time": start, "end_date_time": end},
        blocking=True, return_response=True)
    events = (response or {}).get(source["entity_id"], {}).get("events", [])
    return [event_row(source["id"], e.get("summary"), e.get("start"), e.get("end"), e.get("location"), tz)
            for e in events[:MAX_EVENTS]]


async def events(hass, entry, user, first, days):
    """Merged rows from all readable sources for ``days`` local days from ``first``."""
    tz = dt_util.get_default_time_zone()
    start = dt.datetime.combine(first, dt.time(), tz)
    end = dt.datetime.combine(first + dt.timedelta(days=days), dt.time(), tz)
    sources = [s for s in entry_calendars(entry)
               if s["type"] == "ics" or user is None or user.permissions.check_entity(s["entity_id"], "read")]

    async def one(source):
        try:
            return source, await source_events(hass, source, start, end, tz), ""
        except Exception as error:  # One broken feed must not hide the other calendars.
            _LOGGER.debug("Calendar %s could not be read: %s", source["id"], error)
            return source, [], "unavailable"

    results = await asyncio.gather(*(one(s) for s in sources))
    rows = sorted((r for _, found, _ in results for r in found), key=_sort_key)
    mark_birthdays(rows[:MAX_EVENTS], entry)
    return {"time_zone": str(hass.config.time_zone), "start": first.isoformat(), "days": days,
            "today": dt_util.now().date().isoformat(),
            "sources": [{"id": s["id"], "name": display_name(hass, s), "color": s["color"], "error": error}
                        for s, _, error in results],
            "events": rows[:MAX_EVENTS], "truncated": len(rows) > MAX_EVENTS}


@websocket_api.websocket_command({vol.Required("type"): "dahoam/calendar/events", vol.Required("profile_id"): str,
                                  vol.Required("start"): str, vol.Optional("days", default=42): int})
@websocket_api.async_response
async def calendar_events(hass, connection, msg):
    panel = hass.data.get(DOMAIN, {}).get(msg["profile_id"])
    if panel is None or not panel.permits(connection.user):
        connection.send_error(msg["id"], "profile_unavailable", "Panel profile is unavailable for this user")
        return
    try:
        first = dt.date.fromisoformat(msg["start"])
    except ValueError:
        connection.send_error(msg["id"], "invalid_range", "Invalid start date")
        return
    if not 1 <= msg["days"] <= MAX_DAYS:
        connection.send_error(msg["id"], "invalid_range", f"Request 1–{MAX_DAYS} days")
        return
    connection.send_result(msg["id"], await events(hass, panel.entry, connection.user, first, msg["days"]))


def parse_local(value, all_day):
    """Date (all-day) or minute-precision wall time from the panel; ValueError otherwise."""
    if all_day:
        if not re.fullmatch(r"\d{4}-\d{2}-\d{2}", value):
            raise ValueError("Invalid date")
        return dt.date.fromisoformat(value)
    if not re.fullmatch(r"\d{4}-\d{2}-\d{2}T\d{2}:\d{2}", value):
        raise ValueError("Invalid time")
    return dt.datetime.fromisoformat(value)


def create_payload(source, msg, tz):
    """calendar.create_event data for a panel request; all-day ``end`` is the last day (inclusive)."""
    title = msg["title"].strip()
    if not title or len(title) > 160 or len(msg.get("location", "")) > 160:
        raise ValueError("Invalid title")
    start, end = parse_local(msg["start"], msg["all_day"]), parse_local(msg["end"], msg["all_day"])
    data = {"entity_id": source["entity_id"], "summary": title}
    if msg["all_day"]:
        if end < start or (end - start).days > 366:
            raise ValueError("Invalid range")
        data |= {"start_date": start, "end_date": end + dt.timedelta(days=1)}
    else:
        if end <= start or end - start > dt.timedelta(days=31):
            raise ValueError("Invalid range")
        data |= {"start_date_time": start.replace(tzinfo=tz), "end_date_time": end.replace(tzinfo=tz)}
    if msg.get("location", "").strip():
        data["location"] = msg["location"].strip()
    return data


@websocket_api.websocket_command({vol.Required("type"): "dahoam/calendar/create", vol.Required("profile_id"): str,
                                  vol.Required("title"): str, vol.Required("start"): str, vol.Required("end"): str,
                                  vol.Required("all_day"): bool, vol.Optional("location", default=""): str})
@websocket_api.async_response
async def calendar_create(hass, connection, msg):
    """Add one event to the panel's default calendar, as the panel's own HA user."""
    panel = hass.data.get(DOMAIN, {}).get(msg["profile_id"])
    if panel is None or not panel.permits(connection.user):
        connection.send_error(msg["id"], "profile_unavailable", "Panel profile is unavailable for this user")
        return
    source = can_create(hass, panel.entry, connection.user)
    if source is None:
        connection.send_error(msg["id"], "not_writable", "No writable default calendar")
        return
    try:
        data = create_payload(source, msg, dt_util.get_default_time_zone())
    except ValueError:
        connection.send_error(msg["id"], "invalid_event", "Invalid event")
        return
    try:
        await hass.services.async_call("calendar", "create_event", data, blocking=True, context=connection.context(msg))
    except Exception as error:  # Report, never crash the socket; HA's message is safe for the panel's own account.
        _LOGGER.warning("Panel %s could not create a calendar event: %s", panel.entry.title, error)
        connection.send_error(msg["id"], "create_failed", "The calendar rejected the event")
        return
    connection.send_result(msg["id"], {"source": source["id"]})


@callback
def register_calendars(hass):
    websocket_api.async_register_command(hass, calendar_events)
    websocket_api.async_register_command(hass, calendar_create)
