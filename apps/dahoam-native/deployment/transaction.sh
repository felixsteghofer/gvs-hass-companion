#!/system/bin/sh
# Fixed operations only. Run from a root-owned job directory; never accepts shell text.
export PATH=/system/bin:/system/xbin:/vendor/bin
umask 077
BASE=/data/local/dahoam-installer
APP=org.example.dahoam
VENDOR=com.gvs.touchpanel
FILES=/data/user/0/$APP/files
RC=/system/etc/init/dahoam-hardware.rc
WRAPPER=/system/bin/dahoam-hardware.sh
action=$1
job=$2
case "$job" in ''|*[!a-f0-9]*) exit 2 ;; esac
[ ${#job} -eq 32 ] || exit 2
D=$BASE/jobs/$job
restore_adb() {
    [ "$(cat "$D/adb-uid" 2>/dev/null)" = 2000 ] || return 0
    [ "$(getprop service.adb.root)" = 1 ] || return 0
    setprop service.adb.root 0
    setprop ctl.restart adbd
}
# Restores adbd even if HA disappeared; the detached job keeps its root identity.
trap restore_adb EXIT
# Status and the active job id are the only world-readable files (0644, in 0711 folders),
# so HA can follow progress as the ordinary ADB user without restarting adbd as root.
status() { echo "$1" > "$D/status.new" && chmod 644 "$D/status.new" && mv "$D/status.new" "$D/status"; }
remount_system() {
    mode=$1
    case "$mode" in ro|rw) ;; *) return 1 ;; esac
    kind=$(sed -n 's/^[^ ]* \/system \([^ ]*\) .*/\1/p' /proc/mounts)
    [ "$kind" = ext4 ] || return 1
    options=$(sed -n 's/^[^ ]* \/system [^ ]* \([^ ]*\) .*/\1/p' /proc/mounts)
    flags=0
    for pair in nosuid:2 nodev:4 noexec:8 sync:16 mand:64 dirsync:128 noatime:1024 nodiratime:2048 relatime:2097152 strictatime:16777216 lazytime:33554432; do
        option=${pair%:*}; value=${pair#*:}
        case ",$options," in *",$option,"*) flags=$((flags+value)) ;; esac
    done
    # This toybox passes the VFS flag dirsync as filesystem data, causing EINVAL.
    # The fixed-path helper preserves VFS flags and supplies NULL filesystem data.
    # Verified boot marks the system block device read-only at every boot; a writable
    # remount then fails with EROFS. Lift it only for this job and restore it on ro.
    device=$(sed -n 's/^\(\/dev\/block\/[^ ]*\) \/system .*/\1/p' /proc/mounts)
    [ -n "$device" ] || return 1
    if [ "$mode" = rw ] && [ "$(blockdev --getro "$device")" = 1 ]; then
        [ -f "$D/system-block-was-ro" ] || touch "$D/system-block-was-ro" || return 1
        blockdev --setrw "$device" || return 1
    fi
    chmod 700 "$D/remount-system" || return 1
    tries=0
    while :; do
        "$D/remount-system" "$mode" "$flags" && break
        errno=$?
        echo "remount /system $mode failed: errno=$errno" >&2
        # The helper returns Linux errno. Only a busy read-only transition is transient.
        [ "$mode" = ro ] && [ "$errno" = 16 ] && [ "$tries" -lt 5 ] || return 1
        tries=$((tries+1))
        sync
        sleep 1
    done
    if [ "$mode" = ro ] && [ -f "$D/system-block-was-ro" ]; then
        blockdev --setro "$device" || return 1
    fi
}
home() { cmd package resolve-activity --brief --user 0 -a android.intent.action.MAIN -c android.intent.category.HOME "$@" | tail -1; }
gvs() {
    am force-stop "$APP" || return 1
    echo 0 > /sys/class/backlight/backlight/bl_power || return 1
    pm enable --user 0 "$VENDOR" >/dev/null || return 1
    component=$(home -p "$VENDOR")
    case "$component" in com.gvs.touchpanel/*) ;; *) return 1 ;; esac
    cmd package set-home-activity --user 0 "$component" >/dev/null || return 1
    am start -W -n "$component" >/dev/null || return 1
}
stop_broker() {
    touch "$BASE/maintenance"
    # Stopping the app closes its UART descriptors before vendor recovery.
    am force-stop "$APP"
    [ "$DAHOAM_BOOT_RECOVERY" = 1 ] || setprop ctl.stop dahoam_hardware
    if [ "$DAHOAM_BOOT_RECOVERY" != 1 ]; then
    for proc in /proc/[0-9]*; do
        line=$(tr '\000' ' ' < "$proc/cmdline" 2>/dev/null)
        case "$line" in
            *org.example.dahoam.HardwareHelper*|*'/system/bin/sh /system/bin/dahoam-hardware.sh'*|*'kill -0 '*'dahoam-hardware-heartbeat'*)
                [ "$(stat -c %u "$proc" 2>/dev/null)" = 0 ] && kill -9 "${proc##*/}" 2>/dev/null ;;
        esac
    done
    fi
    # Allow the independent broker watchdog to finish restoring GVS.
    sleep 5
    ! grep -q 'org.example.dahoam.hardware.v1' /proc/net/unix
}
restore_markers() {
    [ -d "$FILES" ] || return 0
    for marker in interaction-test hardware-takeover-disabled; do
        if [ -f "$D/was-$marker" ]; then
            touch "$FILES/$marker" || return 1
            owner=$(stat -c %u "/data/user/0/$APP")
            chown "$owner:$owner" "$FILES/$marker" || return 1
        elif [ -f "$D/absent-$marker" ]; then
            rm -f "$FILES/$marker" || return 1
        fi
    done
}
# Routine APK upgrades need no system writes when both boot files are intact.
# Check metadata too so a damaged installation still gets repaired.
boot_file_matches() {
    [ -f "$1" ] && [ ! -L "$1" ] && cmp -s "$1" "$2" &&
        [ "$(stat -c '%u:%g:%a' "$1")" = "0:0:$3" ] &&
        [ "$(ls -Z "$1" | cut -d' ' -f1)" = u:object_r:system_file:s0 ]
}
finish() {
    if [ -f "$D/system-was-ro" ] && [ ! -f "$D/system-untouched" ]; then
        remount_system ro || return 1
    fi
    rm -f "$BASE/active" "$BASE/maintenance"
    setprop sys.dahoam.install_validation ''
    rmdir "$BASE/lock" 2>/dev/null
    prune_jobs all
}
# Each job holds the new APK and a copy of the previous one (about 64 MB each). Once a job has ended
# nothing reads them again; retained copies filled /data until installs failed with INSUFFICIENT_STORAGE.
# A job that still needs recovery keeps its files; a job without status keeps its payload until it is
# more than a day old (transferred but never started). Small status, log and marker files stay for diagnosis.
prune_jobs() {
    for j in "$BASE"/jobs/*; do
        [ -d "$j" ] || continue
        if [ "$j" = "$D" ] && [ "$1" != all ]; then continue; fi
        if [ "$j" != "$D" ]; then
            case "$(cat "$j/status" 2>/dev/null)" in
                activated|installed_test_mode|restored|recovered) ;;
                '') [ -n "$(find "$j" -maxdepth 0 -mtime +1 2>/dev/null)" ] || continue ;;  # never started, abandoned
                *) continue ;;
            esac
        fi
        rm -f "$j/dahoam.apk" "$j/before.apk" "$j/before.apk.new"
    done
}
recover() {
    # Reentrant: retained files are never consumed by recovery.
    stop_broker || return 1
    gvs || return 1
    # Old jobs lack this marker and must still follow the original rollback path.
    if [ ! -f "$D/system-untouched" ]; then
        remount_system rw || return 1
        for item in rc wrapper; do
            [ "$item" = rc ] && target=$RC || target=$WRAPPER
            if [ -f "$D/before-$item" ]; then
                cp "$D/before-$item" "$target" || return 1
            elif [ -f "$D/absent-$item" ]; then
                rm -f "$target" || return 1
            fi
        done
        [ ! -f "$RC" ] || chmod 644 "$RC"
        [ ! -f "$WRAPPER" ] || chmod 755 "$WRAPPER"
    fi
    if [ -f "$D/before.apk" ]; then
        pm install -r -d "$D/before.apk" > "$D/rollback-install.log" 2>&1 || return 1
        grep -q '^Success' "$D/rollback-install.log" || return 1
    fi
    # First-install failure retains the new app and its data, but leaves GVS active.
    restore_markers || return 1
    if [ -f "$D/before-original-test" ]; then
        cp "$D/before-original-test" "$BASE/install-original-test" || return 1
    elif [ -f "$D/absent-original-test" ]; then
        rm -f "$BASE/install-original-test" || return 1
    fi
    # Recovery intentionally leaves GVS as Home; reactivation is explicit.
    if [ -d "$FILES" ]; then
        touch "$FILES/hardware-takeover-disabled"
        owner=$(stat -c %u "/data/user/0/$APP")
        chown "$owner:$owner" "$FILES/hardware-takeover-disabled"
    fi
    sync
    finish || return 1
    status recovered
}
[ "$(id -u)" = 0 ] || exit 2
[ "$(getprop ro.product.model)" = rk3326_32bit_GE2218 ] || exit 2
[ "$(getprop ro.build.version.sdk)" = 27 ] || exit 2
case "$action" in install|update|activate|restore|recover|watch) echo READY > "$D/started-$action" ;; esac
case "$action" in
recover)
    if [ "$(cat "$BASE/active" 2>/dev/null)" = "$job" ]; then
        recover || { status recovery_failed; exit 1; }
    fi
    exit 0 ;;
watch)
    # Survives HA/ADB loss and a killed or hung installer process.
    pid=$3
    case "$pid" in ''|*[!0-9]*) exit 2 ;; esac
    count=0
    while kill -0 "$pid" 2>/dev/null && [ "$count" -lt 240 ]; do sleep 2; count=$((count+1)); done
    [ "$(cat "$BASE/active" 2>/dev/null)" = "$job" ] || exit 0
    kill -9 "$pid" 2>/dev/null
    recover || { status recovery_failed; exit 1; }
    exit 0 ;;
install|update|activate|restore) ;;
*) exit 2 ;;
esac
mkdir "$BASE/lock" || { status busy; exit 1; }
if [ "$action" = install ] || [ "$action" = update ]; then
    # Check space before anything changes: pm needs room for the installed copy and the backup of the
    # previous APK, plus Android's low-storage reserve (10 % of /data, at most 500 MB). Without it the
    # install and then the rollback fail with INSUFFICIENT_STORAGE and the panel is left on GVS.
    prune_jobs
    size=$(stat -c %s "$D/dahoam.apk" 2>/dev/null)
    set -- $(df -k "$BASE" | tail -1)
    total=$2 free=$4
    case "$size$total$free" in ''|*[!0-9]*) status insufficient_storage; rmdir "$BASE/lock"; exit 1 ;; esac
    reserve=$((total / 10))
    [ "$reserve" -le 512000 ] || reserve=512000
    need=$((size * 3 / 1024 + reserve))
    echo "free_kb=$free need_kb=$need" > "$D/storage"
    chmod 644 "$D/storage"
    if [ "$free" -lt "$need" ]; then
        status insufficient_storage
        rmdir "$BASE/lock"
        exit 1
    fi
fi
trap 'status recovering; recover || status recovery_failed; exit 1' HUP INT TERM
fail() { echo "Failed during $(cat "$D/status" 2>/dev/null)" >&2; status recovering; recover || status recovery_failed; exit 1; }
status preparing
system_options=$(sed -n 's/^[^ ]* \/system [^ ]* \([^ ]*\) .*/\1/p' /proc/mounts)
case ",$system_options," in *,ro,*) touch "$D/system-was-ro" ;; esac
# Decide before arming recovery. No system files can change on this path,
# even if the app subsequently fails validation and rolls back.
if { [ "$action" != install ] && [ "$action" != update ]; } ||
   { boot_file_matches "$RC" "$D/dahoam-hardware.rc" 644 &&
     boot_file_matches "$WRAPPER" "$D/dahoam-hardware.sh" 755; }; then
    touch "$D/system-untouched" || { status failed; rmdir "$BASE/lock"; exit 1; }
fi
# Arm recovery before even the backup copy, so a killed preparer is reconcilable.
echo "$job" > "$BASE/active.new" && chmod 644 "$BASE/active.new" && mv "$BASE/active.new" "$BASE/active" || fail
nohup /system/bin/sh "$D/transaction.sh" watch "$job" $$ > "$D/watch.log" 2>&1 < /dev/null &
watch=$!
kill -0 "$watch" || fail
# Record everything before modifying runtime state. No app data/HA tokens leave the panel.
home > "$D/before-home"
if [ -f "$BASE/install-original-test" ]; then
    cp "$BASE/install-original-test" "$D/before-original-test" || fail
else
    touch "$D/absent-original-test" || fail
fi
dumpsys package "$VENDOR" | sed -n 's/.*User 0:.*enabled=\([0-9]*\).*/\1/p' > "$D/before-vendor"
for marker in interaction-test hardware-takeover-disabled; do
    if [ -f "$FILES/$marker" ]; then
        touch "$D/was-$marker" || fail
    else
        touch "$D/absent-$marker" || fail
    fi
done
for item in rc wrapper; do
    [ "$item" = rc ] && target=$RC || target=$WRAPPER
    if [ -f "$target" ]; then cp "$target" "$D/before-$item.new" && mv "$D/before-$item.new" "$D/before-$item" || fail
    else touch "$D/absent-$item" || fail; fi
done
apk=$(pm path "$APP" | sed -n 's/^package://p')
if [ -n "$apk" ]; then
    case "$apk" in /data/app/*/base.apk) ;; *) fail ;; esac
    cp "$apk" "$D/before.apk.new" || fail
    [ "$(sha256sum "$apk" | cut -d' ' -f1)" = "$(sha256sum "$D/before.apk.new" | cut -d' ' -f1)" ] || fail
    mv "$D/before.apk.new" "$D/before.apk" || fail
fi
if [ ! -f "$D/system-untouched" ]; then
    remount_system rw || fail
    cp "$D/dahoam-hardware.rc" "$RC.new" && chmod 644 "$RC.new" && mv "$RC.new" "$RC" || fail
    cp "$D/dahoam-hardware.sh" "$WRAPPER.new" && chmod 755 "$WRAPPER.new" && mv "$WRAPPER.new" "$WRAPPER" || fail
    restorecon "$RC" "$WRAPPER" || fail
    sync
fi
status handover
stop_broker || fail
gvs || fail
if [ "$action" = install ] || [ "$action" = update ]; then
    status installing
    pm install -r "$D/dahoam.apk" > "$D/install.log" 2>&1 || fail
    grep -q '^Success' "$D/install.log" || fail
    installed=$(pm path "$APP" | sed -n 's/^package://p')
    [ "$(sha256sum "$installed" | cut -d' ' -f1)" = "$(sha256sum "$D/dahoam.apk" | cut -d' ' -f1)" ] || fail
fi
if [ "$action" = restore ]; then
    if [ -d "$FILES" ]; then
        restore_markers || fail
        touch "$FILES/hardware-takeover-disabled" || fail
        owner=$(stat -c %u "/data/user/0/$APP")
        chown "$owner:$owner" "$FILES/hardware-takeover-disabled" || fail
    fi
    finish || fail
    status restored
    exit 0
fi
[ -d "$FILES" ] || mkdir -p "$FILES"
owner=$(stat -c %u "/data/user/0/$APP")
case "$owner" in ''|*[!0-9]*) fail ;; esac
[ "$owner" -ge 10000 ] || fail
chown "$owner:$owner" "$FILES" || fail
restorecon "$FILES" || fail
# Runtime validation always suppresses outgoing commands, including after process restart.
touch "$FILES/interaction-test" || fail
rm -f "$FILES/hardware-takeover-disabled"
chown "$owner:$owner" "$FILES/interaction-test" || fail
rm -f "$BASE/maintenance"
# init already knows the service on upgrades. A new rc is registered on next boot;
# first installations use the same wrapper directly until that boot.
if [ -n "$(getprop init.svc.dahoam_hardware)" ]; then
    setprop sys.dahoam.install_validation "$job" || fail
    setprop ctl.start dahoam_hardware || fail
else
    nohup /system/bin/sh "$WRAPPER" validation > "$D/broker.log" 2>&1 < /dev/null &
fi
# The boot wrapper must not interpret this live validation as an interrupted installation.
# A separate validation entry point skips only the boot recovery branch.
sleep 1
status validating
rm -f "$FILES/runtime-status.json"
am start -W -n "$APP/.MainActivity" --ez interaction_test true > /dev/null || fail
count=0
ready() {
    for field in hardware_owned knx_live rotary_active backlight_ready interaction_test; do
        grep -q "\"$field\"[[:space:]]*:[[:space:]]*true" "$FILES/runtime-status.json" || return 1
    done
    grep -q '"knx_mock"[[:space:]]*:[[:space:]]*false' "$FILES/runtime-status.json"
}
while [ "$count" -lt 45 ]; do
    ready && break
    sleep 1; count=$((count+1))
done
ready || fail
# An update returns a panel that was running Dahoam as Home to that state; a first
# installation, or an update of a panel that was on GVS, stays in test mode.
reactivate=false
[ "$action" = activate ] && reactivate=true
if [ "$action" = update ]; then
    case "$(cat "$D/before-home" 2>/dev/null)" in org.example.dahoam/*) reactivate=true ;; esac
fi
if [ "$reactivate" = true ]; then
    cmd package set-home-activity --user 0 "$APP/.MainActivity" >/dev/null || fail
    case "$(home)" in org.example.dahoam/*) ;; *) fail ;; esac
fi
# Installation leaves the panel in test mode until the owner explicitly activates it.
if [ "$reactivate" = true ]; then
    restore_markers || fail
    rm -f "$FILES/hardware-takeover-disabled"
fi
sync
if [ "$reactivate" = true ]; then
    mode=false
    [ ! -f "$D/was-interaction-test" ] || mode=true
    # The installer's temporary marker must not become an owner's permanent test policy.
    if [ -f "$BASE/install-original-test" ]; then
        mode=$(cat "$BASE/install-original-test")
        case "$mode" in true|false) ;; *) fail ;; esac
    fi
    if [ "$mode" = true ]; then
        touch "$FILES/interaction-test"
        chown "$owner:$owner" "$FILES/interaction-test" || fail
    else
        rm -f "$FILES/interaction-test" || fail
    fi
    rm -f "$FILES/runtime-status.json"
    am start -W -n "$APP/.MainActivity" --ez interaction_test "$mode" >/dev/null || fail
    count=0
    while [ "$count" -lt 15 ]; do
        grep -q "\"interaction_test\"[[:space:]]*:[[:space:]]*$mode" "$FILES/runtime-status.json" && break
        sleep 1; count=$((count+1))
    done
    grep -q "\"interaction_test\"[[:space:]]*:[[:space:]]*$mode" "$FILES/runtime-status.json" || fail
    rm -f "$BASE/install-original-test"
    finish || fail
    status activated
else
    if [ ! -f "$BASE/install-original-test" ]; then
        mode=false
        [ ! -f "$D/was-interaction-test" ] || mode=true
        echo "$mode" > "$BASE/install-original-test" || fail
    fi
    finish || fail
    status installed_test_mode
fi
