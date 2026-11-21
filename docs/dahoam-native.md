# Dahoam dashboard audit and native implementation

## Reviewed scope

Read the complete storage configuration of the active Dahoam dashboard: 25 views,
including its room subviews, lights-on list, calendar views, garden/workshop and
energy comparison. Followed its external link to the stored power dashboard and
read that view too. The combined native display blueprint has 26 view identities
and 351 distinct-per-view entity references. Repeated entities across views are
not counted as distinct devices.

The dashboard also links to HA-generated domain/system pages (lights, climate,
security, maintenance, energy and configuration). These are not additional stored
Dahoam subdashboard configurations. This audit does not claim to have enumerated
every dynamic page those built-in routes can generate. No dashboard was modified.

## Card and feature inventory

Counts below distinguish actual cards from their nested feature definitions.
The full per-view audit, labels, entity references, actions and links remain
private under `.local/dahoam/`.

| Family | Dahoam use | Native treatment |
| --- | --- | --- |
| Sections/grid/heading | 25 section views, 87 grids, 80 headings | Native scrolling room/floor overview, categories and display pages |
| Area cards | 20 | Native rooms assigned to floors; editable local structure or HA registry merge |
| Tile/entity cards | 232 tiles, 63 entity definitions | Explicit KNX or HA controls, with source badges and information cards |
| Light brightness/colour temperature | 33 brightness, 24 colour-temperature feature definitions | KNX bounds or HA brightness/Kelvin and native hue/saturation wheel; native KNX CW units explicit |
| Thermostat | 13 thermostat cards, 12 preset-mode feature definitions | KNX protection checks or HA target/mode/preset controls from reported attributes |
| Covers | 19 Open/Close, 13 position, 11 tilt-position, 2 tilt-favorite definitions | KNX short buttons or HA open/stop/close and position/tilt; physical semantics unverified |
| Custom button/template cards | 14 button-card, one mushroom template card/badge each | Runtime wrappers and dynamic summaries retired; native Home navigation/aggregates replace them. Static notes, canonical entity controls and explicit bounded actions remain; original specs retained for recovery. |
| Media | Three mushroom media-player cards and native media features | Native HA playback, volume/mute, source, sound mode, repeat/shuffle and same-server artwork, capability-gated |
| Camera/pictures | Two picture-glance, two picture-entity, one picture-elements | Authenticated snapshots and uploaded-media images, positioned labels and zoom; bundled native HLS viewer decoded a live HA camera stream in the AVD |
| Robots | One Dreame, one custom vacuum, one custom mower-map card | Zoomable vacuum images; native mower vector geometry, trails/pose; everyday controls and zone/room selection. Mower administration remains in HA |
| History | 25 trend features, one history graph, five statistics graphs | Real recorder history/statistics, bounded native line/bar charts and touch inspection; missing readings remain gaps |
| Energy | Date selection, six statistics, two usage graphs, two solar graphs, custom year offset | Shared day/week/month/year/date selection, recorder statistics and explicit year-offset collection |
| Linked power dashboard | One power-flow-card-plus and one entities card | Native read-only flow diagram and configured sensor values; linked stored dashboard loaded on demand |
| Calendar | One core calendar, one calendar-card-pro | Real seven-day agendas, local dates/times and all-day events; the owner chose a native agenda plus separate HA forecast instead of calendar-card-pro weather decorations |
| Dynamic/helper cards | Auto-entities, conditional, select, toggle, number/button references | HA select/number/toggle/button controls, nested state/numeric conditions, and native auto-entities filtering by domain/state/entity/label |

All custom types found across the two stored dashboards were reviewed as part of
the inventory. The owner initially paused advanced features, then explicitly expanded the scope
to native equivalents of all dashboard families. Mower administration stays in HA.
Implementation and verification coverage are distinguished below; no WebView or
Firefox is used for these views.

## Implemented data boundaries

The app's local model owns floors, rooms, KNX object bindings, names and favorites.
HA synchronization now reads floor/area/entity/device registries and states,
resolving an entity's own area before its device's area. A later scope extension
authorizes HA actions for devices outside the local module. Explicit entity-to-KNX
mappings prefer local control exclusively; unmapped supported entities use HA.
Source, room and naming overrides survive sync. No identity is inferred from a
device name, and a local KNX failure never switches transport automatically.

The serial client independently implements the observed module protocol and uses
Android's framework serial API. It does not load vendor classes. The original
module firmware and ETS commissioning remain in use. Only one serial owner is
allowed: production background ownership and cooperation with unchanged GVS are
not solved by this initial temporary test mode.

The app receives only observed state. There is no verified per-object read command
in the inspected vendor code. In particular, `sendAllStatusCmd` serializes current
values into writes; it must not be used as a state query. Consequently some controls
remain unknown until the module reports their values. No default values are sent
to manufacture feedback. Unsupported KNX functions remain identifiable rather
than being assigned speculative command mappings.

HA authentication uses native dialogs, not Firefox or the system WebView. Its
login-flow API supports provider discovery, schema-driven standard fields and MFA,
followed by PKCE code exchange and encrypted refresh-token storage. Native
provider-specific external authentication is outside the implemented forms.
See the [HA login-flow implementation](https://github.com/home-assistant/core/blob/dev/homeassistant/components/auth/login_flow.py)
and [authentication API](https://developers.home-assistant.io/docs/auth_api/).

## Validation and limits

The owner subsequently directed UI testing to the Android virtual device only
and deferred HA sign-in. Development now uses `emulator-5580` with an explicit
simulation badge. No further panel test or fresh KNX operation was used to prepare
the mocks. The existing configuration/protocol captures were consolidated into a
private dump: 34 module objects, observed historical feedback for 25 objects and
150 configuration records, with source hashes. This is not a firmware memory
dump, complete ETS project export or claim of fresh state.

The emulator-only KNX backend cannot open the UART and only mutates mock state.
Synthetic HA display fixtures are labelled separately. Missing observed KNX
feedback remains unknown. Only emulator hardware accepts the mock-mode intent.
`emulator.py` and `ui_smoke.py` hard-code the emulator serial and verify `qemu=1`.
They do not operate on the physical panel.

Host checks cover location import idempotence, local overrides, deletion/reparenting,
KNX-binding preservation, isolated HA transport models, CRC vectors and command
bounds/protection. APK signatures are verified. The first native overview and
settings screens rendered on the actual S7. Direct KNX discovery and state reception
worked under its ordinary app UID, with actuator commands suppressed.

The original long process-suspension harness caused a stock GVS ANR dialog. It was
resumed and the dialog's Wait option used. The revised runner temporarily disables
the vendor package instead, with its original state recorded and restored plus a
device-side timeout. This is a temporary test handover, not a permanent GVS change.
The app itself receives a short-lived private lease and closes KNX when it expires.

The controls for additional KNX functions are statically corroborated, not physically
verified. No light, blind, thermostat or scene was intentionally actuated during
this app's UI validation. Native 3D remains in the separate earlier prototype; no
FPS claim from that prototype is attributed to this dashboard.

End-to-end native HA login/refresh, live state displays, on-tablet persistence and
the final revised recovery check are recorded in the chronological findings as
they are completed. Compilation or an initial login form is not proof of those
behaviours. This remains a debug build using an old Android platform and permissive
device UART policy, not a hardened production release.

The completed AVD smoke run verified native view rendering, explicit simulation
labelling, simulated commands with no physical transmission, room-binding edits
and restart persistence, disabled offline controls, read-only HA cards and floor
create/delete. It reported zero fatal Java exceptions. Private step screenshots
and machine-readable results are retained in `.local/dahoam/avd/`. HA sign-in was
deferred; synthetic HA fixture rendering is not authenticated HA integration proof.

Implementation and usage: [Dahoam Native](../apps/dahoam-native/README.md).

The visual refresh follows the retained Dahoam reference: a light canvas, white
bordered cards, a pale-blue active navigation row, blue room icons, and amber/green
lighting and climate accents. Native vector icons cover navigation, room types,
KNX categories and HA display cards. The overview places compact summaries next
to paired floor groups; partial grid rows retain their column widths. Buttons,
card padding and typography use shared spacing and color tokens. Android dialogs
use the light system theme. Visual checks and interaction smoke checks run only
on the AVD with explicit simulation; the physical panel is unchanged.

## Settings and connection UI

Settings now separates location management, Home Assistant, and KNX/backup.
Location cards group editable rooms by floor and show source and KNX-device
counts. Search and floor filters narrow the list; room forms support local icon
selection and floor reassignment. Empty names keep the form open. Removal
confirmation explains retained rooms/devices and cleared assignments. Imported
HA icons are supported, and local icon overrides survive registry merges.

The HA panel shows connection/login/error status, simulation explicitly, configured
server, loaded-state count, and the last registry response time in this session.
Reconnect and sign-out use the existing session; sign-out requires confirmation.
Native provider/login/MFA forms share the light visual style. Server input is
validated before leaving the dialog. A cancelled login updates the connection
status instead of leaving a stale connected label.

Validation: model/protocol checks and the dashboard AVD smoke passed, including
zero fatal exceptions in that regression run. The settings AVD smoke verified
required-name validation, room creation/icon selection/reassignment/removal,
floor filtering/search and deletion, explicit HA simulation status, native
provider/form rendering against an emulator-local test server, and cancellation
status. No credentials were submitted to that stub; authenticated HA integration
and physical S7 operation were not tested. Private captures/results remain in
`.local/dahoam/avd/`.

## Entity synchronization and HA control extension

The owner authorized HA entity synchronization and control alongside local KNX,
with KNX preferred once explicitly mapped. The connection's sync action now
imports rooms and entities together. Registry placement includes inherited device
areas; entities without an area stay unassigned. Dahoam's native blueprint is
refreshed through Lovelace config, preserving view order, section headings, simple
state conditions and attribute rows. Native equivalents implement light, cover,
climate, select/number, switch/helper, button/scene, fan and basic media controls.
The later dashboard expansion adds maps, cameras, calendars, recorder graphs and
energy comparison. Imported JavaScript is never executed. Recognized navigation
and explicit entity service actions are translated into the existing bounded
source/capability checks; there is no arbitrary-service execution path.

Each entity can use HA, display-only, or a compatible unique KNX object. Mapping
places that object in the room and prefers KNX exclusively. HA integration type
`knx` is distinguished from a local S7 mapping: the former still uses the HA
transport. A mapped object continues to use local feedback even if HA disconnects
or removes its entity; it is not replaced by a second HA control.

HA calls target exactly one entity via the WebSocket action API. Service inventory,
reported features, ranges and options limit the offered commands. Offline,
unavailable and unsupported inputs are blocked. Results/errors, pending state and
timeouts are separate from received entity states; no real state is fabricated
from an acknowledgement. All emulator HA writes are suppressed, including when
viewing a real server. Mock commands use separate KNX and HA reports with
`physical_transmission=false`. Live delivery and physical response remain
unverified because the owner deferred real sign-in and panel testing.

AVD validation verified 4 floors, 23 rooms and 319 HA models from retained
identities, explicit synthetic capabilities/states, idempotent sync, exact HA
entity targeting, KNX preference, no HA fallback with KNX offline, and mapping
persistence through sync/restart. Host checks cover area inheritance/overrides,
duplicate mappings, disabled entities, sections/conditions, bounds/feature guards
and exact request envelopes. Captured configs and screenshots remain private.

Protocol references: [HA WebSocket actions](https://developers.home-assistant.io/docs/api/websocket/),
[fan features](https://github.com/home-assistant/core/blob/dev/homeassistant/components/fan/const.py),
[cover features](https://github.com/home-assistant/core/blob/dev/homeassistant/components/cover/const.py),
[climate features](https://github.com/home-assistant/core/blob/dev/homeassistant/components/climate/const.py),
and [media features](https://github.com/home-assistant/core/blob/dev/homeassistant/components/media_player/const.py).

## Separate emulator KNX and HA modes

The emulator launcher now mocks KNX independently of HA. By default it uses the
real configured HA connection, native sign-in, registry/dashboard sync and live
state reads. HA fixtures require a separate `--mock-ha` launcher option (or
`mock_ha=true` intent extra), used explicitly by automated smoke tests. KNX mock
mode alone no longer loads HA fixtures. Emulator HA writes remain suppressed.
The HA connection page identifies the last import's provenance; legacy cached
data without that metadata is labelled unverified until a live sync succeeds.

Mock naming no longer derives display names from lowercased entity IDs when
captured HA names are available. Resolved HA friendly names and original registry
names keep their capitalization. Explicit local name overrides survive, and
editing another field does not turn an unchanged default name into an override.

## Unnamed KNX slot filtering

The owner identified unnamed slots as unused ETS fillers and chose a reversible
name-based filter because the current app-facing protocol does not expose
group-address bindings. The retained snapshot has 34 objects: 29 named and five
unnamed. Raw objects remain intact. By default a slot without a module/local name
is omitted from device lists, counts and mapping pickers. An explicit HA mapping
always keeps a slot visible. Only **Einrichten → KNX & Sicherung** exposes the persisted show-unnamed
toggle; device lists, room counts, favorites and mapping pickers share its setting. This does not prove that a hidden slot has no group address.

`ocfg=0` is not a valid unused-slot predicate: many named objects also use zero.
The retained conversion code maps `a10` to lock status and `a11` to enabled/online
status; the unnamed switches report those flags too. The vendor `OsetBean` fields
contain title, type, icon, function options, bounds and timer/unit settings, with
no group-address list or association count. This is a bounded finding about the
observed protocol/model, not proof that firmware has no other undocumented API.

Static APK evidence: `ev_7b7d64abedd8656947764d2a811b4a157ae68b2933e0c540019ea4802c4a14eb`
(OsetBean fields), `ev_21b7acadc5c669bcb64fa7c765cb6349216aabb39bab553c519829791401b70b`
(base-device constructor), and `ev_96f5802a9dcf5317092a561683797433d0008ee221646af3b0fc482ec3901f2f`
(base-device fields/methods). Retained decompiler output and the captured module
records remain under ignored `.local/`; no physical panel access was performed.

Host checks cover blank/whitespace titles, explicit reveal, named zero-option
devices, local aliases and mapped objects. AVD checks verify default filtering,
reveal, restart persistence and return to the hidden default while retaining the
full module fixture. HA continues to use the real client, independently of KNX
simulation.

## Display and wake settings implementation

Added **Einrichten → Display & Aufwecken** with app-owned timeout, approach-wake
toggle, temporal sensitivity and a blank-now preview. Defaults leave automatic
blanking disabled. The foreground controller uses a black overlay and minimum
window brightness, restores the previous brightness on wake/pause, consumes the
waking touch/key, and retains the current page. Live HA updates do not reset
the idle clock or redraw behind the blank overlay. Keyboard/dialog input defers
blanking. Proximity sensing is registered through Android SensorManager only
while the activity is resumed; a confirmed nearby object keeps it active.

Sensitivity is explicitly a stable-near confirmation interval (800/350/100 ms),
not a change in physical sensing range. No sysfs calibration, GVS preferences,
privileged power call, platform signing or vendor service is used. The current
AVD reports proximity disabled; its visible test button injects near/far only
on emulator hardware. This validates application logic, not S7 sensor delivery,
backlight-off, CPU suspend or hardware access under the app UID. The initial emulator-only implementation left the panel untouched; the later
authorized physical display trial is recorded below.

Validation: build/model checks and the AVD display smoke passed. Observed a real
15-second inactivity transition to the blank overlay, consumption of a wake
touch over the underlying Home navigation, return to the same settings view,
preference persistence across restart, approach enable/disable, manual preview
and wake from emulator-injected near/far. The smoke leaves automatic blanking
off, approach enabled and normal confirmation timing. Live HA sign-in was kept;
no actuator commands or physical-panel operations were performed. Private
artifacts are in `.local/dahoam/avd/display-*`.

### Authorized S7 screen-off implementation and test

The owner subsequently authorized a bounded physical display test. A fresh ADB
server on port 5039 resolved connection failures from the older servers. Read-only
inspection observed a wake-up Android proximity sensor (near 0, far/max 9), and
root-only write access to `bl_power`. The proposed direct sysfs backend was removed.
The app instead requests only Android's force-lock device-admin policy and uses
`DevicePolicyManager.lockNow()` under its ordinary UID. A foreground service keeps
the wake-up sensor registered through Activity pause, holds a short partial wake
lock during near confirmation, and wakes using the public screen wake-lock API.
The display tab provides permission enable/removal. Secure keyguard, missing
wake-up sensor, missing permission or disabled approach retains overlay behavior.

Screen-on handling ignores stale broadcasts until a screen-off transition and
an interactive screen are observed. A system recovery alarm can restart a killed
service and wake the screen; a healthy indefinite session rearms its five-minute
check. This recovery path is implemented but process-crash recovery has not yet
been physically tested. Trial sessions additionally have an elapsed-time deadline
and a separate root-shell recovery watchdog.

Observed in the physical trial: Android `mWakefulness=Asleep`,
`actual_brightness=0`, initial far sensor reading, sustained sleep, deadline wake,
return to GVS, original shell UID 2000 restored, and temporary admin grant removed.
A later owner-assisted trial observed near events while asleep, the service
logging `system wake reason=proximity`, brightness returning to 229 and the same
display-settings view restored. The owner confirmed visible wake using the
100 ms setting. An initial sub-350 ms pass had been rejected by normal debounce.
Full-sleep touchscreen wake remains unverified; UI wording
no longer promises it. No KNX connection or actuator commands, node writes,
calibration changes, firmware changes or vendor APK changes occurred. The original
Dahoam APK and configuration-only backup are retained privately; HA tokens were
not read or exported. Evidence: `.local/dahoam/display-hardware-analysis/`, notably
`live-inspection.txt`, `trial2-sleep.txt` and `trial2-final.txt`.

Wake latency remains material: the S7 logs `onScreenTurningOn(): no keyguard
service!`, a one-second keyguard timeout, then a one-second draw timeout before
backlight-on (about 2.01 seconds after the wake request). A 1.8-second forced
redraw trial produced essentially the same timing and owner-perceived delay; it
was removed. Fast debounce reduces sensor confirmation to 100 ms but does not
remove the firmware waits. A lower-latency backlight-only path would require a
separate privileged integration; it is not part of this implementation. The
Activity listener now yields to the service during actual sleep to avoid
competing confirmations. No firmware/keyguard/system-service changes were made.
Additional evidence: `trial3-events-after-hand.txt`,
`trial3-after-proximity-window.txt`, `trial3-fast-events.txt`, `trial4-latency.txt`.

### Authorized privileged backlight helper trial

At the owner's request, added a bounded root helper instead of changing global
node permissions or using vendor signing material. The helper runs through
`app_process` from the normal Dahoam APK, with the runner-derived installed UID
and a maximum 300-second monotonic deadline. The main dashboard stays under its
ordinary UID. Its abstract local socket authenticates the caller's Unix UID; the
client verifies server UID 0. Fixed commands only address the known backlight
node. Requests have a length limit and read timeout.

The first helper version still dimmed the Android window and painted a black
overlay; the owner reported faster light-on but delayed content. The revised
helper mode leaves brightness and the existing dashboard frame intact while
turning off only the physical backlight. On near/touch it restores the light
first and queues a dashboard refresh. A private screenshot captured the already
rendered settings frame while the owner confirmed the physical screen was dark.
The owner described the revised wake as perfect. Logs observed near at
01:46:38.547, helper-on acknowledgement at .656 (109 ms including the 100 ms
confirmation), with the on request taking 3 ms. Device timestamps are retained as
recorded; this is not a long-run timing benchmark.

Driver observations: `bl_power=1`, brightness/actual_brightness both still 229,
Android Awake, physical panel dark per owner. Thus actual_brightness on this
path reports a requested value and cannot independently prove illumination.
No Android sleep transition, keyguard wait, or brightness ramp is used here.

Recovery tests: forced-stop of Dahoam while off restored `bl_power=0` after
10.28 seconds via missing-heartbeat expiry. Killing the helper with SIGKILL
restored it after 0.685 seconds via the independent monitor. Lease unit checks
cover foreign UIDs, unknown commands, no-write heartbeat renewal, hard deadline
and failed-restore retry. The existing SELinux mode is Permissive, unchanged;
Enforcing compatibility and persistent boot deployment remain unverified.

`test_session.py --display-only --backlight-helper` runs this without granting
device admin or opening KNX. It restores GVS, backlight and ADB privilege on exit;
no vendor APK, launcher, firmware, sensor calibration, file mode or signing-key
change is made. Evidence stays in `.local/dahoam/backlight-helper/`: notably
`retained-frame-blank.txt`, `retained-frame-blank.png`, `retained-frame-wake.txt`,
`client-death-recovery.json` and `helper-death-recovery.json`.

### S7 input-timeout fix after ordinary app launch

The owner reported a crash after reopening Dahoam normally. Android recorded an
input-dispatch ANR (PID 17927), followed by the error dialog closing the app, with
no Java crash in the crash buffer. The retained main-thread trace was measuring
TextViews through nested horizontal weights and `forceUniformWidth` passes.
Default horizontal baseline alignment adds an unconstrained measurement of
weighted children; in this nested layout it amplifies text work. Shared rows now
set `baselineAligned=false`; their existing center-vertical gravity and weights
remain unchanged.

Observed startup display time on the S7 improved from 13.757 seconds in the
reported launch to 2.673 seconds after the fix. An AVD cold-start observation
changed from 1.152 to 0.803 seconds. These are individual observations, not a
controlled performance benchmark. The updated APK retained data/sign-in. Two
read-only navigation cycles across devices, favorites, settings and home passed
with the same app process, and the home screenshot retained the expected layout.
No actuator controls, KNX session, backlight helper or vendor-package changes
were used in this check. Background HA Companion CPU load was observed but left
unchanged; this fix addresses Dahoam's layout work.

Private evidence: `.local/dahoam/crash-analysis/`, including `dahoam-anr.txt`,
`exit-events.txt`, `s7-after-start.txt`, `navigation-result.json` and
`s7-after-home.png`. General long-duration stability and all interactions remain
outside these checks.

### Large live-registry navigation performance

The owner reported slow room opening after syncing the current live installation:
4,550 registry entity models and 1,587 imported/supplemented cards. Instrumented
home construction took 3.2–3.6 seconds per refresh, and a further input ANR occurred
before optimization. Repeated per-room KNX/HA mapping scans and full window
replacement were substantial work on the UI thread; the earlier baseline-layout
fix alone did not resolve this larger-data case.

The Activity now retains its sidebar, header, ScrollView and display wrapper,
replacing only page content. KNX-owner lookup, visible slots, room counts and
room status are indexed once per render. Room-owned dashboard view identities
are resolved once rather than searched for every card. HA state events refresh
only pages displaying the entity or a dependent condition; home light/room
summaries retain their relevant state dependencies. Home live updates change
existing value TextViews instead of rebuilding cards, preserving UI geometry
and avoiding unnecessary invalidations when strings are unchanged. Config sync,
source mappings, full model changes and page navigation still rebuild appropriate
content. Display blank/wake keeps its persistent wrapper and consumption rules.

Physical validation used the real HA connection and existing registry/layout,
without mocks, actuator operations, KNX ownership changes or credential export.
Three verified room-open/back cycles passed. Logged click-handler-to-first-predraw
room samples were 362, 210, 226 and 181 ms (one state-driven render was also
observed). These measure construction/layout readiness, not optical latency or
all input-dispatch/GPU costs. Home rebuilds after warm-up were roughly 0.2–0.3 s;
in-place live-value updates were roughly 0.14–0.19 s. Cold initial load and initial
registry/dashboard merge remain heavier than warm navigation. Profiling is opt-in
via `profile_ui=true` and was disabled when leaving the app open for the owner.

Build/model checks and the AVD display smoke passed with live HA sign-in retained.
Private evidence: `.local/dahoam/performance/` (`current-config.json`,
`current-displays.json`, `before.txt`, `final-profile.txt`, verified room hierarchy
captures and `result.json`). Long-duration stability and other large card mixes
remain outside these timing samples.


## Standing-use UI and dashboard expansion (2026-11-03)

Text is at least 16 sp through the shared text factory, typical labels are 19–23 sp,
buttons have a 56 dp minimum height, and sidebar destinations are 64 dp tall.
The sidebar can be toggled from the header or swiped closed from its own area;
a swipe from the left 28 dp edge opens it. Vertical scrolling and wake-consuming
touches retain their previous meaning. Visibility is saved locally.

Einrichten → Darstellung controls the persisted dark theme. Native cards, dialogs,
icons, charts and maps share the same palette; the HA sign-in dialog retains its
secure-window behavior. Neither theme nor sidebar settings change HA credentials.

Advanced cards use two background read/decode workers, bounded recorder series
(maximum eight entities and 512 points per series), and a 24-entry/12 MiB bitmap
cache. Failed reads expire quickly and connection changes invalidate the cache.
Only visible mower maps poll their route every 15 seconds. Live pose updates move
the marker in place, preserving pan/zoom instead of rebuilding the page. Map paths
are projected into screen pixels before drawing to avoid Android 8 path-scaling
blur. Dashboard override preservation now uses indexed lookups instead of comparing
every old card with every new card.

Robot detail pages put the map beside the controls. Dreame room commands validate
advertised room IDs, current map, repeats and service availability. Navimower zone
commands re-read the map revision and valid zones before sending, and target the
latest registered device ID. No schedule, gate or map editing is exposed. All
actuation still passes the selected source guard and emulator/test suppression;
a mapped KNX device never falls back to HA.

Camera video uses one foreground AndroidX Media3 HLS player; the separate still-image
mode requests at most one image each second. Same-server image reads reject
cross-origin URLs and redirects. A supported live camera can be explicitly enabled
for the viewing session and receives a bounded restoration attempt when closed.
The older platform player rejected the real HA stream with malformed-media error
-1007. App-local Media3 1.4.1 decoded and displayed it in the API 27 AVD. Playback
uses bounded buffering, release on close/pause and no browser. Camera sound is
enabled by default when the HA HLS stream has a supported audio track, with a
session mute control and media audio focus/noisy-output handling. Test mode
disables audio tracks and volume; changing test mode closes the viewer. Missing
or unsupported audio tracks are identified in the viewer instead of claiming sound.
Canonical dependency URLs/checksums are pinned in `apps/dahoam-native/media-lock.json`;
third-party notices are packaged in the APK. Actual S7 decoding performance and
camera-enable restoration remain unverified; no physical camera activation was tested.

Current live-data AVD evidence is private under `.local/dahoam/avd/native-cards/`.
The panel has not been updated or used to validate this UI expansion. AVD timing
samples are construction-to-first-predraw measurements, not physical S7 frame-rate
or optical latency measurements. The owner chose the native agenda plus separate HA forecast. Arbitrary custom-card
JavaScript/CSS and HA administration screens are not reproduced. Links to generated
light/climate/media/security/maintenance pages are translated to filtered native
inventories; device links show the corresponding registry entities.


### Verification of the expansion

Across implementation iterations, 29 card/domain cases were exercised in the AVD
with live HA reads and no observed crashes or remaining read errors in their final
case captures. This is sampled feature coverage, not a long-duration stability
claim. Explicit interactions verified RGB selection, one Navimower zone with
reset=false after fresh-map validation, and one Dreame room with two repeats.
Each produced a bounded request with `physical_transmission=false`; there was no
actuator operation. Model tests cover parameter bounds, capability guards,
selected-map/revision checks, device targeting, chart gaps/peaks and vector geometry.

Light/dark layouts, persisted appearance and header/edge-swipe sidebar behavior
were checked. A warm room navigation sample after the expansion measured 53 ms
construction and 56 ms to first predraw in the AVD. The private captures retain
per-case timing, hierarchy and crash checks. These timings cannot be compared
directly with the older physical-S7 samples above.

The rotary-extension feasibility follow-up is in
[s7-rotary-extension.md](s7-rotary-extension.md). It does not change extension
hardware, vendor-app behavior or ETS configuration.

## Zuhause-first composition — 2026-11-04

The separate Dashboard menu/view selector is removed. Zuhause retains its saved
floor/room order and provides native energy, calendar, weather, active-device and
information routes when content exists. Room pages use canonical device cards,
merge their feature definitions, and retain room-specific robot, camera and
history widgets. Native room assignment overrides imported view placement.
Plain robot/camera tiles covered by richer widgets are retired; entity details
can open their richer native card. Explicit KNX mappings continue to use local
feedback in active-device filtering, without HA fallback.

Source definitions remain intact in the private display blueprint. Source refresh
retains linked power cards and manual additions. `audit_home.py` produces a full
private disposition report, including layout replacements, duplicate cards,
currently hidden records and all retained destinations. The completed retained-
source audit covers 611 card/container/legacy records: 330 retained source cards,
201 native replacements, 76 duplicates and four configuration-hidden records.
There are 337 selected native cards after registry supplementation/deduplication.
No source record is classified as uncovered in that audit; this is not a claim
of pixel-identical HA custom-card features or complete dynamic HA-page coverage.

The signed build and host checks passed canonical routing, source/permission
preservation, merged features, calendar/widget deduplication, source provenance
and linked-card retention. Validation/deployment remains AVD-only. The full
owner-specific list is under ignored
`.local/dahoam/zuhause-migration/report/unused-cards.md`.

## Supervised hardware ownership

`HardwareHelper` is a separate, explicitly started root `app_process` broker.
Dahoam remains an ordinary app. Its abstract local socket authenticates the app
UID; Dahoam authenticates the root peer. Neither an intent extra nor a persistent
configuration flag grants serial access. Each activity session has its own token,
so a stale release cannot revoke a newer session.

After a claim, the broker disables/stops GVS and confirms its process has exited
before granting ownership. Dahoam then connects KNX and the rotary/four-button
module, retries failed connections every 15 seconds and uses the same supervisor
for the backlight. No actuator commands are retried. Existing KNX capability,
protection and interaction-test guards remain in effect. Healthy ownership is
renewable rather than capped at the old KNX/extension test durations.

Leaving the activity closes both UARTs and cancels pending hardware actions before
releasing ownership. The explicit GVS action waits for successful release and
vendor re-enablement before opening GVS. Returning to Dahoam claims hardware again.
Backlight blanking keeps the activity resumed, allowing proximity wake/input to
continue without transferring ownership to GVS.

The app renews every two seconds and permits local UART use for four seconds after
a successful renewal. A stalled UI stops renewals. After ten seconds without a
renewal the broker force-stops Dahoam **before** restoring the backlight and GVS.
A separate shell watchdog covers broker death/hang, using a monotonic heartbeat.
Failed recovery retains its obligation and retries; failure to stop Dahoam never
permits the in-process recovery to restart GVS.

For an authorized, bounded physical trial (also used during commissioning):

```sh
python3 apps/dahoam-native/test_session.py --serial "$GVS_ADB_SERIAL" \
  --exclusive --all-hardware --seconds 90
```

This requires the new APK already installed, suppresses actuator commands by
default, retains the existing independent timeout/restore watchdog and restores
ADB privilege. `--physical-controls` is a separate, explicit opt-in. The old
bounded KNX-only and display-only paths remain available. The AVD never starts the
hardware broker and continues using mocked KNX with live HA/media.

Physical commissioning on 2026-11-04 verified live KNX/HA and extension initialization,
all four button down events, rotary movement, backlight-off/touch wake and a real
proximity wake. Failure tests suspended the app and killed the root helper;
both recovered to GVS Home with takeover disabled. Reboot was checked first with
GVS/opt-out, then Dahoam as preferred Home. HA sign-in survived without token
transfer. Automated checks suppressed actuator commands; actual actuator response
was not exercised.

Boot deployment adds `deployment/dahoam-hardware.rc` under `/system/etc/init/` and
`deployment/dahoam-hardware.sh` under `/system/bin/`. The init service starts after
boot completion, restores GVS availability/backlight first, honors the durable
opt-out, resolves the installed APK/UID and starts the authenticated helper.
Failure fallback persists the opt-out and selects GVS as Home, preventing repeated
custom-Home relaunches. No vendor APK or vendor configuration is modified. The
separate MAIN/HOME/DEFAULT filter and preferred-Home selection make Dahoam the
launcher; Back on its home screen stays there. Explicit GVS navigation releases
hardware before opening the vendor UI and reacquires on returning to Dahoam.

The installed normal profile has no `interaction-test` marker and does not use
KNX/HA mocks. Mapped KNX devices are locally controllable without a separate per-device enable
flag, subject to live ownership, supported payloads, protection and interaction-test
mode; all normal HA controls use the panel's own retained session. AVD
continues mocking only its absent KNX module. Network ADB persistence is unchanged;
commissioning re-enabled it through GVS when needed after reboot.

## Return to GVS as default Home

In **Einstellungen → KNX & Sicherung → Standard-App**, choose **GVS wieder als
Standard verwenden**, confirm, then select GVS in Android's Home-app settings.
Dahoam first saves a durable hardware opt-out, closes its UARTs and held input
controls, and waits for the broker to re-enable GVS. After Android reports GVS as
the selected Home, Dahoam opens it and removes its own activity task.

The opt-out is the separate app-private `hardware-takeover-disabled` marker. It
survives app updates/restarts without changing the HA login or dashboard config.
The activity honors it for supervised and legacy test startup, and the root
broker refuses new acquisition/renewal while it exists. The installed boot wrapper and helper both honor this policy.
An idle broker may remain running, but cannot grant hardware ownership to Dahoam.
The existing **GVS öffnen** navigation action remains a temporary handover and
does not change the default Home or save this opt-out.

Cancelling the initial confirmation changes nothing. Once handover begins, the
hardware opt-out remains even if Android's Home selection is cancelled or fails;
the settings page reports this and offers an explicit hardware reactivation.
Reactivating hardware does not select Dahoam as default Home. The rollback action
refuses to proceed if GVS or Android's Home settings are absent (as on the AVD).

If Dahoam cannot open, use the independent host command:

```sh
# Read-only preflight; --check is also the default.
./bin/s7-gvs-default --serial "$GVS_ADB_SERIAL" --check

# Perform rollback on the explicitly selected physical S7.
./bin/s7-gvs-default --serial "$GVS_ADB_SERIAL" --apply
```

The command checks the observed S7 model and installed GVS package before making
changes. Apply temporarily obtains root ADB, writes the same opt-out without
launching Dahoam, force-stops Dahoam to close its descriptors, allows broker
recovery to complete, restores/wakes the backlight and enables GVS. It discovers
the installed GVS HOME activity rather than assuming a class name, sets it as
preferred Home, verifies resolution and opens it. Original ADB shell privilege
is restored on success and failure. It also works if Dahoam has been uninstalled;
no custom APK execution is required. App data is never cleared or uninstalled.
Minimal before/after Home reports stay under ignored `.local/dahoam/`.

Validation: signed build and Java policy/ownership tests; eight host logic tests
including recovery ordering, ambiguous/wrong Home rejection, missing custom app,
read-only preflight and privilege restoration after failure. AVD checks cover the
settings entry, confirmation/cancel and missing-GVS guard with live HA retained.
The independent ADB rollback and root failure recovery were subsequently verified
on the physical panel during commissioning. The settings chooser flow remains
implemented; its confirmation/missing-GVS handling was checked on AVD.
