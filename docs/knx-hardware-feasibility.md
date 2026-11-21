# S7 KNX hardware reuse assessment — 2026-11-03

**Follow-up:** the [implemented PoC and measured results](knx-poc-results.md)
now demonstrate independent access, configured-object enumeration and control
of one test light. Two concurrent direct readers were observed interfering.
The assessment below records the earlier static investigation and its limits.

## Assessment

Reusing the built-in KNX module from our own Android implementation looks
technically feasible. Static code inspection identifies a serial transport and
an implementable application protocol. A working independent client, effective
device access permissions, and physical KNX responses are not yet verified.

The interface inspected is oriented around configured GVS objects. It does not
yet establish a general-purpose KNX interface accepting arbitrary group
addresses, raw telegrams, or KNXnet/IP tunnelling.

## Evidence and boundaries

Live `adb connect panel.example.invalid:5555` returned `No route to host` during this
session. This establishes a connectivity failure from this host, not that the
panel is powered off or KNX is faulty. No device settings, packages, firmware,
serial ports or KNX outputs were changed.

Inspected the retained original `touchpanel-4.6.4.apk`, SHA-256
`8a6958b1bec2b914d26de1b3e223b3d2130a7d640bd79caef34587bcaf9b9edc`.
REA `inspect_android_package` could not run because its caller-supplied
JADX MCP JAR is unavailable. The observations below instead come from the
copied Android build-tools `dexdump -d`, not REA Evidence or runtime tracing.
DEX disassembly, focused class extracts and hash provenance remain ignored
under `.local/knx-investigation/`. Only the copied host dexdump executable's
user execute permission was enabled to run it.

## Static observations

All addresses below are offsets printed by dexdump in `classes4.dex`.

| Observation | Code location |
| --- | --- |
| KNX initialization calls `KnxModuleClient.connectToKnxBus()` | `KnxDeviceCtrl$init$1.invokeSuspend`, `0x2fb5ec` |
| Client delegates to `KnxManager`, which opens `/dev/ttyS0` with baud rate 115200 and default flags | `KnxManager.connectToKnxBus`, `0x2fe474` |
| Transport uses `SerialPortTransfer.connect(File,int,int,InputStreamByteReceiver)` and requests initialization data | `KNXDataBusiness.connectToKnxBus`, `0x2f8670` |
| JNI library `serial_port` opens a file descriptor used by input/output streams | `com.gvs.general.serial.SerialPort`, constructor `0x2f24c8` |
| Serial constructor checks read/write access; its fallback attempts `su` and permission changes | Same constructor; static code only, never executed by this investigation |
| Commands contain frame number, command name, parameters and CRC8, delimited by semicolons and enclosed in `#` / `*` | `KnxProtocol.generateCmd(int,String,String)`, `0x2fe8a0` |
| Receive parser validates four semicolon-delimited fields and CRC8; handles initialization, object/global settings, control and acknowledgements | `KNXDataBusiness.handleResponse`, `0x2f872c` |
| Initial request is an `octrl` command containing `uid=0.1,ofun=0,c02=0` | `KnxProtocol.getRequestKnxInitDataCmd`, `0x2fead4`; recorded for identification, not sent |
| Public in-process object control selects a configured device by UID and passes parameter pairs to the KNX conversion code | `KnxModuleClient.sendCmd(String,Pair)`, `0x2fe7bc` |
| `/dev/ttyS5` is used by the peripheral button service's `KnobButtonDriver` | `PeripheralButtonsService$onCreate$6.invokeSuspend`, `0x450758` |

`KnxProtocol` also declares object/page/global configuration families
(`oset`, `pset`, `gset`), object control (`octrl`) and acknowledgements (`ack`).
`KNXDataBusiness` declares a 3000 ms heartbeat interval and a 7000 ms
no-response reset threshold. Complete heartbeat, retry and reset behavior
has not been reconstructed.

These method bodies materially strengthen the earlier strings-only serial
hypothesis. They do not identify the physical KNX chip or establish runtime
access from an ordinary Android app. A public Java method inside the vendor
APK is not by itself an exported service callable by another package.

## Implementation implications and remaining checks

1. **Own UI using the commissioned GVS objects:** promising. Implement a small
   serial backend, frame parser/CRC, initialization, acknowledgements, state
   mapping and lifecycle handling. Keep ETS commissioning and module firmware
   intact initially. Object mappings and allowed parameters still need full
   verification.
2. **Coexistence with the vendor app:** requires a single serial owner and an
   explicit bridge or handover design. Two independent readers could consume
   each other's replies. An existing suitable exported vendor API has not been
   established, and no bridge or vendor patch was made.
3. **Independent generic KNX stack/gateway:** unresolved. The observed object
   protocol alone does not prove arbitrary telegram injection or bus monitoring.
4. **Permissions:** inspect `/dev/ttyS0` ownership/mode, SELinux context and
   policy, and the vendor process's open descriptors when connectivity returns.
   Existing evidence of matching platform signing material does not itself
   prove serial access. Retain NextFloor's current signing identity; do not
   re-sign it merely to investigate this interface.

Next live stage should inspect metadata and the existing vendor process first;
opening or reading the UART directly is not a passive substitute because it may
alter settings or consume replies. A later controlled client trial needs
exclusive ownership, verified protocol behavior and configuration recovery.
Physical output validation is a separate explicitly scoped step. No firmware
replacement is indicated by the evidence gathered so far.

## Display blanking and approach wake — static investigation, 2026-11-03

The owner narrowed the desired UX to a blank/off display and wake on approach;
clock/photo/weather screensavers are outside this scope. No panel operations or
app changes were performed during this investigation.

Observed in the retained GVS 4.6.4 APK:

- `ProximityChecker` obtains Android's default proximity sensor (`SensorManager`,
  type 8), registers a listener, and interprets a zero reading as near when the
  selected sensing mode is enabled. Evidence:
  `ev_b95d14c8fc90b1f7cad3a8cfab7747150d7b7dfb1874dbc2603c77413806e203`,
  `ev_9270ed2132f402e76b4b80472f54ae3175a9389cecffb7abec4b82c51a5c712f`.
- Sensitivity calibration is a vendor operation writing the global kernel nodes
  `/sys/ps_stk33967/ps_low` and `ps_high`. Normal/enhanced mode reads thresholds
  from GVS preferences. Preserve the existing calibration initially. Evidence:
  `ev_6f39403cd705d5a52c03cab8966f787cb96c44bd2525afa80412a1d9ae258be6`.
- Display off/on has two code paths: reflection into PowerManager
  `goToSleep`/`wakeUp`, or writing the backlight's `bl_power` sysfs node. Evidence:
  `ev_6010e473cccba354cbdb28dd92118c1ae75b550d0adf08c38889478dcc7f12c8`,
  `ev_54d8b75298e8bc84eeb2301935aac78106f675918a35149d89dd12979d6b1db5`.
- GVS screen-off behavior also reports display state through
  `ConfigModuleService.sendScreenOnOffCmd`. Wake observers include local
  proximity, KNX screen-on/proximity, touch/buttons and other GVS functions.
  This does not establish that Dahoam currently implements those paths. Evidence:
  `ev_3c6e28e678f191a91a22be27a55e9fc624640c2fbededd05ef8592a335175331`,
  `ev_5de7f3948fce8746f79738343e44bd3d46c406b63ccf2bb1fc9f2adb46aebff7`.
- Idle/day/night and sensitivity preferences use the vendor's preference layer,
  backed by MMKV, rather than an established shared settings contract.
  `InputEventService` and the screen-off/screensaver activities have no exported
  declaration or intent filter in the inspected manifest. There is no established
  public cross-app API here. Evidence:
  `ev_c5b302e2f4541d65926fd1795e5af17b7bc1631012b9573e0da98e2d0e87e447`,
  `ev_e84880ec51b5d5562c80a150014fb170f62414530ce57d674083ad30b8fe0d14`,
  `ev_37db44a4c291a10cb51cf6b7eb47d5d0fc135c1110a09ebe277fe9ed6352a0e1`.

Recommendation: implement Dahoam's own two-state idle/active controller using the
existing proximity hardware, with an app-owned idle timeout, optional day/night
behavior and wake-on-approach. Restore the current dashboard view; a touch used
only to wake should not activate an underlying device control. Coordinate hardware
ownership with GVS rather than allowing both apps to run competing idle policies.
The app currently forces `FLAG_KEEP_SCREEN_ON`, so its current behavior must be
changed intentionally as part of implementing blanking.

A black view/dimmed window is a UI prototype, not proof that the LCD backlight is
off. Genuine blanking and wake need a future authorized panel check: sensor
availability/events under Dahoam's UID, delivery while the display is off,
backlight node permissions, and a reliable restore path. An AVD can validate the
state machine and simulate approach, but not those S7 hardware properties.

Android 8.1's direct `wakeUp`/`goToSleep` service calls require DEVICE_POWER;
copying vendor reflection calls does not grant that privilege. Public wake-lock
paths exist on that Android version and should be assessed before requiring a
privileged helper. Whether either route works on the S7 is unverified. Shared
Android brightness settings may be honored independently; the exact vendor
brightness delegate mapping was not recovered by this bounded analysis.

References: [Android sensor access and wake-up behavior](https://developer.android.com/reference/android/hardware/SensorManager),
[Android 8.1 power service](https://github.com/aosp-mirror/platform_frameworks_base/blob/android-8.1.0_r1/services/core/java/com/android/server/power/PowerManagerService.java),
[Android brightness settings](https://developer.android.com/reference/android/provider/Settings.System).


## Rotary extension follow-up

The separate peripheral interface, button/knob events, indicator commands and
configuration boundaries are traced in [s7-rotary-extension.md](s7-rotary-extension.md).
That investigation is static; it did not open the extension UART or change the panel.
