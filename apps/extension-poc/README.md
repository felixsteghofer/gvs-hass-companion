# S7 extension diagnostic PoC

A small standalone native app (`org.example.s7extension`). It reads the rotary
extension on `/dev/ttyS5` at 115200 baud and can exercise its four RGB indicators
and 30 ambient color slots. It does not include the KNX transport, an HA client,
network permission, firmware-update commands or MCU-reset commands. Dahoam and its
sign-in are not updated by installing this APK.

The screen shows button press/release and short/long counters, both rotary raw
counters, a bounded event log, link/ACK/error counts and an LED request preview.
Long presses use the application's 500 ms timer, avoiding duplicate MCU/app long
notifications. It does not bind button/rotary input to building controls.

LED tests are capped at 20% RGB intensity. The demo cycles dim red/green/blue,
then dim white, ending at a low standby request. The preview shows the requested
color; optical operation must be checked on the module. Live LED commands are
serialized with matching ACK waits; a rejection or timeout disables further LED
writes. There are no automatic actuator or LED-command retries.

## Build

Reuse the retained SDK/JDK and `native-debug.keystore`:

```sh
NEXTFLOOR_KEYSTORE_PASSWORD='set locally' python3 apps/extension-poc/build.py
```

The build does not generate a signing key. It runs the host tests and writes the
signed APK to ignored `.local/extension-poc/build/extension-poc.apk`. Shared native
view helpers and the already-verified CRC/frame implementation are compiled from
`apps/dahoam-native`; the Dahoam app is not rebuilt or installed.

## Emulator

```sh
python3 apps/extension-poc/emulator_test.py
```

This refuses a physical device. It verifies all four short/long paths, both rotary
directions, 30 LED frames, matching simulated ACKs and no physical transmission.
Captures remain under `.local/extension-poc/avd/`.

## Bounded physical trial

Physical use requires the owner's hardware-test authorization. The existing GVS
service must release the extension port. The runner temporarily disables/stops
GVS to prevent its known foreground relaunch, checks for remaining UART owners,
provides an internal elapsed-time lease, and restores the original enabled state
and ADB privilege afterward. No device-node permissions are changed.

```sh
GVS_ADB_SERIAL='set locally' python3 apps/extension-poc/run.py \
  --adb-port 5039 --seconds 90 --exclusive --led-writes --led-demo --install
```

Omit `--led-writes --led-demo` for input-only observation. The bound is 15–180
seconds. Hardware startup requires the runner's internal lease; pressing the
hardware button without a valid lease does not open the port. Mode switching is
disabled while a session is active. Leaving the activity closes the session.

A device-side watchdog is armed before vendor isolation. It stops the PoC and
restores GVS if the host disappears; when appropriate it also requests unrooting
ADB. Both normal cleanup and watchdog recovery revoke the hardware lease.
After verified normal cleanup, a completion marker disarms its restoration
steps. Recovery state and private captures are retained in
`.local/extension-poc/trial-*/`. Reported ACKs prove protocol acceptance, not optical
LED output or a physical actuator response.

The runner leaves GVS open. Release all buttons before the session ends so no
held input crosses into the restored native application's assignments.

## Validation boundary

Static protocol evidence and the independent-driver design are in
[the extension investigation](../../docs/s7-rotary-extension.md). Physical trial
observations are appended there. Short/long semantics and rotary counts should be
verified from captured events before integrating entity bindings into Dahoam.
Firmware/launcher/vendor APK and ETS changes are outside this PoC.


## Verified on the owner's S7

Two bounded trials verified short and long input on each of four buttons,
clockwise/counter-clockwise raw counts and visible RGB indicator/ambient output.
The owner confirmed the LED cycle. There were no CRC errors, rejected commands
or LED ACK timeouts. Both sessions restored GVS to the foreground, its original
enabled state, ADB shell UID 2000 and unchanged UART permissions. The backup
watchdog is implemented but intentional host-loss failover was not exercised.
See the linked investigation for counts, evidence and remaining limits.
