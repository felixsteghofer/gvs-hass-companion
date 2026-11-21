import asyncio
from types import SimpleNamespace
from unittest.mock import patch
import pytest
import probatio as vol
from homeassistant.core import HomeAssistant
from homeassistant.exceptions import HomeAssistantError
from custom_components.dahoam import Panel
from custom_components.dahoam.const import DOMAIN
from custom_components.dahoam.leds import LIGHT_IDS, EFFECTS, STATUS_SCHEMA, leds_subscribe, leds_status
from custom_components.dahoam.light import PanelLight, async_setup_entry
from custom_components.dahoam.media_player import PanelAudio
from test_runtime import Connection


def setup(hass):
    panel = Panel(hass, SimpleNamespace(entry_id='p', title='Panel', options={}, data={'user_id':'owner'}))
    hass.data[DOMAIN]={'p':panel}
    connection=Connection(SimpleNamespace(id='owner',is_admin=False))
    return panel,connection


def subscribe(hass,connection):
    leds_subscribe(hass,connection,{'id':1,'profile_id':'p','protocol':1})


def status(hass,connection,**extra):
    data={'profile_id':'p','subscription':1,'ready':True,'test_mode':False,'error':False,
          'lights':[{'light_id':i,'on':None,'brightness':0,'rgb':[255,255,255],'effect':'Panel default','applied':False} for i in LIGHT_IDS]}
    data.update(extra)
    leds_status(hass,connection,{'id':2,**data})


@pytest.mark.asyncio
async def test_entities_share_device_and_optional_pixels(tmp_path):
    hass=HomeAssistant(str(tmp_path))
    try:
        panel,c=setup(hass)
        entities=[]
        await async_setup_entry(hass,panel.entry,entities.extend)
        assert len(entities)==35
        assert len({e.unique_id for e in entities})==35
        assert sum(e.entity_registry_enabled_default for e in entities)==5
        assert all(e.device_info==PanelAudio(panel).device_info for e in entities)
        assert {e.unique_id: e.name for e in entities[:5]} == {
            "p_led_button_1": "Button top",
            "p_led_button_2": "Button right",
            "p_led_button_3": "Button bottom",
            "p_led_button_4": "Button left",
            "p_led_ambient": "Ambient",
        }
        entity=entities[0]
        assert not entity.available
        subscribe(hass,c);status(hass,c)
        assert entity.available and entity.is_on is None and entity.brightness is None
        rows=panel.leds.lights.copy()
        rows['button_1']={**rows['button_1'],'on':True,'brightness':64,'rgb':[255,0,0],'applied':True}
        status(hass,c,lights=list(rows.values()))
        assert entity.is_on and entity.rgb_color==(255,0,0) and entity.brightness==64
        assert entity.extra_state_attributes['state_source']=='last_acknowledged_output'
    finally:
        panel.leds.disconnect();await hass.async_stop()


@pytest.mark.asyncio
async def test_command_ack_no_optimism_busy_disconnect(tmp_path):
    hass=HomeAssistant(str(tmp_path))
    try:
        panel,c=setup(hass);subscribe(hass,c);status(hass,c)
        light=PanelLight(panel,'ambient')
        task=asyncio.create_task(light.async_turn_on(rgb_color=(255,20,0),brightness=51,transition=1.5,effect='Breathing'))
        await asyncio.sleep(0)
        sent=c.events[-1][1]
        assert sent['kind']=='led_command' and sent['rgb']==[255,20,0] and sent['transition']==1.5
        assert light.is_on is None
        with pytest.raises(HomeAssistantError,match='busy'):await panel.leds.command('button_1','turn_on')
        status(hass,c,command_id=sent['command_id'])
        await task
        task=asyncio.create_task(light.async_turn_on(effect='Panel default'))
        await asyncio.sleep(0)
        sent=c.events[-1][1];assert sent['action']=='restore'
        status(hass,c,command_id=sent['command_id'],command_error=True)
        with pytest.raises(HomeAssistantError,match='rejected'):await task
        task=asyncio.create_task(light.async_turn_off())
        await asyncio.sleep(0);panel.leds.disconnect()
        with pytest.raises(HomeAssistantError,match='disconnected'):await task
        assert not light.available
    finally:
        panel.leds.disconnect();await hass.async_stop()


@pytest.mark.asyncio
async def test_session_validation_revocation_and_timeout(tmp_path):
    hass=HomeAssistant(str(tmp_path))
    try:
        panel,c=setup(hass)
        stranger=Connection(SimpleNamespace(id='other',is_admin=False));subscribe(hass,stranger)
        assert stranger.errors and panel.leds.connection is None
        subscribe(hass,c);duplicate=Connection(c.user);subscribe(hass,duplicate)
        assert duplicate.errors[-1][1]=='receiver_busy'
        status(hass,duplicate);assert not panel.leds.state
        status(hass,c,test_mode=True)
        with pytest.raises(HomeAssistantError,match='unavailable'):await panel.leds.command('ambient','turn_on')
        status(hass,c)
        for args in [dict(brightness=True),dict(rgb=[256,0,0]),dict(transition=float('nan')),dict(transition=301),dict(effect='invalid'),dict(unknown=1)]:
            with pytest.raises(HomeAssistantError,match='Invalid'):await panel.leds.command('ambient','turn_on',**args)
        old=c.subscriptions[1];panel.leds.disconnect();subscribe(hass,duplicate);status(hass,duplicate);old()
        assert panel.leds.connection is duplicate
        panel.entry.options={'user_id':'someone'}
        with pytest.raises(HomeAssistantError,match='unavailable'):await panel.leds.command('ambient','turn_off')
        panel.entry.options={}
        real_timeout=asyncio.timeout
        with patch('custom_components.dahoam.leds.asyncio.timeout',lambda _:real_timeout(.001)):
            with pytest.raises(HomeAssistantError,match='not acknowledged'):await panel.leds.command('ambient','turn_off')
        assert not panel.leds.pending
    finally:
        panel.leds.disconnect();await hass.async_stop()


def test_exact_status_schema():
    rows=[{'light_id':i,'on':None,'brightness':0,'rgb':[0,0,0],'effect':'off','applied':False,'mixed':False} for i in LIGHT_IDS]
    data={'profile_id':'p','subscription':1,'ready':True,'test_mode':False,'error':False,'lights':rows}
    assert len(STATUS_SCHEMA(data)['lights'])==35
    for bad in [dict(data,lights=rows[:-1]),dict(data,lights=[rows[0]]*35),dict(data,subscription=True)]:
        with pytest.raises(vol.Invalid):STATUS_SCHEMA(bad)
