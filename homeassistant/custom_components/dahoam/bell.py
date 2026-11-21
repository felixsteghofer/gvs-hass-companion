"""Durable bell configuration and bounded, authenticated panel-local asset sync.

Only configuration/file copies are delivered. This protocol never rings the bell,
programs the KNX module or uses the optional HA audio receiver.
"""
import asyncio
import base64
import copy
import hashlib
import mimetypes
import os
from pathlib import Path
import re
import time
import uuid

import probatio as vol
from homeassistant.components import media_source, websocket_api
from homeassistant.components.file_upload import process_uploaded_file
from homeassistant.helpers.dispatcher import async_dispatcher_send
from homeassistant.helpers.storage import Store
from homeassistant.exceptions import HomeAssistantError

from .const import DOMAIN
from .mapping_workspace import prepare, WorkspaceError, revision as evidence_revision
from .model import digest

MAX_SIZE = 16 * 1024 * 1024
CHUNK_SIZE = 48 * 1024
LEASE = 45


def bell_signal(entry_id):
    return f"dahoam_bell_{entry_id}"


class BellError(ValueError):
    """A rejected request leaves the working bell intact."""


def route_choices(report):
    return [{"uid": obj["uid"], "name": obj.get("ets_name") or obj["uid"],
             "address": address, "fingerprint": obj["fingerprint"]}
            for obj in report.get("knx_objects", []) if obj.get("ets_channel") and len(obj.get("receive_addresses", [])) == 1
            for address in obj.get("receive_addresses", [])]


def trigger_blocker(context):
    """Identify the prerequisite preventing HA from offering a bell route."""
    status = context["report"]["status"]
    if status in {"knx_not_loaded", "ets_project_missing", "s7_device_missing", "s7_device_ambiguous",
                  "knx_version_unsupported"}:
        return status
    if context["panel"].pending_inventory:
        return "inventory_pending"
    if not context["inventory"]:
        return "inventory_missing"
    return "no_eligible_object"


def validate_settings(settings, routes):
    if not isinstance(settings, dict) or set(settings) != {"uid", "address", "fingerprint", "enabled", "volume"}:
        raise BellError("Invalid doorbell settings")
    if type(settings["enabled"]) is not bool or type(settings["volume"]) not in (int, float) or not 0 <= settings["volume"] <= 1:
        raise BellError("Invalid doorbell volume or enable setting")
    if type(settings["address"]) is not int:
        raise BellError("Select a compatible ETS receive object")
    chosen = next((r for r in routes if all(settings[k] == r[k] for k in ("uid", "address", "fingerprint"))), None)
    if chosen is None:
        if settings["enabled"] or settings["uid"] != "" or settings["address"] != -1 or settings["fingerprint"] != "":
            raise BellError("The KNX receive route changed or is not commissioned. Refresh ETS evidence.")
        chosen = {"uid": "", "name": "Doorbell", "address": -1, "fingerprint": ""}
    return dict(chosen, enabled=settings["enabled"], volume=settings["volume"])


def copy_asset(source, directory, name):
    """Bounded immutable copy; executor only. Source paths never cross the socket."""
    mime = mimetypes.guess_type(name)[0] or ""
    if not mime.startswith("audio/"):
        raise BellError("Select an audio file (for example MP3, WAV or OGG)")
    directory.mkdir(parents=True, exist_ok=True, mode=0o700)
    temporary = directory / (uuid.uuid4().hex + ".part")
    sha = hashlib.sha256()
    size = 0
    try:
        with source.open("rb") as src, temporary.open("xb") as dst:
            while data := src.read(CHUNK_SIZE):
                size += len(data)
                if size > MAX_SIZE:
                    raise BellError("Doorbell audio must be at most 16 MB")
                sha.update(data)
                dst.write(data)
            dst.flush()
            os.fsync(dst.fileno())
        if not size:
            raise BellError("The audio file is empty")
        asset_id = sha.hexdigest()
        temporary.replace(directory / asset_id)
        return {"sha256": asset_id, "size": size, "name": Path(name).name[:160]}
    finally:
        temporary.unlink(missing_ok=True)


def copy_upload(hass, file_id, directory):
    with process_uploaded_file(hass, file_id) as source:
        return copy_asset(source, directory, source.name)


def copy_local_media(source, roots, directory):
    source = source.resolve(strict=True)
    if not any(source.is_relative_to(Path(root).resolve()) for root in roots) or not source.is_file():
        raise BellError("Select an audio file in Home Assistant's local media folders")
    return copy_asset(source, directory, source.name)


def prune_assets(directory, keep):
    if directory.exists():
        for path in directory.iterdir():
            if path.is_file() and path.name != keep:
                path.unlink(missing_ok=True)


class BellConfig:
    def __init__(self, hass, panel):
        self.hass, self.panel = hass, panel
        self.store = Store(hass, 1, f"dahoam.bell.{panel.entry.entry_id}")
        self.directory = Path(hass.config.path(".storage", f"dahoam-bell-{panel.entry.entry_id}"))
        self.desired = None
        self.acknowledged = ""
        self.lock = asyncio.Lock()
        self.connection = self.user = None
        self.seen = 0
        self.reported = None

    async def load(self):
        saved = await self.store.async_load() or {}
        self.desired = saved.get("desired")
        self.acknowledged = saved.get("acknowledged", "")
        keep = ((self.desired or {}).get("asset") or {}).get("sha256")
        await self.hass.async_add_executor_job(prune_assets, self.directory, keep)

    @property
    def revision(self):
        return digest(self.desired)

    @property
    def online(self):
        return self.connection is not None and time.monotonic() - self.seen < LEASE and self.panel.permits(self.user)

    def disconnect(self):
        self.connection = self.user = None
        self.seen = 0
        self.reported = None

    def check_current(self):
        if self.hass.data.get(DOMAIN, {}).get(self.panel.entry.entry_id) is not self.panel:
            raise BellError("Panel profile changed. Refresh before saving.")

    def view(self):
        reported = copy.deepcopy(self.reported) if self.online else None
        status = "unmanaged" if self.desired is None else "saved" if self.acknowledged == self.revision else "pending"
        if self.desired is not None and reported:
            status = "saved" if reported["revision"] == self.revision and reported["error"] == "" else "error" if reported["error"] else "pending"
        return {"revision": self.revision, "desired": copy.deepcopy(self.desired),
                "reported": reported, "online": self.online, "status": status}

    async def save(self, expected, evidence, settings, file_id=None, media_id=None):
        async with self.lock:
            self.check_current()
            if expected != self.revision:
                raise BellError("Doorbell settings changed. Refresh before saving.")
            context = await prepare(self.hass, self.panel)
            if context["revision"] != evidence:
                raise BellError("ETS evidence changed. Refresh before saving.")
            clean = validate_settings(settings, route_choices(context["report"]))
            asset = (self.desired or {}).get("asset")
            try:
                if file_id:
                    asset = await self.hass.async_add_executor_job(copy_upload, self.hass, file_id, self.directory)
                elif media_id:
                    if not media_id.startswith("media-source://media_source/"):
                        raise BellError("Select a file from Home Assistant's local media folders")
                    resolved = await media_source.async_resolve_media(self.hass, media_id, None)
                    if resolved.path is None or not resolved.mime_type.startswith("audio/"):
                        raise BellError("The selected media is not a downloadable local audio file")
                    asset = await self.hass.async_add_executor_job(copy_local_media, resolved.path,
                        list(self.hass.config.media_dirs.values()), self.directory)
                if clean["enabled"] and asset is None:
                    raise BellError("Select or upload a sound before enabling the doorbell")
                self.check_current()
                if evidence_revision(dict(self.panel.entry.options), self.panel.inventory) != evidence:
                    raise BellError("Profile or inventory changed while copying the sound. Refresh before saving.")
                # Re-read ETS evidence after file I/O, including project replacement.
                fresh = await prepare(self.hass, self.panel)
                if fresh["revision"] != evidence or clean != validate_settings(settings, route_choices(fresh["report"])):
                    raise BellError("The receive route changed while saving")
                value = dict(clean, asset=asset)
                await self.store.async_save({"desired": value, "acknowledged": ""})
                self.desired = value
                self.acknowledged = ""
                async_dispatcher_send(self.hass, bell_signal(self.panel.entry.entry_id))
            finally:
                keep = ((self.desired or {}).get("asset") or {}).get("sha256") if (self.desired or {}).get("asset") else None
                await self.hass.async_add_executor_job(prune_assets, self.directory, keep)
        return self.view()

    async def update_settings(self, **changes):
        """Change enable/volume of the managed bell through the normal checked save."""
        if self.desired is None:
            raise BellError("Configure the doorbell on the panel page → Doorbell first")
        context = await prepare(self.hass, self.panel)
        settings = {key: self.desired[key] for key in ("uid", "address", "fingerprint", "enabled", "volume")}
        settings.update(changes)
        return await self.save(self.revision, context["revision"], settings)

    def claim(self, connection):
        if self.online and self.connection is not connection:
            raise BellError("Another panel connection owns this profile's doorbell")
        if self.connection is not connection:
            self.reported = None
        self.connection, self.user, self.seen = connection, connection.user, time.monotonic()

    async def chunk(self, connection, revision, offset):
        if not self.online or self.connection is not connection or revision != self.revision:
            raise BellError("Doorbell transfer session changed")
        asset = (self.desired or {}).get("asset")
        if not asset or type(offset) is not int or not 0 <= offset < asset["size"] or offset % CHUNK_SIZE:
            raise BellError("Invalid audio chunk")
        def read():
            with (self.directory / asset["sha256"]).open("rb") as stream:
                stream.seek(offset)
                return base64.b64encode(stream.read(min(CHUNK_SIZE, asset["size"] - offset))).decode("ascii")
        data = await self.hass.async_add_executor_job(read)
        self.check_current()
        if not self.online or self.connection is not connection or not self.panel.permits(connection.user) or revision != self.revision:
            raise BellError("Doorbell transfer session changed")
        self.seen = time.monotonic()
        return {"offset": offset, "data": data}


def get_bell(hass, connection, msg):
    panel = hass.data.get(DOMAIN, {}).get(msg["profile_id"])
    if panel is None or not panel.permits(connection.user):
        raise BellError("Panel profile unavailable for this user")
    return panel.bell


def send_error(connection, msg, error):
    # Do not expose source paths, credential-bearing URLs or arbitrary exceptions.
    message = str(error) if isinstance(error, (BellError, WorkspaceError)) else "Audio file could not be read or saved"
    connection.send_error(msg["id"], "bell_unavailable", message)


@websocket_api.require_admin
@websocket_api.websocket_command({vol.Required("type"): "dahoam/bell/get", vol.Required("profile_id"): str})
@websocket_api.async_response
async def bell_get(hass, connection, msg):
    try:
        bell = get_bell(hass, connection, msg)
        context = await prepare(hass, bell.panel)
        routes = route_choices(context["report"])
        connection.send_result(msg["id"], dict(bell.view(), routes=routes, evidence=context["revision"],
                                               trigger_blocker=None if routes else trigger_blocker(context)))
    except (ValueError, OSError, HomeAssistantError) as error:
        send_error(connection, msg, error)


@websocket_api.require_admin
@websocket_api.websocket_command({vol.Required("type"): "dahoam/bell/save", vol.Required("profile_id"): str,
    vol.Required("revision"): str, vol.Required("evidence"): str, vol.Required("settings"): dict,
    vol.Optional("file_id"): str, vol.Optional("media_id"): str})
@websocket_api.async_response
async def bell_save(hass, connection, msg):
    try:
        if "file_id" in msg and "media_id" in msg:
            raise BellError("Select either an upload or a Home Assistant file")
        bell = get_bell(hass, connection, msg)
        result = await bell.save(msg["revision"], msg["evidence"], msg["settings"], msg.get("file_id"), msg.get("media_id"))
        connection.send_result(msg["id"], result)
    except (ValueError, OSError, HomeAssistantError) as error:
        send_error(connection, msg, error)


def valid_report(value):
    if not isinstance(value, dict) or set(value) != {"revision", "error", "uid", "address", "enabled", "volume", "file", "name"}:
        raise BellError("Invalid panel bell status")
    if (not isinstance(value["revision"], str) or not re.fullmatch(r"[a-f0-9]{64}|", value["revision"])
            or value["error"] not in ("", "transfer_failed", "invalid_audio", "route_unavailable")
            or not isinstance(value["uid"], str) or not re.fullmatch(r"1\.\d{1,3}|", value["uid"])
            or type(value["address"]) is not int or not -1 <= value["address"] <= 65535
            or type(value["enabled"]) is not bool or type(value["file"]) is not bool
            or type(value["volume"]) not in (int, float) or not 0 <= value["volume"] <= 1
            or not isinstance(value["name"], str) or len(value["name"]) > 160):
        raise BellError("Invalid panel bell status")
    return copy.deepcopy(value)


@websocket_api.websocket_command({vol.Required("type"): "dahoam/bell/poll", vol.Required("profile_id"): str,
    vol.Required("subscription"): int, vol.Required("status"): dict})
@websocket_api.async_response
async def bell_poll(hass, connection, msg):
    try:
        bell = get_bell(hass, connection, msg)
        if msg["subscription"] not in connection.subscriptions:
            raise BellError("An active profile subscription is required")
        status = valid_report(msg["status"])
        bell.claim(connection)
        bell.reported = status
        async with bell.lock:
            acknowledged = bell.revision if bell.desired is not None and status["revision"] == bell.revision and not status["error"] else ""
            if acknowledged != bell.acknowledged:
                await bell.store.async_save({"desired": bell.desired, "acknowledged": acknowledged})
                bell.acknowledged = acknowledged
                async_dispatcher_send(hass, bell_signal(bell.panel.entry.entry_id))
        bell.check_current()
        connection.send_result(msg["id"], {"revision": bell.revision, "desired": copy.deepcopy(bell.desired), "chunk_size": CHUNK_SIZE})
    except (ValueError, OSError) as error:
        send_error(connection, msg, error)


@websocket_api.websocket_command({vol.Required("type"): "dahoam/bell/chunk", vol.Required("profile_id"): str,
    vol.Required("revision"): str, vol.Required("offset"): vol.All(int, vol.Range(min=0, max=MAX_SIZE))})
@websocket_api.async_response
async def bell_chunk(hass, connection, msg):
    try:
        bell = get_bell(hass, connection, msg)
        connection.send_result(msg["id"], await bell.chunk(connection, msg["revision"], msg["offset"]))
    except (ValueError, OSError, HomeAssistantError) as error:
        send_error(connection, msg, error)


def register_bell(hass):
    for command in (bell_get, bell_save, bell_poll, bell_chunk):
        websocket_api.async_register_command(hass, command)
