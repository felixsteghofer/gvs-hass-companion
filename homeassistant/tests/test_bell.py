"""Configuration/transfer isolation, atomic failure and stale-session coverage."""
import base64
import copy
import hashlib
from pathlib import Path
from types import SimpleNamespace
from unittest.mock import AsyncMock, patch

import pytest
from homeassistant.core import HomeAssistant
from homeassistant.exceptions import Unauthorized
from custom_components.dahoam import Panel, options_changed
from custom_components.dahoam.bell import (BellError, CHUNK_SIZE, MAX_SIZE, LEASE,
    bell_get, bell_save, bell_poll, bell_chunk, copy_asset, copy_local_media,
    route_choices, trigger_blocker, valid_report, validate_settings)
from custom_components.dahoam.mapping_workspace import revision
from test_runtime import Connection

ROUTE = dict(uid='1.7',name='Bell',address=513,fingerprint='f'*64)
SETTINGS = {k:ROUTE[k] for k in ('uid','address','fingerprint')} | dict(enabled=True,volume=.7)
REPORT = dict(revision='',error='',uid='1.7',address=513,enabled=True,volume=.7,file=True,name='')


def setup(hass):
    entry=SimpleNamespace(entry_id='p',title='Test panel',options={},data={'user_id':'owner'})
    panel=Panel(hass,entry)
    hass.data["dahoam"]={'p':panel}
    context={'revision':revision(entry.options,panel.inventory),'report':{'knx_objects':[dict(ROUTE,ets_name='Bell',ets_channel=True,receive_addresses=[513])]}}
    owner=Connection(SimpleNamespace(id='owner',is_admin=False))
    owner.subscriptions[5]=lambda:None
    return panel,panel.bell,context,owner


async def save_upload(bell,context,path):
    with patch('custom_components.dahoam.bell.prepare',AsyncMock(return_value=context)), patch('custom_components.dahoam.bell.process_uploaded_file') as upload:
        upload.return_value.__enter__.return_value=path
        return await bell.save(bell.revision,context['revision'],SETTINGS,'upload')


def test_strict_settings_and_ets_receive_choices():
    routes=route_choices({'knx_objects':[dict(ROUTE,ets_name="Bell",ets_channel=True,receive_addresses=[513]),dict(ROUTE,ets_channel=False,receive_addresses=[8]),dict(ROUTE,ets_channel=True,receive_addresses=[8,9])]})
    assert len(routes)==1
    assert validate_settings(SETTINGS,routes)==ROUTE|dict(enabled=True,volume=.7)
    for change in [dict(address=514),dict(fingerprint='changed'),dict(volume=True),dict(volume=float('nan')),dict(volume=2),dict(address=True),dict(extra='x')]:
        with pytest.raises(BellError): validate_settings(SETTINGS|change,routes)
    assert validate_settings(dict(uid='',address=-1,fingerprint='',enabled=False,volume=.5),[])['address']==-1
    for change in [dict(revision='token'),dict(error='secret'),dict(file='path'),dict(volume=True),dict(name='x'*161),dict(extra=1)]:
        with pytest.raises(BellError):valid_report(REPORT|change)


@pytest.mark.parametrize("status,inventory,pending,expected", [
    ("knx_not_loaded", {}, None, "knx_not_loaded"),
    ("ets_project_missing", {}, None, "ets_project_missing"),
    ("s7_device_missing", {}, None, "s7_device_missing"),
    ("s7_device_ambiguous", {}, None, "s7_device_ambiguous"),
    ("knx_version_unsupported", {}, None, "knx_version_unsupported"),
    ("s7_channels_missing", {}, {"revision": "pending"}, "inventory_pending"),
    ("s7_channels_missing", {}, None, "inventory_missing"),
    ("ready", {"1.7": {}}, None, "no_eligible_object"),
])
def test_missing_trigger_reports_the_current_prerequisite(status, inventory, pending, expected):
    context = {"report": {"status": status}, "inventory": inventory,
               "panel": SimpleNamespace(pending_inventory=pending)}
    assert trigger_blocker(context) == expected


def test_bounded_assets_and_local_media_path_confinement(tmp_path):
    directory=tmp_path/'assets';source=tmp_path/'clip.mp3';source.write_bytes(b'audio')
    asset=copy_asset(source,directory,source.name)
    assert asset['sha256']==hashlib.sha256(b'audio').hexdigest()
    assert (directory/asset['sha256']).read_bytes()==b'audio'
    source.write_bytes(b'')
    with pytest.raises(BellError):copy_asset(source,directory,source.name)
    with pytest.raises(BellError):copy_asset(source,directory,'secret.txt')
    source.write_bytes(b'x'*(MAX_SIZE+1))
    with pytest.raises(BellError):copy_asset(source,directory,source.name)
    assert not list(directory.glob('*.part'))
    root=tmp_path/'media';root.mkdir();outside=tmp_path/'secret.mp3';outside.write_bytes(b'secret')
    (root/'link.mp3').symlink_to(outside)
    with pytest.raises(BellError):copy_local_media(root/'link.mp3',[root],directory)


@pytest.mark.asyncio
async def test_offline_save_persists_and_chunks_require_owned_current_session(tmp_path):
    hass=HomeAssistant(str(tmp_path))
    try:
        panel,bell,context,owner=setup(hass)
        source=tmp_path/'clip.mp3';source.write_bytes(b'a'*(CHUNK_SIZE+3))
        result=await save_upload(bell,context,source)
        assert result['status']=='pending' and not result['online']
        await bell.load();assert bell.desired['asset']['size']==CHUNK_SIZE+3
        await bell_poll.__wrapped__(hass,owner,dict(id=7,profile_id='p',subscription=5,status=REPORT))
        assert not owner.errors and bell.online
        received=b''
        for offset in (0,CHUNK_SIZE):
            part=await bell.chunk(owner,bell.revision,offset);received+=base64.b64decode(part['data'])
        assert received==source.read_bytes()
        other=Connection(owner.user)
        for connection,rev,offset in [(other,bell.revision,0),(owner,'old',0),(owner,bell.revision,1),(owner,bell.revision,MAX_SIZE)]:
            with pytest.raises(BellError):await bell.chunk(connection,rev,offset)
        with pytest.raises(BellError):bell.claim(other)
        await bell_poll.__wrapped__(hass,owner,dict(id=8,profile_id='p',subscription=5,status=REPORT|dict(revision=bell.revision)))
        assert bell.view()['status']=='saved'
        bell.seen-=LEASE+1
        assert bell.view()['status']=='saved' and bell.view()['reported'] is None
        await bell.load();assert bell.view()['status']=='saved'
        with pytest.raises(BellError):await bell.chunk(owner,bell.revision,0)
        bell.claim(other);assert bell.reported is None
        panel.entry.options={'user_id':'new'};panel.entry.data={}
        assert not bell.online
    finally:await hass.async_stop()


@pytest.mark.asyncio
async def test_failures_leave_working_configuration_and_clean_new_asset(tmp_path):
    hass=HomeAssistant(str(tmp_path))
    try:
        panel,bell,context,owner=setup(hass)
        source=tmp_path/'first.mp3';source.write_bytes(b'first')
        await save_upload(bell,context,source)
        previous=copy.deepcopy(bell.desired);stamp=bell.revision
        with pytest.raises(BellError):await bell.save('stale',context['revision'],SETTINGS)
        changed=copy.deepcopy(context);changed['report']['knx_objects'][0]['receive_addresses']=[]
        with patch('custom_components.dahoam.bell.prepare',AsyncMock(return_value=changed)):
            with pytest.raises(BellError):await bell.save(stamp,context['revision'],SETTINGS)
        source.write_bytes(b'new')
        with patch('custom_components.dahoam.bell.prepare',AsyncMock(side_effect=[context,changed])),patch('custom_components.dahoam.bell.process_uploaded_file') as upload:
            upload.return_value.__enter__.return_value=source
            with pytest.raises(BellError):await bell.save(stamp,context['revision'],SETTINGS,'upload')
        assert bell.desired==previous
        assert [p.name for p in bell.directory.iterdir()]==[previous['asset']['sha256']]
        with patch.object(bell.store,'async_save',AsyncMock(side_effect=OSError('no disk'))):
            with pytest.raises(OSError):await save_upload(bell,context,source)
        assert bell.desired==previous and len(list(bell.directory.iterdir()))==1
    finally:await hass.async_stop()


@pytest.mark.asyncio
async def test_media_copy_and_permission_isolation(tmp_path):
    hass=HomeAssistant(str(tmp_path))
    try:
        panel,bell,context,owner=setup(hass)
        source=tmp_path/'clip.mp3';source.write_bytes(b'audio')
        hass.config.media_dirs={'local':str(tmp_path)}
        media=SimpleNamespace(path=source,mime_type='audio/mpeg')
        with patch('custom_components.dahoam.bell.prepare',AsyncMock(return_value=context)),patch('custom_components.dahoam.bell.media_source.async_resolve_media',AsyncMock(return_value=media)):
            result=await bell.save(bell.revision,context['revision'],SETTINGS,media_id='media-source://media_source/local/clip.mp3')
        assert result['desired']['asset']['name']=='clip.mp3'
        for handler in (bell_get,bell_save):
            with pytest.raises(Unauthorized):handler(hass,owner,{'id':9})
        stranger=Connection(SimpleNamespace(id='stranger',is_admin=False))
        await bell_poll.__wrapped__(hass,stranger,dict(id=10,profile_id='p',subscription=5,status=REPORT))
        assert stranger.errors and not bell.online
        await bell_poll.__wrapped__(hass,owner,dict(id=11,profile_id='p',subscription=99,status=REPORT))
        assert owner.errors and not bell.online
        bell.claim(owner)
        panel.entry.options={'user_id':'another'};panel.entry.data={}
        await options_changed(hass,panel.entry)
        assert bell.connection is None
    finally:await hass.async_stop()


@pytest.mark.asyncio
async def test_real_ha_upload_consumption_and_local_media_resolution(tmp_path):
    from homeassistant.components import file_upload
    from homeassistant.components.media_source.local_source import async_get_media_source
    from homeassistant.components.media_source.const import DATA_LOCAL_SOURCE
    hass=HomeAssistant(str(tmp_path))
    try:
        panel,bell,context,owner=setup(hass)
        upload_dir=tmp_path/'uploads';upload_path=upload_dir/'upload-id';upload_path.mkdir(parents=True)
        (upload_path/'chime.mp3').write_bytes(b'upload bytes')
        hass.data['file_upload']=file_upload.FileUploadData(upload_dir,{'upload-id':'chime.mp3'})
        with patch('custom_components.dahoam.bell.prepare',AsyncMock(return_value=context)):
            await bell.save(bell.revision,context['revision'],SETTINGS,file_id='upload-id')
        assert not upload_path.exists() and not hass.data['file_upload'].files
        assert bell.desired['asset']['name']=='chime.mp3'
        source_dir=tmp_path/'media';source_dir.mkdir();(source_dir/'local.mp3').write_bytes(b'local bytes')
        hass.config.media_dirs={'local':str(source_dir)}
        hass.config.components.add('media_source')
        hass.data[DATA_LOCAL_SOURCE]=await async_get_media_source(hass)
        from homeassistant.components.media_source import async_browse_media
        browsing=await async_browse_media(hass,'media-source://media_source/local')
        assert any(item.title=='local.mp3' and item.can_play and item.media_content_type=='audio/mpeg' for item in browsing.children)
        with patch('custom_components.dahoam.bell.prepare',AsyncMock(return_value=context)):
            await bell.save(bell.revision,context['revision'],SETTINGS,media_id='media-source://media_source/local/local.mp3')
        assert bell.desired['asset']['sha256']==hashlib.sha256(b'local bytes').hexdigest()
        assert bell.desired['asset']['name']=='local.mp3'
    finally:await hass.async_stop()
