# Ambient driver investigation — 2026-11-06

## Native UART and live hardware trace — 2026-11-07

The owner requested inspection below the application-facing API. The established
path is GVS Java serial writer → vendor `libserial_port.so` JNI open/configuration
and Java file-stream writes → `/dev/ttyS5` → the kernel `dw-apb-uart` driver → the
separate extension MCU. The host UART driver transports bytes; the extension
controller applies the ring output. Exact MCU output/idle implementation remains
uninspected because its firmware image has not been obtained.

Read-only live observations on the physical panel:

- Kernel is `4.4.138+`, build `#803`, dated 2026-02-06.
- `ttyS5` resolves to `/sys/devices/platform/ff178000.serial` and its bound driver
  is `/sys/bus/platform/drivers/dw-apb-uart`.
- Device-tree compatible strings are `rockchip,px30-uart` and `snps,dw-apb-uart`;
  the alias is `serial5`, MMIO base `0xff178000`, size `0x100`.
- UART runtime power state was `active`, with power control `auto`. This sample
  does not establish every historical idle state, but gives no evidence that the
  host UART was suspended during this check.
- The UART's pinctrl references include `uart5-xfer`, `uart5-cts` and `uart5-rts`.
  Xfer muxes GPIO bank 3 pins 2 and 1; CTS pin 3 and RTS pin 5, all mux function 4.
  These are SoC configuration observations, not proof of physical connector wiring
  or LED-enable circuitry.
- A read-only `TIOCMGET` query returned `16390`: DTR/RTS logically asserted,
  CTS/DSR logically deasserted. No modem-line changes, UART reads or writes were
  performed by this status helper. Opening its nonblocking read-only descriptor
  did not replace the existing transport. Its first version failed before the
  ioctl because Android 8 uses a different mutable-int class; the corrected
  reflected parameter type succeeded. Both helper files were removed.

The native comparison used actual binaries, with local Thumb disassembly:

- Vendor JNI open is at `0xfc8` in retained `libserial_port.so`. It opens the
  selected device, calls termios get/set through `ioctl` requests `0x5401` and
  `0x5402`, then constructs a Java FileDescriptor. No additional GPIO or modem
  toggle operation was identified in that function.
- A real difference exists in termios treatment: vendor code preserves the old
  control flags outside mask `0x113f`, then ORs baud/character-size bits. Thus
  existing receiver/local/modem/flow-control-related flags can be inherited.
- Dahoam uses Android's `android.hardware.SerialPort`. The panel's actual
  `/system/lib/libandroid_runtime.so` was copied read-only and its JNI registration
  triple located at file offset `0x14355c`. `native_open` resolves to Thumb address
  `0xef5cd` (instruction entry `0xef5cc`). For 115200 baud its control word is
  `0x18b2`: 8-bit, local, receiver-enabled, with hardware RTS/CTS flow control
  disabled. It sets termios explicitly. This differs from preserving old flags,
  but does not explain the owner's report that stock also has the same symptom.
- Vendor byte writes are `OutputStream.write(bytes)` followed by flush; REA
  evidence `ev_fbd602cd6f61fee8002ac30df964d8c28b0ad8cf96cd5c69626af5bb6a3e3f0a`.
  No hidden LED-power operation was identified in that write path.

The copied Android runtime SHA-256 is
`4dab50ef1d54d3a735828e06e058d9f61e79ebe1734c1a1f76739cc4143d2bc7`.
Private binaries, JNI registration location, assembly, device-tree evidence and
modem query source/results are under `.local/ha-leds/hardware-driver-20261107/`.
Native analysis here uses local static tools; REA's native Hopper route remained
subject to the previously recorded macOS Automation restriction.

Reference source for the driver family shows UART register, clock, termios and
runtime-PM handling, but has not been matched byte-for-byte to this customized
kernel: [Rockchip DesignWare UART source](https://github.com/rockchip-linux/kernel/blob/develop-4.4/drivers/tty/serial/8250/8250_dw.c).
Android's reference serial JNI similarly documents the transport/configuration
boundary: [AOSP serial JNI](https://android.googlesource.com/platform/frameworks/base/+/31b731c2de27/core/jni/android_hardware_SerialPort.cpp).
Neither reference is treated as the exact extension MCU firmware.

The LED diagnostic was stopped and cleanly released before this lower-level
investigation. Dahoam resumed normal hardware ownership; live HA/KNX/rotary/LED
readiness and exact saved lighting preferences were checked. No APK, firmware,
launcher, sign-in or saved lighting setting was changed.

### Preceding effects trial

At the owner's request an exclusive extension-only diagnostic reproduced stock
effect sequences at 20% RGB intensity. Owner observations: static red appeared
after turning, then went dark; native breathing duration `160` stayed steady and
went dark; an observed twinkle repeat produced no visible blinking; the eight-color
cycle with duration `30` changed smoothly while the owner turned the wheel.
The final continuous-wheel twinkle retry was interrupted by the request to inspect
the hardware driver, so no visual result was collected for that retry.

Color-cycle smoothness is evidence of a module-side transition response between
sparse color commands; exact timing and the idle shutoff mechanism remain unknown.
No breathing support or fully functional twinkle is claimed from these trials.
The initial twinkle run was not watched and is not counted as a visual test.
Private commands/ACKs, palette DEX extraction and settings snapshot are under
`.local/ha-leds/effect-test-20261107/`. Original saved lighting preferences compare
unchanged. Native duration was returned to zero before releasing the helper.

## Capability recheck — 2026-11-07

The owner reports that the stock APK also illuminates the ring only with wheel
activity. This is owner-reported evidence, not a new agent-observed stock trial.
It weakens a Dahoam-specific explanation. It does not establish whether the cause
is shared configuration, module firmware policy, hardware behavior or a fault.

A second REA pass inventoried the base driver, knob subclass, binder, ambient
settings model/editor, effect enums and delayed button-light handling. Results:

| Layer | Capability established by code | Boundary |
| --- | --- | --- |
| Extension inputs | Four button down/up/long events; knob direction/count | No ambient optical sensor/readback |
| Button outputs | Individually addressed RGB and native duration, `uid=2.n,ofun=2,c03=RGB,c04=duration` | Brightness is scaled into RGB by the app |
| Ambient outputs | Independent RGB slots, sent in two 15-value groups at `uid=3.1` and `3.2`, `ofun=3,c03=list` | All 30 physical segments were verified in the earlier owner-observed scan |
| Ambient duration | Separate `uid=3.1,ofun=3,c04=value` call | Physical units/firmware interpretation remain uncalibrated |
| Stock temporal effects | `EVER_BRIGHT`, `BREATHING`, `TWINKLE`, `MULTIPLE_COLORS` | Service orchestrates duration/RGB writes; enum names do not prove visible output while idle |
| Stock spatial effects | `NONE`, `WHITE_GRADIENT`, `MULTIPLE_COLORS_GRADIENT` | Calculated in the app as per-slot RGB values |
| Brightness policy | Normal/night/standby values; optionally follows screen brightness | Software scaling, not a separate ring-power command |
| Protocol maintenance | Initialization request, version/type/config indications, ACKs and heartbeat | ACK is acceptance, not visible-output feedback |
| Firmware transfer | Start/data/finish messages under system `uid=0.1,ofun=0,c03=hex` | Static inspection only; these are not ordinary LED enable controls |

The ambient model has exactly five stored fields: enabled, lighting effect,
lighting color, gradient effect and gradient duration. The settings editor copies
these values into that model; disabling it selects `EVER_BRIGHT` in the model
while retaining enabled=false. The service's enabled=false path sends black.
No wheel-only option, idle timeout or dedicated ring-power switch was found in
these inventories. The knob driver adds input event handling to the base driver;
it adds no output-control methods.

The service's switch map explicitly identifies `EVER_BRIGHT` as branch 1.
Its effect scheduler returns without scheduling another timer for `EVER_BRIGHT`
and `BREATHING`; timed rescheduling is used for twinkle and multiple colors.
Therefore the stock code intends a persistent static-color mode. It is not
implemented by repeatedly transmitting a keep-awake command.

The delayed-standby callback changes one button's `LedLightStatus` and calls
`applyLedLighting(buttonNumber, ...)`. It does not call ambient output methods.
The previously mentioned three-second button delay must not be used as an
explanation for ring behavior.

The protocol constants corroborate function IDs 0/system, 1/buttons, 2/button
LEDs, 3/ambient and 4/knob, plus RGB `c03` and gradient interval `c04`.
`MAX_GRADIANT_DELAY` is 100 in the APK's encoded constants; that constant alone
does not establish firmware timing/range semantics. No dedicated wake/sleep/
keep-lit control appears in the inventoried driver API or protocol constants.
Unknown firmware commands cannot be ruled out by this Android-code inventory.

New REA evidence:

| Observation | Evidence |
| --- | --- |
| Complete parsed base-driver member inventory | `ev_c1078cf6d5201c57f81386fcbf34e376e1b921852b78f304423c512f365d3817` |
| Knob subclass member inventory | `ev_19e93f93087038769687c29799e2cd215f4e03e6842f22ff4fff9cf3d6f0a7fd` |
| Five-field ambient model | `ev_aecb95a25f401dd0c4e2d7641b6472d34a7210e3d010892b8e2f951ca4c8e825` |
| Temporal effect enum | `ev_9b97a21b849081128b5acc18b926710c6240a2b315f46eda0ceaba8b627ccc68` |
| Effect switch mapping | `ev_f6877494602a597a10311dca51d8218fc81f9290a7d711a3d69f6a0079dad786` |
| Effect scheduling | `ev_892602728f2c1d64be8d8b952587b964279f446f984f25c09117e9eca56be78e` |
| Settings edit semantics | `ev_feddaf7ebef9d30978fc533e13ae43491e6b62744c78f5a6833f0d645160ba64` |
| Button delayed-standby setup | `ev_c53173a74cc6ca781fa6e955907e035159411299b1f9e277b53a06887e762d8f` |
| Button delayed-standby callback | `ev_d16c1bee565361efee0fe089f2fcd36503e2da48aa0b8b1359ba2bb6811f2447` |

Full evidence (25 records) and supplementary raw protocol constants are retained
under ignored `.local/ha-leds/driver-capabilities-20261107/`. No panel connection,
configuration change, firmware operation or LED command was made in this pass.
The earlier recommendation to capture stock traffic would now be diagnostic of
shared behavior; it is no longer premised on stock being visibly correct.

## Earlier trace — 2026-11-06

REA inspection of the retained GVS 4.6.4 APK found no separate ambient wake/enable
command in the examined driver, binder, factory-test, initialization, screen or
wheel-event paths. Initialization, heartbeat and RGB addressing match Dahoam.
This is a bounded static finding, not proof that no wake mechanism exists anywhere
in the system. No fix or panel change was made during this investigation.

Together with the owner's physical tests, the leading inference is that RGB
values are accepted/stored while visible output is inactive, and physical wheel
activity changes that state. The MCU's internal mechanism, timeout and possible
software-only activation remain unknown. Firmware behavior, configuration policy
and other board-level causes cannot yet be distinguished.

## Examined paths

- Initialization uses `uid=0.1,ofun=0,c02=0`. Driver `reset()` stops the heartbeat
  and repeats that initialization request; it sends no additional ambient-enable
  or hardware-reset command in the examined method.
- The heartbeat is `uid=0.1,ofun=0,c01=0`, every 5,000 ms, matching Dahoam.
  JADX failed to recover its anonymous method body. Supplementary raw DEX
  inspection confirmed the literals, register use and handler delay at
  `classes4.dex` code offset `0x2dccb0`.
- Ambient output is 15+15 packed RGB values to `uid=3.1` and `3.2`, with
  `ofun=3,c03=...`. The binder updates its software preview then forwards colors.
  The factory LED test uses this same path without an extra enable operation
  in its view setup or color action.
- Vendor effects separately set native `c04` duration. Dahoam's ambient frames
  omit that field. This difference is real, but the earlier physical diagnostic
  explicitly sent `c04=0` and still needed a wheel turn; resetting duration alone
  is not a demonstrated fix.
- The low-level wheel callback and its service coroutine publish direction/count.
  Higher-level input dispatch invokes listeners and the configured adjustment.
  These examined callbacks send no ambient wake command. The owner's isolated
  diagnostic needed wheel movement even without GVS application callbacks.
- Vendor day/night/standby brightness is software RGB scaling. Its legacy screen
  control writes the same backlight `bl_power` node used by Dahoam; its alternate
  path calls Android PowerManager. Neither examined screen method sends a
  peripheral UART wake command.
- Supplementary local Thumb disassembly of the vendor serial JNI open function
  found ordinary device open, termios get/set (`ioctl` requests `0x5401` and
  `0x5402`), logging/error handling and Java FileDescriptor construction. No
  extra modem-control/GPIO operation was identified in that function. This is
  local `llvm-objdump` inspection, not REA native evidence.

## Evidence and coverage

APK SHA-256:
`8a6958b1bec2b914d26de1b3e223b3d2130a7d640bd79caef34587bcaf9b9edc`.
Serial library SHA-256:
`dc08439d90a52c3f82c3196ebc921b5410bd92b7df796fea893b9176d927e165`.
REA Android provider: JADX headless MCP 0.7.1.

| Path | REA evidence |
| --- | --- |
| Ambient binder | `ev_8a2ba71f29ffe75ebafe7728b27987113d9795d4cc0b90e1e5782b37592af9c1` |
| Factory color action | `ev_ff3d7457f4492bb2bcf4777e9fa1d0ed5cf67992a319da3e6bf0494704d2c682` |
| Factory setup | `ev_041ed78b150a727f030e55af0dab07a088058b6a04a988f3ec2fac4d2de5ac6f` |
| Initialization completion | `ev_50aec18a4723b71c31f2a74dd5fbccc77185abf34d24855434a1107dabf236aa` |
| Driver reset | `ev_15450044d40b151546e3f2112b028e2f7ad91808cb99f3cd9a449be1a01a115f` |
| Wheel callback coroutine | `ev_7473b469db5acca3a81607230bcd760958c7383f94a2fcda85a6a836b002b3f3` |
| Higher-level wheel dispatch | `ev_7654ab8be713bb50d8e959bdd5134042aec5602db4f5599f0d0c13f7f636b856` |
| Ambient brightness policy | `ev_18372560ff4df66ef47fa53852f0417eceaaf43ddfb7977417f999fb128e5726` |
| Screen backlight control | `ev_71e97f08852ba8bf2411c9bddec71b33d13eead8dc7c7e938cbb954112380762` |
| Android power branch | `ev_c0fde29b9a058ad3ce063c1676f6a02aa7109df556bef0d6b2047b0cd07a2d3b` |
| Serial Java constructor | `ev_c35bc73a7335464ec2d5bfb7a1c1ca7b132c7da1857345d7261547adeb5ddb1d` |

Full REA evidence (36 records), supplementary DEX decoder and Thumb output remain
under ignored `.local/ha-leds/driver-research-20261106/`. The broad class-name
inventory failed JADX's duplicate/count consistency check; partial names were
used only for candidate selection. Exact class/method inspections succeeded.
Source warnings and unavailable bodies remain explicit in the retained evidence.

Native REA analysis was blocked by macOS denying Apple events to Hopper. The
requested close could not confirm Hopper-document cleanup and retained its
private runtime at `/tmp/rea-UqVwmk`. No permission was changed or GUI document
force-closed. Supplementary native observations above use local static tools.

Only minimum update-capable version configuration is present under the APK's
`assets/mcu/` directory; no extension firmware image was obtained or analyzed.
This pass made no panel/HA/vendor configuration changes or hardware commands.

The next discriminating test is a bounded exclusive capture of the stock
writer's initialization, idle and wheel-activation traffic, correlated with
visible output. Capture must use the existing writer or another noncompeting
observation point, not a second UART reader. No such capture was performed here.
