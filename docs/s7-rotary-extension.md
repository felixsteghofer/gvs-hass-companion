# Smart Touch S7 rotary extension

## Current implementation update — 2026-11-06

Dahoam now includes opt-in indicator and uniform ambient lighting, with state
colors and day/night/standby brightness. See
[the current implementation and validation limits](knx-local-types-and-lighting.md).
The input-only/LED-pending descriptions below record the earlier investigation
stage; the production lighting build is now deployed; its visible output has not yet
been physically verified.
The latest chronological findings cover intervening supervised input/wake
commissioning.

## Conclusion and scope

A standalone native PoC now works on the owner’s S7: all four short/long buttons,
both rotary directions, RGB indicators and uniform ambient lighting were tested.
The [diagnostic app](../apps/extension-poc/README.md) installs separately from
Dahoam. The protocol investigation below supplied its implementation; physical
observations are recorded at the end. Dahoam now has a first configurable rotary-binding implementation and an
input-only adapter, validated through AVD simulation. Its new hardware integration
has not been tested on the panel. Four-button general/device mappings and short/long dispatch are now also
implemented and AVD-validated in Dahoam. LEDs and production startup integration
remain separate work.

The documented product family is CHRB-04/S7 (without camera) or CHRBC-04/S7
(with camera); suffix .1.10 is white and .1.11 black. The owner's exact suffix has
not been identified. The [official German datasheet, p. 1](https://gvssmart.de/Download/KNX/Datenblaetter/GVS_Smart-Touch_S7_Drehrad_CHRB-04_DE_DB.pdf)
describes four short/long-operation buttons, multicolor indicators, ambient
lighting, day/night settings and a knob that controls system volume/backlight
or follows the current KNX function.

## Recovered interface

| Feature | Observed vendor implementation | Remaining check |
| --- | --- | --- |
| Transport | `/dev/ttyS5`, 115200 baud; independent from KNX `/dev/ttyS0` | Direct ordinary-app access verified on this S7 with GVS stopped; other firmware untested |
| Buttons | `ofun=1`; button number is parsed from the UID suffix. `a01=1/2/3/4` maps to down/up/long-down/long-up | Short/long events verified for all four; extended debounce/repeat coverage pending |
| Rotary | `ofun=4`; integer `a01` produces clockwise=true, integer `a02` clockwise=false; both carry a scale/count | Both directions verified; physical detent-to-count calibration pending |
| Button indicators | Rotary variant uses one RGB indicator per button. Driver writes `uid=2.<index>,ofun=2,c03=<packed RGB>,c04=<transition>` | Uniform RGB output owner-confirmed; individual spatial mapping/transition timing pending |
| Ambient light | Rotary variant has 30 color slots in the app model. The driver sends packed RGB lists to `uid=3.1` and `3.2`, `ofun=3,c03=...` | Uniform RGB output owner-confirmed; individual-slot spatial order unverified |
| Ambient transition | `uid=3.1,ofun=3,c04=<duration>`; method names label the duration in seconds | Actual firmware timing |
| Framing | `#<frame>;<command>;<parameters>;<CRC8>*`; initialization, object-control and acknowledgements are implemented | Initialization, matching ACKs, CRC and five-second heartbeat verified; fault recovery untested |

The rotary variant's 30 color slots are a software-model observation, not a count
verified by inspecting the physical lights. Packed RGB is `0xRRGGBB`. Ambient
lists longer than 16 entries are split after the first 15 entries by this APK.
The outgoing encoder appends CRC8. The inspected receive path reads the checksum
field without checking it; a new implementation should explicitly validate the
actual recorded wire format rather than copying that omission.

The service also implements its own long-press timer: the configured value is
multiplied by 100 ms, with a 500 ms default. It ignores raw long-down notifications
and synthesizes its own long-down/long-up state. Reproducing both mechanisms
independently would double-trigger actions. Its constant defaults include 100%
normal indicator brightness, 10% standby brightness and a 3000 ms light delay.
These are APK defaults; the owner's active settings were not read.

## Configuration and dependence on the GVS app

The [official S7 technical manual V1.2](https://gvssmart.de/Download/KNX/Handbuecher/GVS_Smart-Touch_S7_CHTI-7.0_EN_HB.pdf)
places the native extension enablement and brightness policy in ETS, while button
functions are configured on the panel. See printed pp. 24 and 36–37 (PDF pp. 30,
42–43). It describes normal/night brightness, standby brightness and following
screen brightness. Printed p. 10 (PDF p. 16) shows the six-pin extension connection.

The APK confirms that button assignments and the knob's system function are
stored in GVS Android preferences. A button assignment contains its key,
control type, target device UID and system function. These assignments are not
established by dumping the KNX module's configured entities. Some general
lighting/long-press policy is read from `ConfigModuleService` and can originate
in ETS settings.

Dahoam can own its assignments and use the already commissioned KNX entities or
HA entities through the existing source-routing rules. Reusing the owner's GVS
assignments would require a separate, narrowly scoped preferences import. No such
import or configuration change was performed here.

`PeripheralButtonsService` has no exported declaration or intent filter, and
publishes its events through an app-local binder/LiveData path. There is no public
cross-app interface established by this investigation. An independent driver is
therefore the practical integration route. The original extension firmware was retained in the successful independent
PoC. Inputs and LEDs operated while the GVS package was stopped.

The GVS service owns the port while it is running. Changing the foreground
activity alone does not establish that the port was released. Two competing
readers can consume each other's bytes, and
concurrent lighting writers can overwrite each other. Reliable coexistence has
not been demonstrated. The first diagnostic trial should use the owner's chosen
temporary exclusive-test approach and restore GVS afterward. Firmware update
functions exist in the driver but are outside this investigation and unnecessary
for the proposed integration.

## Proposed Dahoam implementation

1. Add an extension transport beside the KNX transport, with its own worker,
   bounded buffers, frame parser, ACK handling, connection status and recovery.
   Keep extension UIDs in their own transport/namespace: their numeric values can
   overlap with KNX object UIDs. Keep serial work off the UI thread. Recover initialization/heartbeat behavior
   before enabling writes; the vendor driver can reset its MCU on some errors.
2. Add Einrichten → Erweiterungsmodul with four short/long button bindings and
   a knob mode. Useful bindings include home/back, opening a room, selecting a
   device and invoking an explicitly assigned action. The knob can adjust the
   selected light, cover, thermostat or media volume using that entity's selected
   KNX/HA source and supported bounds.
3. Coalesce rotary changes and rate-limit output so rapid turning cannot fill a
   KNX/HA command queue. Keep the UI responsive while waiting for reported state.
   Do not assume one event equals one percent or one temperature step.
4. Drive indicator colors from confirmed device state, pending/error status and
   the currently selected context. Update the ambient light only when needed;
   use the shared light/dark palette and configurable standby brightness.
5. Integrate wake/standby with Dahoam's actual blank state. The fast backlight
   helper intentionally leaves Android awake, so Android's screen-interactive
   state alone cannot determine when the extension should dim. Consume the first
   input when waking before executing its assigned action, consistent with touch.
6. Start physical validation with input logging and a bounded indicator test,
   with actuator transmission disabled. Verify restore, disconnect and timeout
   behavior before assigning building controls.

The diagnostic transport is implemented in the standalone PoC. Dahoam now
implements configurable knob bindings, bounded input coalescing, context selection
and wake consumption in AVD validation; see the Dahoam README. Its input-only UART
adapter remains gated by an explicit exclusive lease and unverified in Dahoam on
physical hardware. Physical validation of Dahoam button/knob mappings, indicator policy,
takeover/startup and physical actuator validation remain outstanding.

## Evidence and coverage

Target: retained `touchpanel-4.6.4.apk`, SHA-256
`8a6958b1bec2b914d26de1b3e223b3d2130a7d640bd79caef34587bcaf9b9edc`.
JADX MCP 0.7.1; all selected method bodies below reported complete source.

| Claim | REA evidence |
| --- | --- |
| APK declarations/service boundary | `ev_fe5eb0c38c1189685c9c0aed322350bef082972efead9815e4baf190a187bca9` |
| Driver framing | `ev_d389755e7f5db698128dbba0e5df9f87c570e84464fea44cf05c95b086f00a5d` |
| Button decoding | `ev_330d07c83c7bd2545784bd7f509158fbeaf165f1931dd0e64788314ed40b8916` |
| Rotary direction/count | `ev_1b1ae3eae00794988a200fafa3b6864474b55030e0d82b9d1ef1e8c231114c45` |
| LED command | `ev_d5c601da960080825e726d8172557820e3e81e54dee19cee3b5fa6abc74b09a1` |
| Ambient command | `ev_53f174d1859b9f40165d9166e6a8256e1b86fad6cb1404d3d1b90cbfdc992fbf` |
| Rotary versus mechanical type mapping | `ev_3af6725645a4a9e17368e1c2b78a7d2e255d35910e4e66a3d14c6b330aa6bc7d` |
| Long-press state machine | `ev_bae28522b8b56983525202bc4460fd9359be31bc2d7b72f94565f7fd19072740` |
| Button assignment persistence | `ev_e17c22b85e676ec0a94a781ef8d9ebf52e4f9b5afb8d0b4969305c7310ee2d7c` |
| Knob assignment persistence | `ev_20dadc482218141af065a0720044a595e15bfb35ce4886e7665c9f43b75923b0` |

Port/baud constants were additionally decoded from DEX encoded static values:
`classes4.dex`, class definition offset `0x19d4d0`; baud value at `0x9bad66`,
serial-name string reference at `0x9bad78`. The matching APK digest is retained
with that observation. Private raw results and the decoder are under
`.local/rotary-extension/`.

The `handleResponse` decompilation includes string-switch restoration warnings;
its branches should be checked against raw DEX before implementing a wire parser.
The broad JADX class inventory reported duplicated/inconsistent class counts;
its partial results were used only to identify candidates. Focused class/method
inspection succeeded. No complete class-search coverage, physical module
operation, ordinary-app UART access or concurrent vendor operation is claimed.


## Physical PoC results (2026-11-03)

The owner authorized short exclusive hardware trials. The separate diagnostic
APK ran under an ordinary application UID, opening the existing `/dev/ttyS5`
without permission changes or a privileged UART helper. This panel has SELinux
permissive and the UART node was already mode `777`, owner/group `0:0`; this does
not establish access on other S7 firmware. Root ADB was used only for temporary
GVS isolation and bounded recovery.

| Trial | Observed input | Protocol/output result |
| --- | --- | --- |
| 90-second combined trial | One long press on each of four buttons; clockwise raw count 48, counter-clockwise 55 | 166 RX / 166 TX, 49 successful ACKs; 30 LED-control frames; zero CRC errors, rejections or LED ACK timeouts |
| 40-second input-only trial | One quick tap on each of four buttons, all released | 19 RX / 19 TX, nine successful ACKs; no LED-control frames; zero CRC errors, rejections or timeouts |

The owner confirmed that both the four button indicators and ambient light visibly
cycled red, green and blue. The 30 LED frames represent five requested color
phases, each with four indicator commands and two ambient-half commands. This is
not a physical mapping of each of the 30 ambient color slots. Output RGB components
were capped at 51/255. ACKs alone are not treated as optical evidence.

Quick taps emitted press/release (`a01=1` then `2`). Held buttons also emitted
`3`/`4`; the application's timer counted each long operation only once. The first
trial contained long operations but no short taps, so the focused second trial
verified all short paths without changing the parser. The release-only-input
hypothesis was not needed.

Both trials ended with GVS enabled in its original state and verified in the
foreground, the PoC stopped, ADB shell UID restored to `2000`, and UART permissions
unchanged. All button states were released in the final reports. The device-side
recovery watchdogs were disarmed after normal recovery; deliberate host-loss
failover was not exercised. No GVS APK, firmware, launcher, ETS configuration,
Dahoam APK/data or HA credentials were changed. The PoC has no KNX transport or HA
client and sent no building-control commands.

Private evidence:
`.local/extension-poc/trial-20261103-235134/` and
`.local/extension-poc/trial-20261103-235440/`, including raw bounded frame logs,
reports, package state and recovery/foreground checks. The emulator separately
passed all four short/long paths, both rotary directions and 30 simulated LED
frames. Host tests cover frame integrity, malformed counters, long-press timer
ownership and address/brightness limits.

Additional heartbeat evidence was recovered directly from the selected APK's
`classes4.dex`, method `MechanicalButtonsDriver$heartbeatCallback$1.run` at
`0x2dccb0`: `uid=0.1,ofun=0,c01=0` every 5000 ms. The PoC implements this heartbeat
but deliberately omits the vendor driver's MCU-reset and firmware-update paths.
