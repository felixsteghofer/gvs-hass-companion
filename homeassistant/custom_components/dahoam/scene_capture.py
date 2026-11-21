"""Companion-owned ETS project import and persistent scene metadata.

Only uploads explicitly submitted to the companion are consumed. No HA importer,
class, method, process or native KNX project is modified.
"""

import asyncio

from defusedxml import ElementTree
from homeassistant.helpers.storage import Store

from .model import digest
from .scene_parameters import APPLICATION, extract_parameters, validate_evidence

KEY = "dahoam_scene_capture"


def parameters_from_xml(raw):
    """Read only S7 parameter references, keeping device identities separate."""
    root = ElementTree.fromstring(raw)
    projects = root.findall("{*}Project")
    if len(projects) != 1:
        raise ValueError("Expected one ETS project")
    devices = {}
    for area in projects[0].findall(".//{*}Topology/{*}Area"):
        for line in area.findall("{*}Line"):
            for device in line.findall(".//{*}DeviceInstance"):
                parameters = [dict(p.attrib) for p in device.findall("{*}ParameterInstanceRefs/{*}ParameterInstanceRef")]
                if not any(p.get("RefId", "").startswith(APPLICATION + "_MD-9_") for p in parameters):
                    continue
                address = ".".join(str(int(v)) for v in (area.get("Address"), line.get("Address"), device.get("Address")))
                if address in devices:
                    raise ValueError("Duplicate ETS device")
                devices[address] = {"parameters": parameters, "project_uid": int(device.get("Puid"))}
    return {"project_id": projects[0].get("Id"), "devices": devices}


def read_project_file(path, password, language):
    """Parse our own upload and extract scene details in the same operation."""
    from xknxproject import XKNXProj
    from xknxproject.zip.extractor import extract

    with extract(path, password=password) as contents:
        with contents.open_project_0() as stream:
            raw = stream.read(32 * 1024 * 1024 + 1)
        if len(raw) > 32 * 1024 * 1024:
            raise ValueError("ETS XML exceeds import limit")
        captured = parameters_from_xml(raw)
    project = XKNXProj(path, password=password, language=language).parse()
    value = bind_capture(project, captured)
    value["project"] = project
    return value


def read_upload(hass, file_id, password, language):
    """Own the upload lifecycle through HA's public file-upload helper."""
    from homeassistant.components.file_upload import process_uploaded_file

    with process_uploaded_file(hass, file_id) as path:
        return read_project_file(path, password, language)


def bind_capture(project, captured):
    """Bind parameters to the project parsed from the same upload."""
    evidence = {}
    if captured and captured["project_id"] == project.get("info", {}).get("project_id"):
        for address, data in captured["devices"].items():
            device = project.get("devices", {}).get(address, {})
            if device.get("project_uid") != data["project_uid"] or device.get("application") != APPLICATION:
                continue
            try:
                evidence[address] = extract_parameters(project, address, data["parameters"])
            except ValueError:
                continue
    return {"project_fingerprint": digest(project), "devices": evidence, "origin": "capture"}


class SceneCapture:
    def __init__(self, hass):
        self.hass = hass
        self.store = Store(hass, 1, "dahoam.scene_parameters")
        self.value = None
        self.lock = asyncio.Lock()
        # (project object, fingerprint). Serialising and hashing a multi-MB ETS project
        # is far too slow for the event loop, and evidence() runs on every panel subscribe.
        self._fingerprint = (None, None)

    async def load(self):
        self.value = await self.store.async_load()
        self._remember_own_fingerprint()

    def _remember_own_fingerprint(self):
        value = self.value or {}
        if value.get("project") is not None and value.get("project_fingerprint"):
            # bind_capture() computed this digest from exactly this project at import.
            self._fingerprint = (value["project"], value["project_fingerprint"])

    async def fingerprint(self, project):
        """Digest of ``project``, cached per object and computed off the event loop."""
        source, stamp = self._fingerprint
        if source is project:
            return stamp
        stamp = await self.hass.async_add_executor_job(digest, project)
        self._fingerprint = (project, stamp)
        return stamp

    async def evidence(self, project, address, legacy=None):
        stamp = await self.fingerprint(project)
        # A known capture (even an empty one) supersedes old per-profile data.
        if self.value is not None:
            same_project = self.value.get("project_fingerprint") == stamp
            if same_project and address in self.value.get("devices", {}):
                return self.value["devices"][address]
            if self.value.get("origin") != "legacy":
                return None
        # Existing installations need no user action or re-import.
        try:
            evidence = validate_evidence(legacy, project, address, stamp)
        except ValueError:
            return None
        async with self.lock:
            if self.value is not None and self.value.get("origin") != "legacy":
                return self.value.get("devices", {}).get(address) if self.value.get("project_fingerprint") == stamp else None
            devices = dict(self.value.get("devices", {})) if self.value and self.value.get("project_fingerprint") == stamp else {}
            devices[address] = evidence
            value = {"project_fingerprint": stamp, "devices": devices, "origin": "legacy"}
            await self.store.async_save(value)
            self.value = value
        return evidence

    async def import_project(self, file_id, password=""):
        async with self.lock:
            value = await self.hass.async_add_executor_job(
                read_upload, self.hass, file_id, password, self.hass.config.language)
            # A failed parse/save leaves the current model and approvals intact.
            await self.store.async_save(value)
            self.value = value
            self._remember_own_fingerprint()
        from .const import DOMAIN, SIGNAL
        from homeassistant.helpers.dispatcher import async_dispatcher_send
        for panel in self.hass.data.get(DOMAIN, {}).values():
            async_dispatcher_send(self.hass, SIGNAL, panel.entry.entry_id)


async def async_project(hass):
    """Prefer our own project; existing setups can still read HA's project."""
    capture = hass.data.get(KEY)
    if capture and capture.value and capture.value.get("project"):
        return capture.value["project"]
    from homeassistant.components.knx.const import KNX_MODULE_KEY
    knx = hass.data.get(KNX_MODULE_KEY)
    return await knx.project.get_knxproject() if knx else None


async def async_setup_capture(hass):
    capture = SceneCapture(hass)
    await capture.load()
    hass.data[KEY] = capture
