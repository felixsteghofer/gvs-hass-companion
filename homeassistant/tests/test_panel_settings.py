"""Mirrored panel settings: validation, sync lifecycle, nudges and entities (synthetic data only)."""
import asyncio
from types import SimpleNamespace
from unittest.mock import Mock, patch

import pytest
from homeassistant.core import HomeAssistant
from homeassistant.exceptions import HomeAssistantError

from custom_components.dahoam import Panel
from custom_components.dahoam.const import DOMAIN
from custom_components.dahoam.panel_settings import HOLIDAY_KEYS, MAX_MISSES, SETTINGS, settings_sync, valid
from custom_components.dahoam.number import SettingNumber
from custom_components.dahoam.select import SettingSelect
from custom_components.dahoam.switch import SettingSwitch
from test_runtime import Connection

REPORT = {"display.screensaver": False, "display.timeout_seconds": 0, "display.wake_on_approach": True, "display.sensitivity": "normal",
          "display.holiday_christmas": True, "display.holiday_easter": True,
          "display.holiday_new_year_eve": True, "display.holiday_new_year": True,
          "appearance.dark_mode": False, "appearance.ui_scale": 125, "rotary.reverse": False, "rotary.counts_per_step": 1, "rotary.step_multiplier": 1,
          "lighting.indicators": False, "lighting.ambient": False, "lighting.follow_state": True, "lighting.night": True,
          "lighting.brightness": 20, "lighting.night_brightness": 5, "lighting.standby_brightness": 2,
          "lighting.night_start": 22, "lighting.night_end": 7}


def test_the_mirrored_keys_match_the_panel_app():
    import re
    from pathlib import Path
    java = (Path(__file__).resolve().parents[2] / "apps/dahoam-native/src/org/example/dahoam/PanelSettings.java").read_text()
    assert set(re.findall(r'new Key\("([a-z_.]+)"', java)) == set(SETTINGS) | HOLIDAY_KEYS == set(REPORT)


@pytest.mark.parametrize("key,value,ok", [
    ("display.timeout_seconds", 120, True), ("display.timeout_seconds", 45, True), ("display.timeout_seconds", 5, False),
    ("display.timeout_seconds", True, False), ("display.sensitivity", "high", True), ("display.sensitivity", "max", False),
    ("rotary.counts_per_step", 4, True), ("rotary.counts_per_step", 3, False), ("lighting.brightness", 100, True),
    ("lighting.brightness", 101, False), ("lighting.brightness", 20.5, False), ("lighting.night_end", 23, True),
    ("appearance.dark_mode", 1, False), ("appearance.ui_scale", 140, True), ("appearance.ui_scale", 130, False),
    ("unknown.key", 1, False)])
def test_values_are_validated_per_key(key, value, ok):
    assert valid(key, value) is ok


def setup(hass):
    panel = Panel(hass, SimpleNamespace(entry_id="p", title="Hall", options={}, data={"user_id": "owner"}))
    hass.data[DOMAIN] = {"p": panel}
    user = SimpleNamespace(id="owner", is_admin=False)
    connection = Connection(user)
    connection.subscriptions[7] = lambda: None
    panel._sessions.add(object())  # connected
    return panel, connection


@pytest.mark.asyncio
async def test_sync_reports_values_and_settles_or_retires_changes(tmp_path):
    hass = HomeAssistant(str(tmp_path))
    try:
        panel, connection = setup(hass)
        settings_sync(hass, connection, {"id": 1, "profile_id": "p", "subscription": 7, "values": dict(REPORT, **{"evil.key": 1, "lighting.brightness": 500})})
        assert connection.results[-1][1] == {"desired": {}}
        assert "evil.key" not in panel.settings.reported and "lighting.brightness" not in panel.settings.reported
        assert panel.settings.available
        panel.settings.request("appearance.dark_mode", True)
        assert connection.events[-1] == (7, {"kind": "settings"}) and panel.settings.value("appearance.dark_mode") is True
        settings_sync(hass, connection, {"id": 2, "profile_id": "p", "subscription": 7, "values": REPORT})
        assert connection.results[-1][1] == {"desired": {"appearance.dark_mode": True}}
        settings_sync(hass, connection, {"id": 3, "profile_id": "p", "subscription": 7, "values": dict(REPORT, **{"appearance.dark_mode": True})})
        assert connection.results[-1][1] == {"desired": {}} and not panel.settings.pending
        # A change the panel keeps refusing is dropped after a few reports.
        panel.settings.request("display.sensitivity", "high")
        for n in range(MAX_MISSES + 1):
            settings_sync(hass, connection, {"id": 10 + n, "profile_id": "p", "subscription": 7, "values": REPORT})
        assert not panel.settings.pending and panel.settings.value("display.sensitivity") == "normal"
        with pytest.raises(ValueError):
            panel.settings.request("display.sensitivity", "max")
        # Without a live subscription or permission, nothing is accepted.
        settings_sync(hass, connection, {"id": 20, "profile_id": "p", "subscription": 99, "values": REPORT})
        assert connection.errors[-1][1] == "invalid_subscription"
        stranger = Connection(SimpleNamespace(id="other", is_admin=False)); stranger.subscriptions[7] = lambda: None
        settings_sync(hass, stranger, {"id": 21, "profile_id": "p", "subscription": 7, "values": REPORT})
        assert stranger.errors[-1][1] == "profile_unavailable"
    finally:
        await hass.async_stop(force=True)


@pytest.mark.asyncio
async def test_no_nudge_without_a_synced_session_and_unavailable_when_offline(tmp_path):
    hass = HomeAssistant(str(tmp_path))
    try:
        panel, connection = setup(hass)
        assert not panel.settings.available
        with pytest.raises(ValueError, match="not connected"):
            panel.settings.request("appearance.dark_mode", True)
        settings_sync(hass, connection, {"id": 1, "profile_id": "p", "subscription": 7, "values": REPORT})
        connection.subscriptions.clear()  # stream closed: the old app session is gone
        panel.settings.request("appearance.dark_mode", True)
        assert connection.events == []
        panel._sessions.clear()
        assert not panel.settings.available
    finally:
        await hass.async_stop(force=True)


@pytest.mark.asyncio
async def test_calendar_holidays_are_independent_and_require_panel_support(tmp_path):
    from custom_components.dahoam.panel_page import PageError, page_holiday
    from custom_components.dahoam.settings_entities import keys

    hass = HomeAssistant(str(tmp_path))
    try:
        panel, connection = setup(hass)
        assert not HOLIDAY_KEYS.intersection(keys("switch"))
        panel.settings.report(connection, 7, {"display.screensaver": True})
        with pytest.raises(PageError):
            await page_holiday.handler(hass, panel, {"holiday": "christmas", "enabled": False})
        panel.settings.report(connection, 7, REPORT)
        with patch("custom_components.dahoam.panel_page.overview"):
            for key in HOLIDAY_KEYS:
                assert not valid(key, 1)
                await page_holiday.handler(hass, panel, {"holiday": key.removeprefix("display.holiday_"), "enabled": False})
                assert panel.settings.report(connection, 7, REPORT) == {key: False}
                assert panel.settings.report(connection, 7, {**REPORT, key: False}) == {}
                assert panel.settings.value(key) is False
                assert all(panel.settings.value(k) for k in HOLIDAY_KEYS - {key})
                panel.settings.report(connection, 7, REPORT)
    finally:
        await hass.async_stop(force=True)


@pytest.mark.asyncio
async def test_entities_show_and_request_values(tmp_path):
    hass = HomeAssistant(str(tmp_path))
    try:
        panel, connection = setup(hass)
        dark, brightness, timeout = SettingSwitch(panel, "appearance.dark_mode"), SettingNumber(panel, "lighting.brightness"), SettingSelect(panel, "display.timeout_seconds")
        assert not dark.available and dark.entity_category == "config"
        settings_sync(hass, connection, {"id": 1, "profile_id": "p", "subscription": 7, "values": dict(REPORT, **{"display.timeout_seconds": 45})})
        assert dark.available and dark.is_on is False and brightness.native_value == 20 and brightness.native_unit_of_measurement == "%"
        assert timeout.current_option == "45 seconds" and "45 seconds" in timeout.options and "Never" in timeout.options
        await dark.async_turn_on()
        await brightness.async_set_native_value(35.0)
        await timeout.async_select_option("5 minutes")
        assert panel.settings.pending == {"appearance.dark_mode": True, "lighting.brightness": 35, "display.timeout_seconds": 300}
        assert dark.is_on is True and dark.extra_state_attributes == {"pending": True} and timeout.current_option == "5 minutes"
        with pytest.raises(HomeAssistantError):
            await timeout.async_select_option("Forever")
        assert SettingNumber(panel, "lighting.night_start").native_unit_of_measurement == "h"
    finally:
        await hass.async_stop(force=True)


@pytest.mark.asyncio
async def test_birthday_preview_is_live_and_acknowledged_only_by_target(tmp_path):
    from custom_components.dahoam import panel_page
    from custom_components.dahoam.panel_settings import birthday_result

    hass = HomeAssistant(str(tmp_path))
    try:
        panel, connection = setup(hass)
        rule = {"name": "Lea Müller", "theme": "teddy"}
        panel.entry.options = {"birthdays": [rule]}
        preview = panel_page.page_birthday_preview.handler
        with pytest.raises(panel_page.PageError, match="offline"):
            await preview(hass, panel, rule)
        sync = {"id": 1, "profile_id": "p", "subscription": 7, "values": REPORT}
        settings_sync(hass, connection, sync)
        with pytest.raises(panel_page.PageError, match="Update the panel"):
            await preview(hass, panel, rule)
        settings_sync(hass, connection, dict(sync, values=dict(REPORT, birthday_preview=True)))
        assert panel.settings.reported == REPORT and not connection.events
        with pytest.raises(panel_page.PageError, match="changed"):
            await preview(hass, panel, dict(rule, theme="fireworks"))
        from unittest.mock import AsyncMock
        with patch.object(panel_page, "overview", AsyncMock(return_value={})):
            for shown in (True, False):
                task = asyncio.create_task(preview(hass, panel, rule))
                await asyncio.sleep(0)
                subscription, event = connection.events[-1]
                assert subscription == 7
                assert event == {"kind": "birthday_preview", "request": event["request"], "profile_id": "p",
                                 "name": "Lea", "theme": "teddy"}
                msg = {"id": 2, "subscription": 7, "profile_id": "p", "request": event["request"], "shown": shown}
                birthday_result(hass, Connection(connection.user), msg)
                birthday_result(hass, connection, dict(msg, request="stale"))
                assert not panel.settings.preview_request[3].done()
                with pytest.raises(panel_page.PageError, match="still responding"):
                    await preview(hass, panel, rule)
                birthday_result(hass, connection, msg)
                if shown:
                    await task
                else:
                    with pytest.raises(panel_page.PageError, match="busy"):
                        await task
                assert panel.settings.preview_request is None
        connection.subscriptions.clear()
        with pytest.raises(panel_page.PageError, match="offline"):
            await preview(hass, panel, rule)
        assert not panel.settings.pending and panel.entry.options == {"birthdays": [rule]}
    finally:
        await hass.async_stop(force=True)


@pytest.mark.asyncio
async def test_holiday_preview_needs_live_support_and_leaves_settings_alone(tmp_path):
    from custom_components.dahoam import panel_page
    from custom_components.dahoam.panel_settings import HOLIDAYS, birthday_result

    hass = HomeAssistant(str(tmp_path))
    try:
        panel, connection = setup(hass)
        preview = panel_page.page_holiday_preview.handler
        request = {"holiday": "christmas"}
        with pytest.raises(panel_page.PageError, match="offline"):
            await preview(hass, panel, request)
        values = {**REPORT, **dict.fromkeys(HOLIDAY_KEYS, False)}
        sync = {"id": 1, "profile_id": "p", "subscription": 7, "values": dict(values, birthday_preview=True)}
        settings_sync(hass, connection, sync)
        with pytest.raises(panel_page.PageError, match="Update the panel"):
            await preview(hass, panel, request)
        sync["values"]["holiday_preview"] = True
        settings_sync(hass, connection, sync)
        with pytest.raises(panel_page.PageError, match="Choose a holiday"):
            await preview(hass, panel, {"holiday": "invalid"})
        assert not connection.events
        with patch.object(panel_page, "overview"):
            for name in HOLIDAYS:
                task = asyncio.create_task(preview(hass, panel, {"holiday": name}))
                await asyncio.sleep(0)
                subscription, event = connection.events[-1]
                assert subscription == 7 and event == {"kind": "holiday_preview", "holiday": name,
                                                       "profile_id": "p", "request": event["request"]}
                with pytest.raises(ValueError, match="still responding"):
                    await panel.settings.preview_birthday({"name": "Lea", "theme": "teddy"})
                birthday_result(hass, connection, {"id": 2, "subscription": 7, "profile_id": "p",
                                                    "request": event["request"], "shown": True})
                await task
        assert panel.settings.reported == values and not panel.settings.pending
        assert not panel.entry.options and panel.settings.preview_request is None
    finally:
        await hass.async_stop(force=True)


@pytest.mark.asyncio
async def test_sip_editor_requires_current_profile_and_never_returns_passwords(tmp_path):
    from custom_components.dahoam.panel_page import PageError, page_sip
    from custom_components.dahoam.sip import sip_result

    hass = HomeAssistant(str(tmp_path))
    try:
        panel, connection = setup(hass)
        edit = page_sip.handler
        with pytest.raises(PageError, match="offline"):
            await edit(hass, panel, {})
        sync = {"id": 1, "profile_id": "p", "subscription": 7, "values": REPORT}
        settings_sync(hass, connection, sync)
        with pytest.raises(PageError, match="profile"):
            await edit(hass, panel, {})
        connection.subscriptions[7].sip_panel = panel
        with pytest.raises(PageError, match="Update"):
            await edit(hass, panel, {})
        settings_sync(hass, connection, dict(sync, values=dict(REPORT, sip_editor=True)))
        account = dict(enabled=False, register=True, name="", domain="", username="", auth_user="", realm="",
                       proxy="", port=5060, transport="UDP", expires=600)
        config = dict(enabled=False, revision="first", local_port=5060, local_tls_port=5061, ice=False, stun="",
                      accounts=[dict(account, has_password=True), dict(account, has_password=False)])
        draft = dict(config, accounts=[dict(account, password="", clear_password=False) for _ in range(2)])
        with pytest.raises(PageError, match="Reload"):
            await edit(hass, panel, {"config": draft})
        for result in (draft, config):
            task = asyncio.create_task(edit(hass, panel, {}))
            await asyncio.sleep(0)
            subscription, event = connection.events[-1]
            assert subscription == 7 and event["kind"] == "sip" and "config" not in event
            msg = dict(id=2, subscription=7, profile_id="p", request=event["request"], result=result)
            sip_result(hass, Connection(connection.user), msg)
            sip_result(hass, connection, dict(msg, request="wrong"))
            assert not panel.settings.sip_pending[3].done()
            sip_result(hass, connection, msg)
            if result is draft:
                with pytest.raises(PageError, match="Incomplete"):
                    await task
            else:
                assert await task == config
        with pytest.raises(PageError, match="local_port"):
            await edit(hass, panel, {"config": dict(draft, local_port=1)})
        assert panel.settings.reported == REPORT and panel.settings.sip_pending is None
        assert not panel.settings.pending and not panel.entry.options
    finally:
        await hass.async_stop(force=True)
