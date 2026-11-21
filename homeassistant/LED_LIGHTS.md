# S7 physical LED lights

## Physical segment check — 2026-11-06

The owner visually confirmed independent output for all 30 ambient slots in a
bounded exclusive diagnostic: one segment moved through the complete ring,
red for slots 1–15 and green for slots 16–30, with no missing positions reported.
Separate pixel-1 red and pixel-2 green tests produced single segments at different
positions. Exact clock positions and direction were not recorded.

An unresolved wake/output gate remains: HA pixel and full-ring commands were
acknowledged but invisible with the display on. An isolated extension-only driver
also remained dark after an explicit native `c04=0` and RGB frames. Turning the
wheel made the requested red visible; wheel movement was used during the segment
scan. Thus independent addressing is physically confirmed, but always-visible
ambient output and a software-only wake solution are not. A missing transition
reset alone does not explain this trial. MCU-internal sleep is a hypothesis,
not an established mechanism.

The diagnostic opened only the extension UART under the existing exclusive
hardware broker, with no button/knob actuator bindings. No APK or firmware was
replaced. Saved local/remote lighting preferences compare exactly unchanged after
restoration. The five temporarily enabled pixel entities were disabled again
(now recorded as user-disabled); normal HA/KNX/rotary ownership recovered and
the device helper was removed. Private evidence is under
`.local/ha-leds/segment-test-20261106/`.

Companion integration 0.1.15 and the corresponding dashboard APK expose 35 RGB
light entities on the **existing panel device**:

- Four button lights named by position, enabled by default.
- One Ambient master for the complete rotary ring, enabled by default.
- Thirty Ambient pixel lights, disabled by default in the entity registry.
  Enable the desired pixels from the existing device's entity list.

The manufacturer's datasheet identifies the ambient light as the ring around the
knob. Thirty color slots are established by the stock software protocol; their
individual physical ordering has not been calibrated. Section 3.2.3 of the
[GVS user manual](https://www.gvssmart.com/uploads/2025/07/151453368052.pdf#page=9)
shows the rotary module's button order as top, right, bottom and left for
buttons 1 through 4. The labels follow that diagram.

The new display names map to the entity IDs originally generated on the owner's
HA below. Existing entity IDs and automations keep their references.

| Output | Entity ID |
| --- | --- |
| Button top | `light.gvs_smart_touch_s7_button_1_led` |
| Button right | `light.gvs_smart_touch_s7_button_2_led` |
| Button bottom | `light.gvs_smart_touch_s7_button_3_led` |
| Button left | `light.gvs_smart_touch_s7_button_4_led` |
| Complete ring | `light.gvs_smart_touch_s7_ambient` |

## Controls and state

**Default ambient ring lighting** and **Default button lighting** control the
panel's lighting defaults for the rotary ring and the four button indicators.
Both follow the panel's configured day, night and standby brightness.
**Button lights show device state** picks the indicator color from its
assigned device's state when default button lighting is on. A direct HA light
command persists as an override for the addressed LEDs when the matching
default switch is off. Use the light entity's **Panel default** effect to
release that override. For a light whose state is on, the effect called **off**
means the manual color is static.

On 2026-11-18, the owner reported that turning the knob is still what makes the
ring visibly light up. A read-only HA check showed the ambient default was off
and the ring reported an acknowledged on output with a static manual override.
The four button lights also reported static overrides. The button default was
on at readback. The HA reading confirms the output request the module
acknowledged. The visible response comes from the owner's observation.

All outputs expose RGB color, 0–255 brightness and on/off. HA also converts its
standard color inputs to RGB. These are RGB LEDs; no separate white or physical
color-temperature channel is advertised.

Transitions are software fades from 0 through 300 seconds. The native `c04` unit
is unresolved: despite misleading method names, vendor callers divide milliseconds
by 100. All new frames use `c04=0`; a bounded software clock supplies interpolation.

Effects are `off` (static manual color), `Panel default`, `Breathing`, `Twinkle`,
`Color cycle`, `Rainbow` and `White gradient`. Effects are app-generated, comparable
to stock patterns, not claims of hardware effect opcodes or exact vendor timing.
Breathing has a 16-second cycle, twinkle a one-second cycle, and the color cycle
rotates hue every three seconds. Rainbow spreads hues across the 30 logical ring
slots. White gradient varies white intensity spatially; on a single button it is
plain white. The programs use the selected brightness. Pixel entities allow other
custom gradients without a dedicated effect. HA flash is not advertised.

An HA light command takes manual ownership of only its addressed physical channel;
Ambient addresses all 30 ring slots. Per-pixel frames preserve the other pixels'
current app-controlled values. Ambient on/off/effects overwrite all pixel overrides.
**Select effect `Panel default` to release an override** and resume the existing
local color/state-follow/day/night/standby policy. Manual HA output does not get
scaled a second time by local brightness policy. Saved overrides survive a normal
app restart. No new output is sent just because HA discovers an unconfigured light.

The device does not provide optical LED readback. Entities report the **last
acknowledged output frame**, with `state_source=last_acknowledged_output` and
`output_applied`. Until the relevant frame is acknowledged, state is unknown.
Disconnect/reinitialization invalidates prior confirmations. Acknowledgement proves
MCU protocol acceptance, not visible light or measured brightness. Ambient reports
average RGB/brightness and any-on state; `mixed=true` indicates differing pixels
or effects. The individual pixel entities retain their independent states.

## Availability and command lifecycle

The existing authenticated dashboard HA connection publishes LED status; audio
receiver enablement is unrelated. No new credentials, inbound port, MQTT broker or
separate Android service is needed. One publisher may own a profile at a time.
Availability requires an initialized supported extension, exclusive hardware
ownership, a healthy LED writer and normal interaction mode. GVS handoff, an
inactive dashboard, test mode, lease expiry or transport failure removes availability.

The status lease is 45 seconds. HA accepts one in-flight LED command and rejects
busy operations rather than queueing or replaying them. Commands wait at most
10 seconds for the Android acknowledgement. The app checks the authenticated
session/profile again, suppresses commands in test mode, persists the new policy
and waits for acknowledgement of the first affected group frames. For a fade or
effect, this acknowledges that its initial output was accepted, not that a long
fade finished. The transport sends at most one group frame awaiting MCU ACK,
coalesces latest frames fairly across groups, caps update rate at 20 group frames
per second, and blocks writes after a negative ACK, write failure or 1.2-second
ACK timeout. Hardware input and heartbeat handling continue independently.

A restore retains enough group ownership to clear/reapply its local baseline after
restart. Native LED writes always use the extension UART and never the KNX bus.

## Useful ambient-ring ideas

A dim warm-white night light is the simplest starting point. Further options:

- A brief doorbell color or breathing alert, then return to the previous policy.
- Household status: washing finished, rain approaching, window open or alarm state.
- Progress display for a timer, charging or solar production using individual pixels.
- Volume/brightness feedback around the knob once physical pixel order is mapped.

These are ideas, not installed automations. Use HA's normal scenes/automations to
coordinate temporary states and restoration. Avoid high-frequency per-pixel HA
service bursts; the built-in effects animate locally and do not flood the network.

## Evidence and validation

The stock driver's indicator and 15+15 ambient encodings are retained in
`docs/s7-rotary-extension.md`. Focused effect evidence is private in
`.local/ha-leds/evidence/effects.json` (REA
`ev_5e4a7f88d9e822d4c350488680d240baa6791945a2f8ae1dbdd313d8b01adb40`).
The original datasheet diagram is retained alongside it.

The isolated HA tests cover entity/device association, default-disabled pixels,
strict schemas, permissions, session ownership, stale cleanup, command ACK/errors,
no optimistic state, busy/test-mode rejection and timeout. Java model checks cover
pixel isolation, 15+15 framing, software fades/effects, persistence, group ACKs,
invalid inputs and failure/suppression behavior. AVD checks keep HA live, mock only
KNX and suppress output. Actual optical response and physical pixel order remain
separate from protocol acknowledgement.


## Deployment result — 2026-11-06

Integration 0.1.15 is installed on HA OS 2026.11.0 and loaded after a successful
configuration check/restart. Registry verification found 35 lights attached to
the exact existing panel device and audio entity, with five enabled and 30 pixel
entities disabled by integration default. Profile identity, options, permissions
and mapping approvals were preserved, and deployed-source hashes match.

The retained-key APK was installed on AVD and physical S7. AVD validation confirmed
an authenticated LED subscription while interaction-test mode prevented output;
its settings/sign-in were preserved and its app was then stopped. On the physical
panel, live HA, authenticated LED subscription, KNX, rotary, backlight and exclusive
ownership recovered in normal mode. Installed APK hash matches the signed build.
Local settings, mapped routes, Home selection and sign-in are retained. No LED
command was sent as part of deployment, so the initial available light states are
unknown until a command/local policy produces an acknowledged frame. No visible
optical response or pixel ordering is claimed.

All 92 isolated HA tests and the complete Java model/build/signature checks pass.
The Supervisor API proxy briefly returned 502s during HA startup and subsequently
recovered. A temporary read-only helper queried HA using credentials solely in
AVD process memory during that interval; it was removed. Private deployment,
rollback, evidence and validation artifacts remain under ignored `.local/ha-leds/`.
