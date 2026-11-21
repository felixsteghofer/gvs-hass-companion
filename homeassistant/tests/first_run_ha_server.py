"""Disposable HA fixture. The only listener is loopback and ADB is entirely stubbed."""
import asyncio
import json
import logging
from pathlib import Path
import signal
import socket
import sys
import threading
import time
import wave
import zipfile

ROOT = Path(__file__).resolve().parents[2]
CONFIG = Path(sys.argv[1]).resolve()
MODE, VERSION = sys.argv[2:]
if MODE not in {"interrupt", "retry"} or not CONFIG.is_relative_to(ROOT / ".local/companion/first-run"):
    raise SystemExit("Use the disposable first-run browser runner")
INTERRUPT = MODE == "interrupt"
sys.path.insert(0, str(Path(__file__).resolve().parent))
sys.path.insert(0, str(CONFIG))

if not (CONFIG / "custom_components").is_dir():
    CONFIG.mkdir(mode=0o700, parents=True, exist_ok=True)
    archive = ROOT / ".local/releases" / VERSION / f"gvs-hass-companion-{VERSION}.zip"
    with zipfile.ZipFile(archive) as package:
        names = package.namelist()
        assert all(n.startswith("custom_components/dahoam/") and ".." not in Path(n).parts for n in names)
        manifest = json.loads(package.read("custom_components/dahoam/manifest.json"))
        assert manifest["version"] == VERSION
        package.extractall(CONFIG)
    storage = CONFIG / ".storage"
    storage.mkdir(mode=0o700)
    (storage / "onboarding").write_text(json.dumps({
        "version": 4, "minor_version": 1, "key": "onboarding",
        "data": {"done": ["user", "core_config", "integration", "analytics"]},
    }))
    media = CONFIG / "media"
    media.mkdir()
    with wave.open(str(media / "Fixture chime.wav"), "wb") as tone:
        tone.setparams((1, 2, 8000, 0, "NONE", "not compressed"))
        tone.writeframes(b"\0\0" * 8000)

from homeassistant import bootstrap, loader
from homeassistant.auth.const import GROUP_ID_ADMIN, GROUP_ID_USER
from homeassistant.components.knx.const import KNX_MODULE_KEY
from homeassistant.core import HomeAssistant
from homeassistant.helpers import entity_registry as er
from homeassistant.helpers.service_info.dhcp import DhcpServiceInfo
from custom_components.dahoam import deployment
from test_deployment import Device
from test_knx import knx_fixture

logging.basicConfig(level=logging.WARNING)
logging.getLogger("homeassistant.components.websocket_api.http.connection").setLevel(logging.CRITICAL)

class SyntheticS7(Device):
    def __init__(self, directory):
        super().__init__(directory)
        self.installed = False

    def connect(self):
        if INTERRUPT:
            (CONFIG / "check-reached-adb").touch()
            threading.Event().wait(90)
            raise RuntimeError("Test harness did not interrupt the simulated connection")

    def shell(self, command, timeout=30):
        if command == f"pm path {deployment.APP}" and not self.installed:
            self.commands.append(command)
            return ""
        if "nohup /system/bin/setsid" in command:
            assert "transaction.sh install " in command, "Only the preview installation is simulated"
            self.installed = True
        return super().shell(command, timeout)

async def main():
    port_file = CONFIG / "listen-port"
    if INTERRUPT:
        with socket.socket() as reservation:
            reservation.bind(("127.0.0.1", 0))
            port = reservation.getsockname()[1]
        port_file.write_text(str(port))
    else:
        port = int(port_file.read_text())
    url = f"http://127.0.0.1:{port}"
    hass = HomeAssistant(str(CONFIG))
    loader.async_setup(hass)
    hass.config.skip_pip = True
    config = {
        "homeassistant": {"name": "Disposable first-run acceptance", "latitude": 0, "longitude": 0,
                          "elevation": 0, "unit_system": "metric", "time_zone": "Europe/Berlin",
                          "country": "DE", "media_dirs": {"local": str(CONFIG / "media")}},
        "http": {"server_host": "127.0.0.1", "server_port": port},
        "frontend": {}, "recorder": {}, "dahoam": {},
    }
    fake = SyntheticS7(CONFIG / "custom_components/dahoam/deployment")

    def adb_factory(host, port, key_path):
        assert (host, port) == ("192.0.2.50", 5555), "Unexpected synthetic panel endpoint"
        return fake

    # Patch the loaded integration after bootstrap so production manager, Store,
    # transaction state machine, UI and permissions run unchanged.
    try:
        assert await bootstrap.async_from_config_dict(config, hass)
        assert isinstance(hass.data["dahoam_deployment"], deployment.DeploymentManager)
        deployment.Adb = adb_factory
        hass.data[KNX_MODULE_KEY] = knx_fixture()
        registry = er.async_get(hass)
        light = registry.async_get_or_create("light", "knx", "fixture-light", suggested_object_id="fixture_light",
                                           original_name="Fixture light")
        hass.states.async_set(light.entity_id, "off", {"friendly_name": "Fixture light"})
        users = {user.name: user for user in await hass.auth.async_get_users()}
        admin = users.get("Acceptance owner") or await hass.auth.async_create_user("Acceptance owner",group_ids=[GROUP_ID_ADMIN])
        owner = users.get("Dedicated panel account") or await hass.auth.async_create_user("Dedicated panel account",group_ids=[GROUP_ID_USER])
        assert admin.is_admin and not owner.is_admin
        await hass.async_start()
        if INTERRUPT:
            assert not hass.data["dahoam"]
            await hass.config_entries.flow.async_init("dahoam",context={"source":"dhcp"},
                data=DhcpServiceInfo(ip="192.0.2.50",hostname="fixture-s7",macaddress="1c87768a0001"))
        refresh = await hass.auth.async_create_refresh_token(admin, client_id=url+"/")
        owner_refresh = await hass.auth.async_create_refresh_token(owner, client_id=url+"/")
        descriptor = CONFIG / "session.json"
        descriptor.touch(mode=0o600)
        descriptor.write_text(json.dumps({"url":url,"owner_id":owner.id,
            "panel_token":hass.auth.async_create_access_token(owner_refresh),
            "tokens":{"hassUrl":url,"access_token":hass.auth.async_create_access_token(refresh),
                      "refresh_token":refresh.token,"expires_in":1800,"expires":int((time.time()+1800)*1000),"clientId":url+"/"}}))
        print("FIRST_RUN_READY", flush=True)
        stop = asyncio.Event()
        for sig in (signal.SIGINT,signal.SIGTERM):
            asyncio.get_running_loop().add_signal_handler(sig,stop.set)
        await stop.wait()
    finally:
        await hass.async_stop(force=True)

asyncio.run(main())
