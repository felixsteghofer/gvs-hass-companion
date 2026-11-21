# Stock GVS functionality still worth implementing — 2026-11-06

Compared the retained GVS 4.6.4 APK with the current Dahoam dashboard source
(`apps/dahoam-native`), existing protocol investigations and latest findings.
The separate NextFloor 3D prototype is not the comparison target. This is an
implementation assessment, not a request to deploy or operate hardware.

## Implementation update

The owner selected local KNX types and extension lighting. These are now
implemented and AVD-validated; see [current behavior and limits](knx-local-types-and-lighting.md).
The original priority table below records the assessment before that work.
Automatic HA mapper support and physical validation remain separate.

## Recommended backlog

| Priority | Feature | Current gap and practical implementation |
| --- | --- | --- |
| 1 | Quick settings and cleaning lock | Stock GVS has its own pull-down with brightness, volume and cleaning mode. Dahoam's top-edge swipe currently opens Android notifications. Build an app-owned shade with brightness, deliberately separated audio controls, approach wake, connection status and settings. Cleaning lock should consume touch and physical control actions for a bounded countdown, while preserving incoming-call handling and an escape path. Brightness hardware behavior needs its own validation. |
| 1 | Button RGB indicators and ambient lighting | Dahoam's extension adapter is input-only: initialization, acknowledgements, heartbeat, buttons and rotary input. The standalone PoC already verified uniform indicator/ambient RGB output. Add lighting to the existing exclusively owned transport, with per-button confirmed state/context, configurable colors, day/night/standby brightness and coalesced updates. Individual spatial mapping and transition timing still need validation. |
| 2 | Quiet hours / do not disturb | Stock code includes scheduled DND time windows. Dahoam has ring volume, timeout and caller policies, but no equivalent quiet-hours policy. Add manual/scheduled quiet mode with explicit treatment of local KNX bell, SIP ring and optional Access call triggering. Muting the panel and preventing a G3 call are different choices: the latter also affects other recipients. |
| 2 | Contacts and recent/missed calls | Stock call-record view model exposes record retrieval, read status, deletion and adding contacts. Dahoam currently has dialing and an active-call UI, without a persisted call-history/contact surface; its SIP core logs are cleared at shutdown. Add a bounded local journal, missed-call badge and named quick-dial contacts, optionally storing each contact's configured door DTMF separately. Voice/video recording is a separate feature, not required for this. |
| 2, conditional on actual use | Timers and weekly schedules | Stock `TimerService.executeTimer` dispatches air-conditioner/thermostat power, mode, temperature and fan commands, and ETS timer output. Dahoam has no equivalent device/ETS schedule engine. First determine whether the owner's retained configuration uses these timers. Prefer an HA-backed schedule UI where HA availability is acceptable; local/offline KNX schedules require persisted jobs, restart recovery, timezone/DST policy, missed-run behavior and a verified timer-output adapter. Never replay overdue actions blindly. |
| 2, conditional on actual use | KNX alarm notifications and history | Stock alarm manager contains observers, dialogs, tones, scheduling and records. Our mapper has one captured alarm object but no alarm adapter; HA alarms/locks remain informational. Implement typed read-only alarm events, visible notifications and bounded history first. Acknowledge/reset, arm/disarm and door-unlock commands require separate explicit semantics and controls. A generic binary sensor is not automatically equivalent to the vendor alarm object. |
| 3 | Rich idle screen | Stock enum declares analog/digital clock, weather, environment and photo-album modes. Dahoam has idle blanking and touch/proximity wake, without an equivalent screensaver surface. Add a dim clock/date/weather screen before blanking; optional local photos later. Preserve call presentation and wake behavior. Enum presence establishes packaged options, not that all modes work on this installation. |
| 3 | Remaining local KNX adapters | Mapping gaps include read-only wind/power/energy, media and 2-bit priority commands. Native HA controls already cover many corresponding devices. Start with typed read-only sensor units/scales; power and energy may need multiple values from one module object. Media needs an explicit route adapter; priority commands require DPT 2.001 semantics. Climate families beyond the currently allowed thermostat path, relative-only mapping and move/step covers need further conversion/dispatch evidence. |

Suggested first implementation: the quick-settings/cleaning panel, followed by
extension lighting. Both provide visible everyday value and fit the existing
ownership model. Inspect configured timers and alarms early: any active ones
would raise their migration priority above cosmetic additions.

## Existing features versus validation work

Basic SIP is already implemented independently of GVS, including incoming/outgoing
calls, receive-only video, early preview, mute, DTMF and a configured door-release
button. Latest findings establish G3-to-AVD preview/calls and answer/decline
synchronization. Physical S7 SIP deployment/audio, echo cancellation and door DTMF
remain separate validation tasks; they should not be described as wholly missing
implementations. Earlier SIP/README limitations are partly superseded by the
newer chronological findings.

Buttons/knob input, physical display blanking/wake, local bell, HA media/Sonos
Favorites, weather, agenda, energy/history and ordinary light/cover/climate/scene
controls already exist. Their presence does not establish every physical actuator
response. KNX climate conversion and cover dispatch gaps likewise must not be
confused with missing HA climate/cover controls.

HA administration, arbitrary service editors and mower map/gate/schedule
administration were deliberately left in HA. They are not accidental omissions.
GVS cloud provisioning, vendor mobile integration, voice broadcast and recorded
messages have candidates in the package, but their protocols and applicability
were not traced in this pass. They are not implementation-ready parity promises.

## Ownership implication

`HardwareHelper.acquire` disables and force-stops the GVS package during exclusive
ownership. Vendor app services therefore cannot be assumed to keep supplying
timers, alarm UI, SIP or extension lighting behind Dahoam. Static inspection shows
app-side timer dispatch; it does not establish that any owner timer is enabled or
that independent KNX hardware schedules stop. No owner configuration was read to
answer that question in this pass.

## Evidence and limits

Original APK SHA-256:
`8a6958b1bec2b914d26de1b3e223b3d2130a7d640bd79caef34587bcaf9b9edc`.
Focused REA responses are retained only in ignored
`.local/gvs-feature-gap/static-evidence.json`.

| Observation | REA evidence |
| --- | --- |
| Package identity and declared components | `ev_576fbe932c6632f35b94e6e5bb36d7a46d361b72d98dd66fe6c31d1207c767b2` |
| Timer service methods / actual timer command dispatch | `ev_4cf5009ce048b29c4d40dbeb32e4ec0f0f2920425012f7c90ef01e01dcb2d6b8` / `ev_b81fecb57dc9b6dce80f915c163d90bb2a0e1c48393906ad63b92036aa877337` |
| Cleaning countdown observation and completion handling | `ev_62e13caf9b98ecc4e99efebaf653d15a4cf74b445f0390c05f71a5839ec8e42a` |
| Screensaver enum options | `ev_4e18cb8e7f0ad7f240907fc595f7c1a326c8f2d88d173cd00a413b2e1a977e81` |
| DND helper inventory / time-window calculation | `ev_0484b769eb35e0cf6bcfab7297cd89ffb9b269fa8acf7716dc255707c9772a40` / `ev_2f6adf54517fe544758070d3df71037d03cff076bf9d0af5dc6515cfe9774a31` |
| Call-record view model members | `ev_e9f1471abaf8938a5f76b473e4439e7f5330d828e899e4f688f81e3abef7c4a6` |
| KNX alarm manager members | `ev_874b626cf723ed7e089a50819b13f0e92edc0fbf69008b9e23a79a9a0423b6b1` |

See also [stock quick settings](gvs-settings-overlay.md),
[extension protocol and physical PoC](s7-rotary-extension.md),
[mapper support](knx-mapper-support.md), [SIP implementation](dahoam-sip.md)
and the latest (local-only) findings. Current-source anchors include
`MainActivity.systemShadeGesture`, `RotaryInput`, `DisplayPrefs`, `ButtonPrefs`,
`Capabilities.allowed`, `HaCommands.supported` and `SipService.stopCore`.

This was a bounded offline/static comparison. Method inventories establish
available code structure, not end-to-end runtime behavior. DND policy integration,
all screensaver renderers, voice broadcast, recordings, vendor cloud services and
temperature calibration were not fully traced. Temperature-calibration service
presence alone is insufficient to claim a missing sensor/calibration feature.
No AVD/panel connection, actuator command, configuration change, APK modification,
build, deployment or remote publication was performed.
