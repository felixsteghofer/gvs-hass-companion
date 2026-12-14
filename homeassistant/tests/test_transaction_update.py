"""Run the real panel transaction script for an update on a disposable host filesystem."""
import os
import subprocess
from pathlib import Path

import pytest

APP = "org.example.dahoam"
SCRIPT = Path(__file__).resolve().parents[2] / "apps/dahoam-native/deployment/transaction.sh"
STUB = r'''#!/bin/sh
echo "$(basename "$0") $*" >> "$TEST_COMMANDS"
case "$(basename "$0")" in
id) echo 0 ;;
getprop) case "$1" in ro.product.model) echo rk3326_32bit_GE2218 ;; ro.build.version.sdk) echo 27 ;; init.svc.dahoam_hardware) echo running ;; *) echo "" ;; esac ;;
cmd)
  case "$*" in
  *"-p com.gvs.touchpanel"*) echo com.gvs.touchpanel/.Home ;;
  *resolve-activity*)
    last=$(grep 'set-home-activity' "$TEST_COMMANDS" | tail -1)
    case "$last" in *org.example.dahoam*) echo org.example.dahoam/.MainActivity ;; *com.gvs.touchpanel*) echo com.gvs.touchpanel/.Home ;; *) echo "$BEFORE_HOME" ;; esac ;;
  esac ;;
pm) case "$1" in install) echo Success ;; path) echo "package:$APK_PATH" ;; esac ;;
sha256sum) /usr/bin/shasum -a 256 "$1" | sed 's/  .*//' ;;
stat) case "$*" in *%u:%g:%a*) case "$*" in *.rc) echo 0:0:644 ;; *) echo 0:0:755 ;; esac ;; *) echo 10050 ;; esac ;;
ls) echo "u:object_r:system_file:s0 $2" ;;
blockdev) echo 0 ;;
nohup) /bin/sleep 3 & ;;
am)
  case "$*" in *"--ez interaction_test"*)
    mode=$(echo "$*" | sed 's/.*--ez interaction_test \([a-z]*\).*/\1/')
    printf '{"hardware_owned":true,"knx_live":true,"rotary_active":true,"backlight_ready":true,"interaction_test":%s,"knx_mock":false}' "$mode" > "$FILES_DIR/runtime-status.json" ;;
  esac ;;
remount-system)
  if [ "$1" = ro ] && [ -n "$BUSY_ONCE" ] && [ ! -e "$BUSY_ONCE" ]; then
    touch "$BUSY_ONCE"; exit 16
  fi
  exit 0 ;;
df) if [ -n "$DF_FREE" ]; then echo "Filesystem 1K-blocks Used Available Use% Mounted"; echo "/dev/x 4829164 4488000 $DF_FREE 93% /data"; else /bin/df -k "$2"; fi ;;
*) exit 0 ;;
esac
'''


def sandbox(tmp_path, before_home, test_policy=False):
    root = tmp_path / "panel"
    binary = root / "bin"; binary.mkdir(parents=True)
    for name in ("id", "getprop", "cmd", "pm", "am", "chown", "setprop", "sleep", "sha256sum", "stat", "restorecon",
                 "blockdev", "nohup", "dumpsys", "df", "ls"):
        stub = binary / name; stub.write_text(STUB); stub.chmod(0o755)
    job = "d" * 32
    jobdir = root / f"data/local/dahoam-installer/jobs/{job}"; jobdir.mkdir(parents=True)
    files = root / f"data/user/0/{APP}/files"; files.mkdir(parents=True)
    (files / "auth.enc").write_text("retained encrypted session")
    if test_policy:
        (files / "interaction-test").write_text("")
    apk = root / "data/app/x/base.apk"; apk.parent.mkdir(parents=True); apk.write_bytes(b"new build")
    for name, data in (("dahoam.apk", b"new build"), ("dahoam-hardware.rc", b"rc"), ("dahoam-hardware.sh", b"sh")):
        (jobdir / name).write_bytes(data)
    (jobdir / "remount-system").write_text(STUB); (jobdir / "remount-system").chmod(0o755)
    (jobdir / "adb-uid").write_text("0")
    for path in ("sys/class/backlight/backlight", "system/etc/init", "system/bin", "proc/net"):
        (root / path).mkdir(parents=True, exist_ok=True)
    (root / "proc/net/unix").write_text("")
    (root / "proc/mounts").write_text("/dev/block/example /system ext4 ro,dirsync,relatime 0 0\n")
    script = SCRIPT.read_text().replace("export PATH=/system/bin:/system/xbin:/vendor/bin", f"export PATH={binary}:/usr/bin:/bin")
    for prefix in ("/data/", "/sys/", "/system/", "/proc/"):
        script = script.replace(prefix, str(root) + prefix)
    path = jobdir / "transaction.sh"; path.write_text(script)
    env = dict(os.environ, TEST_COMMANDS=str(root / "commands"), BEFORE_HOME=before_home, FILES_DIR=str(files), APK_PATH=str(apk))
    return path, job, jobdir, files, root, env


@pytest.mark.parametrize("before_home,test_policy,status,marker,mode", [
    ("org.example.dahoam/.MainActivity", False, "activated", False, "false"),
    ("org.example.dahoam/.MainActivity", True, "activated", True, "true"),
    ("com.gvs.touchpanel/.Home", False, "installed_test_mode", True, None),
])
def test_update_restores_the_previous_mode(tmp_path, before_home, test_policy, status, marker, mode):
    path, job, jobdir, files, root, env = sandbox(tmp_path, before_home, test_policy)
    run = subprocess.run(["sh", str(path), "update", job], env=env, capture_output=True, timeout=60)
    assert run.returncode == 0, run.stderr.decode()[-800:]
    assert (jobdir / "status").read_text().strip() == status
    commands = (root / "commands").read_text()
    # The payload was installed and validated with commands suppressed in every case.
    assert "pm install -r" in commands and "--ez interaction_test true" in commands
    assert (files / "interaction-test").exists() == marker
    assert (files / "auth.enc").read_text() == "retained encrypted session"
    assert not (root / "data/local/dahoam-installer/active").exists()
    if mode:
        assert commands.rstrip().splitlines()[-1].endswith(f"--ez interaction_test {mode}") or f"--ez interaction_test {mode}" in commands
        assert "set-home-activity --user 0 org.example.dahoam/.MainActivity" in commands
        assert not (root / "data/local/dahoam-installer/install-original-test").exists()
    else:
        assert "set-home-activity --user 0 org.example.dahoam" not in commands
        assert (root / "data/local/dahoam-installer/install-original-test").read_text().strip() == "false"


def test_install_still_ends_in_test_mode_on_an_active_panel(tmp_path):
    path, job, jobdir, files, root, env = sandbox(tmp_path, "org.example.dahoam/.MainActivity")
    run = subprocess.run(["sh", str(path), "install", job], env=env, capture_output=True, timeout=60)
    assert run.returncode == 0, run.stderr.decode()[-800:]
    assert (jobdir / "status").read_text().strip() == "installed_test_mode" and (files / "interaction-test").exists()


def test_finished_jobs_drop_their_apk_copies(tmp_path):
    path, job, jobdir, files, root, env = sandbox(tmp_path, "org.example.dahoam/.MainActivity")
    jobs = root / "data/local/dahoam-installer/jobs"
    def old(name, status):
        folder = jobs / name; folder.mkdir()
        (folder / "dahoam.apk").write_bytes(b"x"); (folder / "before.apk").write_bytes(b"y")
        if status is not None:
            (folder / "status").write_text(status + "\n")
        os.utime(folder, (1, 1))
        return folder
    done, recovered, broken = old("a" * 32, "activated"), old("b" * 32, "recovered"), old("c" * 32, "recovery_failed")
    stale = old("e" * 32, None)
    pending = jobs / ("f" * 32); pending.mkdir(); (pending / "dahoam.apk").write_bytes(b"next")  # newer, not started
    run = subprocess.run(["sh", str(path), "update", job], env=env, capture_output=True, timeout=60)
    assert run.returncode == 0, run.stderr.decode()[-800:]
    assert (jobdir / "status").read_text().strip() == "activated"
    for folder in (done, recovered, stale, jobdir):
        assert not (folder / "dahoam.apk").exists() and not (folder / "before.apk").exists(), folder.name
    assert (broken / "before.apk").exists() and (broken / "dahoam.apk").exists()
    assert (pending / "dahoam.apk").exists()
    assert (done / "status").exists()


def test_update_stops_before_any_change_without_free_storage(tmp_path):
    path, job, jobdir, files, root, env = sandbox(tmp_path, "org.example.dahoam/.MainActivity")
    run = subprocess.run(["sh", str(path), "update", job], env=dict(env, DF_FREE="349000"), capture_output=True, timeout=60)
    assert run.returncode == 1
    assert (jobdir / "status").read_text().strip() == "insufficient_storage"
    assert "free_kb=349000" in (jobdir / "storage").read_text()
    commands = (root / "commands").read_text()
    # Nothing on the panel changed: no install, no Home switch, no recovery state, lock released.
    assert "pm install" not in commands and "set-home-activity" not in commands and "am force-stop" not in commands
    installer = root / "data/local/dahoam-installer"
    assert not (installer / "active").exists() and not (installer / "lock").exists()
    assert (jobdir / "dahoam.apk").exists()

@pytest.mark.parametrize("rollback", [False, True])
def test_unchanged_boot_files_keep_system_read_only(tmp_path, rollback):
    path, job, jobdir, files, root, env = sandbox(tmp_path, "org.example.dahoam/.MainActivity")
    (root / "system/etc/init/dahoam-hardware.rc").write_bytes(b"rc")
    (root / "system/bin/dahoam-hardware.sh").write_bytes(b"sh")
    if rollback:
        path.write_text(path.read_text().replace("ready || fail", "false || fail"))
    run = subprocess.run(["sh", str(path), "update", job], env=env, capture_output=True, timeout=30)
    assert run.returncode == int(rollback), run.stderr.decode()
    assert (jobdir / "status").read_text().strip() == ("recovered" if rollback else "activated")
    commands = (root / "commands").read_text()
    assert "pm install -r" in commands
    assert "remount-system" not in commands and "blockdev" not in commands
    assert (files / "auth.enc").read_text() == "retained encrypted session"


def test_changed_boot_files_retry_busy_read_only_remount(tmp_path):
    path, job, jobdir, files, root, env = sandbox(tmp_path, "org.example.dahoam/.MainActivity")
    (root / "system/etc/init/dahoam-hardware.rc").write_bytes(b"rc")
    (root / "system/bin/dahoam-hardware.sh").write_bytes(b"old")
    env["BUSY_ONCE"] = str(root / "busy")
    run = subprocess.run(["sh", str(path), "update", job], env=env, capture_output=True, timeout=30)
    assert run.returncode == 0, run.stderr.decode()
    assert (jobdir / "status").read_text().strip() == "activated"
    assert (root / "system/bin/dahoam-hardware.sh").read_bytes() == b"sh"
    commands = (root / "commands").read_text()
    assert commands.count("remount-system rw") == 1
    assert commands.count("remount-system ro") == 2
    assert "errno=16" in run.stderr.decode()
