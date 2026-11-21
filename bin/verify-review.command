#!/bin/bash
# Review-fix verification: HA tests, APK build + unit tests, HA client host test,
# then install on the local AVD (emulator-5580 only) in interaction-test mode.
cd "$(dirname "$0")/.." || exit 1
OUT=.local/review-verify
LOG=$OUT/log.txt
: > "$LOG"
step() { echo "=== $1" | tee -a "$LOG"; echo "$1" > "$OUT/step.txt"; }
fail() { echo "FAILED: $1" | tee -a "$LOG"; echo "failed: $1" > "$OUT/result.txt"; echo; read -n1 -p "Press any key to close."; exit 1; }
echo running > "$OUT/result.txt"

step "HA integration tests"
PYTHONDONTWRITEBYTECODE=1 .local/companion/venv/bin/python -m pytest homeassistant/tests -q -p no:cacheprovider -o asyncio_default_fixture_loop_scope=function >> "$LOG" 2>&1 || fail "HA tests"
tail -3 "$LOG"

step "Android build (javac, ModelTest, dex, sign)"
if [ -z "$NEXTFLOOR_KEYSTORE_PASSWORD" ] && [ -f "$OUT/keystore-pass" ]; then
  NEXTFLOOR_KEYSTORE_PASSWORD=$(cat "$OUT/keystore-pass"); export NEXTFLOOR_KEYSTORE_PASSWORD
fi
if [ -z "$NEXTFLOOR_KEYSTORE_PASSWORD" ]; then
  read -s -p "Keystore password for the retained Dahoam signing key: " NEXTFLOOR_KEYSTORE_PASSWORD; echo
  export NEXTFLOOR_KEYSTORE_PASSWORD
fi
python3 apps/dahoam-native/build.py >> "$LOG" 2>&1 || fail "build"
unset NEXTFLOOR_KEYSTORE_PASSWORD NEXTFLOOR_KEY_PASSWORD

step "HA client host test (token refresh, reconnects)"
python3 apps/dahoam-native/test_ha_connection.py >> "$LOG" 2>&1 || fail "HA connection test"

step "Emulator install (interaction test, mocked KNX, live HA sign-in)"
./bin/s7-emulator status >> "$LOG" 2>&1 || { ./bin/s7-emulator start >> "$LOG" 2>&1 || fail "emulator start"; }
for i in $(seq 1 90); do [ "$(adb -s emulator-5580 shell getprop sys.boot_completed 2>/dev/null | tr -d '\r')" = 1 ] && break; sleep 2; done
adb -s emulator-5580 logcat -c
python3 apps/dahoam-native/emulator.py --interaction-test >> "$LOG" 2>&1 || fail "emulator install"
sleep 25
adb -s emulator-5580 shell pidof org.example.dahoam >> "$LOG" 2>&1 || fail "app not running after launch"
adb -s emulator-5580 logcat -d -b crash > "$OUT/crash.txt" 2>&1
adb -s emulator-5580 logcat -d -s Dahoam:D AndroidRuntime:E DahoamCommand:I > "$OUT/logcat.txt" 2>&1
adb -s emulator-5580 exec-out screencap -p > "$OUT/screen.png"
grep -q "org.example.dahoam" "$OUT/crash.txt" && fail "crash in logcat (see $OUT/crash.txt)"
echo ok > "$OUT/result.txt"
step "done"
echo "All checks passed. You can close this window."
