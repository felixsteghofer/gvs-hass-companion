import copy
from contextlib import contextmanager
from types import SimpleNamespace
from unittest.mock import AsyncMock, patch
from zipfile import ZipFile

import pytest

from custom_components.dahoam.scene_capture import SceneCapture, parameters_from_xml, read_upload, bind_capture, async_setup_capture, async_project, KEY
from custom_components.dahoam.scene_parameters import APPLICATION, extract_parameters
from test_scenes import fixture


def xml():
    return f'''<KNX xmlns="http://knx.org/xml/project/23"><Project Id="P-test"><Installations><Installation><Topology>
    <Area Address="1"><Line Address="1"><Segment><DeviceInstance Address="10" Puid="55">
    <ParameterInstanceRefs><ParameterInstanceRef RefId="{APPLICATION}_MD-9_M-23_MI-2_P-1_R-1" Value="Lights on"/>
    <ParameterInstanceRef RefId="{APPLICATION}_MD-9_M-23_MI-2_P-28_R-28" Value="20"/>
    </ParameterInstanceRefs></DeviceInstance></Segment></Line></Area>
    </Topology></Installation></Installations></Project></KNX>'''.encode()


def project():
    p, _, _, _ = fixture()
    p["info"] = {"project_id": "P-test"}
    p["devices"]["1.1.10"]["project_uid"] = 55
    return p


def capture():
    async def executor(function, *args): return function(*args)
    hass = SimpleNamespace(data={}, config=SimpleNamespace(language="en"), async_add_executor_job=executor)
    with patch("custom_components.dahoam.scene_capture.Store") as store:
        store.return_value.async_save = AsyncMock()
        result = SceneCapture(hass)
    return hass, result


def test_dahoam_owns_upload_and_extracts_scene_details_without_native_import(tmp_path):
    archive = tmp_path / "project.knxproj"
    with ZipFile(archive, "w") as z:
        z.writestr("P-test.signature", "")
        z.writestr("knx_master.xml", '<KNX xmlns="http://knx.org/xml/project/23"/>')
        z.writestr("P-test/0.xml", xml())
    @contextmanager
    def uploaded(hass, file_id):
        assert file_id == "upload"
        try: yield archive
        finally: archive.unlink()
    with patch("homeassistant.components.file_upload.process_uploaded_file", uploaded), patch("xknxproject.XKNXProj") as parser:
        parser.return_value.parse.return_value = project()
        value = read_upload(SimpleNamespace(), "upload", "test-password", "en")
        parser.assert_called_once_with(archive, password="test-password", language="en")
    assert not archive.exists()
    assert value["project"] == project()
    assert value["devices"]["1.1.10"]["scenes"]["1.122"]["number"] == 20
    assert "test-password" not in str(value)


def test_project_and_device_identity_and_xml_entities_fail_closed():
    raw = parameters_from_xml(xml())
    for field, value in (("project_uid", 56), ("application", "unknown")):
        p = project(); p["devices"]["1.1.10"][field] = value
        assert not bind_capture(p, raw)["devices"]
    p = project(); p["info"]["project_id"] = "other"
    assert not bind_capture(p, raw)["devices"]
    with pytest.raises(Exception): parameters_from_xml(b'<!DOCTYPE a [<!ENTITY x "boom">]><KNX>&x;</KNX>')


@pytest.mark.asyncio
async def test_own_import_persists_one_transaction_and_leaves_ha_knx_untouched():
    from homeassistant.components.knx.const import KNX_MODULE_KEY
    hass, manager = capture(); native = SimpleNamespace(project=SimpleNamespace(get_knxproject=AsyncMock(return_value={"native": True})))
    hass.data[KNX_MODULE_KEY] = native
    value = bind_capture(project(), parameters_from_xml(xml())); value["project"] = project()
    with patch("custom_components.dahoam.scene_capture.read_upload", return_value=value) as read:
        await manager.import_project("upload", "test-password")
        read.assert_called_once_with(hass, "upload", "test-password", "en")
    manager.store.async_save.assert_awaited_once_with(value)
    assert manager.value == value
    native.project.get_knxproject.assert_not_awaited()
    hass.data[KEY] = manager
    assert await async_project(hass) == project()
    native.project.get_knxproject.assert_not_awaited()


@pytest.mark.asyncio
async def test_failed_import_or_save_keeps_existing_project_and_evidence():
    _, manager = capture(); manager.value = {"existing": True}
    with patch("custom_components.dahoam.scene_capture.read_upload", side_effect=ValueError):
        with pytest.raises(ValueError): await manager.import_project("upload")
    assert manager.value == {"existing": True}
    manager.store.async_save.assert_not_awaited()
    manager.store.async_save.side_effect = OSError
    with patch("custom_components.dahoam.scene_capture.read_upload", return_value={"new": True}):
        with pytest.raises(OSError): await manager.import_project("upload")
    assert manager.value == {"existing": True}


@pytest.mark.asyncio
async def test_existing_evidence_migrates_automatically_and_is_shared_with_other_profiles():
    _, manager = capture(); p = project()
    legacy = extract_parameters(p, "1.1.10", parameters_from_xml(xml())["devices"]["1.1.10"]["parameters"])
    assert await manager.evidence(p, "1.1.10", legacy) == legacy
    assert await manager.evidence(p, "1.1.10") == legacy
    changed = copy.deepcopy(p); changed["info"]["project_id"] = "new"
    assert await manager.evidence(changed, "1.1.10", legacy) is None


@pytest.mark.asyncio
async def test_startup_and_import_never_replace_ha_knx_import_methods():
    from homeassistant.components.knx.project import KNXProject
    original = KNXProject.process_project_file
    hass, _ = capture()
    with patch("custom_components.dahoam.scene_capture.Store") as store:
        store.return_value.async_load = AsyncMock(return_value=None)
        store.return_value.async_save = AsyncMock()
        await async_setup_capture(hass)
        with patch("custom_components.dahoam.scene_capture.read_upload", return_value={"project": project()}):
            await hass.data[KEY].import_project("upload")
    assert KNXProject.process_project_file is original
    assert not getattr(original, "_dahoam_scene_capture", False)


@pytest.mark.asyncio
async def test_restored_store_loads_own_project_without_native_import():
    hass, manager = capture()
    value = bind_capture(project(), parameters_from_xml(xml())); value["project"] = project()
    manager.store.async_load = AsyncMock(return_value=copy.deepcopy(value))
    await manager.load(); hass.data[KEY] = manager
    assert await async_project(hass) == project()
    assert (await manager.evidence(project(), "1.1.10"))["scenes"]["1.122"]["number"] == 20


@pytest.mark.asyncio
async def test_mapper_uses_owned_project_without_reading_or_writing_native_project():
    from homeassistant.components.knx.const import KNX_MODULE_KEY
    from custom_components.dahoam.knx import mapping_review
    hass, manager = capture()
    manager.value = bind_capture(project(), parameters_from_xml(xml())); manager.value["project"] = project()
    hass.data[KEY] = manager
    _, _, inventory, config = fixture()
    native = SimpleNamespace(project=SimpleNamespace(get_knxproject=AsyncMock(side_effect=AssertionError("Native project must not be accessed"))),
                             config_store=SimpleNamespace(get_entity_config=lambda _: config))
    hass.data[KNX_MODULE_KEY] = native
    with patch("custom_components.dahoam.knx.er.async_get", return_value=SimpleNamespace(entities={})):
        result = await mapping_review(hass, {}, inventory, {"scene.test"})
    assert result["candidates"][0]["status"] == "exact"
    assert result["candidates"][0]["scene_number"] == {"ha": 20, "knx": 20}
    native.project.get_knxproject.assert_not_awaited()


@pytest.mark.asyncio
async def test_project_fingerprint_is_cached_and_computed_off_the_event_loop():
    hass, manager = capture()
    calls = []
    async def executor(function, *args):
        calls.append(getattr(function, "__name__", ""))
        return function(*args)
    hass.async_add_executor_job = executor
    p = project()
    with patch("custom_components.dahoam.scene_capture.read_upload", return_value={"project": p, "project_fingerprint": "f" * 64, "devices": {}, "origin": "capture"}):
        await manager.import_project("upload")
    calls.clear()
    # The imported project reuses its import-time fingerprint: no hashing at all.
    for _ in range(3):
        await manager.evidence(p, "1.1.10")
    assert "digest" not in calls
    # Another project object (e.g. HA's KNX store) is hashed once, in the executor.
    other = copy.deepcopy(p)
    for _ in range(3):
        await manager.evidence(other, "1.1.10")
    assert calls.count("digest") == 1
