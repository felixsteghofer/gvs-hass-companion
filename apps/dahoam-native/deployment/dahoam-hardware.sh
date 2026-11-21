#!/system/bin/sh
# Recover the vendor BEFORE allowing custom hardware use after every reboot.
export PATH=/system/bin:/system/xbin:/vendor/bin
# A reboot during installation must recover before launching any APK code as root.
INSTALLER=/data/local/dahoam-installer
if [ -f "$INSTALLER/active" ] && [ "$1" != validation ] && [ "$(getprop sys.dahoam.install_validation)" != "$(cat "$INSTALLER/active")" ]; then
    job=$(cat "$INSTALLER/active")
    case "$job" in ''|*[!a-f0-9]*) exit 1 ;; esac
    DAHOAM_BOOT_RECOVERY=1 /system/bin/sh "$INSTALLER/jobs/$job/transaction.sh" recover "$job"
    exit $?
fi
[ ! -e "$INSTALLER/maintenance" ] || exit 0
APP=org.example.dahoam
VENDOR=com.gvs.touchpanel
FILES=/data/user/0/$APP/files
restore_gvs() {
    # Persist failure rollback so another Home launch cannot reclaim hardware.
    if [ -d "$FILES" ]; then
        touch "$FILES/hardware-takeover-disabled"
        owner=$(stat -c %u "/data/user/0/$APP")
        chown "$owner:$owner" "$FILES/hardware-takeover-disabled"
    fi
    am force-stop "$APP"
    echo 0 > /sys/class/backlight/backlight/bl_power
    pm enable --user 0 "$VENDOR" || return 1
    target=$(cmd package resolve-activity --brief --user 0 -a android.intent.action.MAIN -c android.intent.category.HOME -p "$VENDOR" | tail -1)
    case "$target" in com.gvs.touchpanel/*) ;; *) return 1 ;; esac
    cmd package set-home-activity --user 0 "$target" || return 1
    am start -W -n "$target" >/dev/null 2>&1
}
pm enable --user 0 "$VENDOR" || exit 1
echo 0 > /sys/class/backlight/backlight/bl_power
if [ -e "$FILES/hardware-takeover-disabled" ]; then
    restore_gvs
    exit
fi
apk=$(pm path "$APP" | sed -n 's/^package://p' | head -1)
uid=$(stat -c %u "/data/user/0/$APP")
case "$apk" in /data/app/*/base.apk) ;; *) restore_gvs; exit 1 ;; esac
case "$uid" in ''|*[!0-9]*) restore_gvs; exit 1 ;; esac
[ "$uid" -ge 10000 ] || { restore_gvs; exit 1; }
export CLASSPATH="$apk"
app_process /system/bin org.example.dahoam.HardwareHelper "$uid" enable
# The helper's independent watchdog also runs: let it finish before Home recovery.
sleep 4
restore_gvs
