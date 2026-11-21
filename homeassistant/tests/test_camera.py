import asyncio
import base64
from types import SimpleNamespace
from unittest.mock import patch

import pytest
from homeassistant.core import HomeAssistant
from homeassistant.exceptions import HomeAssistantError
from custom_components.dahoam import Panel
from custom_components.dahoam.const import DOMAIN
from custom_components.dahoam.camera import PanelCamera, IDLE_IMAGE
from custom_components.dahoam.cameras import camera_subscribe, camera_status, camera_frame, MAX_JPEG
from custom_components.dahoam.media_player import PanelAudio
from test_runtime import Connection

JPEG = b'\xff\xd8test\xff\xd9'


def setup(hass):
    panel = Panel(hass, SimpleNamespace(entry_id='p', title='Panel', options={}, data={'user_id':'owner'}))
    hass.data[DOMAIN] = {'p':panel}
    connection = Connection(SimpleNamespace(id='owner', is_admin=False))
    camera_subscribe(hass, connection, {'id':1,'profile_id':'p','protocol':1})
    camera_status(hass, connection, {'id':2,'profile_id':'p','subscription':1,
        'ready':True,'test_mode':False,'active':False,'error':False})
    return panel, connection


def event(connection):
    return connection.events[-1][1]


@pytest.mark.asyncio
async def test_idle_thumbnails_do_not_open_capture(tmp_path):
    hass = HomeAssistant(str(tmp_path))
    panel = None
    try:
        panel, connection = setup(hass)
        entity = PanelCamera(panel)
        assert entity.device_info == PanelAudio(panel).device_info
        for _ in range(20):
            assert await entity.async_camera_image() == IDLE_IMAGE
        assert not connection.events and not entity.is_streaming
        assert not panel.camera.viewers and panel.camera.frame is None
    finally:
        if panel: panel.camera.disconnect()
        await hass.async_stop()


@pytest.mark.asyncio
async def test_shared_capture_last_viewer_stop_and_no_saved_frame(tmp_path):
    hass = HomeAssistant(str(tmp_path))
    panel = None
    try:
        panel, c = setup(hass)
        r = panel.camera
        async with r.viewer():
            stream = r.stream_id
            assert event(c)['action'] == 'start'
            async with r.viewer():
                assert len(c.events) == 1 and len(r.viewers) == 2
                r.accept_frame(stream, 0, base64.b64encode(JPEG).decode())
                version, image = await r.next_frame(-1, stream)
                assert image == JPEG
                r.renew()
                assert event(c)['action'] == 'renew'
            assert len(r.viewers) == 1 and event(c)['action'] != 'stop'
        assert event(c)['action'] == 'stop' and not r.viewers
        assert r.frame is None and not r.stream_id and r.renewal is None
        camera_frame(hass,c,{'id':6,'profile_id':'p','subscription':1,
            'stream_id':stream,'sequence':1,'jpeg':base64.b64encode(JPEG).decode()})
        assert not c.errors and r.available and r.frame is None
        async with r.viewer():
            assert r.stream_id != stream
            r.accept_frame(r.stream_id, 0, base64.b64encode(JPEG).decode())
            assert r.frame == JPEG
        with pytest.raises(HomeAssistantError):
            r.accept_frame(stream, 1, base64.b64encode(JPEG).decode())
    finally:
        if panel: panel.camera.disconnect()
        await hass.async_stop()


@pytest.mark.asyncio
async def test_disconnect_rejects_old_stream_and_wakes_waiter(tmp_path):
    hass = HomeAssistant(str(tmp_path))
    panel = None
    try:
        panel, c = setup(hass)
        r = panel.camera
        async with r.viewer():
            old = r.stream_id
            waiter = asyncio.create_task(r.next_frame(-1, old))
            await asyncio.sleep(0)
            r.disconnect()
            with pytest.raises(HomeAssistantError):
                await asyncio.wait_for(waiter, 1)
        assert not r.available and r.frame is None
    finally:
        if panel: panel.camera.disconnect()
        await hass.async_stop()


@pytest.mark.asyncio
async def test_frame_bounds_identity_order_and_test_mode(tmp_path):
    hass = HomeAssistant(str(tmp_path))
    panel = None
    try:
        panel, c = setup(hass)
        r = panel.camera
        async with r.viewer():
            for stream, sequence, data in [('wrong',0,'x'), (r.stream_id,False,'x'),
                    (r.stream_id,0,'!'), (r.stream_id,0,base64.b64encode(b'no JPEG').decode()),
                    (r.stream_id,0,'A'*(MAX_JPEG*2))]:
                with pytest.raises(HomeAssistantError):
                    r.accept_frame(stream, sequence, data)
            r.accept_frame(r.stream_id, 0, base64.b64encode(JPEG).decode())
            with pytest.raises(HomeAssistantError):
                r.accept_frame(r.stream_id, 0, base64.b64encode(JPEG).decode())
            bad = Connection(SimpleNamespace(id='other',is_admin=False))
            camera_frame(hass,bad,{'id':4,'profile_id':'p','subscription':1,
                'stream_id':r.stream_id,'sequence':1,'jpeg':base64.b64encode(JPEG).decode()})
            assert bad.errors and r.frame_sequence == 0
            camera_status(hass,c,{'id':5,'profile_id':'p','subscription':1,
                'ready':True,'test_mode':True,'active':False,'error':False})
            assert not r.available and not r.viewers and r.frame is None
        with pytest.raises(HomeAssistantError):
            async with r.viewer():
                raise AssertionError('Test mode opened capture')
    finally:
        if panel: panel.camera.disconnect()
        await hass.async_stop()


@pytest.mark.asyncio
async def test_cancelled_http_viewer_stops_capture(tmp_path):
    hass = HomeAssistant(str(tmp_path))
    panel = None
    try:
        panel, c = setup(hass)
        task = asyncio.create_task(PanelCamera(panel).handle_async_mjpeg_stream(SimpleNamespace()))
        await asyncio.sleep(0)
        assert panel.camera.viewers
        task.cancel()
        with pytest.raises(asyncio.CancelledError):
            await task
        assert not panel.camera.viewers and event(c)['action'] == 'stop'
    finally:
        if panel: panel.camera.disconnect()
        await hass.async_stop()


@pytest.mark.asyncio
async def test_duplicate_source_and_old_cancel_cannot_replace_current_source(tmp_path):
    hass = HomeAssistant(str(tmp_path))
    panel = None
    try:
        panel, first = setup(hass)
        old_cancel = first.subscriptions[1]
        second = Connection(SimpleNamespace(id='owner',is_admin=False))
        camera_subscribe(hass,second,{'id':10,'profile_id':'p','protocol':1})
        assert second.errors and panel.camera.connection is first
        camera_status(hass,first,{'id':7,'profile_id':'p','subscription':99,
            'ready':False,'test_mode':True,'active':False,'error':True})
        assert first.errors and panel.camera.available
        panel.camera.disconnect()
        camera_subscribe(hass,second,{'id':11,'profile_id':'p','protocol':1})
        old_cancel()
        assert panel.camera.connection is second and panel.camera.subscription == 11
    finally:
        if panel: panel.camera.disconnect()
        await hass.async_stop()


@pytest.mark.asyncio
async def test_profile_access_revocation_stops_existing_viewers(tmp_path):
    from custom_components.dahoam import options_changed
    hass = HomeAssistant(str(tmp_path))
    panel = None
    try:
        panel, c = setup(hass)
        async with panel.camera.viewer():
            panel.entry.data['user_id'] = 'different-owner'
            await options_changed(hass,panel.entry)
            assert not panel.camera.available and not panel.camera.viewers
            assert panel.camera.frame is None and event(c)['action'] == 'stop'
    finally:
        if panel: panel.camera.disconnect()
        await hass.async_stop()
