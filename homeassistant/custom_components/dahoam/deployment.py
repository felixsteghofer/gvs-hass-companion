"""Admin-only network ADB provisioning; recovery executes locally on the panel."""
from __future__ import annotations

import asyncio
import copy
import hashlib
import ipaddress
import json
import os
from pathlib import Path
import re
import time
import uuid

import probatio as vol
from homeassistant.components import websocket_api
from homeassistant.helpers.dispatcher import async_dispatcher_send
from homeassistant.helpers.storage import Store

from .const import DOMAIN

KEY = "dahoam_deployment"
SIGNAL_DEPLOYMENT = "dahoam_deployment_changed"
ATTENTION = {"interrupted", "recovery_failed"}
BASE = "/data/local/dahoam-installer"
APP = "org.example.dahoam"
MODEL = "rk3326_32bit_GE2218"
PAYLOAD_FILES = {"dahoam.apk", "transaction.sh", "dahoam-hardware.rc", "dahoam-hardware.sh", "remount-system"}
TERMINAL = {"installed_test_mode", "activated", "restored", "recovered", "recovery_failed", "busy", "failed", "not_started",
            "insufficient_storage"}
OPERATIONS = {"check", "install", "update", "activate", "restore", "reconcile", "recover"}
INSTALLS = {"install", "update"}  # Both transfer and install the payload; update restores the prior mode.


SUCCESS = {"checked", "installed_test_mode", "activated", "restored"}


def phase(record, status):
    """Record a status change with its time, for the progress view."""
    if record.get("status") != status:
        record["status"] = status
        record.setdefault("phases", []).append([status, time.time()])


def mode_of(record):
    """What the panel last ran: panel app in test mode, panel app selected, or GVS selected."""
    return {"installed_test_mode": "test", "activated": "active", "restored": "gvs"}.get(record.get("status"), record.get("mode"))


VERSION_NAME = re.compile(r"[0-9]+\.[0-9]+\.[0-9]+(?:[-+][0-9A-Za-z.+-]{1,48})?")


def app_versions(record, bundled_digest, bundled_version):
    """Installed/bundled panel app labels and whether the panel runs the bundled build.

    Release APKs carry the release version (versionName); the digest stays the
    identity check, so a dev build with the same version name still counts as
    different. APKs from before versioned releases report no usable version and
    are labelled by the first 12 characters of their SHA-256.
    """
    digest = record.get("app_sha256")
    installed = record.get("app_version") or (digest[:12] if digest else None)
    latest = bundled_version or (bundled_digest[:12] if bundled_digest else None)
    if digest and bundled_digest:
        current = digest == bundled_digest
    else:
        current = installed is not None and installed == latest and record.get("app_version") is not None
    if installed is not None and not current and installed == latest and digest:
        installed = f"{installed} (build {digest[:7]})"
    return {"installed_app_version": installed, "bundled_app_version": latest,
            "app_current": bool(installed and latest and current)}


class DeploymentError(ValueError):
    """A user-actionable error containing no device output or credentials."""


def target(host, port):
    """Accept a host, never a URL, serial expression or shell fragment."""
    host = host.strip() if isinstance(host, str) else ""
    try:
        address = ipaddress.ip_address(host)
        if address.is_unspecified or address.is_multicast:
            raise ValueError
    except ValueError:
        if not re.fullmatch(r"(?=.{1,253}$)[A-Za-z0-9](?:[A-Za-z0-9.-]*[A-Za-z0-9])?", host):
            raise DeploymentError("Enter a panel IP address or hostname, without a URL or port.") from None
        if host.replace(".", "").isdigit():
            raise DeploymentError("Invalid IP address.") from None
    if isinstance(port, bool) or not isinstance(port, int) or not 1 <= port <= 65535:
        raise DeploymentError("Invalid ADB port.")
    return host.lower(), port


def payload(directory):
    """Only the package builder creates this private binary payload."""
    try:
        data = json.loads((directory / "payload.json").read_text())
        if data["package"] != APP or data["broker_protocol"] != 2 or set(data["files"]) != PAYLOAD_FILES:
            raise ValueError
        for name, digest in data["files"].items():
            file = directory / name
            if file.is_symlink() or not file.is_file() or hashlib.sha256(file.read_bytes()).hexdigest() != digest:
                raise ValueError
        return data
    except (OSError, KeyError, TypeError, ValueError):
        raise DeploymentError("Panel payload is missing or damaged. Install a GVS Hass Companion release bundled with the panel app.") from None


class Adb:
    """Pinned adb-shell adapter, used exclusively on HA executor threads."""
    def __init__(self, host, port, key_path):
        from adb_shell.adb_device import AdbDeviceTcp
        from adb_shell.auth.keygen import keygen
        from adb_shell.auth.sign_pythonrsa import PythonRSASigner
        key_path.parent.mkdir(parents=True, exist_ok=True, mode=0o700)
        if not key_path.exists():
            # Manager serializes all access, including key generation.
            keygen(str(key_path))
        os.chmod(key_path, 0o600)
        os.chmod(str(key_path) + ".pub", 0o600)
        self.signer = PythonRSASigner.FromRSAKeyPath(str(key_path))
        self.device = AdbDeviceTcp(host, port, default_transport_timeout_s=10)

    def connect(self):
        self.device.connect(rsa_keys=[self.signer], auth_timeout_s=3, read_timeout_s=10)
        # This S7 adbd advertises large packets but stalls on large sync writes.
        # Legacy-size frames work for both its daemon and the API 27 emulator.
        self.device._maxdata = min(self.device._maxdata, 4096)

    def close(self):
        self.device.close()

    def shell(self, command, timeout=30):
        return self.device.shell(command, read_timeout_s=timeout, timeout_s=timeout)

    def root(self):
        self.device.root(timeout_s=10)

    def unroot(self):
        # adb-shell 0.4.4 exposes root(), but not unroot(). Keep the private API here.
        self.device._service(b"unroot", b"", timeout_s=10)

    def push(self, source, destination):
        self.device.push(str(source), destination, st_mode=0o100600, read_timeout_s=30)


class Installer:
    """Fixed shell commands and validated payloads; no arbitrary command endpoint."""
    def __init__(self, adb, directory, sleep=time.sleep):
        self.adb, self.directory, self.sleep = adb, directory, sleep
        self.initial_uid = None

    def reconnect(self):
        self.adb.close()
        for _ in range(12):
            self.sleep(1)
            try:
                self.adb.connect()
                return
            except Exception:
                self.adb.close()
        raise DeploymentError("ADB did not reconnect. Check the panel and retry.")

    def privileged(self):
        self.initial_uid = self.adb.shell("id -u").strip()
        if self.initial_uid not in {"0", "2000"}:
            raise DeploymentError("Unsupported ADB identity.")
        if self.initial_uid != "0":
            try:
                self.adb.root()
            except Exception:
                pass  # adbd may close its socket before returning the root response.
            self.reconnect()
        if self.adb.shell("id -u").strip() != "0":
            raise DeploymentError("This firmware does not allow root ADB. Full S7 provisioning is unavailable.")

    def restore_privilege(self):
        if self.initial_uid == "2000":
            # A failed sync transfer can leave the old transport unusable. Root cleanup
            # must use a fresh authenticated connection rather than that sync stream.
            self.reconnect()
            try:
                self.adb.unroot()
            except Exception:
                pass
            self.reconnect()
            if self.adb.shell("id -u").strip() != "2000":
                raise DeploymentError("Could not restore ordinary ADB access. Reconnect and check the panel.")

    def probe(self):
        model = self.adb.shell("getprop ro.product.model").strip()
        sdk = self.adb.shell("getprop ro.build.version.sdk").strip()
        serial = self.adb.shell("getprop ro.serialno").strip()
        fingerprint = self.adb.shell("getprop ro.build.fingerprint").strip()
        if model != MODEL or sdk != "27":
            raise DeploymentError("Unsupported panel. Provisioning currently supports the tested S7 model on Android API 27 only.")
        if not serial or not fingerprint:
            raise DeploymentError("Panel identity could not be established.")
        if self.adb.shell("getenforce").strip() != "Permissive":
            raise DeploymentError("This SELinux configuration has not been validated. No policy changes were made.")
        if not self.adb.shell("pm path com.gvs.touchpanel").strip().startswith("package:"):
            raise DeploymentError("The stock GVS application is missing.")
        return {"model": model, "sdk": sdk, "identity": hashlib.sha256((serial + "\n" + fingerprint).encode()).hexdigest(),
                "firmware": fingerprint[:300], "app_installed": self.adb.shell(f"pm path {APP}").strip().startswith("package:")}

    def app_digest(self):
        """SHA-256 of the installed APK; the app reports no version of its own."""
        path = self.adb.shell(f"pm path {APP}").strip()
        match = re.fullmatch(r"package:(/data/app/[A-Za-z0-9._=-]+/base\.apk)", path)
        if not match:
            return None
        digest = self.adb.shell(f"sha256sum {match.group(1)}").split()
        return digest[0] if digest and re.fullmatch(r"[a-f0-9]{64}", digest[0]) else None

    def app_version(self):
        """versionName of the installed app; None for pre-release builds (versionCode 1)."""
        dump = self.adb.shell(f"dumpsys package {APP}")
        name = re.search(r"versionName=(\S+)", dump)
        code = re.search(r"versionCode=(\d+)", dump)
        if not name or not code or int(code.group(1)) <= 1 or not VERSION_NAME.fullmatch(name.group(1)):
            return None
        return name.group(1)

    def check(self):
        report = self.probe()  # Reject wrong devices before even requesting root.
        self.privileged()
        if self.probe()["identity"] != report["identity"]:
            raise DeploymentError("Panel identity changed while reconnecting to root ADB.")
        report["app_sha256"] = self.app_digest() if report["app_installed"] else None
        report["app_version"] = self.app_version() if report["app_installed"] else None
        # Read mount options; preflight never remounts or writes /system.
        mounts = self.adb.shell("cat /proc/mounts")
        report["system_writable"] = any(line.split()[1] == "/system" and "rw" in line.split()[3].split(",")
                                        for line in mounts.splitlines() if len(line.split()) >= 4)
        report["root_adb"] = True
        return report

    def transfer(self, destination, names, data):
        for name in sorted(names):
            self.adb.push(self.directory / name, f"{destination}/{name}")
            actual = self.adb.shell(f"sha256sum {destination}/{name}").split()
            if not actual or actual[0] != data["files"][name]:
                raise DeploymentError("Panel payload transfer verification failed.")

    def launch(self, action, job, expected):
        report = self.check()
        if report["identity"] != expected:
            raise DeploymentError("The panel identity changed. Run Check connection again.")
        data = payload(self.directory)
        if action in ("activate", "update") and not report["app_installed"]:
            raise DeploymentError("Install the panel application first.")
        if not re.fullmatch(r"[a-f0-9]{32}", job) or action not in {"install", "update", "activate", "restore"}:
            raise DeploymentError("Invalid deployment request.")
        destination = f"{BASE}/jobs/{job}"
        # 0711: traversable but not listable. Payload, backups and logs stay 0600; only the
        # status/active markers are 0644 so progress can be read without restarting adbd.
        result = self.adb.shell(f"umask 077; mkdir -p {destination} && chmod 711 {BASE} {BASE}/jobs {destination} && echo READY")
        if result.strip() != "READY":
            raise DeploymentError("Could not prepare private panel installation storage.")
        # Panel-local cleanup must also know the pre-install ADB privilege if HA dies.
        self.adb.shell(f"echo {self.initial_uid} > {destination}/adb-uid")
        self.transfer(destination, PAYLOAD_FILES if action in INSTALLS else {"transaction.sh", "remount-system"}, data)
        # In-flight state is durably saved by the HA manager before this launch.
        self.detach(action, job)
        return report

    def detach(self, action, job):
        destination = f"{BASE}/jobs/{job}"
        marker = f"{destination}/started-{action}"
        # Once launch is attempted, an exception cannot prove the job did not start.
        # Unrooting on an ambiguous response kills the transaction AND its watchdog.
        # The panel owns cleanup from here; retain root if no outcome can be read.
        self.initial_uid = None
        try:
            launched = self.adb.shell(
                f"rm -f {marker}; "
                f"nohup /system/bin/setsid /system/bin/sh {destination}/transaction.sh {action} {job} > {destination}/transaction.log 2>&1 < /dev/null & "
                f"attempt=0; while [ ! -s {marker} ] && [ \"$attempt\" -lt 10 ]; do sleep 1; attempt=$((attempt+1)); done; "
                f"if [ -s {marker} ]; then echo STARTED; else echo NOT_STARTED; fi", timeout=20)
        except Exception:
            launched = ""
        if launched.strip() != "STARTED":
            try:
                self.reconnect()
                launched = self.adb.shell(f"if [ -s {marker} ]; then echo STARTED; fi")
            except Exception:
                launched = ""
            if launched.strip() != "STARTED":
                raise DeploymentError("Panel transaction startup is uncertain. ADB privilege was left unchanged to protect any running recovery. Reconnect to inspect its status before retrying.") from None

    def read_status(self, job):
        """Return (status, active) if readable with the current ADB identity, else None.

        Current transactions publish both markers world-readable inside 0711 folders.
        Jobs started by older releases keep 0700 folders, which only root can read.
        """
        path = f"{BASE}/jobs/{job}"
        readable = (f"[ -x {path} ] && {{ [ ! -e {path}/status ] || [ -r {path}/status ]; }} "
                    f"&& {{ [ ! -e {BASE}/active ] || [ -r {BASE}/active ]; }}")
        output = self.adb.shell(f"if {readable}; then echo READABLE; cat {path}/status 2>/dev/null; echo; "
                                f"echo ACTIVE; cat {BASE}/active 2>/dev/null; echo; else echo UNREADABLE; fi")
        lines = [line.strip() for line in output.splitlines()]
        if not lines or lines[0] != "READABLE" or "ACTIVE" not in lines:
            return None
        split = lines.index("ACTIVE")
        status = next((line for line in lines[1:split] if line), "")
        active = next((line for line in lines[split + 1:] if line), "")
        return status, active

    def poll(self, job, expected):
        if not re.fullmatch(r"[a-f0-9]{32}", job):
            raise DeploymentError("Invalid job identity.")
        if self.probe()["identity"] != expected:
            raise DeploymentError("Panel identity changed; recovery was not sent to this device.")
        # Polling runs every few seconds. Never toggle root for it: each root/unroot
        # restarts adbd and, if HA died mid-poll, would leave adbd running as root.
        reading = self.read_status(job)
        if reading is None:
            self.privileged()  # Legacy job folders only; run() restores the ADB identity.
            reading = self.read_status(job)
            if reading is None:
                raise DeploymentError("No panel transaction status is available. Check connection before retrying installation.")
        state, active = reading
        if not state and not active:
            return "not_started"
        if not re.fullmatch(r"[a-z_]{1,40}", state):
            raise DeploymentError("No panel transaction status is available. Check connection before retrying installation.")
        return state

    def run(self, action, job=None, expected=None):
        self.initial_uid = None
        try:
            for attempt in range(3):
                try:
                    self.adb.connect()
                    break
                except Exception:
                    self.adb.close()
                    if attempt == 2:
                        raise
                    self.sleep(1)
            if action == "check":
                return self.check()
            if action == "reconcile":
                return self.poll(job, expected)
            if action == "recover":
                report = self.check()
                if report["identity"] != expected or not re.fullmatch(r"[a-f0-9]{32}", job or ""):
                    raise DeploymentError("Panel or transaction identity changed.")
                path = f"{BASE}/jobs/{job}"
                if self.adb.shell(f"cat {BASE}/active 2>/dev/null").strip() == job:
                    # Recovery is reentrant over retained files; refresh only the verified
                    # program files so a job stuck on an older installer bug can recover.
                    self.transfer(path, {"transaction.sh", "remount-system"}, payload(self.directory))
                    self.adb.shell(f"echo recovering > {path}/status")
                    self.detach("recover", job)
                return report
            return self.launch(action, job, expected)
        except DeploymentError:
            raise
        except Exception:
            raise DeploymentError("ADB connection failed. Check the address, enable network ADB and accept the authorization prompt on the panel, then retry.") from None
        finally:
            try:
                self.restore_privilege()
            finally:
                self.adb.close()


class DeploymentManager:
    def __init__(self, hass):
        self.hass = hass
        self.store = Store(hass, 1, "dahoam.deployment", private=True, atomic_writes=True)
        self.records = {}
        self.tasks = {}
        # adbd root/unroot restarts affect every connection; serialize all deployment I/O.
        self.lock = asyncio.Lock()
        self.directory = Path(__file__).parent / "deployment"
        self.key_path = Path(hass.config.path(".storage", "dahoam-adb", "adbkey"))
        self._bundled = None
        self._bundled_version = None

    async def load(self):
        self._bundled = await self.hass.async_add_executor_job(self.read_bundled)
        self._bundled_version = await self.hass.async_add_executor_job(self.read_bundled_version)
        self.records = (await self.store.async_load() or {}).get("panels", {})
        for record in self.records.values():
            if record.get("action") == "check":
                record.pop("job", None)  # A connection check never creates a panel job.
                if record.get("running") or record.get("status") == "interrupted":
                    self.fail_check(record, "The connection check was interrupted. Run Check connection again.")
            elif record.get("running"):
                record.update(running=False, status="interrupted", error="Home Assistant restarted. Reconnect to read the panel's transaction result.")
            self.apply_next_endpoint(record)
        await self.save()

    @staticmethod
    def fail_check(record, error):
        phase(record, "check_failed")
        record.update(running=False, error=error)
        for key in ("identity", "root_adb", "job"):
            record.pop(key, None)

    async def save(self):
        await self.store.async_save({"panels": self.records})
        async_dispatcher_send(self.hass, SIGNAL_DEPLOYMENT)

    async def adopt_host(self, profile, host, port=5555):
        """Seed from setup once, then follow only actual changes to the configured endpoint."""
        record = self.records.setdefault(profile, {})
        endpoint = [host, port]
        previous = record.get("configured_endpoint")
        if previous == endpoint:
            return
        record["configured_endpoint"] = endpoint
        if not record.get("host"):
            record.update(host=host, port=port)
        elif previous is not None:
            # A DHCP address change keeps the owner's checked ADB port.
            record["next_endpoint"] = [host, record.get("port", port) if port == previous[1] else port]
            self.apply_next_endpoint(record)
        await self.save()

    @staticmethod
    def apply_next_endpoint(record):
        if "next_endpoint" in record and not record.get("running") and record.get("status") not in ATTENTION:
            record["host"], record["port"] = record.pop("next_endpoint")

    def bundled_app(self):
        """Cached bundled APK digest; the package only changes with an HA restart."""
        return self._bundled

    def read_bundled(self):
        """Executor only: APK digest from the package manifest, without hashing 60 MB."""
        try:
            data = json.loads((self.directory / "payload.json").read_text())
            digest = data["files"]["dahoam.apk"]
            return digest if re.fullmatch(r"[a-f0-9]{64}", digest) else None
        except (OSError, KeyError, TypeError, ValueError):
            return None

    def bundled_version(self):
        """Release version of the bundled APK, or None for a development package."""
        return self._bundled_version

    def read_bundled_version(self):
        """Executor only: app version recorded by the package builder."""
        try:
            version = json.loads((self.directory / "payload.json").read_text()).get("app_version")
            return version if isinstance(version, str) and VERSION_NAME.fullmatch(version) else None
        except (OSError, AttributeError, TypeError, ValueError):
            return None

    def versions(self, profile):
        return app_versions(self.records.get(profile, {}), self._bundled, self._bundled_version)

    def view(self, profile):
        record = copy.deepcopy(self.records.get(profile, {}))
        # A completed check is not authority to mutate a different host or a changed panel.
        for key in ("identity", "configured_endpoint", "next_endpoint"):
            record.pop(key, None)
        record["payload_available"] = (self.directory / "payload.json").is_file()
        record["bundled_app"] = self._bundled
        record.update(app_versions(record, self._bundled, self._bundled_version))
        record["now"] = time.time()  # Elapsed times use the server clock.
        return record

    async def start(self, profile, action, host=None, port=5555, confirm=False):
        if action not in OPERATIONS:
            raise DeploymentError("Unknown panel operation.")
        if self.tasks or self.lock.locked():
            raise DeploymentError("Another panel operation is running. Wait for it to finish.")
        previous = self.records.get(profile, {})
        if action == "check":
            if previous.get("status") in {"interrupted", "recovery_failed"}:
                raise DeploymentError("Reconnect to resolve the previous panel transaction first.")
            host, port = target(host, port)
            # Keep timing history and the last known installed build across checks.
            record = {"host": host, "port": port, "durations": dict(previous.get("durations", {})),
                      "app_sha256": previous.get("app_sha256"), "app_version": previous.get("app_version"),
                      "mode": mode_of(previous)}
        else:
            if not previous.get("identity"):
                raise DeploymentError("Check the panel connection first.")
            if action != "reconcile" and not confirm:
                raise DeploymentError("Confirm the panel changes before proceeding.")
            if previous.get("status") in {"interrupted", "recovery_failed"} and action not in {"reconcile", "recover"}:
                raise DeploymentError("Reconnect to resolve the previous panel transaction first.")
            if host is not None and target(host, port) != (previous.get("host"), previous.get("port")):
                raise DeploymentError("The panel endpoint changed. Review the current address and confirm again.")
            record = copy.deepcopy(previous)
        if action == "check" and "configured_endpoint" in previous:
            record["configured_endpoint"] = previous["configured_endpoint"]
        job = None
        if action in {"reconcile", "recover"}:
            job = record.get("job")
            if not job:
                raise DeploymentError("No previous panel transaction to reconnect to.")
        elif action != "check":
            job = uuid.uuid4().hex
        record.update(action=action, job=job, running=True, status="connecting", error="",
                      started=time.time(), phases=[["connecting", time.time()]])
        self.records[profile] = record
        self.tasks[profile] = None  # Reserve before the storage await; concurrent requests must fail.
        try:
            await self.save()
        except Exception:
            self.tasks.pop(profile, None)
            record["running"] = False
            raise
        # Closing the panel page or WebSocket never cancels this task.
        task = self.hass.async_create_background_task(self.work(profile, action), f"Dahoam panel {action}")
        self.tasks[profile] = task
        return self.view(profile)

    async def work(self, profile, action):
        record = self.records[profile]
        try:
            async with self.lock:
                if action in INSTALLS:
                    phase(record, "transferring")
                    await self.save()
                def execute(operation):
                    adb = Adb(record["host"], record["port"], self.key_path)
                    return Installer(adb, self.directory).run(operation, record["job"], record.get("identity"))
                result = await self.hass.async_add_executor_job(execute, action)
                if action == "check":
                    record.update(result)
                    phase(record, "checked")
                else:
                    if isinstance(result, dict):
                        record.update(result)
                    # Reattach after a HA restart; do not reissue the installation.
                    for _ in range(180):
                        if isinstance(result, str):
                            state = result
                        else:
                            for attempt in range(3):
                                try:
                                    state = await self.hass.async_add_executor_job(execute, "reconcile")
                                    break
                                except DeploymentError:
                                    if attempt == 2:
                                        raise
                                    # The panel's terminal cleanup restarts adbd. Only
                                    # retry the read; never replay an install/action.
                                    await asyncio.sleep(2)
                        phase(record, state)
                        await self.save()
                        if state in TERMINAL:
                            if state == "insufficient_storage":
                                # The panel checked before changing anything: GVS, Home and the installed app are untouched.
                                record["error"] = ("The panel has too little free storage for this update. Nothing was changed. "
                                                   "Free space on the panel (old installer copies are removed automatically) and retry.")
                            if action in INSTALLS:
                                # Rollbacks may reinstall the previous APK: unknown until checked.
                                self._bundled = await self.hass.async_add_executor_job(self.read_bundled)
                                self._bundled_version = await self.hass.async_add_executor_job(self.read_bundled_version)
                                installed = state in {"installed_test_mode", "activated"}
                                record["app_sha256"] = self._bundled if installed else None
                                record["app_version"] = self._bundled_version if installed else None
                                record["app_installed"] = True if state in {"installed_test_mode", "activated"} else record.get("app_installed")
                            break
                        await asyncio.sleep(3)
                        result = None
                    else:
                        raise DeploymentError("Panel transaction has not finished. Reconnect to check its recovery result.")
        except asyncio.CancelledError:
            if action == "check":
                self.fail_check(record, "The connection check was interrupted. Run Check connection again.")
            else:
                phase(record, "interrupted")
                record["error"] = "Operation interrupted on HA. Reconnect to read the panel result."
            raise
        except DeploymentError as error:
            if action == "check":
                self.fail_check(record, str(error))
            else:
                phase(record, "interrupted")
                record["error"] = str(error)
        except Exception:
            if action == "check":
                self.fail_check(record, "The connection check failed. Run Check connection again.")
            else:
                phase(record, "interrupted")
                record["error"] = "Panel operation failed. Reconnect to read its recovery status."
        finally:
            record["running"] = False
            if record.get("status") in SUCCESS and record.get("started"):
                # Successful runs feed the next run's time estimate.
                record.setdefault("durations", {})[action] = round(time.time() - record["started"])
            record["mode"] = mode_of(record)
            self.apply_next_endpoint(record)
            await self.save()
            self.tasks.pop(profile, None)


def manager(hass, profile):
    if profile not in hass.data.get(DOMAIN, {}):
        raise DeploymentError("Panel profile is unavailable.")
    return hass.data[KEY]


@websocket_api.require_admin
@websocket_api.websocket_command({vol.Required("type"): "dahoam/deployment/get", vol.Required("profile_id"): str})
@websocket_api.async_response
async def deployment_get(hass, connection, msg):
    try:
        connection.send_result(msg["id"], manager(hass, msg["profile_id"]).view(msg["profile_id"]))
    except DeploymentError as error:
        connection.send_error(msg["id"], "deployment_error", str(error))


@websocket_api.require_admin
@websocket_api.websocket_command({vol.Required("type"): "dahoam/deployment/start", vol.Required("profile_id"): str,
    vol.Required("action"): vol.In(OPERATIONS), vol.Optional("host"): str, vol.Optional("port", default=5555): int,
    vol.Optional("confirm", default=False): bool})
@websocket_api.async_response
async def deployment_start(hass, connection, msg):
    try:
        result = await manager(hass, msg["profile_id"]).start(msg["profile_id"], msg["action"], msg.get("host"), msg["port"], msg["confirm"])
        connection.send_result(msg["id"], result)
    except DeploymentError as error:
        connection.send_error(msg["id"], "deployment_error", str(error))


async def async_setup_deployment(hass):
    deployment = DeploymentManager(hass)
    await deployment.load()
    hass.data[KEY] = deployment
    for handler in (deployment_get, deployment_start):
        websocket_api.async_register_command(hass, handler)
