"""Provisioning failure boundaries; fake ADB only, never owner hardware or HA."""
import asyncio
import hashlib
import json
from pathlib import Path
from types import SimpleNamespace
from unittest.mock import AsyncMock, patch

import pytest
from homeassistant.exceptions import Unauthorized

from custom_components.dahoam.deployment import (
    APP, BASE, MODEL, PAYLOAD_FILES, DeploymentError, DeploymentManager, Installer,
    deployment_get, deployment_start, payload, target,
)


@pytest.fixture(autouse=True)
def no_dispatch():
    # Fake hass objects here have no event loop; entity updates are covered in test_phase2.
    with patch("custom_components.dahoam.deployment.async_dispatcher_send"):
        yield


def bundle(tmp_path):
    files = {}
    for name in PAYLOAD_FILES:
        data = ("synthetic " + name).encode()
        (tmp_path / name).write_bytes(data)
        files[name] = hashlib.sha256(data).hexdigest()
    (tmp_path / "payload.json").write_text(json.dumps({"package": APP, "broker_protocol": 2, "files": files,
                                                       "release": "0.1.45", "app_version": "0.1.45", "app_version_code": 1045}))
    return tmp_path


class Device:
    def __init__(self, directory):
        self.directory = directory
        self.uid = "2000"
        self.commands = []
        self.pushes = []
        self.model = MODEL
        self.serial = "synthetic-panel-1"
        self.enforcing = False
        self.allow_root = True
        self.bad_hash = False
        self.state = "installed_test_mode"
        self.app = "c" * 64
        self.version = ("0.1.44", 1044)
        self.status_readable = True  # current transactions publish 0644 status in 0711 folders

    def connect(self): pass
    def close(self): pass
    def root(self):
        self.commands.append("ROOT")
        if self.allow_root: self.uid = "0"
    def unroot(self): self.uid = "2000"; self.commands.append("UNROOT")
    def push(self, source, destination): self.pushes.append(destination)
    def shell(self, command, timeout=30):
        self.commands.append(command)
        if command == "id -u": return self.uid
        if command == "getprop ro.product.model": return self.model
        if command == "getprop ro.build.version.sdk": return "27"
        if command == "getprop ro.serialno": return self.serial
        if command == "getprop ro.build.fingerprint": return "synthetic/firmware/1"
        if command == "getenforce": return "Enforcing" if self.enforcing else "Permissive"
        if command.startswith("pm path "): return "package:/data/app/example/base.apk"
        if command == "cat /proc/mounts": return "/dev/system /system ext4 ro,dirsync,relatime 0 0"
        if command.startswith("umask "): return "READY"
        if command == "sha256sum /data/app/example/base.apk": return self.app + "  /data/app/example/base.apk"
        if command == f"dumpsys package {APP}":
            return f"Packages:\n  Package [{APP}]\n    versionCode={self.version[1]} minSdk=26 targetSdk=27\n    versionName={self.version[0]}\n"
        if command.startswith("sha256sum "):
            name = command.rsplit("/", 1)[-1]
            return ("0" * 64 if self.bad_hash else hashlib.sha256((self.directory / name).read_bytes()).hexdigest()) + " file"
        if "nohup /system/bin/setsid" in command: return "STARTED"
        if command.startswith("if [ -x "):
            if self.status_readable or self.uid == "0":
                return f"READABLE\n{self.state}\n\nACTIVE\n\n"
            return "UNREADABLE"
        if command.endswith("/status 2>/dev/null"): return self.state
        return ""


@pytest.mark.parametrize("host,port", [("host; reboot",5555),("http://panel",5555),("$(id)",5555),("1.2.3.999",5555),("0.0.0.0",5555),("224.1.1.1",5555),("panel",0),("panel",True)])
def test_target_rejects_shell_fragments_and_bad_addresses(host, port):
    with pytest.raises(DeploymentError): target(host,port)


def test_payload_integrity_and_path_allowlist(tmp_path):
    directory = bundle(tmp_path)
    assert payload(directory)["broker_protocol"] == 2
    (directory / "transaction.sh").write_text("changed")
    with pytest.raises(DeploymentError, match="damaged"): payload(directory)
    data = json.loads((directory / "payload.json").read_text())
    data["files"]["../../secret"] = "a" * 64
    (directory / "payload.json").write_text(json.dumps(data))
    with pytest.raises(DeploymentError): payload(directory)


def test_preflight_rejects_wrong_hardware_before_root_and_restores_root_on_failures(tmp_path):
    device = Device(bundle(tmp_path)); installer = Installer(device,tmp_path,sleep=lambda _:None)
    device.model="ranchu"
    with pytest.raises(DeploymentError): installer.run("check")
    assert "ROOT" not in device.commands
    device.model=MODEL; device.allow_root=False
    with pytest.raises(DeploymentError,match="root ADB"): installer.run("check")
    assert device.uid == "2000"
    device.allow_root=True; device.enforcing=True
    with pytest.raises(DeploymentError,match="SELinux"): installer.run("check")
    assert device.uid == "2000"


def test_read_only_check_and_verified_transfer_then_detached_launch(tmp_path):
    device = Device(bundle(tmp_path)); installer = Installer(device,tmp_path,sleep=lambda _:None)
    report = installer.run("check")
    assert report["root_adb"] and not report["system_writable"] and device.uid == "2000"
    assert not any("remount" in command or "nohup" in command for command in device.commands)
    job = "a" * 32
    installer.run("install",job,report["identity"])
    assert len(device.pushes) == 5
    assert any(command.endswith('/adb-uid') and command.startswith('echo 2000') for command in device.commands)
    assert any(f"transaction.sh install {job}" in command and "nohup" in command for command in device.commands)
    assert device.uid == "0"  # The acknowledged panel job now owns unroot cleanup.
    assert installer.run("reconcile",job,report["identity"]) == "installed_test_mode"
    assert not any("token" in command or "config.json" in command for command in device.commands)


def test_identity_change_or_bad_transfer_never_launches_installation(tmp_path):
    device = Device(bundle(tmp_path)); installer = Installer(device,tmp_path,sleep=lambda _:None)
    report=installer.run("check")
    device.serial="another-panel"
    with pytest.raises(DeploymentError,match="identity changed"): installer.run("install","a"*32,report["identity"])
    assert not device.pushes and device.uid == "2000"
    device.serial="synthetic-panel-1"; device.bad_hash=True
    with pytest.raises(DeploymentError,match="transfer verification"): installer.run("install","a"*32,report["identity"])
    assert not any("nohup" in command for command in device.commands) and device.uid == "2000"


def test_websocket_endpoints_require_administrators():
    connection=SimpleNamespace(user=SimpleNamespace(is_admin=False))
    for handler in (deployment_get,deployment_start):
        with pytest.raises(Unauthorized): handler(None,connection,{})


def test_failed_sync_reconnects_before_unroot(tmp_path):
    class BrokenSync(Device):
        broken=False
        def connect(self): self.broken=False
        def push(self, source, destination):
            self.broken=True
            raise ConnectionResetError('synthetic sync failure')
        def unroot(self):
            if self.broken: raise ConnectionResetError('sync stream still broken')
            super().unroot()
    device=BrokenSync(bundle(tmp_path))
    installer=Installer(device,tmp_path,sleep=lambda _:None)
    identity=installer.run('check')['identity']
    with pytest.raises(DeploymentError,match='ADB connection failed'):
        installer.run('install','a'*32,identity)
    assert device.uid=='2000' and not any('nohup' in c for c in device.commands)


def test_no_start_acknowledgement_preserves_possible_running_recovery(tmp_path):
    class NoStart(Device):
        def shell(self, command, timeout=30):
            if 'nohup /system/bin/setsid' in command:
                self.commands.append(command)
                return 'NOT_STARTED'
            return super().shell(command,timeout)
    device=NoStart(bundle(tmp_path));installer=Installer(device,tmp_path,sleep=lambda _:None)
    identity=installer.run('check')['identity']
    device.commands.clear()
    with pytest.raises(DeploymentError,match='startup is uncertain'):
        installer.run('install','a'*32,identity)
    assert device.uid=='0' and 'UNROOT' not in device.commands


@pytest.mark.parametrize('marker_readable', [True, False])
def test_lost_launch_response_never_unroots_a_started_transaction(tmp_path, marker_readable):
    class LostResponse(Device):
        def shell(self, command, timeout=30):
            if 'nohup /system/bin/setsid' in command:
                self.commands.append(command)
                raise ConnectionResetError('response lost after transaction started')
            if command.startswith('if [ -s '):
                self.commands.append(command)
                if not marker_readable:
                    raise ConnectionResetError('panel still unreachable')
                return 'STARTED'
            return super().shell(command, timeout)
    device=LostResponse(bundle(tmp_path));installer=Installer(device,tmp_path,sleep=lambda _:None)
    identity=installer.run('check')['identity']
    device.commands.clear()
    if marker_readable:
        installer.run('install','a'*32,identity)
    else:
        with pytest.raises(DeploymentError,match='startup is uncertain'):
            installer.run('install','a'*32,identity)
    assert device.uid=='0' and 'UNROOT' not in device.commands
    assert sum('nohup /system/bin/setsid' in c for c in device.commands)==1


def test_activation_stages_the_remount_helper_without_resending_apk(tmp_path):
    device=Device(bundle(tmp_path));installer=Installer(device,tmp_path,sleep=lambda _:None)
    identity=installer.run('check')['identity']
    installer.run('activate','a'*32,identity)
    assert {Path(p).name for p in device.pushes}=={'transaction.sh','remount-system'}


def manager_fixture(tmp_path):
    async def executor(function,*args): return function(*args)
    def background(coroutine,name): return asyncio.create_task(coroutine,name=name)
    hass=SimpleNamespace(config=SimpleNamespace(path=lambda *p:str(tmp_path.joinpath(*p))),async_add_executor_job=executor,
                         async_create_background_task=background,data={})
    with patch('custom_components.dahoam.deployment.Store'):
        manager=DeploymentManager(hass)
    manager.store=SimpleNamespace(async_load=AsyncMock(return_value=None),async_save=AsyncMock())
    return manager


@pytest.mark.asyncio
async def test_jobs_are_detached_serialized_and_require_explicit_confirmation(tmp_path):
    manager=manager_fixture(tmp_path)
    device=Device(bundle(tmp_path)); manager.directory=tmp_path
    with patch('custom_components.dahoam.deployment.Adb',return_value=device), patch('custom_components.dahoam.deployment.time.sleep'):
        result=await manager.start("p","check","panel.example.invalid")
        assert result['running']
        with pytest.raises(DeploymentError,match="running"): await manager.start("other","check","panel.example.invalid")
        await manager.tasks['p']
        assert manager.view('p')['status']=='checked' and 'identity' not in manager.view('p')
        assert manager.view('p')['app_sha256']=='c'*64 and manager.view('p')['installed_app_version']=='0.1.44'
        with pytest.raises(DeploymentError,match="Confirm"): await manager.start('p','install')
        await manager.start('p','install',confirm=True)
        task=manager.tasks['p']
        await task
        assert manager.view('p')['status']=='installed_test_mode'
        assert not manager.view('p')['running']
        assert manager.view('p')['app_sha256']==manager.bundled_app()==manager.read_bundled()==json.loads((tmp_path/'payload.json').read_text())['files']['dahoam.apk']
        assert manager.view('p')['installed_app_version']==manager.view('p')['bundled_app_version']=='0.1.45'
        assert manager.view('p')['app_current']
        device.state='recovered'
        await manager.start('p','install',confirm=True)
        await manager.tasks['p']
        assert manager.view('p')['status']=='recovered' and manager.view('p')['app_sha256'] is None
        assert manager.view('p')['installed_app_version'] is None
        # Progress timeline: ordered phases with times, durations of successful runs, panel mode.
        device.state='installed_test_mode'
        await manager.start('p','install',confirm=True)
        await manager.tasks['p']
        view=manager.view('p')
        assert [p[0] for p in view['phases']]==['connecting','transferring','installed_test_mode']
        assert all(isinstance(p[1],float) for p in view['phases']) and view['phases']==sorted(view['phases'],key=lambda p:p[1])
        assert view['durations']['install']>=0 and view['mode']=='test' and view['bundled_app'] and view['now']>=view['started']
        await manager.start('p','check','panel.example.invalid')
        await manager.tasks['p']
        view=manager.view('p')
        # A later check keeps timing history, the installed build and the mode.
        assert view['status']=='checked' and view['mode']=='test' and 'install' in view['durations'] and view['app_sha256']


@pytest.mark.asyncio
@pytest.mark.parametrize("running,status", [(True, "connecting"), (False, "interrupted")])
async def test_restart_recovers_an_interrupted_check_without_reconnecting_to_a_job(tmp_path, running, status):
    manager = manager_fixture(tmp_path)
    device = Device(bundle(tmp_path))
    manager.directory = tmp_path
    manager.store.async_load.return_value = {"panels": {"p": {
        "action": "check", "host": "panel.example.invalid", "port": 5555, "job": "b" * 32,
        "running": running, "status": status,
    }}}
    await manager.load()
    view = manager.view("p")
    assert view["status"] == "check_failed" and not view["running"] and not view.get("job")
    assert "Run Check connection again" in view["error"]
    with patch("custom_components.dahoam.deployment.Adb", return_value=device):
        await manager.start("p", "check", "panel.example.invalid")
        await manager.tasks["p"]
    view = manager.view("p")
    assert view["status"] == "checked" and view["root_adb"] and not view.get("job")
    assert not device.pushes and not any("nohup" in command for command in device.commands)


@pytest.mark.asyncio
async def test_restart_preserves_transaction_and_reconciliation_never_reinstalls(tmp_path):
    manager=manager_fixture(tmp_path)
    device=Device(bundle(tmp_path)); manager.directory=tmp_path
    identity=Installer(device,tmp_path,sleep=lambda _:None).run('check')['identity']
    saved={'panels':{'p':{'identity':identity,'host':'panel.example.invalid','port':5555,'job':'b'*32,'running':True,'status':'installing'}}}
    manager.store.async_load.return_value=saved
    await manager.load()
    assert manager.view('p')['status']=='interrupted' and manager.view('p')['job']=='b'*32
    with pytest.raises(DeploymentError,match='Reconnect'): await manager.start('p','check','another.example.invalid')
    with patch('custom_components.dahoam.deployment.Adb',return_value=device), patch('custom_components.dahoam.deployment.time.sleep'):
        await manager.start('p','reconcile')
        await manager.tasks['p']
    assert manager.view('p')['status']=='installed_test_mode'
    assert not device.pushes and not any('nohup' in command for command in device.commands)


@pytest.mark.asyncio
async def test_manual_check_survives_repeated_setup_adoption_and_stale_confirmation(tmp_path):
    manager = manager_fixture(tmp_path)
    device = Device(bundle(tmp_path))
    await manager.adopt_host("p", "192.0.2.1")
    with patch("custom_components.dahoam.deployment.Adb", return_value=device):
        await manager.start("p", "check", "panel.example.invalid", 5556)
        await manager.tasks["p"]
    await manager.adopt_host("p", "192.0.2.1")
    assert (manager.view("p")["host"], manager.view("p")["port"]) == ("panel.example.invalid", 5556)
    await manager.adopt_host("p", "192.0.2.2")
    assert (manager.view("p")["host"], manager.view("p")["port"]) == ("192.0.2.2", 5556)
    with pytest.raises(DeploymentError, match="endpoint changed"):
        await manager.start("p", "update", "panel.example.invalid", 5556, confirm=True)
    assert not manager.tasks


@pytest.mark.asyncio
async def test_connection_failure_retains_job_for_recovery_without_leaking_exception(tmp_path):
    manager=manager_fixture(tmp_path)
    manager.records['p']={'identity':'a'*64,'host':'panel.example.invalid','port':5555,'status':'checked'}
    with patch('custom_components.dahoam.deployment.Adb',side_effect=RuntimeError('sensitive backend detail')):
        await manager.start('p','install',confirm=True)
        await manager.tasks['p']
    result=manager.view('p')
    assert result['status']=='interrupted' and result['job'] and 'sensitive' not in str(result)


def test_panel_recovery_executes_without_ha_and_keeps_app_data(tmp_path):
    """Execute the actual recovery shell against a disposable host filesystem."""
    import os
    import subprocess
    source=Path(__file__).resolve().parents[2]/'apps/dahoam-native/deployment/transaction.sh'
    root=tmp_path/'panel'; root.mkdir()
    binary=root/'bin'; binary.mkdir()
    commands=root/'commands'
    # Root-restricted fixture commands provide only the Android services used by recovery.
    stub='''#!/bin/sh
echo "$(basename "$0") $*" >> "$TEST_COMMANDS"
case "$(basename "$0")" in
id) echo 0 ;;
getprop) case "$1" in ro.product.model) echo rk3326_32bit_GE2218 ;; *) echo 27 ;; esac ;;
cmd) case "$*" in *resolve-activity*) echo com.gvs.touchpanel/.Home ;; esac ;;
pm) case "$1" in install) echo Success ;; esac ;;
mount|remount-system) [ "$FAIL_MOUNT" != 1 ] ;;
*) exit 0 ;;
esac
'''
    for name in ('id','getprop','cmd','pm','am','mount','chown','setprop','sleep'):
        file=binary/name;file.write_text(stub);file.chmod(0o755)
    job='c'*32
    directory=root/f'data/local/dahoam-installer/jobs/{job}';directory.mkdir(parents=True)
    base=directory.parents[1]
    (base/'active').write_text(job);(base/'lock').mkdir()
    files=root/f'data/user/0/{APP}/files';files.mkdir(parents=True)
    (files/'config.json').write_text('retained');(files/'auth.enc').write_text('retained encrypted session')
    for path in ('sys/class/backlight/backlight','system/etc/init','system/bin','proc'):(root/path).mkdir(parents=True,exist_ok=True)
    (root/'proc/net').mkdir();(root/'proc/net/unix').write_text('')
    (root/'proc/mounts').write_text('/dev/block/example /system ext4 ro,dirsync,relatime 0 0\n')
    (root/'system/etc/init/dahoam-hardware.rc').write_text('new')
    (directory/'before-rc').write_text('original rc');(directory/'absent-wrapper').touch()
    (directory/'before.apk').write_bytes(b'recovery apk')
    (directory/'remount-system').write_text(stub)
    (directory/'remount-system').chmod(0o755)
    script=source.read_text().replace('export PATH=/system/bin:/system/xbin:/vendor/bin',f'export PATH={binary}:/usr/bin:/bin')
    for prefix in ('/data/','/sys/','/system/','/proc/'):script=script.replace(prefix,str(root)+prefix)
    script_path=root/'recover.sh';script_path.write_text(script)
    env=dict(os.environ,TEST_COMMANDS=str(commands),FAIL_MOUNT='1')
    first=subprocess.run(['sh',str(script_path),'recover',job],env=env,capture_output=True)
    assert first.returncode==1 and (directory/'status').read_text().strip()=='recovery_failed'
    assert (base/'active').exists() and (files/'config.json').read_text()=='retained'
    env['FAIL_MOUNT']='0'
    env['DAHOAM_BOOT_RECOVERY']='1'
    stopped_before=commands.read_text().count('setprop ctl.stop')
    second=subprocess.run(['sh',str(script_path),'recover',job],env=env,capture_output=True)
    assert second.returncode==0,second.stderr.decode()
    assert (directory/'status').read_text().strip()=='recovered' and not (base/'active').exists()
    assert (root/'system/etc/init/dahoam-hardware.rc').read_text()=='original rc'
    assert (files/'auth.enc').read_text()=='retained encrypted session'
    assert (files/'hardware-takeover-disabled').exists()
    assert 'pm install -r -d' in commands.read_text()
    assert commands.read_text().count('setprop ctl.stop')==stopped_before


def test_status_polling_never_toggles_root(tmp_path):
    """Each root/unroot restarts adbd; polling every few seconds must not do that."""
    device=Device(bundle(tmp_path));installer=Installer(device,tmp_path,sleep=lambda _:None)
    identity=installer.run('check')['identity']
    device.commands.clear()
    for _ in range(3):
        assert installer.run('reconcile','a'*32,identity)=='installed_test_mode'
    assert 'ROOT' not in device.commands and 'UNROOT' not in device.commands and device.uid=='2000'


def test_legacy_root_only_status_falls_back_to_root_and_restores_identity(tmp_path):
    device=Device(bundle(tmp_path));device.status_readable=False
    installer=Installer(device,tmp_path,sleep=lambda _:None)
    identity=installer.run('check')['identity']
    device.commands.clear()
    assert installer.run('reconcile','a'*32,identity)=='installed_test_mode'
    assert 'ROOT' in device.commands and device.uid=='2000'


def test_recover_refreshes_verified_program_files_before_relaunch(tmp_path):
    """A job stuck on an older transaction.sh must recover with the current, verified one."""
    job='e'*32
    class Stuck(Device):
        def shell(self, command, timeout=30):
            if command.startswith('cat /data/local/dahoam-installer/active'): self.commands.append(command); return job
            return super().shell(command, timeout)
    device=Stuck(bundle(tmp_path));installer=Installer(device,tmp_path,sleep=lambda _:None)
    identity=installer.run('check')['identity']
    device.commands.clear()
    installer.run('recover',job,identity)
    destination=f'/data/local/dahoam-installer/jobs/{job}'
    assert sorted(device.pushes)==[f'{destination}/remount-system',f'{destination}/transaction.sh']
    launch=next(i for i,c in enumerate(device.commands) if 'nohup' in c and f'transaction.sh recover {job}' in c)
    verified=[i for i,c in enumerate(device.commands) if c.startswith(f'sha256sum {destination}/')]
    assert len(verified)==2 and max(verified)<launch
    device.uid='2000';device.bad_hash=True;device.pushes.clear();device.commands.clear()
    with pytest.raises(DeploymentError,match='verification'): installer.run('recover',job,identity)
    assert not any('nohup' in c for c in device.commands) and device.uid=='2000'


def test_installed_app_version_ignores_unversioned_and_malformed_builds(tmp_path):
    device = Device(bundle(tmp_path)); installer = Installer(device, tmp_path, sleep=lambda _: None)
    assert installer.app_version() == "0.1.44"
    device.version = ("0.1.0", 1)  # every APK before versioned releases
    assert installer.app_version() is None
    device.version = ("0.1.45+dev.abc1234.dirty", 1045)
    assert installer.app_version() == "0.1.45+dev.abc1234.dirty"
    device.version = ("0.1.45;reboot", 1045)
    assert installer.app_version() is None


def test_app_versions_fall_back_to_digest_for_unversioned_packages():
    from custom_components.dahoam.deployment import app_versions
    assert app_versions({}, None, None) == {"installed_app_version": None, "bundled_app_version": None, "app_current": False}
    assert app_versions({"app_sha256": "a" * 64}, "a" * 64, None) == {
        "installed_app_version": "a" * 12, "bundled_app_version": "a" * 12, "app_current": True}
    # Digest wins over equal names; version names alone only count when no digest is known.
    assert not app_versions({"app_sha256": "b" * 64, "app_version": "0.1.45"}, "a" * 64, "0.1.45")["app_current"]
    assert app_versions({"app_version": "0.1.45"}, None, "0.1.45")["app_current"]
