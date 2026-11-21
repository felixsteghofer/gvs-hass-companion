# S7 KNX hardware PoC

A standalone Android app that speaks directly to the S7 KNX module through
`/dev/ttyS0`. The protocol and parser are independently implemented in Java.
It uses the panel's hidden `android.hardware.SerialPort` framework API through
reflection, at 115200 baud. It bundles no GVS code, JNI libraries, plan data or
network credentials, and requests no network permission.

Verified on the owner's Android 8.1 S7: ordinary app UID, no system/shared UID,
no platform signature and no root in the app. The device currently exposes the
UART with permissive access. This is specific to this panel/build; the hidden
API and permissions are not a portable Android contract.

See [measured results](../../docs/knx-poc-results.md). The custom client works
independently of the running vendor Android process. Two direct UART readers
interfere with each other, even when the second reader sends nothing.

## Build

Reuse the existing toolchain and retained signing keystore:

```sh
# Supply the signing password through your local environment.
python3 apps/knx-poc/build.py
adb -s "$GVS_ADB_SERIAL" install -r .local/knx-poc/build/knx-poc.apk
```

`NEXTFLOOR_KEYSTORE_PASSWORD` is required. `NEXTFLOOR_KEY_PASSWORD` defaults to
the same value. `NEXTFLOOR_WORKDIR` and `NEXTFLOOR_JDK` have the same meanings
as in the existing native app build. No key is generated or overwritten.
The build compiles and runs protocol checks against verified CRC vectors,
damaged frames, fragmented input, stream resynchronization and sequence wrap.
The probe's application ID is `org.example.knxpoc`, separate from NextFloor.

## Read-only inspection

```sh
python3 apps/knx-poc/run.py inspect
python3 apps/knx-poc/run.py open
```

Set `GVS_ADB_SERIAL` locally, or pass `--serial`. `--adb-port` selects a local
ADB server (default 5037). This investigation used a separate server because
the existing server could not reach the panel.

`inspect` checks permissions and framework availability without opening the
UART. `open` opens/configures/closes the UART without reading or transmitting;
it may affect pending serial data and should be treated as a hardware probe.
Launching the app from its icon defaults to inspection, not bus control.

## Discover the commissioned objects

```sh
python3 apps/knx-poc/run.py discover --exclusive --duration 15
```

The runner normally force-stops GVS, verifies it has stopped, and restarts it
in cleanup. On the tested S7 the vendor process immediately restarted, so this
path deliberately aborted. The investigation instead used temporary root ADB
for process suspension:

```sh
# Requires a root ADB session; use only for a controlled lab comparison.
python3 apps/knx-poc/run.py discover --exclusive --suspend-vendor --duration 15
```

Suspension uses SIGSTOP/SIGCONT with state verification and cleanup. It does
not change the vendor APK, launcher or persistent package settings. Root was
used only by the test harness; the app still ran as an ordinary app UID.
An interrupted host or device connection can prevent cleanup: resume any
suspended vendor PID with `kill -CONT PID`, stop the probe and reopen GVS.
Restore ADB to its ordinary user after a root session.

Discovery requests the existing module configuration and acknowledges its
frames. It never uploads ETS data, changes group addresses, resets the module
or enters programming mode. While exclusively owning the connection, it sends
the same periodic clock-sync command used by GVS. This sets the module's clock
from the panel's current clock; it is not an inert ping.

The device exports configured panel objects with UID, function and encoded
title. The app merges object metadata into private `objects.json`; the complete
stream also preserves page/global configuration. This is a panel-object API,
not discovery of every KNX device or arbitrary group-address access.

## Controlled on/off test

Choose one verified light/switch from the downloaded object list and store its
`uid`, `ofun` and binary `value` in an ignored JSON target file. Do not guess the
UID or function. Match it against the intended household device first.

```sh
python3 apps/knx-poc/run.py control --exclusive --suspend-vendor \
  --physical-test --target-file .local/knx-poc/verified-target.json --duration 5
```

The target must exist in the app's saved object list with the same function.
Control requires both `physical_test=true` and `interaction_test=false`;
the runner supplies those only with `--physical-test`. Other modes use
`interaction_test=true` and never send actuator commands. Physical tests send
one on/off command without automatic retry. ACKs for incoming state frames are
still necessary protocol traffic. Restore the original device state explicitly
after testing and verify it independently; an ACK is not physical confirmation.
The UI intentionally has no general-purpose raw-command or actuator buttons.

To reproduce the interference test, `listen --duration 5` runs a second reader
without transmitting. This is **not passive**: it consumes replies needed by
GVS. The runner limits this parallel-listener test to five seconds. Omitting
`--exclusive` from an explicitly authorized control test similarly leaves both
readers running. Neither is a recommended operating mode.

## Private output and rollback

Every run saves reports, captures, stock logs and configured objects under
ignored `.local/knx-poc/`. The raw configuration can include private settings;
do not print it wholesale or publish it. On the panel these files stay inside
the probe's private app storage. The runner retrieves them using `run-as`.

The probe is debug-only, has an exported diagnostic activity for ADB and retains
unredacted diagnostic data. It is not a hardened production app or a reliable
multi-client serial service. The runner resumes/restarts GVS in `finally` and
stops the probe after collecting each run. It does not alter HA configuration
or touch NextFloor's sign-in.

Remove only the probe and its private files with:

```sh
adb -s "$GVS_ADB_SERIAL" uninstall org.example.knxpoc
```

No vendor package replacement, firmware modification or ETS reprogramming is
part of this PoC. Existing module firmware and commissioning remain required.
