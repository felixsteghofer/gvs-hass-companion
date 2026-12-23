"""Isolated HA 2026.11 frontend with synthetic mapping data; no owner connections.

Requires the frontend and built-in integration requirements for the installed
HA version. Test authentication and all runtime files stay under .local/.
"""
import os
import asyncio, json, logging, signal, socket, sys, tempfile, time
from pathlib import Path
from unittest.mock import AsyncMock
ROOT=Path(__file__).resolve().parents[2]
OUTPUT=ROOT/'.local/companion/integration-ui'
OUTPUT.mkdir(parents=True,exist_ok=True)
sys.path.insert(0,str(ROOT/'homeassistant'))
sys.path.insert(0,str(ROOT/'homeassistant/tests'))
from homeassistant import bootstrap, loader
from homeassistant.core import HomeAssistant
from homeassistant.config_entries import ConfigEntry
from homeassistant.auth.const import GROUP_ID_ADMIN, GROUP_ID_USER
from homeassistant.helpers import entity_registry as er, area_registry as ar
from custom_components.dahoam import mapping_workspace
from test_mapping_workspace import fixture

logging.basicConfig(level=logging.WARNING)
async def main():
 with tempfile.TemporaryDirectory(prefix='ha-ui-',dir=OUTPUT) as temporary:
  config_dir=Path(temporary)
  (config_dir/'custom_components').symlink_to(ROOT/'homeassistant/custom_components',target_is_directory=True)
  storage=config_dir/'.storage';storage.mkdir()
  media=config_dir/'media';media.mkdir()
  (media/'Bells').mkdir()
  for name in ['Chime.mp3','Bell.wav','Bell.ogg','Bell.m4a','Bell.aac','Bell.flac','Video.mp4','Picture.jpg','Unsupported.aiff']:
   (media/name).write_bytes(b'synthetic media, never played')
  (media/'Bells'/'Nested.mp3').write_bytes(b'synthetic media, never played')
  (storage/'onboarding').write_text(json.dumps({'version':4,'minor_version':1,'key':'onboarding','data':{'done':['user','core_config','integration','analytics']}}))
  with socket.socket() as reservation:
   reservation.bind(('127.0.0.1',0));port=reservation.getsockname()[1]
  url=f'http://127.0.0.1:{port}'
  hass=HomeAssistant(str(config_dir));loader.async_setup(hass);hass.config.skip_pip=True
  cfg={'homeassistant':{'name':'Dahoam UI test','latitude':0,'longitude':0,'elevation':0,'unit_system':'metric','time_zone':'Europe/Berlin','country':'DE','media_dirs':{'local':str(media)}},'http':{'server_host':'127.0.0.1','server_port':port},'frontend':{},'recorder':{},'dahoam':{}}
  try:
   assert await bootstrap.async_from_config_dict(cfg,hass)
   user=await hass.auth.async_create_user('Local UI test owner',group_ids=[GROUP_ID_ADMIN])
   panel_user=await hass.auth.async_create_user('Synthetic panel account',group_ids=[GROUP_ID_USER])
   refresh=await hass.auth.async_create_refresh_token(user,client_id=url+'/')
   token=hass.auth.async_create_access_token(refresh)
   _,fake,context,_=fixture()
   report=context()['report']
   if os.environ.get('DAHOAM_TEST_BELL_ROUTE'):
    report['knx_objects'][0].update(receive_addresses=[513],fingerprint='f'*64)
   mapping_workspace.mapping_review=AsyncMock(return_value=report)
   entry=ConfigEntry(version=1,minor_version=2,domain='dahoam',title='Hall panel',data={'user_id':panel_user.id},options=dict(fake.entry.options,user_id=panel_user.id,sync_targets={'entity_id':['light.test','light.partial','light.saved']},),source='user',unique_id=None,discovery_keys={},subentries_data=[{'data':{'id':'living','type':'room_lighting','name':'Living lights','room':'living','favorite':True,'scene_on':'scene.on','scene_off':'scene.off','areas':['living']},'subentry_type':'card','title':'Living lights','unique_id':'living'}])
   # Simulate a renamed 0.1.90 holiday switch. Its value lives on the panel.
   registry=er.async_get(hass)
   legacy=registry.async_get_or_create('switch','dahoam',f'{entry.entry_id}_setting_display_holiday_christmas',
                                       suggested_object_id='renamed_animation')
   await hass.config_entries.async_add(entry)
   assert registry.async_get(legacy.entity_id) is None
   assert registry.async_get_entity_id('switch','dahoam',f'{entry.entry_id}_setting_display_screensaver')
   panel=hass.data['dahoam'][entry.entry_id];panel.inventory=fake.inventory
   # Real HA migrated a 0.1.30 (1.2) card subentry back into options with its ID.
   assert entry.minor_version==3 and not entry.subentries and [c['id'] for c in entry.options['cards']]==['living']
   for eid in ['light.test','light.partial','light.saved','light.outside']:
    er.async_get(hass).async_get_or_create('light','knx',eid,suggested_object_id=eid.split('.')[1],original_name=eid.split('.')[1].title())
    hass.states.async_set(eid,'off',{'friendly_name':eid.split('.')[1].title()})
   # Real references let page CRUD tests validate and persist the synthetic card.
   area=ar.async_get(hass).async_create('Living')
   assert area.id=='living'
   for name in ('on','off'):
    eid='scene.'+name
    er.async_get(hass).async_get_or_create('scene','knx',eid,suggested_object_id=name,original_name='Lights '+name)
    hass.states.async_set(eid,'unknown',{'friendly_name':'Lights '+name})
   # Synthetic calendars: one accepts new events (CREATE_EVENT), one is read-only.
   hass.states.async_set('calendar.family','off',{'friendly_name':'Family','supported_features':7})
   hass.states.async_set('calendar.holidays','off',{'friendly_name':'Holidays','supported_features':0})
   # Synthetic to-do lists: one editable (create/delete/update), one read-only.
   from homeassistant.core import SupportsResponse
   async def groceries(call):
    return {'todo.groceries': {'items': [{'uid':'1','summary':'Milk','status':'needs_action'}]}}
   hass.services.async_register('todo','get_items',groceries,supports_response=SupportsResponse.ONLY)
   hass.states.async_set('todo.groceries','3',{'friendly_name':'Groceries','supported_features':7})
   hass.states.async_set('todo.readonly','0',{'friendly_name':'Read only','supported_features':0})
   await hass.async_start()
   if os.environ.get('DAHOAM_TEST_DISCOVERY'):
    # A real DHCP discovery of a synthetic GVS-block MAC on a documentation address.
    from homeassistant.helpers.service_info.dhcp import DhcpServiceInfo
    await hass.config_entries.flow.async_init('dahoam',context={'source':'dhcp'},data=DhcpServiceInfo(ip='192.0.2.50',hostname='android-test',macaddress='1c87768a0001'))
   panel_refresh=await hass.auth.async_create_refresh_token(panel_user,client_id=url+'/')
   panel_token=hass.auth.async_create_access_token(panel_refresh)
   (config_dir/'session.json').write_text(json.dumps({'url':url,'entry_id':entry.entry_id,'panel_token':panel_token,'tokens':{'hassUrl':url,'access_token':token,'refresh_token':refresh.token,'expires_in':1800,'expires':int((time.time()+1800)*1000),'clientId':url+'/'}}))
   print(str(config_dir/'session.json'),flush=True)
   done=asyncio.Event()
   for sig in (signal.SIGINT,signal.SIGTERM):asyncio.get_running_loop().add_signal_handler(sig,done.set)
   await done.wait()
  finally:
   await hass.async_stop(force=True)
asyncio.run(main())
