"""Panel calendars: source validation, merged events and the panel page writes (synthetic data only)."""
import datetime as dt
from types import SimpleNamespace
from unittest.mock import AsyncMock, Mock, patch
from zoneinfo import ZoneInfo

import pytest

from custom_components.dahoam import calendars, panel_page
from custom_components.dahoam.calendars import (
    _ics_events, _parse_ics, event_row, normalize_url, panel_sources, validate_calendars)
from custom_components.dahoam.panel_page import PageError

TZ = ZoneInfo("Europe/Berlin")
ICS = """BEGIN:VCALENDAR
VERSION:2.0
PRODID:-//test//EN
BEGIN:VEVENT
UID:weekly@test
DTSTAMP:20261101T000000Z
DTSTART:20261102T170000Z
DTEND:20261102T180000Z
RRULE:FREQ=WEEKLY;COUNT=10
SUMMARY:Training
LOCATION:Halle
END:VEVENT
BEGIN:VEVENT
UID:allday@test
DTSTAMP:20261101T000000Z
DTSTART;VALUE=DATE:20261124
DTEND;VALUE=DATE:20261126
SUMMARY:Ferien
END:VEVENT
END:VCALENDAR
"""
A, B = "a" * 32, "b" * 32


def test_validation_normalizes_links_and_rejects_bad_sources():
    assert normalize_url("webcal://example.invalid/cal.ics?token=x") == "https://example.invalid/cal.ics?token=x"
    for bad in ("ftp://example.invalid/x.ics", "file:///etc/passwd", "https://", "javascript:alert(1)", "https://a b/c"):
        with pytest.raises(ValueError):
            normalize_url(bad)
    clean = validate_calendars([{"id": A, "type": "entity", "entity_id": "calendar.family", "color": "amber", "extra": 1},
                                {"id": B, "type": "ics", "url": "webcal://example.invalid/x.ics", "name": " School "}])
    assert clean == [{"id": A, "type": "entity", "entity_id": "calendar.family", "name": "", "color": "amber"},
                     {"id": B, "type": "ics", "url": "https://example.invalid/x.ics", "name": "School", "color": "cyan"}]
    for bad in ([{"type": "entity", "entity_id": "light.x"}], [{"type": "ics", "url": "https://x.invalid/a.ics"}],
                [{"type": "entity", "entity_id": "calendar.a", "color": "pink"}], [{"type": "other"}],
                [{"id": A, "type": "entity", "entity_id": "calendar.a"}] * 2,
                [{"type": "entity", "entity_id": "calendar.a"}] * 9):
        with pytest.raises(ValueError):
            validate_calendars(bad)
    assert len(validate_calendars([{"type": "entity", "entity_id": "calendar.a"}])[0]["id"]) == 32


def test_panel_snapshot_never_contains_links_and_respects_read_permission():
    hass = SimpleNamespace(states=SimpleNamespace(get=lambda eid: SimpleNamespace(attributes={"friendly_name": "Familie"})))
    entry = SimpleNamespace(options={"calendars": [
        {"id": A, "type": "entity", "entity_id": "calendar.family", "name": "", "color": "amber"},
        {"id": B, "type": "ics", "url": "https://example.invalid/private-token.ics", "name": "Schule", "color": "green"}]})
    assert panel_sources(hass, entry) == [{"id": A, "name": "Familie", "color": "amber", "default": False},
                                          {"id": B, "name": "Schule", "color": "green", "default": False}]
    denied = SimpleNamespace(permissions=SimpleNamespace(check_entity=lambda eid, policy: False))
    assert panel_sources(hass, entry, denied) == [{"id": B, "name": "Schule", "color": "green", "default": False}]
    assert "private-token" not in str(calendars.describe(hass, entry.options["calendars"][1]))
    # A corrupt option hides calendars instead of breaking the profile snapshot.
    assert panel_sources(hass, SimpleNamespace(options={"calendars": "bad"})) == []


def test_event_rows_use_local_wall_time_and_mark_all_day():
    assert event_row(A, "Arzt", "2026-11-24T08:30:00+00:00", "2026-11-24T09:00:00+00:00", None, TZ) == {
        "source": A, "title": "Arzt", "start": "2026-11-24T09:30", "end": "2026-11-24T10:00", "all_day": False, "location": ""}
    row = event_row(A, "", "2026-11-24", "2026-11-25", "Zuhause", TZ)
    assert row["all_day"] and row["start"] == "2026-11-24" and row["end"] == "2026-11-25" and row["title"] == "Termin"
    assert event_row(A, "x", dt.date(2026, 11, 24), None, None, TZ)["end"] == "2026-11-25"


def test_ics_feed_expands_recurrence_within_the_window():
    calendar = _parse_ics(ICS)
    start, end = dt.datetime(2026, 11, 23, tzinfo=TZ), dt.datetime(2026, 12, 7, tzinfo=TZ)
    rows = [event_row(B, *values, TZ) for values in _ics_events(calendar, start, end, TZ)]
    assert [(r["title"], r["start"]) for r in rows] == [
        ("Ferien", "2026-11-24"), ("Training", "2026-11-23T18:00"), ("Training", "2026-11-30T18:00")] or sorted(
        (r["start"], r["title"]) for r in rows) == [("2026-11-23T18:00", "Training"), ("2026-11-24", "Ferien"), ("2026-11-30T18:00", "Training")]
    assert next(r for r in rows if r["title"] == "Training")["location"] == "Halle"


@pytest.mark.asyncio
async def test_events_merge_sources_and_isolate_failures():
    entry = SimpleNamespace(options={"calendars": [
        {"id": A, "type": "entity", "entity_id": "calendar.family", "name": "Familie", "color": "amber"},
        {"id": B, "type": "ics", "url": "https://example.invalid/x.ics", "name": "Schule", "color": "green"}]})
    response = {"calendar.family": {"events": [
        {"start": "2026-11-25T07:00:00+01:00", "end": "2026-11-25T08:00:00+01:00", "summary": "Zahnarzt"},
        {"start": "2026-11-24", "end": "2026-11-25", "summary": "Geburtstag"}]}}
    hass = SimpleNamespace(states=SimpleNamespace(get=lambda eid: object()), config=SimpleNamespace(time_zone="Europe/Berlin"),
                           services=SimpleNamespace(async_call=AsyncMock(return_value=response)), data={})
    hass.data[calendars.KEY] = SimpleNamespace(calendar=AsyncMock(side_effect=OSError("offline")))
    with patch.object(calendars.dt_util, "get_default_time_zone", return_value=TZ):
        result = await calendars.events(hass, entry, None, dt.date(2026, 11, 23), 14)
    assert [e["title"] for e in result["events"]] == ["Geburtstag", "Zahnarzt"]
    assert [(s["id"], s["error"]) for s in result["sources"]] == [(A, ""), (B, "unavailable")]
    call = hass.services.async_call.await_args
    assert call.args[:2] == ("calendar", "get_events") and call.kwargs["return_response"]
    assert call.args[2]["start_date_time"] == dt.datetime(2026, 11, 23, tzinfo=TZ)
    # Unreadable HA calendars are skipped for a restricted panel account.
    denied = SimpleNamespace(permissions=SimpleNamespace(check_entity=lambda eid, policy: False))
    with patch.object(calendars.dt_util, "get_default_time_zone", return_value=TZ):
        result = await calendars.events(hass, entry, denied, dt.date(2026, 11, 23), 14)
    assert [s["id"] for s in result["sources"]] == [B]


def page(options):
    entry = SimpleNamespace(entry_id="p", title="Hall", data={}, options=options)
    panel = SimpleNamespace(entry=entry)
    def update(e, options): e.options = options
    hass = SimpleNamespace(config_entries=SimpleNamespace(async_update_entry=Mock(side_effect=update)),
                           states=SimpleNamespace(get=lambda eid: object() if eid == "calendar.family" else None),
                           data={"dahoam": {"p": panel}})
    return hass, panel


@pytest.mark.asyncio
async def test_page_saves_checks_links_and_keeps_saved_secret_links():
    hass, panel = page({"sync_targets": {}, "approved": {"light.a": {}}})
    check = AsyncMock()
    with patch.object(panel_page, "overview", AsyncMock(return_value={})), patch.object(panel_page, "check_feed", check):
        await panel_page.page_calendar.handler(hass, panel, {"calendar": {"type": "entity", "entity_id": "calendar.family", "color": "amber"}, "calendar_id": ""})
        with pytest.raises(PageError, match="not available"):
            await panel_page.page_calendar.handler(hass, panel, {"calendar": {"type": "entity", "entity_id": "calendar.gone"}, "calendar_id": ""})
        await panel_page.page_calendar.handler(hass, panel, {"calendar": {"type": "ics", "url": "webcal://example.invalid/s.ics", "name": "Schule"}, "calendar_id": ""})
        check.assert_awaited_once_with(hass, "https://example.invalid/s.ics")
        saved = panel.entry.options["calendars"]
        assert [c["type"] for c in saved] == ["entity", "ics"] and panel.entry.options["approved"]
        # Editing without a link keeps the saved one and does not fetch it again.
        await panel_page.page_calendar.handler(hass, panel, {"calendar": {"type": "ics", "url": "", "name": "Schule 2", "color": "rose"}, "calendar_id": saved[1]["id"]})
        assert panel.entry.options["calendars"][1] | {} == dict(saved[1], name="Schule 2", color="rose") and check.await_count == 1
        check.side_effect = ValueError("https://example.invalid/new-secret.ics: 404")
        with pytest.raises(PageError) as raised:
            await panel_page.page_calendar.handler(hass, panel, {"calendar": {"type": "ics", "url": "https://example.invalid/new-secret.ics", "name": "X"}, "calendar_id": ""})
        assert "secret" not in str(raised.value)
        with pytest.raises(PageError, match="no longer exists"):
            await panel_page.page_calendar.handler(hass, panel, {"calendar": {"type": "entity", "entity_id": "calendar.family"}, "calendar_id": "c" * 32})
        await panel_page.page_calendar_delete.handler(hass, panel, {"calendar_id": saved[0]["id"]})
        assert [c["name"] for c in panel.entry.options["calendars"]] == ["Schule 2"]


@pytest.mark.asyncio
async def test_events_command_checks_profile_and_range():
    from tests.test_runtime import Connection
    user = SimpleNamespace(id="u", is_admin=False)
    panel = SimpleNamespace(permits=lambda u: u is user, entry=SimpleNamespace(options={}))
    hass = SimpleNamespace(data={"dahoam": {"p": panel}})
    connection = Connection(user)
    await calendars.calendar_events.__wrapped__(hass, connection, {"id": 1, "profile_id": "p", "start": "x", "days": 7})
    await calendars.calendar_events.__wrapped__(hass, connection, {"id": 2, "profile_id": "p", "start": "2026-11-23", "days": 400})
    await calendars.calendar_events.__wrapped__(hass, Connection(object()), {"id": 3, "profile_id": "p", "start": "2026-11-23", "days": 7})
    assert [e[1] for e in connection.errors] == ["invalid_range", "invalid_range"]
    with patch.object(calendars, "events", AsyncMock(return_value={"events": []})) as events:
        await calendars.calendar_events.__wrapped__(hass, connection, {"id": 4, "profile_id": "p", "start": "2026-11-23", "days": 42})
    assert connection.results == [(4, {"events": []})] and events.await_args.args[3:] == (dt.date(2026, 11, 23), 42)


def writable_hass(features):
    def get(eid):
        if eid in features:
            return SimpleNamespace(attributes={"supported_features": features[eid], "friendly_name": eid})
        return None
    hass = SimpleNamespace(states=SimpleNamespace(get=get), data={})
    hass.config_entries = SimpleNamespace(async_update_entry=Mock(side_effect=lambda e, options: setattr(e, "options", options)))
    return hass


@pytest.mark.asyncio
async def test_default_calendar_requires_write_support_and_follows_removal():
    hass = writable_hass({"calendar.family": 7, "calendar.holidays": 0})
    panel = SimpleNamespace(entry=SimpleNamespace(entry_id="p", options={}))
    with patch.object(panel_page, "overview", AsyncMock(return_value={})), patch.object(panel_page, "check_feed", AsyncMock()):
        with pytest.raises(PageError, match="can’t take new events"):
            await panel_page.page_calendar.handler(hass, panel, {"calendar": {"type": "entity", "entity_id": "calendar.holidays", "default": True}, "calendar_id": ""})
        with pytest.raises(PageError, match="can’t take new events"):
            await panel_page.page_calendar.handler(hass, panel, {"calendar": {"type": "ics", "url": "https://x.invalid/a.ics", "name": "A", "default": True}, "calendar_id": ""})
        assert "calendars" not in panel.entry.options
        await panel_page.page_calendar.handler(hass, panel, {"calendar": {"type": "entity", "entity_id": "calendar.holidays"}, "calendar_id": ""})
        await panel_page.page_calendar.handler(hass, panel, {"calendar": {"type": "entity", "entity_id": "calendar.family", "default": True}, "calendar_id": ""})
        family = panel.entry.options["calendars"][1]
        assert panel.entry.options["default_calendar"] == family["id"]
        rows = panel_sources(hass, panel.entry)
        assert [r["default"] for r in rows] == [False, True]
        # A panel account without control on the default calendar sees it read-only.
        reader = SimpleNamespace(permissions=SimpleNamespace(check_entity=lambda eid, policy: policy == "read"))
        assert not any(r["default"] for r in panel_sources(hass, panel.entry, reader))
        await panel_page.page_calendar.handler(hass, panel, {"calendar": {"type": "entity", "entity_id": "calendar.family", "default": False}, "calendar_id": family["id"]})
        assert "default_calendar" not in panel.entry.options
        await panel_page.page_calendar.handler(hass, panel, {"calendar": {"type": "entity", "entity_id": "calendar.family", "default": True}, "calendar_id": family["id"]})
        await panel_page.page_calendar_delete.handler(hass, panel, {"calendar_id": family["id"]})
        assert "default_calendar" not in panel.entry.options


def test_create_payload_converts_panel_times():
    source = {"entity_id": "calendar.family"}
    timed = calendars.create_payload(source, {"title": " Arzt ", "start": "2026-11-24T09:30", "end": "2026-11-24T10:00", "all_day": False, "location": "Praxis"}, TZ)
    assert timed == {"entity_id": "calendar.family", "summary": "Arzt", "location": "Praxis",
                     "start_date_time": dt.datetime(2026, 11, 24, 9, 30, tzinfo=TZ), "end_date_time": dt.datetime(2026, 11, 24, 10, 0, tzinfo=TZ)}
    allday = calendars.create_payload(source, {"title": "Urlaub", "start": "2026-12-01", "end": "2026-12-03", "all_day": True}, TZ)
    assert allday["start_date"] == dt.date(2026, 12, 1) and allday["end_date"] == dt.date(2026, 12, 4)
    for bad in ({"title": "", "start": "2026-11-24", "end": "2026-11-24", "all_day": True},
                {"title": "x", "start": "2026-11-24T10:00", "end": "2026-11-24T09:00", "all_day": False},
                {"title": "x", "start": "2026-11-24", "end": "2026-11-24T09:00", "all_day": False},
                {"title": "x", "start": "2026-11-24", "end": "2026-11-23", "all_day": True}):
        with pytest.raises(ValueError):
            calendars.create_payload(source, bad, TZ)


@pytest.mark.asyncio
async def test_create_command_writes_only_to_a_writable_default_as_the_panel_user():
    from tests.test_runtime import Connection
    hass = writable_hass({"calendar.family": 1})
    hass.services = SimpleNamespace(async_call=AsyncMock())
    user = SimpleNamespace(id="u", permissions=SimpleNamespace(check_entity=lambda eid, policy: True))
    entry = SimpleNamespace(title="Hall", options={"calendars": [{"id": A, "type": "entity", "entity_id": "calendar.family", "name": "", "color": "cyan"}]})
    hass.data["dahoam"] = {"p": SimpleNamespace(permits=lambda u: u is user, entry=entry)}
    connection = Connection(user)
    connection.context = lambda msg: "ctx"
    msg = {"id": 1, "profile_id": "p", "title": "Arzt", "start": "2026-11-24T09:30", "end": "2026-11-24T10:00", "all_day": False, "location": ""}
    await calendars.calendar_create.__wrapped__(hass, connection, msg)
    assert connection.errors[-1][1] == "not_writable"
    entry.options["default_calendar"] = A
    await calendars.calendar_create.__wrapped__(hass, connection, dict(msg, id=2, end="2026-11-24T09:00"))
    assert connection.errors[-1][1] == "invalid_event"
    with patch.object(calendars.dt_util, "get_default_time_zone", return_value=TZ):
        await calendars.calendar_create.__wrapped__(hass, connection, dict(msg, id=3))
    call = hass.services.async_call.await_args
    assert call.args[:2] == ("calendar", "create_event") and call.kwargs == {"blocking": True, "context": "ctx"}
    assert connection.results == [(3, {"source": A})]
    hass.services.async_call.side_effect = RuntimeError("read only")
    await calendars.calendar_create.__wrapped__(hass, connection, dict(msg, id=4))
    assert connection.errors[-1][1] == "create_failed"


@pytest.mark.asyncio
async def test_default_picker_checks_write_support_and_can_clear():
    hass = writable_hass({"calendar.family": 1, "calendar.holidays": 0})
    calendars_ = [{"id": A, "type": "entity", "entity_id": "calendar.family", "name": "", "color": "cyan"},
                  {"id": B, "type": "entity", "entity_id": "calendar.holidays", "name": "", "color": "amber"}]
    panel = SimpleNamespace(entry=SimpleNamespace(entry_id="p", options={"calendars": calendars_}))
    with patch.object(panel_page, "overview", AsyncMock(return_value={})):
        with pytest.raises(PageError, match="can’t take new events"):
            await panel_page.page_calendar_default.handler(hass, panel, {"calendar_id": B})
        with pytest.raises(PageError, match="no longer exists"):
            await panel_page.page_calendar_default.handler(hass, panel, {"calendar_id": "c" * 32})
        await panel_page.page_calendar_default.handler(hass, panel, {"calendar_id": A})
        assert panel.entry.options["default_calendar"] == A
        await panel_page.page_calendar_default.handler(hass, panel, {"calendar_id": ""})
        assert "default_calendar" not in panel.entry.options and panel.entry.options["calendars"] == calendars_


@pytest.mark.asyncio
async def test_birthday_rules_are_per_panel_and_match_only_synced_all_day_names():
    hass, panel = page({"calendars": [{"id": A, "type": "entity", "entity_id": "calendar.family", "name": "Family"}]})
    save = panel_page.page_birthday.handler
    with patch.object(panel_page, "overview", AsyncMock(return_value={})):
        await save(hass, panel, {"birthday": {"name": "  Lea  Müller ", "theme": "teddy"}})
        for name, theme in [("Lea Müller", "fireworks"), ("", "teddy"), ("🎂 Lea", "teddy"), ("Mia", "invalid")]:
            with pytest.raises(PageError):
                await save(hass, panel, {"birthday": {"name": name, "theme": theme}})
        assert panel.entry.options["birthdays"] == [{"name": "Lea Müller", "theme": "teddy"}]
        items = [{"summary": title, "start": "2026-10-26", "end": "2026-10-27"} for title in
                 ("🎂 LEA Müller", "🎂\ufe0f Lea  Müller", "🎂 Lea Müller Junior", "Lea Müller", "🎂 Mia")]
        items.append({"summary": "🎂 Lea Müller", "start": "2026-10-26T14:00", "end": "2026-10-26T15:00"})
        hass.config = SimpleNamespace(time_zone="Europe/Berlin")
        hass.services = SimpleNamespace(async_call=AsyncMock(return_value={"calendar.family": {"events": items}}))
        with patch.object(calendars.dt_util, "get_default_time_zone", return_value=TZ):
            result = await calendars.events(hass, panel.entry, None, dt.date(2026, 10, 26), 7)
        assert len(result["events"]) == 6
        matches = [row for row in result["events"] if "birthday" in row]
        assert len(matches) == 2 and all(row["all_day"] and row["birthday"] == {"name": "Lea", "theme": "teddy"}
                                          for row in matches)
        await save(hass, panel, {"previous": "Lea Müller", "birthday": {"name": "Mia", "theme": "fireworks"}})
        assert panel.entry.options["birthdays"] == [{"name": "Mia", "theme": "fireworks"}]
        await save(hass, panel, {"previous": "Mia", "remove": True})
        assert not panel.entry.options["birthdays"] and panel.entry.options["calendars"]
