import asyncio
from types import SimpleNamespace
from unittest.mock import AsyncMock, patch

import pytest
from homeassistant.core import HomeAssistant
from homeassistant.exceptions import HomeAssistantError

from custom_components.dahoam import Panel
from custom_components.dahoam.const import DOMAIN
from custom_components.dahoam.audio import audio_subscribe, audio_status, audio_url
from custom_components.dahoam.media_player import PanelAudio
from test_runtime import Connection


def setup(hass):
    entry = SimpleNamespace(entry_id="p", title="Panel", options={}, data={"user_id": "owner"})
    panel = Panel(hass, entry)
    hass.data[DOMAIN] = {"p": panel}
    connection = Connection(SimpleNamespace(id="owner", is_admin=False))
    return panel, connection


def subscribe(hass, connection, request=1):
    audio_subscribe(hass, connection, {"id": request, "profile_id": "p", "protocol": 1})


def status(hass, connection, **values):
    audio_status(hass, connection, {"id": 2, "profile_id": "p", "subscription": 1,
        "state": "idle", "volume": .5, "muted": False, "test_mode": False, "error": False, **values})


@pytest.mark.asyncio
async def test_registration_status_acknowledgement_and_disconnect(tmp_path):
    hass = HomeAssistant(str(tmp_path))
    try:
        panel, connection = setup(hass)
        entity = PanelAudio(panel)
        assert not entity.available
        subscribe(hass, connection)
        assert not entity.available
        status(hass, connection)
        assert entity.available and entity.state == "idle" and entity.volume_level == .5
        task = asyncio.create_task(panel.audio.command("play_media", url="https://example.invalid/bell.wav"))
        await asyncio.sleep(0)
        command = connection.events[-1][1]
        assert command["action"] == "play_media" and entity.state == "idle"
        status(hass, connection, command_id=command["command_id"], state="buffering")
        await task
        assert entity.state == "buffering"
        pending = asyncio.create_task(panel.audio.command("stop"))
        await asyncio.sleep(0)
        connection.subscriptions[1]()
        with pytest.raises(HomeAssistantError, match="disconnected"):
            await pending
        assert not entity.available and not panel.audio.pending
        with pytest.raises(HomeAssistantError, match="unavailable"):
            await panel.audio.command("play")
    finally:
        panel.audio.disconnect()
        await hass.async_stop()


@pytest.mark.asyncio
async def test_owner_session_guards_stale_cleanup_and_test_mode(tmp_path):
    hass = HomeAssistant(str(tmp_path))
    try:
        panel, connection = setup(hass)
        stranger = Connection(SimpleNamespace(id="stranger", is_admin=False))
        subscribe(hass, stranger)
        assert stranger.errors and panel.audio.connection is None
        subscribe(hass, connection)
        duplicate = Connection(connection.user)
        subscribe(hass, duplicate)
        assert duplicate.errors[-1][1] == "receiver_busy"
        status(hass, duplicate, state="playing")
        assert panel.audio.state == {}
        status(hass, connection, volume=float("nan"))
        assert connection.errors[-1][1] == "invalid_status"
        status(hass, connection, test_mode=True)
        with pytest.raises(HomeAssistantError, match="test mode"):
            await panel.audio.command("play")
        assert not connection.events
        old_cancel = connection.subscriptions[1]
        panel.audio.disconnect()  # lease expiration
        subscribe(hass, duplicate)
        status(hass, duplicate)
        old_cancel()
        assert panel.audio.connection is duplicate
        panel.entry.options = {"user_id": "someone_else"}
        assert not panel.audio.available
    finally:
        panel.audio.disconnect()
        await hass.async_stop()


@pytest.mark.asyncio
async def test_negative_ack_timeout_and_pending_bound(tmp_path):
    hass = HomeAssistant(str(tmp_path))
    try:
        panel, connection = setup(hass)
        subscribe(hass, connection)
        status(hass, connection)
        task = asyncio.create_task(panel.audio.command("pause"))
        await asyncio.sleep(0)
        status(hass, connection, command_id=1, error=True)
        with pytest.raises(HomeAssistantError, match="rejected"):
            await task
        # Run the actual timeout path without a ten-second test delay.
        original = asyncio.timeout
        with patch("custom_components.dahoam.audio.asyncio.timeout", lambda _: original(.001)):
            with pytest.raises(HomeAssistantError, match="no retry"):
                await panel.audio.command("stop")
        assert not panel.audio.pending
        tasks = [asyncio.create_task(panel.audio.command("pause")) for _ in range(8)]
        await asyncio.sleep(0)
        with pytest.raises(HomeAssistantError, match="busy"):
            await panel.audio.command("pause")
        panel.audio.disconnect()
        await asyncio.gather(*tasks, return_exceptions=True)
        assert len(connection.events) == 10
    finally:
        panel.audio.disconnect()
        await hass.async_stop()


@pytest.mark.asyncio
async def test_media_sources_audio_only_and_controls(tmp_path):
    hass = HomeAssistant(str(tmp_path))
    panel, _ = setup(hass)
    entity = PanelAudio(panel)
    entity.hass = hass
    entity.entity_id = "media_player.panel_audio"
    panel.audio.command = AsyncMock()
    try:
        with patch("custom_components.dahoam.media_player.async_process_play_media_url", side_effect=lambda hass, url: url), patch(
            "custom_components.dahoam.media_player.media_source.async_resolve_media", AsyncMock(return_value=SimpleNamespace(url="https://example.invalid/a.wav", mime_type="audio/wav"))) as resolve:
            await entity.async_play_media("music", "media-source://media_source/local/a.wav")
            resolve.assert_awaited_once_with(hass, "media-source://media_source/local/a.wav", entity.entity_id)
            panel.audio.command.assert_awaited_once_with("play_media", url="https://example.invalid/a.wav")
            for kind, url, options in [("video/mp4", "https://example.invalid/a.mp4", {}), ("music", "file:///a", {}), ("music", "https://example.invalid/a", {"announce": True}), ("music", "https://example.invalid/a", {"enqueue": "add"})]:
                with pytest.raises(HomeAssistantError):
                    await entity.async_play_media(kind, url, **options)
        await entity.async_media_play()
        await entity.async_media_pause()
        await entity.async_media_stop()
        await entity.async_set_volume_level(.3)
        await entity.async_mute_volume(True)
        assert panel.audio.command.await_count == 6
    finally:
        await hass.async_stop()


@pytest.mark.parametrize("url,expected", [
    ("https://example.invalid/a.mp3?signed=example", True),
    ("file:///a", False), ("http://u:p@example.invalid/a", False),
    ("https://example.invalid/a#x", False), ("http://example.invalid/\n", False),
    ("http://[", False),
])
def test_audio_url(url, expected):
    assert audio_url(url) is expected


@pytest.mark.asyncio
async def test_profile_setup_unload_and_revocation():
    from unittest.mock import Mock
    from custom_components.dahoam import async_setup_entry, async_unload_entry, options_changed
    entry = SimpleNamespace(entry_id="p", title="Panel", options={"sync_targets": {}},
        data={"user_id": "owner"}, add_update_listener=Mock(), async_on_unload=Mock())
    audio = SimpleNamespace(disconnect=Mock(), connection=object(), user=SimpleNamespace(id="owner"))
    panel = SimpleNamespace(load=AsyncMock(), registry=lambda: ({}, {}, {}), audio=audio, leds=SimpleNamespace(connection=None, disconnect=Mock()), camera=SimpleNamespace(connection=None, disconnect=Mock()), bell=SimpleNamespace(connection=None, disconnect=Mock()),
        permits=lambda user: False, stop_offline_timer=Mock(), clear_previous_account_inventory=Mock())
    hass = SimpleNamespace(data={}, config_entries=SimpleNamespace(
        async_update_entry=Mock(), async_forward_entry_setups=AsyncMock(), async_unload_platforms=AsyncMock(return_value=False)))
    with patch("custom_components.dahoam.Panel", return_value=panel), patch("custom_components.dahoam.async_dispatcher_send"), \
         patch("custom_components.dahoam.health.setup_panel_health", return_value=Mock()) as health:
        assert await async_setup_entry(hass, entry)
        hass.config_entries.async_forward_entry_setups.assert_awaited_once_with(entry, ["media_player", "light", "camera", "binary_sensor", "update", "switch", "number", "select"])
        assert not await async_unload_entry(hass, entry)
        assert hass.data[DOMAIN]["p"] is panel
        audio.disconnect.assert_not_called()
        await options_changed(hass, entry)
        audio.disconnect.assert_called_once()
        hass.config_entries.async_unload_platforms.return_value = True
        assert await async_unload_entry(hass, entry)
        assert "p" not in hass.data[DOMAIN]
        assert audio.disconnect.call_count == 2
        panel.stop_offline_timer.assert_called_once()
        health.assert_called_once_with(hass, panel)


@pytest.mark.asyncio
async def test_expiry_and_heartbeat_cancel_previous_timer(tmp_path):
    hass = HomeAssistant(str(tmp_path))
    try:
        panel, connection = setup(hass)
        from unittest.mock import Mock
        timers = []
        def schedule(hass, delay, callback):
            cancel = Mock()
            timers.append((delay, callback, cancel))
            return cancel
        with patch("custom_components.dahoam.audio.async_call_later", schedule):
            subscribe(hass, connection)
            assert timers[0][0] == 45
            status(hass, connection)
            timers[0][2].assert_called_once()
            assert panel.audio.available
            timers[-1][1](None)
            assert not panel.audio.available and not panel.audio.state
            status(hass, connection, state="playing")
            assert connection.errors[-1][1] == "receiver_unavailable"
    finally:
        panel.audio.disconnect()
        await hass.async_stop()
