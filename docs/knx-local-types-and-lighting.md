# Local KNX types and extension lighting — 2026-11-06

## Local KNX controls

The native dashboard now presents these additional module functions independently
of HA transport mappings. The device inventory's **Weitere** filter includes
them; they can be assigned to rooms and Favorites using the existing editor.

| Module function | Native behavior |
| --- | --- |
| 25–29: music | Configured play/pause, previous/next, relative/absolute volume, mute, play mode and playlist previous/next. Title, artist, album and playlist feedback are decoded when enabled. |
| 30–32: electrical readings | Separate power/energy values, plus current for 31/32 and voltage for 32. Units come from the configured bit fields. |
| 33–41: environment | Temperature, humidity, PM2.5, PM10, VOC, air quality, CO₂, illuminance and wind. Configured units and reported threshold status are retained. Unestablished temperature/humidity units are left unspecified. |
| 42: generic display | Decoded textual reading and its reported unit. |
| 43: value sender | Explicitly confirmed **Kurz ausführen** and **Lang ausführen** actions dispatch the configured module action. These are not a raw KNX priority-byte editor. |

Music feature bits determine every available command. Absolute volume uses the
module's integer 0–100 range, narrowed by valid configured bounds. Numeric knob
and button bindings use that same range; the normalized internal volume model
converts back to integer module values before transmission. Relative-volume and
playlist actions do not invent feedback. Mute toggles need a reported binary
state. Missing/malformed/nonfinite readings remain unknown; read-only sensors
never acquire switch commands.

Commands retain normal source, availability, pending-command and test guards.
Queued physical commands recheck test mode, connection generation, module
function and capability/protection immediately before dispatch. Simulated media
feedback uses the correct fields; next/previous does not overwrite play state.

This does not enable automatic HA-to-KNX mapper approvals for these families.
Electrical objects can contain several sensor values, requiring a distinct
mapping model. Alarm handling, raw bus priority semantics and unestablished
climate conversions remain separate work.

## Extension lighting

Open **Einstellungen → Tasten & Drehrad → LED-Beleuchtung einrichten**.
Settings provide separate indicator/ambient enablement, four button colors,
off/unknown colors, a uniform ambient color, state following and day/night/standby
brightness. The short device binding supplies the state; a long device binding
is used if there is no short device binding. Navigation uses the fixed button
color. Unavailable or nonbinary device states use the unknown color.

Brightness scales each RGB channel. Night hours use the panel's local clock;
equal start/end hours mean all-day night brightness. Blanking uses the lower of
standby and current day/night brightness. Preview swatches show calculated output,
not physical readback. Saving is explicit; closing/canceling discards drafts.
The `lighting` preferences section participates in existing config backups and
detached preference persistence, with no credentials added.

No lighting traffic is sent by a default installation without lighting settings.
An explicitly saved disabled policy writes black when exclusive ownership is
available, including after reconnect. Output uses the existing extension UART,
only after rotary-module type/config confirmation and supervised ownership.
Indicators use `uid=2.1` through `2.4`, `ofun=2,c03=<RGB>,c04=0`. Uniform ambient
output uses 15 values each for `uid=3.1` and `3.2`, `ofun=3`.

Only one LED command waits for an ACK. The transport coalesces changes into the
latest six colors and does not resend unchanged confirmed colors. A negative ACK,
write failure or 1.2-second ACK timeout blocks further lighting until reconnect;
input/heartbeat handling continues. Module reinitialization invalidates cached
confirmations and revalidates module type/config without clearing a lighting fault.
Activity pause/release closes the transport and invalidates the session. No MCU
firmware or GVS package modification is involved.

`interaction_test=true` suppresses lighting independently of desired colors.
The AVD shows the calculated preview without opening the absent extension UART.
Runtime diagnostics include desired colors, managed/suppressed state and LED
send/ACK counters. Successful ACKs are not evidence of visible physical output.

## Evidence

The local KNX implementation uses retained GVS 4.6.4 static analysis. Complete
responses remain ignored in `.local/knx-types/rea-evidence.json`; DEX constants
and enum order are retained alongside it.

- Type IDs: `ev_ffe4b19ae94f917355d0c1f097596cfea1866683fdc68ce857c0bce17894cb7d`.
- Media feedback: `ev_25cd9fd6ad4e66072dc84243ee45bb2df28c1d53cc3c468e37de00893adb2925`.
- Media play command: `ev_5e729dfda59c5c63692943c69586b6a2f4e2fc30dabd3f13cd8e999389562ee8`.
- Value-sender short/long: `ev_a2fc6b2f1aedb0dc525501f60c1132ddc78cbb9404b44c626055d4720a8dcf05`.
- Environmental units: `ev_650aa45dd4adcf8b5ce40c4320442b5645e492bde086ef5201f395f8ea0254b1`
  and `ev_61479dc9403a45ed11970d015a3d8d6903274a0ad3f92336687dacb705c4a4bb`.

Lighting framing and uniform RGB output derive from the
[extension investigation and physical PoC](s7-rotary-extension.md), with its
original spatial/transition limitations. Production lighting is new; the signed build is now deployed to the physical
panel, with visible-output validation still pending. Current model
tests cover command bounds, unknown feedback, scaling, night/standby policy,
single-ACK sequencing, latest values, suppression, fault blocking and persistence.


## AVD validation result

The retained-key signed APK was upgraded in place and its installed hash matches
the final build. Live-HA/KNX-mock UI checks passed for media metadata and commands,
integer knob volume, a physical-button binding simulation, state colors, read-only
energy/wind and canceled/confirmed value-sender actions. Lighting checks passed
for defaults/cancel/save, persistence through restart, keyboard resizing/save and
color-wheel/black persistence. Screenshots were visually inspected. Tests used
interaction_test=true; AVD extension output counts remained zero.

Original test-edited preferences and the original KNX mock were restored without
replacing unrelated synced data. Final AVD operation has live HA ready,
interaction_test=false and only KNX mocked. Sign-in was retained. The physical
panel was not accessed; no actual actuator or LED response is claimed.


## Physical deployment result

Owner-requested physical upgrade completed on 2026-11-06. The installed APK hash
matches the signed AVD-validated build. Live HA/KNX/rotary/backlight ownership
recovered, normal interaction_test=false was restored, and configuration/mappings,
preferred Home and sign-in were preserved. The panel returned Home. The new
settings card was visually checked without control actions. Lighting remains
unconfigured/off by default, with zero LED frames. No physical actuator/LED test
was performed; actual output behavior remains unverified.
