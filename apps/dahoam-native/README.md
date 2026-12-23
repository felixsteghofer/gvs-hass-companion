# GVS Hass Companion panel app

The native Android panel app for GVS Hass Companion, previously named Dahoam. Devices use either the
S7's commissioned KNX objects or Home Assistant actions. Explicit mappings prefer
local KNX, with no automatic HA fallback. This is
an initial implementation, not full parity with every custom dashboard card.

The [card consistency, HA portability and performance review](../../docs/dahoam-card-review.md)
records the current renderer coverage, recommended removals/rewrites and remaining
UI-thread risks. Robot vacuums use a dedicated panel card (`RobotCard`). Imported media presentation cards
and registry players share the same native detail controls. Android notifications
provide a persistent return shortcut, with notification access under KNX & Sicherung.

The companion integration can now control the physical button LEDs and ambient
ring over the existing authenticated panel connection. Manual overrides,
software fades/effects and optional individual pixels are described in
[the HA LED guide](../../homeassistant/LED_LIGHTS.md). **Panel default** in HA
returns an output to the local LED settings. Initial discovery never turns on LEDs.

## Product name and compatibility

The Android launcher label, sidebar and current setup messages use **GVS Hass
Companion**. The signed build also supplies `gvs-hass-companion.apk`. The package
`org.example.dahoam`, signing key, Keystore aliases, preferences, protocol routes
and source/build paths stay stable for in-place upgrades and retained HA sign-in.
See [the naming and wording audit](../../docs/product-naming.md). Historical notes
below may use the previous product name.

## Reopen the last dashboard

The app remembers Home, Favorites, Devices (including its filter), the selected
room or a Home topic. It restores that destination after a process restart or an
in-place APK update with the retained package and signing identity. Settings,
device details and dialogs keep the preceding dashboard as the return destination.
A removed room or unknown destination falls back to Home.

Navigation is stored separately in app-private `navigation` preferences, outside
configuration exports and HA credentials. Clearing Android app data or uninstalling
the app clears it. This version starts remembering destinations when first run.

## Included

- Additional local KNX music, electrical/environmental readings, generic displays
  and confirmed configured short/long value-sender actions, plus media volume on
  the knob/buttons. Opt-in button RGB/ambient lighting with state colors and
  day/night/standby brightness is configured under Tasten & Drehrad. See
  [local KNX and lighting behavior/evidence](../../docs/knx-local-types-and-lighting.md).

- **Einstellungen → SIP & Türsprechanlage**: optional native SIP accounts,
  local direct calls, incoming/outgoing call screen, receive-only video, mute,
  DTMF and confirmed door release. [Configuration and validation](../../docs/dahoam-sip.md).
  SIP credentials remain separately encrypted and outside dashboard exports.

- Optional [Home Assistant companion profiles](../../homeassistant/README.md) select
  entities/areas/labels on HA and supply filtered registry/state streams. Choose a
  profile under **Settings → Home Assistant**. Missing profiles fail visibly without
  full-sync fallback; existing ordinary HA sync remains the default. Approved exact
  ETS address matches apply automatically as local KNX routes after profile sync,
  preserving existing conflicting assignments. Conflicts
  are skipped and reported while independent approved routes apply. Removing a
  still-approved local route allows it to return on the next sync; revoke its HA
  approval first to prevent future imports.
  A mapped device is immediately controllable locally, subject to live hardware,
  supported commands, device protection and interaction-test mode. The separate
  local-control checkbox and old name-based mapping finder have been removed.
  Existing enable/disable flags are discarded automatically without changing routes.
- Native home overview, floor/room navigation, KNX categories and favorites.
  Home no longer shows the **Mehr für Zuhause** collection shortcuts. Existing
  saved cards remain intact; the separate Energie summary remains available.
- Larger text/icons and 56 dp control targets for standing use. The sidebar can
  be hidden from its header button or by swiping left; swipe from the left edge
  to open it. **Einstellungen → Darstellung** saves sidebar visibility and dark mode.
- **Datum & Uhrzeit** is built into Home. Long-press it to edit, then tap the
  card to hide/show it. Its settings wheel appears only in edit mode; settings
  offer seconds, room/Favorites placement and a searchable panel time-zone selector. There is no add-card button or
  time-source caption on the everyday card. HA imports retain its local settings.
  See [behavior and source limits](../../docs/panel-clock-card.md).
- **Einstellungen → Display & Aufwecken**: persisted inactivity timeout, approach-wake
  toggle, three reaction levels, and manual blanking preview. Blanking is opt-in
  with fast backlight-only blanking when the bounded privileged helper is running,
  or Android screen-off when its device-admin permission and a wake-up proximity
  sensor are available. Otherwise it uses a black overlay/minimum brightness.
  Overlay wake consumes the first touch/key. Full screen-off wakes by approach;
  touchscreen wake from Android sleep has not been established.
- Unnamed KNX slots are hidden by default from lists, counts and mapping pickers.
  Reveal them only under **Einstellungen → KNX & Sicherung**; this saved setting
  applies throughout the app.
  Locally named and explicitly HA-mapped slots stay visible. This is a reversible
  name-based filter; the observed UART data does not expose ETS address bindings.
- Searchable floor/room management with floor filters, room icons, direct editing,
  reassignment and removal previews. Local icon/name/floor overrides survive HA sync.
- HA reconnects automatically after network loss, server restart or temporary token-refresh
  failure, with retries from 3 seconds up to 30 seconds and a bounded authentication
  timeout. Recovery refreshes states, registries and profile/LED/camera/audio
  subscriptions. Logout, missing/rejected sign-in and shutdown stop retries;
  queued or pending device commands are never replayed across connections.
- HA connection settings show live/simulated/offline/login/error status, server,
  loaded-state count and session sync time, with reconnect and logout actions.
- Manual sync shows progress in the dashboard header immediately. Automatic
  sync stays quiet for two seconds. Visible progress turns into a brief check
  after a successful save. Tap an amber notice for details and retry. Skipped
  KNX mappings remain in the settings summary without a dashboard notice.
  The optional profile snapshot field `app_update` supplies the available
  app version. Installation stays in Home Assistant.
- On-tablet KNX object naming, room assignment, favorites and per-object physical
  control enablement. ETS itself is not modified.
- Direct KNX discovery, acknowledgements, state updates and existing module
  configuration, using the Android framework serial API without vendor libraries.
- Native light on/off, brightness, native colour-temperature range, blind short
  Open/Stop/Close commands, native position/tilt sliders, thermostat setpoint and
  supported heating/cooling/room-mode controls, and explicit scene activation.
- Read-only native energy/wind values for the specifically decoded KNX object
  types. Unsupported objects remain identifiable; no raw-command editor.
- Unknown, offline and pending states; bounds/protection checks and no automatic
  actuator retries. ACKs do not fabricate physical state.
- HA floor/area/entity/device registry sync. Entity area overrides device area;
  unassigned entities stay unassigned. Local names, rooms, icons and KNX mappings
  survive sync. Disabled entities are not rendered.
- Native cards populated from synced HA entities. Existing saved cards retain
  their layout and rendering; the unused remote card-source selector and automatic
  Lovelace dashboard import have been removed.
- Native HA light on/off, brightness, Kelvin temperature and a native color wheel; cover
  open/stop/close, position/tilt; climate temperature/modes/presets; select/number
  helpers, switches, buttons/scenes, media playback/volume/mute/source/sound-mode/repeat/shuffle and fan controls.
  Actions require advertised services/features and valid values. Unknown or
  unavailable feedback never becomes an invented zero.
- Real recorder history/statistics, native line/bar/trend charts, date/period/year
  comparison, configured energy-flow sensors and seven-day calendar agendas. Sensor
  details offer a collapsible last-24-hours HA history chart that stays open during
  live refreshes. Single readings remain visible; empty/nonnumeric recorder results
  are identified. History depends on HA recording/retention and is cached for one minute.
- Authenticated camera snapshots, uploaded-image overlays and foreground native
  HLS playback with sound using bundled Media3. Live viewers start unmuted with a
  session mute control; audio requires a supported track from HA. Still images
  remain silent. Test mode suppresses camera sound. No system player or WebView replacement.
- Robot vacuum card: zoomable map, Dreame room chips with one context-aware start button,
  suction choices, station actions and maintenance at a glance. Cleaning mode, water level,
  carpet mode, spot cleaning and the live camera stay in HA/the robot app.
  Custom mower maps/zones are deferred; standard mower controls remain available.
  Navigation, source selection and command validation remain native.
- **Einstellungen → Geräte → Bearbeiten** chooses HA, local KNX or display-only, and its room
  and favorite status. Only compatible unclaimed KNX objects are selectable. A
  KNX mapping selects local transport exclusively and puts the object in that
  room. Physical object identity must still be verified by the owner.
- Native HA login forms through its login-flow API, provider discovery and PKCE.
  No Firefox, embedded browser, WebView update or browser session is required.
  Standard string-field username/password and MFA challenges are handled;
  provider-specific external authentication needs a separate adapter.
- Encrypted refresh-token storage using Android Keystore; no stored password,
  MFA code, exported credential or shared sign-in with another app. Login windows
  block screenshots. HA logout attempts to revoke this app's own session.
  Normal restarts and in-place APK updates with the retained signing identity
  preserve sign-in on both the AVD and panel. Emulator launches with `mock_ha=true`
  bypass the saved session without deleting it; launch with `mock_ha=false` to
  resume live HA (keep `interaction_test=true` for AVD checks). Uninstall/data
  clearing, changing server or server-side session rejection require sign-in again.
- Android file-picker export/import for the local dashboard configuration;
  previous configuration retained before import. Credentials are not exported.

The private initial blueprint covers 25 Dahoam views and the linked power view,
with 351 display references. This is an inspection-derived starting configuration,
not execution of Lovelace JavaScript or custom-card code. No private rooms,
entity IDs or configured object identities are compiled into the reusable APK.

## Settings mirrored to Home Assistant

`PanelSettings` lists the 16 settings HA may read and change (display, theme, rotary,
LED lighting). The app reports them with `dahoam/settings/sync` after each HA profile
sync, every 30 s, 0.8 s after a local change and right after applying HA's request,
and handles the `settings` event by syncing at once. Requested changes go through the
display, rotary and lighting validators and the same side effects as the settings
screens (sleep controller, LEDs, rotary, theme rebuild); invalid or unknown values are
rejected per key. `panel-settings.json` records applied sections and rejected keys.

## Custom cards without Home Assistant

HA owns custom (room lighting) cards and normally runs their actions. When HA is not
connected for the card's profile, the cached card falls back to the panel's own KNX
module, using only routes that were approved in HA and applied on the panel
(`knx_uid`), and only for members HA last reported as allowed or controllable:

- **On / Off** recall the KNX scene objects mapped to the card's On and Off scenes
  (`c02=1`). KNX scenes act on the bus, so lights without a panel route follow too.
- **Brighter / Darker** adjust only lit, mapped dimmers: relative dimmers (functions
  3/5) step, absolute dimmers (4/5/9) move 10 % within their bounds and never to 0.
- **State** comes from mapped lights' `a01` feedback: any on → on; off only if every
  card light is mapped and reports off; otherwise unknown. With unknown state the
  tile's power button opens the detail view, which offers explicit **Ein** and
  **Aus** instead of a guessed toggle. Colour temperature is hidden offline.
- The tile shows "Lokal (KNX) · …", and the detail view explains that lights without
  a KNX route report no status. Hardware buttons bound to the card use the same rules;
  their held-press route is tied to the local session, so it never crosses into an
  HA session.
- Every command passes the same gates as device tiles (`buttonKnxAllowed`, KNX
  protection, layout edit) and is suppressed in interaction-test mode, which writes
  `room-lighting-local-test.json` instead.

With HA connected nothing changes. Unit coverage: `tests/RoomLightingLocalTest.java`.

## Mappings approved with exceptions

HA can approve a light mapping that leaves out brightness or colour-temperature
roles (status `exact_with_exceptions`, list in `exceptions`). The app stores the list
on the entity (`knx_exceptions`) and blocks the matching S7 keys centrally in `Knx`
(`state` returns nothing, `command`/`relativeStep` refuse), so tiles, cards, buttons
and the rotary all respect it. An `exact` re-approval clears the list. Light objects
advertise support in the inventory as `route_roles: "1"`. Covered by
`tests/CompanionExceptionsTest.java`.

## Settings layout

Shared horizontal rows include the final measured button height and vertical
margin clearance, so centered controls keep their complete rounded edges. Text
buttons use minimum heights and can grow for wrapped labels or larger fonts.

All eight settings tabs are visible in two equal-width rows: rooms, devices,
Home Assistant and display first; buttons/knob, appearance, KNX/backup and SIP
second. Connection status and everyday controls precede advanced setup.
KNX bell assignment/audio live under **KNX & Sicherung**, followed by connection,
backup and the less-used slot, launcher, Android and emulator tools.
The G3 call integration appears only under **SIP & Türsprechanlage**, below the
SIP form. SIP groups accounts, ringing, media, network and call acceptance;
background HA refreshes do not replace unsaved SIP form edits.

## Physical button mapping

Under **Einstellungen → Tasten & Drehrad**, the four numbered button cards come
first. Choose **Allgemeine Belegung**, or search for a device to edit its own
short/long press overrides. Each press opens a guided action → target → function
editor with a summary before Save. Long press runs once after 0.5 seconds;
it does not repeat the action. Inherited actions are labelled **Allgemein**;
**Nicht belegt** disables that press for the selected device.

When the dashboard display is dimmed, the first hardware press wakes it and
runs the assigned short or long action. While the dashboard is in the
background and still owns the panel hardware, its general button assignments
can send direct KNX and HA commands. Navigation and actions that require
confirmation need the dashboard in focus. Handing the hardware back to GVS
ends background button handling.

Device, context and rotary target pickers search names, rooms and entity/object
IDs, with room/source details to distinguish duplicate names. Search supports
case-insensitive words, accents and German umlaut spellings. Typing and cancelling
never select or save an assignment. Existing unavailable assignments remain
identifiable. New direct-control targets offer currently compatible functions.
The lighting and rotary tuning settings follow the button assignments.

HA-owned virtual room-lighting cards are also searchable button targets and
contexts. They offer Toggle, On and Off through the existing authenticated card
action endpoint. Toggle uses reported member-light state: any on selects the Off
scene; all off selects On; unknown aggregate feedback blocks Toggle. Explicit On/Off
select the respective permitted scene. Stable profile/card identities survive
renames; edited/deleted cards, profile/session changes during a press, missing
permissions and overlapping card requests cannot silently redirect or queue an
action. The card's reported aggregate state also supplies button LED feedback.
Numeric rotary control for these cards is not added; the general rotary mapping
continues to apply.

## Audio receiver infrastructure

An opt-in audio receiver is available under **Einstellungen → Home Assistant →
Audioempfänger aktivieren**. Sign in and select a Dahoam panel profile first.
Install companion integration **0.1.13 or later** on HA to expose its `Audio`
media-player entity (the entity ID follows HA naming/registry rules).

The non-exported Android foreground service uses a separate authenticated outbound
HA WebSocket, reusing the app's encrypted sign-in. It runs independently of the
activity and has a persistent return notification with Stop. HTTP(S) audio and
HA-resolved media-source URLs play through Media3 with video disabled, audio focus,
headphone-disconnect handling and a playback wake lock. No HTTP control server,
MQTT broker, Cast service or vendor-app change is required.

Supported initial operations: play an audio URL/media source, resume, pause, stop,
player volume and mute. Volume/mute survive service restarts; the chosen media is
not persisted or replayed. The service reconnects automatically while enabled.
Network audio already playing may continue during a HA disconnect; failed commands
are never retried. Disable or logout stops/releases playback. Changing the server,
profile or interaction-test mode also stops the current media. Normal activity
navigation/pause/destruction does not stop the service. Start the app after a reboot;
no new boot receiver or firmware change is included.

The existing `interaction_test` setting suppresses all incoming audio commands,
including play/volume, and is reported to HA. Automated AVD checks keep it true;
normal AVD operation keeps live HA and mocked KNX. The default AVD has host audio
disabled, so its startup checks do not establish audible output.

Announcement interruption/resume,
queues, seeking, synchronized multiroom playback and Cast/AirPlay are pending.
Physical S7 speaker output, screen-off reception, codec coverage and audible
latency still require explicitly scoped panel validation.

## Local KNX bell

Under **Settings → KNX & Sicherung → KNX-Klingel**, assign a one-bit **Switch,
status** receive object from the imported ETS metadata. The Android bell audio
file picker has been removed. Select/upload the sound and manage the route,
volume and enablement through the companion mapping workspace’s **Doorbell**
section; see [the companion guide](../../homeassistant/DOORBELL.md). Existing
local settings and files stay intact until a new configuration is saved in HA. Only communication/write-enabled DPT 1.001 status objects on S7 function 2
are eligible. The receive route is separate from HA actuator mappings; it needs
no HA switch entity, sync-target inclusion or actuator approval. ETS names are
shown independently of raw module names, including modules reporting blank names.
The metadata is cached through the companion profile and remains usable offline.

Each individual post-startup `a01=1` indication restarts the sound, including
consecutive ones with no zero. Zero is ignored. The driver's observed `init
config=2` marker completes initial feedback loading; initial snapshots never ring.
Identical immediate UART retransmissions are suppressed without requiring a state
edge. Whether every repeated bus telegram produces its own UART indication must
be verified on the physical module. The app cannot recover telegrams hidden by
the KNX module. No bus command or polling write is generated by this feature.

The chosen file is copied to private app storage (up to 16 MB / two minutes).
Playback uses that local file with a separate bell volume. Every new press
restarts playback; there is no accumulating queue or resume of interrupted media.
It works without HA/network while Dahoam owns the KNX hardware. Giving ownership
to GVS releases reception. Test mode records a suppressed bell event without
playing sound. A changed/missing receive fingerprint or module function blocks
the saved route until it is reviewed again. Startup/reconnection does not replay
old presses. Bell preferences and audio are local files, separate from the
existing dashboard JSON export; copying the export alone does not carry them.

## Intentionally pending

The owner chose everyday mower operation with map/gate/schedule administration
in HA, and a native agenda plus separate HA weather forecast. Arbitrary custom
JavaScript/CSS, HA administration screens and unrestricted service editors are
not implemented. Locks and alarms remain information cards. Physical S7 video
performance, live-camera enable/restoration, and extension hardware require their
own validation. The existing native 3D prototype is separate; this app does not
silently load its private plan or import its HA controls.

The rotary module's serial protocol and integration plan are documented in
[the extension investigation](../../docs/s7-rotary-extension.md). Dahoam includes configurable numeric/button bindings and supervised extension
ownership. Input/wake commissioning is recorded in the latest findings. New
production LED output is AVD/model-validated only; physical output evidence remains
the standalone PoC’s result.

Protocol support is not the same as physical validation. Only the earlier PoC's
single-light on/off was independently observed through HA. This app's device
validation suppresses actuator commands. Cover direction and short/long press
semantics, CW physical units, thermostat modes/protection and all other outputs
need explicitly scoped physical checks. Percent sliders show native KNX values;
they do not assume HA's percentage direction. Unknown measurements are not zero.
Thermostat controls require reported protection status before writing.

## Build and install

**Current development rule:** general UI validation runs in the Android virtual
device. The owner separately authorized bounded physical display/proximity tests.
No general physical actuator testing or permanent launcher takeover is implied.

Use the existing isolated toolchain and retained signing identity:

```sh
# Supply NEXTFLOOR_KEYSTORE_PASSWORD through the local environment.
python3 apps/dahoam-native/build.py
adb -s "$GVS_ADB_SERIAL" install -r .local/dahoam/build/dahoam.apk
adb -s "$GVS_ADB_SERIAL" shell am start \
  -n org.example.dahoam/.MainActivity --ez interaction_test true
```

`NEXTFLOOR_WORKDIR`, `NEXTFLOOR_JDK` and optional `NEXTFLOOR_KEY_PASSWORD` work as
in the other native builds. Missing signing identities are never regenerated.
The build runs model/protocol checks and verifies the APK signature. Output stays
under ignored `.local/dahoam/build/`. The app installs separately from GVS,
NextFloor, the KNX probe and HA Companion.

## Emulator UI development

Use the existing [S7 AVD](../../docs/android-emulator.md):

```sh
./bin/s7-emulator start
python3 apps/dahoam-native/emulator.py
```

The default emulator launch mocks only KNX hardware. HA sign-in, room/entity
sync and state reads use the configured real HA instance.
The owner's AVD must use live HA exclusively; do not run historical HA
fixture/demo smoke scripts on it. The launcher no longer offers HA mock mode.
Real HA commands are enabled by default on the owner's AVD. Use
`emulator.py --interaction-test` to suppress commands for automated UI validation. Existing local layout and credentials
are preserved; the connection page identifies imports as live/mock/unverified.

The build must already exist and private fixtures must be prepared under
`.local/dahoam/`. `--seed` provisions/replaces only the emulator's local dashboard
layout; omit it on subsequent installs to keep emulator edits. Both scripts
hard-code `emulator-5580` and verify the emulator property before operating.
They never select a physical ADB transport.

To test location setup from scratch:

```sh
python3 apps/dahoam-native/emulator.py --empty-locations
```

This clears floors, rooms, synchronized HA entity preferences/mappings and room
assignments from both the current emulator layout and private mock seed. KNX objects, display states, and sign-in are retained.
Previous layouts are backed up under `.local/dahoam/location-reset-backups/`.
Ordinary installs preserve your subsequent setup edits. `--seed` and
`--empty-locations` are mutually exclusive.

`mock-knx.json` contains the 34 observed module objects and historical feedback
for 25 of them. Its full source/provenance snapshot, including global/page/object
configuration records, remains under `.local/dahoam/module-dump/`. This is a
configuration/protocol snapshot, not a module firmware or ETS project dump. The
source captures already existed; preparing mocks required no new physical test.
Missing feedback remains unknown.

`mock-ha.json` contains explicitly synthetic display states and control capabilities. They are
not observations from the real house. Explicit HA mock mode shows a persistent simulation
badge and does not open the UART. Simulated KNX and HA controls mutate in-memory mock state and record
`physical_transmission=false` in separate private action reports. HA actions from the emulator use the live connection by default. An explicit
`interaction_test=true` launch suppresses them for UI validation.
**Einstellungen → KNX & Sicherung** offers offline/online simulation and replay reload. Mock mode is
accepted only on Android emulator hardware.

The settings smoke test uses an emulator-only local HTTP stub for provider/form
rendering and cancelled-login status; it never submits credentials or establishes
a real HA session. It also checks room search/filtering, icons, reassignment,
removal and empty-name validation.

The dashboard smoke test checks native rendering, simulated controls, room assignment and
restart persistence, disabled offline controls, HA source labels and floor
creation/deletion. Private step screenshots/results remain under
`.local/dahoam/avd/`. Emulator performance does not establish S7 performance.

`make_mock.py` can regenerate the private KNX fixture from the retained object
file and explicitly ordered captures. It validates frame CRCs and collects only
actual `aXX` feedback as state; it neither invents missing values nor accesses a
device. It refuses input/output outside ignored `.local/`.

## Native card cleanup and domain details

Runtime composition retires imported layout/navigation wrappers and JS/Jinja
summary cards. Native Home/room navigation and typed home aggregates replace them.
Saved source definitions and audit provenance remain available for recovery.
Plain entity presentations coalesce into their native domain card; static text
remains a native note and explicit validated service cards remain native actions.
There is no runtime template interpreter or HA template-render request path.
Custom mower vector-map/zone UI is deferred without changing vacuum map behavior.

Climate details show current temperature/HVAC activity and a large target stepper,
with paired low/high targets for range-capable devices. Modes, presets and climate
fan modes are separate choices. The HA unit system supplies missing temperature
units. Range mode never silently receives a scalar rotary target. Fans expose
advertised power, speed, presets, oscillation and direction controls. Unknown
feedback, service/feature checks and command suppression still apply.

Discovered cameras and imported picture-entity/picture-glance cameras use the same
snapshot/explicit-live detail, preserving auxiliary glance entities. Image overlays
remain specialist cards. Viewing details does not enable a camera or start video.
Sensor details use device-class labels, reported units/precision, update time and
an explicit history action; unavailable values never become zero.

Home → Energie separates instantaneous power from existing HA energy history.
**Leistungssensoren zuordnen** assigns explicit local roles using a searchable
picker of current W/kW/MW sensors. Wh/kWh counters are excluded, duplicates are
rejected, and missing roles remain unassigned. No household topology or missing
consumption is calculated. Saving changes only the local dashboard, not HA's
energy preferences. A selection without power sensors explains what is missing.
Historical HA energy sources and existing configured flow cards are retained.
Grid-import and solar history are queried separately; exports and gas/water are
not added to grid usage. External HA statistic identifiers are supported.

## Search and automatic rotary controls

Settings → Geräte starts with search and results, above the setup tools. Searches
match parts of names, HA entity IDs, KNX IDs, live names and rooms, with words in
any order. Case, accents and German umlaut spellings are normalized. Exact and
prefix matches rank first without excluding substring matches. The result count
separates HA entities from standalone KNX objects. Removed HA records from older
syncs stay out of this list; their saved preferences remain available if they
return. Explicit local KNX routes remain manageable even outside the HA selection.

Device details use the rotary knob automatically without per-entity assignments:
media volume (1 percentage point), light brightness (5 percentage points), climate
setpoint (the entity's temperature step), cover position (5 percentage points),
fan speed (at least 5 percentage points, aligned to its step), and numeric helpers
(the entity's step). Tilt/white temperature are fallbacks when the primary numeric
capability is absent. The detail toolbar identifies the selected control.
Explicit assignments, “Nicht belegt” and general mappings retain precedence;
calibration/multipliers still apply. Unknown feedback, unavailable capabilities,
route permissions, test mode, ownership and wake/navigation cancellation remain
in force. No automatic general target is selected outside device details.

## Configure on the tablet

Open **Einstellungen → Räume & Etagen** to search/filter floors and rooms, edit
names and icons, and move rooms. Drag the visible grip on a floor header or room
row to reorder directly in this overview. A coloured edge marks insertion before
or after the target; dragging near the screen edge scrolls the overview. Tapping
a grip offers a move-forward/back or up/down alternative. The rest of the room
row still opens its normal editor.

Each drop saves immediately. The dashboard, location settings and selectors
follow this order, retained through restart, configuration export/import and HA
sync. New locations append to the existing order. Room ordering keeps floor
assignments; use the room editor to move a room to another floor. No order is
written to HA.

Each floor offers direct room creation. Removal
previews explain which assignments change; devices are retained. Open
**Einstellungen → Home Assistant** for connection status and native sign-in. Connect HA if wanted, then
use **Räume & Geräte synchronisieren** to merge its floor and area registries. HA
entity/device registries supply room placement. Entities can be explicitly mapped
to compatible KNX objects under **Einstellungen → Geräte → Bearbeiten**; names never infer actuator identity. Local name/floor/icon overrides survive later syncs; removed HA areas
are retained locally to avoid dropping KNX bindings.

Open **Einstellungen → Geräte**, search for the object, then choose **Bearbeiten** to assign its room and name.
Physical control is disabled per object until explicitly enabled there. Use the
star to add favorites. Imported anonymous module objects receive a UID fallback
label. Do not assume an unnamed object controls a particular device.

HA sign-in happens inside native dialogs: choose the provider and enter login
and any two-factor challenge on the panel. Passwords/codes stay transient and are
not logged. The HA server URL is configured locally; HTTPS validation is retained.
Supported HA controls call only their selected entity, with validated actions.
Test mode suppresses writes; normal AVD operation enables live HA writes. Long-press a display card to edit/remove it;
**Anzeige hinzufügen** selects another entity; its source can then be configured. HA reconnect currently
has an explicit **Neu verbinden** action; automatic recovery is not claimed.

## Temporary exclusive KNX mode

Two direct UART readers interfere. The app therefore defaults to offline layout
and HA viewing. It cannot open KNX merely by tapping its launcher icon. A private,
bounded lease from the test runner is required.

```sh
python3 apps/dahoam-native/test_session.py \
  --serial "$GVS_ADB_SERIAL" --exclusive --seconds 90
```

The runner defaults to **all actuator commands suppressed**. It uses temporary
root ADB to record GVS's enabled state, start a device-side recovery watchdog,
temporarily disable/stop GVS, and launch Dahoam. The native app still uses an
ordinary UID. On exit it stops Dahoam, restores the exact previous enabled/default
state, reopens GVS and restores the original ADB privilege. The device-side
watchdog performs package recovery if the host disconnects. A private lease also
expires inside the app. Durations are bounded to 5–300 seconds.

Do not use long SIGSTOP isolation: the earlier harness exposed Android's GVS ANR
dialog that way. The current runner uses temporary package handover instead.
No launcher or firmware is replaced. Do not start another serial reader during
the session. The test affects GVS availability for the bounded duration.

`--physical-controls` is reserved for an explicitly authorized physical test and
starts with `interaction_test=false`. Per-object enablement and command bounds
still apply. Never exercise unverified scenes as a generic test; they may affect
several outputs. The in-app Testmodus toggle is session-only, not a persistent
production enablement setting.

If recovery needs manual completion, stop Dahoam, restore the recorded GVS package
state (`pm default-state --user 0 com.gvs.touchpanel` when originally default, or
`pm enable --user 0 com.gvs.touchpanel` when explicitly enabled), reopen GVS and
run `adb unroot` if the harness temporarily enabled root. This changes no APK data.

## Private blueprint and evidence

`prepare_dashboard.py --private-dir .local/dahoam` converts retained tool exports
into local `config.json`, `displays.json` and `card-audit.json`. It only writes
inside ignored `.local/`. It neither fetches credentials nor changes HA. The
initial device configuration was provisioned privately; the source APK remains
generic. Subsequent changes happen on the tablet or through configuration import.

Raw dashboard exports, object snapshots, protocol evidence, configuration exports,
logs, screenshots and APKs contain private data and remain ignored. Never copy
app auth preferences to the host. Runtime screenshots must not be captured during
credential entry. See [dashboard audit](../../docs/dahoam-native.md).

## Removal

Stop the test session and restore GVS first. Then remove only this app:

```sh
adb -s "$GVS_ADB_SERIAL" uninstall org.example.dahoam
```

Uninstall removes its local layout and encrypted sign-in. Revoke its HA session
from your HA profile if it was not already revoked through app logout. GVS and
the other apps are separate packages and retain their own data.

## HA synchronization and routing validation

`prepare_sync_mock.py --private-dir .local/dahoam` builds registry/dashboard replay
from retained private HA captures. It does not import locations into the emulator
until **Räume & Geräte synchronisieren** is tapped. Device/area identities come
from captured registries; states and control capabilities are explicitly synthetic.
The retained Dahoam replay covers 319 states, not every entity in the HA instance;
live sync requests the full registries and readable states.

Live sync requests floor, area, entity and device registries and states as one
batch. A failed registry response does not apply a partial location/entity merge.
Existing local entity preferences survive registry sync. Entities that HA does
not place in an area remain available under Devices. Sync no longer requests
Lovelace dashboard lists or configurations. Existing saved native cards remain.

The entity smoke test verifies idempotence, HA target identity, explicit KNX
preference, no HA fallback when KNX is offline, and persistence across sync/restart.
It uses only emulator mocks. Host checks cover inherited/overridden areas, duplicate
mappings, disabled entities, dashboard conditions/sections, bounded actions and
exact WebSocket target envelopes. Authenticated live HA action delivery remains
unverified; no physical actuator is exercised by these checks. Real action results
are handled separately from state events, with pending/error/timeout feedback and
no automatic retries or optimistic physical-state claims.

## Display blanking and approach settings

### Presence screensaver

Enable **Bildschirmschoner** under **Einstellungen → Display & Aufwecken** or
use the per-panel **Presence screensaver** switch in HA. It defaults to off.
With it enabled, the existing idle timeout applies (30 seconds if set to zero).
Manual blanking still goes directly dark.

The idle display follows the dedicated **Proximity input** (ETS object 3041,
DPT 1.001). Assign the detector's group address in ETS. The app reads the
module's system feedback (`octrl`, `uid=0.1,ofun=0,a08=1` for ON, `a08=0`
for OFF). There is no app-side address or slot selection, bus write or
additional hold time. The module does not identify which linked group sent
the value, so check all links on this input if other sources can change it.
After a disconnect or module reset the display waits for fresh ON feedback.
Only live ON feedback shows the agenda. Automatic blanking keeps Android
awake to receive KNX updates and uses the existing
backlight helper when available, otherwise a black overlay. A confirmed
approach (if enabled) or the first touch returns to the previous panel view.

The clock uses HA calendar local time with calendar data and the panel clock
otherwise. Brightness is 35% by day, 15% from 18:00 and 5% during the enabled
LED night schedule. The screen shows up to three event titles from the panel's
configured calendars, including private titles if provided by HA. Only enable
this in a room where those titles can be shared. The seven-day agenda refreshes
every five minutes while visible. Its in-memory cache is dropped on dismissal
or loss of the active calendar profile.

Both layouts show current outdoor conditions and temperature above tomorrow's
condition and low/high beneath the clock. Both use `weather.dach_knx_forecast`
with the panel account's existing HA permissions. The app uses the current
state from the profile stream when present, otherwise reads only that entity
once a minute while visible. The daily forecast matches tomorrow's date in
HA's time zone. It refreshes every 15 minutes while visible and retries
failures after a minute. A cached forecast is valid for up to an hour within
the same connection, profile and target day. Each row hides independently
when its data is unavailable.

On the AVD, enable **Präsenz simulieren (AVD)** in the same settings to simulate
occupancy for the current process. The approach simulation also works while
the screensaver is enabled. Keep HA live and use interaction test mode for UI
validation. These simulations do not verify physical sensor or backlight behavior.

#### Birthday animations

Open the panel’s **Calendar** tab in Home Assistant. Include the synced
birthday calendar in **Calendars on the panel**. Under **Birthday animations**
choose **Add birthday**, enter the full name after 🎂 and select **Fireworks**
or **Teddy and balloons**. For an all-day event titled `🎂 Lea Müller`, enter
`Lea Müller`. The screensaver shows “Lea hat Geburtstag!” on the start date
in HA local time. Each panel profile has its own list, initially empty.

HA matches whole names across the panel’s readable calendars, ignoring case
and extra whitespace. Identical names share one setting. Only matching events
carry a first name and animation to the panel. No calendar edits or description
tags are needed. Changes apply on the next agenda fetch. Birthdays outside
the three visible rows still count, and simultaneous greetings rotate every
minute. Removing a setting leaves the calendar untouched.

Click **Preview** beside a saved birthday to play a 16-second loop immediately
on that profile’s connected panel. It works outside the birthday and with
automatic screensaving disabled. Touch the screen to return to the dashboard,
or let the preview expire to resume the previous dashboard or idle mode.
The preview uses the live clock, weather and agenda. It does not create an
event, change proximity settings or queue anything for an offline panel.
The panel app must support previews and be in the foreground.

#### Holiday animations

Open **Calendar → Holiday animations** below **Birthday animations** on the
Home Assistant panel page. Choose Christmas, New Year’s Eve, New Year’s Day
and Easter independently. All four default to on. The connected panel stores
your choices and needs app 0.1.90 or later. The main **Presence screensaver**
switch remains on the device page.

With panel app 0.1.92 or later, select **Preview** beside any holiday to play
one 16-second loop on this panel. Touch the screen to stop early. Previews
work even when the screensaver or the individual animation is off. They leave
the live clock, calendar and saved settings unchanged.

When the screensaver is enabled, the displayed local date automatically selects
a 16-second loop. No holiday calendar or network request is needed.

- **December 24–26** brings falling snow and Christmas trees with twinkling lights.
- **December 31 and January 1** show fireworks and the new year in gold.
  “Guten Rutsch ins Jahr” changes to “Frohes neues Jahr” at midnight.
- **Easter Sunday and Easter Monday** show a hopping bunny, painted eggs and
  swaying flowers. The dates follow the Gregorian calendar.

A configured birthday or an active birthday preview takes priority. The clock,
weather and agenda keep their usual positions.

#### Adding a screensaver element

`AmbientView` owns the refresh cycle and supplies one `AmbientFrame` per
refresh. Add a stateless `AmbientLayout.Element` in `AmbientElements` and place
it in the desired composition in `AmbientLayout`. Each element draws at a local
origin on a 1440 × 720 design surface. The layout isolates paint and canvas
state between elements. Keep network reads and timers outside drawing code.
Both compositions remain fixed in the app and use the same display settings.

### Idle timeout and wake

The display tab controls an app-owned idle timer (off by default), with 15/30
seconds and 1/2/5/10 minute presets. Settings survive sync, restart and config
export/import. A stable proximity reading can wake the current view; touch/key
wake consumes the first input. Dialogs and keyboard entry defer automatic
blanking, and live HA updates do not restart the inactivity clock. Rendering
pauses behind the black overlay and refreshes on wake. Brightness is restored
when waking or leaving the activity; sensor registration follows its lifecycle.

Sensitivity means near-confirmation time: 800/350/100 ms. It does not change the
physical detection distance, GVS preferences or sensor calibration. Choose
**Bildschirm-Aus freigeben** to request Android's force-lock device-admin policy;
the same tab can remove this grant. Real sleep requires approach enabled, a
wake-up proximity sensor and no secure lock screen. Without these prerequisites,
the black overlay remains available.

A foreground sensor service owns proximity sensing during Android sleep. It
holds a short partial wake lock while confirming near, then uses Android 8.1's
public wake-lock API to wake the screen. A system recovery alarm wakes a screen
left sleeping by a crashed process; the recovery check runs every five minutes
while a healthy service remains asleep (Android may defer alarms in idle mode).
The ordinary dashboard process uses no root, platform signature or vendor
preference access. The optional root helper below performs only the fixed
backlight write. The emulator-only simulation validates the overlay path.

```sh
PYTHONPYCACHEPREFIX="$PWD/.local/dahoam/python-cache" python3 apps/dahoam-native/display_smoke.py
```

This AVD-only check uses the display tab and synthetic approach, preserving real
HA sign-in and avoiding device controls. It covers inactivity blanking, consumed
wake touch, retained page, persisted settings, approach enablement, and preview.
Physical proximity/wake behavior remains a separate authorized S7 test.

### Bounded S7 display trial

The authorized S7 test established Android `Asleep` and driver-reported
`actual_brightness=0`, sustained until the trial deadline. Automatic deadline
wake and return to GVS were observed. The owner confirmed physical approach wake
with the 100 ms reaction setting. Screen-on still takes roughly two seconds after
the wake request: firmware logs show one keyguard timeout (missing service) and
one window-draw timeout. A continuous-redraw trial did not reduce this and was
removed. Touchscreen wake from full sleep remains unverified.

For an explicitly authorized physical display test, install the current APK as
an upgrade, then run:

```sh
python3 apps/dahoam-native/test_session.py --serial "$GVS_ADB_SERIAL" \
  --exclusive --display-only --seconds 120
```

This temporarily isolates the restarting vendor app using root ADB, arms an
independent device-side screen/GVS restoration watchdog, temporarily grants the
force-lock policy if absent, and starts Dahoam under its ordinary UID. It never
opens KNX. Use **Einstellungen → Display & Aufwecken → Jetzt abdunkeln**, then approach
the panel. Lease expiry wakes the screen. Runner exit removes its temporary admin
grant, restores GVS's previous enabled state and returns ADB to its prior privilege.
It does not modify the launcher, GVS APK, sensor calibration or node permissions.

The retained panel address was reachable through a fresh ADB server on port
5039 after existing servers on 5037/5038 reported `No route to host`. Supply
`--adb-port 5039` if using that working transport. Private observations, APK
recovery copy and configuration-only backup stay under ignored `.local/`.

### Backlight reconciliation on return from GVS

The deployed wake path reconciles the physical backlight with the dashboard's
visible state. Fresh hardware acquisition restores light after GVS has stopped;
a confirmed approach also requests an authenticated wake when the dashboard's
own blank flag is already false. This handles a previous owner leaving the panel
physically dark. Already-on hardware is not rewritten, and failed readback is not
reported as success. The ownership/opt-out checks still apply.

The 2026-11-06 panel update verified external-blank recovery during acquisition
and through the same-UID wake command with actuator commands suppressed. Sign-in,
display preferences, KNX bindings and layout were preserved. A timed end-to-end
physical approach measurement was not part of that validation.

### Fast backlight helper trial

The owner-authorized privileged-helper trial provides fast on/off without Android
sleep. The dashboard retains its rendered frame and brightness while the helper
writes only the fixed S7 `bl_power` node (1 off, 0 on). It does not apply a black
overlay in this mode. Approach/touch restores the light before refreshing live
values, avoiding both Android's two-second wake waits and a brightness ramp.
The owner confirmed the physical screen was dark and the revised wake was immediate.
Observed sensor-near to backlight-on acknowledgement: about 109 ms with the fast
100 ms setting; the helper request itself took 3 ms. This is one trial, not a
long-run latency benchmark. `actual_brightness` continues to report the requested
229 while this driver's `bl_power` is off; it is not an optical measurement.

```sh
python3 apps/dahoam-native/test_session.py --serial "$GVS_ADB_SERIAL" \
  --adb-port 5039 --exclusive --display-only --backlight-helper --seconds 180
```

The runner starts `BacklightHelper` with root ADB through `app_process`, loading
code from the installed, normally signed Dahoam APK. The ordinary dashboard is
not rooted or platform-signed. Unix peer credentials restrict commands to the
installed app UID, and the client requires a UID-0 server. Requests are bounded
and fixed (`status`, `off`, `hold`, `on`); no arbitrary command/path is accepted.
The app refreshes an off lease every two seconds. Missing heartbeats restore the
light after ten seconds; a separate root process restores it if the helper dies.
Both remain capped by the 5–300 second trial and runner/watchdog recovery.

Physical checks observed app forced-stop recovery at about 10.28 seconds and
helper SIGKILL recovery at about 0.685 seconds. Host checks cover foreign UID
rejection, invalid commands, heartbeat/deadline bounds and restoration retry.
The panel's existing SELinux mode was Permissive and was not changed; operation
under Enforcing is not established. No node permissions, calibration, keys, GVS
APK, launcher or firmware were modified. KNX was not opened.

**This remains a bounded trial helper.** It is stopped on test exit and does not
autostart after a reboot. Persistent deployment belongs to the later takeover
work; no firmware/init/launcher change is made implicitly. Screenshots, logs and
recovery evidence are private under `.local/dahoam/backlight-helper/`.


## Bundled camera playback

The API 27 platform player rejected the real HA stream with error -1007. A
bundled Media3 player decoded the stream in the emulator. It is created only
for an open camera viewer, uses bounded buffering, and is released on close/pause.
Snapshot mode remains an explicit separate choice. No physical camera activation
or system component replacement was performed.

`media-lock.json` pins canonical Maven URLs and SHA-256 hashes. `media.py` uses
TLS-verified curl for missing dependencies and keeps all downloaded archives,
extracted jars and resources under ignored `.local/dahoam/media-runtime/`.
The retained compiler, SDK and signing identity are reused. Third-party notices
are included in the APK at `assets/third-party-notices.txt`.


## Light touch controls

HA light cards offer one state-aware power action, a large amber dimming surface
and (where supported) a warm-to-cool white strip within the reported Kelvin bounds.
Colour-capable lights retain the colour wheel. Dimming and white-tone drags preview
locally and submit once on release; cancellation restores the reported value.
Pending commands disable controls, and actual state still comes from HA feedback.
Local KNX lights use the same power action and dimming surface, preserving explicit
source routing and per-object physical enablement. Unknown KNX power feedback
disables the toggle; KNX colour temperature retains its raw scale without an
inferred Kelvin conversion.

After building and installing the APK on the AVD, run:

```sh
PYTHONPYCACHEPREFIX="$PWD/.local/dahoam/python-cache" python3 apps/dahoam-native/light_smoke.py
```

This uses synthetic light states and restores the emulator's previous layout and
fixtures. Screenshots and layout recovery copies stay under ignored `.local/`.


## Quiet status display

The top-right badge shows simulation/test and connection status. Everyday cards
show device state and room, with no transport pills, fallback explanations or
mapping buttons. Entity details show a small muted source icon with an accessible
label and tap/long-press explanation. Source selection, KNX mappings, room/name
edits and favorites are available under **Einstellungen → Geräte** in a searchable,
paged list. Standalone and mapped KNX objects use the same settings entry point,
including their per-object physical-control permission.

Successful simulated actions no longer display a toast; mock action evidence is
still retained privately with `physical_transmission=false`. Unavailable states,
pending feedback, validation failures and command errors remain visible. Source
routing and command suppression are unchanged.


## Rotary knob, first version

Knob configuration lives under **Einstellungen → Tasten & Drehrad** and in each device’s settings. On general screens
choose a device and numeric function; the default is unassigned. In that device’s settings
choose its function, **Automatisch**, **Allgemeine Belegung übernehmen**
or **Nicht belegt**. Automatic uses the first supported numeric control and never
falls back to another device when the focused device is unavailable. Mapped HA
entities retain their identity in details while using the explicitly selected
local KNX transport.

Supported controls follow capabilities: light brightness/white temperature,
cover position/tilt, thermostat setpoint, media-player volume, fan percentage and
number/input-number values. Unsupported or unknown values remain unadjustable.
KNX temperature values keep their documented native scale. All source routing,
object permissions, protections, pending-command checks and interaction-test
suppression remain in effect.

**Einstellungen → Tasten & Drehrad** also offers counts per step (1/2/4/8), step multipliers
(1/2/5), reversed direction and AVD turn buttons. AVD volume up/down buttons
simulate one configured clockwise/counter-clockwise step using the same rotary
frame decoder. The short feedback banner shows the requested value with an
arrow; entity values continue to follow reported state.

Input is coalesced into bounded 180 ms bursts, capped at 20 steps. Navigation,
configuration changes, loss of window focus and pausing cancel pending bursts.
Busy/offline devices are not queued for later execution. The first input wakes a
blanked screen and is consumed. Dialogs and keyboard entry suppress adjustment.
Assignments/calibration live in local configuration and survive restart, sync and
configuration export/import.

The extension adapter opens only fixed `/dev/ttyS5` at 115200 under supervised
exclusive ownership, or the retained explicit bounded input-test lease. It uses
CRC validation, initialization, ACKs, heartbeat, duplicate suppression and session
cleanup. Opt-in lighting now shares that transport, with supervised ownership,
confirmed module type, test-mode suppression and one acknowledged output at a time.
The bounded input-test lease does not authorize lighting. No MCU-reset or firmware
commands are emitted. Default settings do not write LEDs. Concurrent GVS operation
is not supported. See [local KNX and lighting](../../docs/knx-local-types-and-lighting.md)
for output policy and validation limits; the new lighting build is deployed to the physical panel, while visible output
validation remains pending.

```sh
PYTHONPYCACHEPREFIX="$PWD/.local/dahoam/python-cache" python3 apps/dahoam-native/rotary_smoke.py
```

The AVD check uses synthetic fixtures and restores the prior layout/files. Test
captures and requested-action evidence remain under ignored `.local/`.


## Four buttons and shared hardware settings

**Tasten & Drehrad** is directly to the right of **Display & Aufwecken**. Its
context selector chooses **Allgemein** or an entity. The same page holds that
context's rotary mapping and all four buttons, with separate short/long actions.
The subtle settings icon in entity details opens the selected device’s settings,
which include a **Tasten & Drehrad** entry. The global header has no knob icon.

General mappings start unassigned. Each focused button slot inherits its general
mapping unless explicitly overridden; **Nicht belegt** disables that slot for
that entity. Supported navigation actions are home, back, a selected room or
entity details. Direct controls follow the selected HA/KNX source and capabilities:
on/off/toggle, cover open/stop/close, media playback/mute and bounded numeric steps
using the rotary control model. Scenes/button activation retain confirmation.
Changing or deleting a device/room never redirects a saved mapping to another
identity. These mappings are app-local and survive synchronization and config
export/import.

Short actions fire on release. An app-owned 500 ms timer fires long actions once;
MCU long notifications do not produce a second action, and long release never
fires the short binding. Assignments/context are captured on press. Navigation,
pause, window-focus loss or expired module ownership revoke pending actions.
The entire first press/hold/release is consumed when waking the screen. There
are no repeating hold commands or actuator retries. All ordinary per-object
permissions, capability/protection checks and test suppression still apply.

The AVD page includes short/long simulation buttons using its selected context.
F1–F4 guest key presses simulate short button inputs in the currently open screen.
Automated long-press checks use the same timed press/release simulator rather
than ADB's synthetic long-key flag. No physical module is opened on the AVD.

```sh
PYTHONPYCACHEPREFIX="$PWD/.local/dahoam/python-cache" python3 apps/dahoam-native/buttons_smoke.py
```

Dahoam button mappings and dispatch remain AVD-validated only. The shared UART
adapter retains the explicit exclusive-lease requirement; no panel deployment,
vendor takeover or lighting/firmware change is implied.

## Zuhause-first navigation

Zuhause is the primary overview; the separate Dashboard sidebar item is removed.
Room pages combine native device controls with relevant media, robot, camera and
history cards. Home shortcuts lead to native energy/power-flow, agendas, weather
and active-device collections. Imported area/navigation/layout cards are replaced
by native navigation, and duplicate presentations coalesce. Original definitions
are retained. Additional entity displays can be added under Home Assistant settings.

The local-only `audit_home.py` accepts private config/display/source snapshots and
writes the complete disposition list under `.local/`; it never contacts HA or
changes actuator mappings. See `docs/dahoam-native.md` for the migration scope.

AVD migration regression (synthetic fixtures, prior config restored afterward):

```sh
PYTHONPYCACHEPREFIX="$PWD/.local/dahoam/python-cache" python3 apps/dahoam-native/home_smoke.py
```


## Navigation and performance follow-up

The Home topic-button strip is removed. Room/floor overview stays first; calendar,
weather and other retained topic collections are native cards below the room
overview, while energy remains a Home summary card. No global wheel settings icon
is shown in either simulated or normal builds. Entity details offer a small gear
shortcut to the matching device-settings entry; HA entities and standalone KNX
objects include their contextual hardware bindings there.

Native composition is cached until the configuration/display source changes or a
local edit is saved. Ordinary state changes and navigation reuse the plan. Runtime
composition uses an entity-card index and skips source-audit output; the private
audit command still produces the complete report. This avoids rebuilding the
migration audit and repeatedly scanning all source cards on each render.

The emulator always suppresses real HA writes. Explicit HA mocks update simulated
state; an emulator showing a real server continues showing the actual reported
state after a suppressed test command. Missing fixture entities have unavailable
controls; their state/capabilities are not fabricated.

## Touch media controls and Sonos Favorites

The media detail view uses large native previous/play-pause/next icons, clear track/artist
information and artwork when provided by HA. Volume uses one full-width 0–100% slider and a percentage readout. Its first
three quarters cover 0–20%, giving precise touch control in the usual 2–15% range;
the final quarter covers 20–100%. There are no presets, extra volume buttons or
full-range dialog. The percentage reflects reported state, or previews the chosen
value while dragging. Keyboard/accessibility increments use actual 1% steps. Slider drags send once on release; cancelled drags do
not submit. Unknown/busy/unavailable values and capabilities remain respected.
Rotary and numeric button volume increments are now 1% too.

Sonos players identified by the HA registry expose a music icon beside the
previous/play/pause/next controls: **Sonos-Favoriten auswählen**. It loads the exact Sonos Favorites folders for
albums, playlists and radio and shows a flat, scrollable tile grid with favorite
names and artwork, without folders or category prefixes. Missing artwork uses
album, playlist or radio icons. Thumbnails load asynchronously and are cached in
app-private storage (up to 24 MiB / 128 files, seven days) and memory (4 MiB).
Only visible grid tiles request artwork; repeated opens reuse cached images.
The separate external image client never sends HA credentials. Simulation reads
only explicit base64 image fixtures from `mock-ha-reads.json` (`images` by URL). Opening or
cancelling the picker does not start playback; tapping a named favorite starts
that selected item on the current player through HA. There is no random choice.
The picker never browses the music library, arbitrary sources or other favorite
categories. Playback accepts only an approved `favorite_item_id` returned by those
queries and does not change volume. Empty/failed reads do not fall back to other
media. All media command delivery remains HA-only. Source/sound/repeat/shuffle
options remain in entity details.

Protocol references: [HA Sonos favorites](https://www.home-assistant.io/integrations/sonos/),
[Sonos browse folder definitions](https://github.com/home-assistant/core/blob/dev/homeassistant/components/sonos/media_browser.py),
[Sonos category mapping](https://github.com/home-assistant/core/blob/dev/homeassistant/components/sonos/const.py).

```sh
PYTHONPYCACHEPREFIX="$PWD/.local/dahoam/python-cache" python3 apps/dahoam-native/media_smoke.py
```

This AVD regression supplies explicit synthetic Sonos capabilities and Favorites,
then restores previous layout/fixture files. Legacy fixtures may not include the
PLAY_MEDIA bit or Favorites browse responses; the visible picker reports missing
capabilities without sending playback commands. No real playback or panel deployment was used for validation.

## Local device visibility and room order

In **Einstellungen → Geräte**, each device has **Anzeigen** and a favorite star.
These presentation controls are available for HA and standalone KNX devices;
mapped KNX objects use the corresponding HA device entry. Dashboard cards have
no favorite toggle. Hidden devices remain searchable in settings and can be
shown again without changing their HA registry settings or control route.

Room dashboards, Favorites and the device inventory support hold-and-move
dragging on the card surface. Room/floor tiles use the same gesture on Home and
in Settings → Rooms & Floors.
Favorites scroll horizontally in two rows of larger tiles that fill the available
viewport height (about 290 dp per card on the S7), with 64 dp action targets and
larger labels/icons. Width adjusts when the sidebar is opened or closed. Saved order fills
each column top-to-bottom before continuing right: 1 top-left, 2 bottom-left,
3 top of the next column, 4 below it. Swipe left or right to browse; drag near either side to scroll while reordering. Live refreshes
retain the horizontal position. Favorites have their own saved order, independent
of room and inventory order; HA and KNX favorites can be interleaved. Favorites
show all saved favorites without a category filter; categories remain in Geräte. Hold the card, then drag it
before or after another card to reorder across device categories. Keep holding
still for about two seconds to enter edit mode. Screen readers
expose move-before/move-after actions. Changes appear immediately and save in the
background to local `config.json` under `panel_layout`.
Device identities use HA entity IDs, or local KNX UIDs when no HA mapping exists;
specialist cards without an entity use a stable configuration fingerprint.
Visibility is shared across room cards, device/favorite inventories and dynamic
entity lists. Per-room order retains temporarily unavailable/hidden identities,
with newly encountered devices appended after a saved order. HA reconnect/sync
never writes these preferences. Same-identity APK upgrades and process restarts
retain them; configuration export/import includes them. Clearing app data or
uninstalling removes local preferences.

KNX cards open details when their title/background is tapped, matching HA cards;
control buttons/sliders keep their direct actions. Favorite stars are available in entity details and Settings → Geräte.

## Compact dashboard cards

Room and device/topic grids use consistent 160 dp entity tiles, with
four columns on the S7 and three when less width is available. Titles wrap to two
lines; a short state/value line and 48 dp primary-action targets fit three rows
on the S7 room view. Card background/title taps open details; there is no separate
details button. Favorites use a spacious variant of the same card and controls;
the two rows resize to the viewport instead of leaving the lower screen blank.
Long-press dragging remains available in room and Favorites grids.

- Lights, switches and fans: on/off only.
- Covers: open, stop, close; position and tilt stay in details.
- Media: play/pause and stop when supported; volume, seeking/transport options,
  artwork and Sonos favorite selection stay in details. A percentage can appear
  alongside the track in the compact state line.
- Vacuums/mowers: start/pause and dock, subject to existing capabilities.
- Scenes: the on-screen play button activates the scene directly, including in details.
- Buttons/input buttons: execute with confirmation.
- Climate, sensors, selectors and numeric settings: current value; adjust in details.
- Specialist cards: compact overview tile; full charts/maps/agendas open in details.

Compact HA and KNX actions reuse the existing source/capability/permission guards.
Unknown state never becomes assumed feedback. Configuration writes stream JSON to
the atomic app-private file, avoiding a full indented registry copy in memory;
reads recover the atomic backup after an interrupted save.

## Arrangement edit mode

- Hold briefly, then move: drag/drop. A stationary long press arms the drag;
  movement beyond touch slop starts it and cancels the edit-mode timer.
- Hold still for about two seconds: enter edit mode. The threshold adapts when
  Android's accessibility long-press delay is increased.
- In edit mode, all items in the selected view remain present, including locally
  hidden ones. Hidden entities are faded to 35% opacity; rooms/floors to 40%.
- Tap the tile to hide/show it, including the former device-action area. There
  are no visibility buttons on the edit tiles. Drag handles reappear for direct
  dragging, and screen readers announce checked visibility and move actions.
- Device action controls are hidden and command dispatch is blocked during edit
  mode. Normal card taps open rooms/details again after **Fertig** or Back.

Entity visibility applies across room/Favorites/device inventories. Rooms/floors
are locally hidden from the Home overview; hiding a floor hides its rooms there.
Editing reveals them again. Settings keeps the location inventory available.
All-hidden views provide an edit entry point so items can be restored. Local
`panel_layout.hidden` uses stable typed entity/KNX/room/floor identities. Device
inventory ordering uses its own `@devices` scope, independent of room/Favorites
order, with pagination over large registries. Room moves retain floor assignment.
Edit mode itself is temporary and exits on navigation/restart; visibility/order
remain stored locally through APK updates and HA reconnect/sync.

**Fertig** uses a reserved slot in the persistent top header rather than adding
content above the grid. Instruction rows and card control slots have fixed sizes;
room drag handles overlay their tiles. Location settings retain fixed header,
row and footer geometry while controls change. Entering edit mode therefore does
not shift existing cards merely to make space for controls. Revealing previously
hidden items can still add items to the grid, as required by the editor.

The global connection/status badge is visible only on **Einstellungen** pages;
its header space remains reserved elsewhere to keep header controls stable.
The GVS return action uses the same full-width 64 dp navigation row as other
sidebar items. These UI changes do not register Dahoam as Home/default or change
vendor startup, hardware leases or panel configuration.


## Physical default installation

Dahoam is installed as the owner-authorized S7 Home app, with an additive root
hardware supervisor/boot recovery service. The app itself keeps its ordinary UID
and retained signing identity. Normal mode uses live KNX and HA with no mocks;
AVD development still mocks only KNX. See [commissioning and rollback](../../docs/dahoam-native.md#supervised-hardware-ownership)
for tested recovery, scope and limitations. The independent rollback is
`bin/s7-gvs-default --serial "$GVS_ADB_SERIAL" --apply`; it retains app data/login.

Selecting a local KNX object in the device editor also selects **KNX lokal** as
the control source. Saving retains the HA entity identity, dashboard placement
and favorites while using the selected local module object for controls. Physical
control permission remains separate. Choosing Home Assistant as source explicitly
removes the local mapping when saved.

Reordering and visibility edits update the visible layout immediately. A storage
worker merges only the changed presentation section into the latest saved
configuration and writes it atomically. Favorites, device lists, rooms and floors
share this path; closing edit mode performs no configuration copy or disk write.
Sorting keeps the cached card composition because identities and assignments do
not change. Save failures are reported on screen.

Presentation changes publish a small replacement configuration root so an
in-progress writer retains its previous snapshot. Full registry validation uses
reused identifier patterns, including the large saved device-order lists.

Live state updates continue during arrangement editing, while automatic view
rebuilds wait until **Fertig** or Back. Explicit moves still redraw immediately.
This keeps drag targets stable; leaving edit mode renders the latest state.

Entity details include a compact favorite star beside a larger settings icon,
with 56 dp touch targets. Favorite changes update in place and persist on the
storage worker without copying or rewriting the complete UI model on the main
thread. They preserve the device's control route.

Settings device search builds a reusable index on a dedicated worker and debounces
queries. Only result rows are replaced; the keyboard, cursor and input retain
focus through live state changes. Focused search scrolls above the keyboard.
Buttons include font padding and vertical clearance to avoid clipped labels.
The sidebar greeting and arrangement instruction text have been removed.

Entity names edited on the panel take precedence over copied KNX binding labels
in Favorites, room/device lists and mapped details. Specialist entity headings,
chart legends/rows and camera viewer titles also resolve saved panel overrides.
This changes presentation only; HA entity IDs and commissioned KNX routes remain
unchanged. Explicit labels for individual dashboard rows remain configured labels.


Routine HA command acceptance, connection/login success, registry-sync progress/
success, KNX discovery completion and SIP/Access save confirmations no longer
create popups. Reported values and inline pending indicators remain unchanged;
rejections, timeouts, sync conflicts and save/validation failures remain visible.
Dashboard and settings dialogs share one transient-message coordinator, replacing
previous popups and suppressing identical repeats during their display period.
Hardware/rotary hints yield to an active popup, and popups hide existing hints.
Activity pause clears transient feedback.

## HA connection regression checks

After building, run `python3 apps/dahoam-native/test_ha_connection.py` from the
repository root. This exercises the production client with real loopback HTTP
and WebSockets, synthetic in-memory sign-in and a deterministic Android handler
clock. It covers dropped/closed sockets, refresh failures and backoff, fresh
subscriptions/state, authentication timeout/rejection, stale callbacks, queued
command invalidation, audio heartbeat loss, manual retry, logout and shutdown.
It also covers rejected profiles on authenticated sockets, missing snapshots,
malformed snapshots, profile retry backoff across authentication success, obsolete
profile responses and explicit cancellation. Profile failures invalidate the
session and reconnect automatically at 3, 6, 12, 24 and then 30-second intervals;
a valid profile snapshot resets that backoff. Loading a profile shows a connecting
status, and failures show the reason plus the automatic retry delay. Authentication
alone no longer counts as successful profile recovery. Pending commands are
cleared and never replayed. Runtime diagnostics include `ha_profile_ready` and
`ha_status` alongside transport readiness.

It uses no ADB or owner HA connection and sends no actuator requests.

A successfully decrypted refresh session is reused in process during reconnects,
so recovery does not require repeated hardware Keystore decryptions. Persistent
sign-in remains encrypted. Login/account changes, rejected refresh authentication,
logout and shutdown invalidate that in-memory session. The host connection suite
also runs with a token store that rejects every read after its first successful
read, reproducing the recovery dependency observed on the physical S7.

## HA-owned room lighting cards

Companion 0.1.21 adds **Configure → Custom cards** in Home Assistant. Its room
lighting card combines On/Off scenes, live room-light feedback and relative
brightness controls, with optional Kelvin adjustment in details. Configuration,
room placement and Favorites membership come from HA; local data is a read-only
cache replaced on profile sync. Stable profile/card identities retain local
ordering across edits. Offline/stale profiles cannot dispatch cached actions.
Scene/brightness actions use the HA card endpoint and its current permission,
revision and capability checks; interaction-test mode requests server dry runs.
A mocked KNX module never publishes inventory into a live HA profile. The AVD
still uses live HA and retains sign-in. See [HA card configuration and validation](../../homeassistant/README.md#ha-owned-custom-cards-0121).

The owner-requested physical S7 deployment was completed on 2026-11-08. The
installed APK hash matches the tested retained-key candidate; live HA/KNX and
hardware recovered, sign-in/settings were preserved and normal mode was restored.
Card rendering was checked with commands suppressed; physical scene/dimming
response was not actuated. Recovery is retained under ignored
`.local/companion/room-lighting-20261108/panel/`.

Companion 0.1.22 and the 2026-11-08 panel update add press-and-hold **Dunkler /
Heller** in the room-lighting card and details. Each successful bounded pulse
can schedule the next; releasing or cancelling the gesture stops repetition.
Only one card request runs at a time, and state-driven rebuilds wait until the
gesture ends. Card errors now describe the rejected action instead of showing a
generic loading failure. Temperature controls use reported values where known
and do not dispatch cancelled or unchanged drags. The updated APK is deployed
to the physical panel with sign-in, settings and original normal mode preserved.

The 2026-11-08 lighting visual update uses a warm amber dashboard tile with live
light counts and, in Favorites, individual state indicators. Details group scene
power, hold-to-dim and warm/cool temperature controls beside a compact list of
member lights and their reported brightness/state. The full control surface and
seven member rows fit the S7 landscape view. Both themes and held-button dry runs
were checked in the AVD; compact/details rendering was inspected on the physical
panel with commands suppressed. The retained-key update is deployed with original
normal mode, sign-in, settings and layout preserved. HA configuration and command
semantics are unchanged. Private evidence is under ignored
`.local/dahoam/room-lighting-design-20261108/`.

The subsequent neutral lighting revision supersedes the amber visual treatment:
room-lighting cards now match ordinary cards, without gradients, per-light markers,
light counts or a member list. Details focus on explicit On/Off, held brightness
controls and the standard cyan Kelvin slider. The dashboard provides explicit
On/Off and dimming controls; opening details exposes temperature. Deployed to the
physical S7 with settings/sign-in preserved and commands suppressed during
visual checks. Private evidence: `.local/dahoam/room-lighting-neutral-20261108/`.

The single-power-control revision replaces the separate room-lighting On/Off
buttons with one compact power action and one details switch. It selects the
configured Off scene when any member is on and On when all are off; unknown
aggregate feedback disables switching. Brightness and temperature stay unchanged.

## Installation through Home Assistant

Companion 0.1.23 adds **Configure → Panel installation** with direct network ADB,
bundled APK/boot-service deployment, transaction recovery, update, activation and
Restore GVS. Broker protocol 2 adds a compatibility handshake and a root-owned
maintenance gate. APK updates preserve the retained identity and app storage.
See [installation and validation limits](../../docs/panel-installation.md). The
owner’s S7 received the HA-managed upgrade on 2026-11-10; retained sign-in/settings,
physical hardware readiness and normal reboot startup were verified. Fresh
installation on other firmware and power-loss recovery remain unverified. Release
signing/certificate pinning remains deferred.

## Source layout and formatting

`MainActivity` was split into one file per feature area. Each layer extends the
previous one, so screens keep sharing the activity's state without behaviour changes:

| File | Contents |
| :--- | :--- |
| `DashboardState` | All activity fields (original declaration order) and the cross-screen contract (abstract methods implemented by higher layers) |
| `HomeScreens` | Home, rooms, floors, device lists, KNX inventory |
| `DeviceCardScreens` | Device cards, detail view, Home Assistant controls |
| `EntitySettingsScreens` | Entity settings, device search, entity editor |
| `HardwareScreens` | Hardware buttons, LED lighting, rotary knob |
| `SettingsScreens` | Settings pages, forms, room/floor editing, GVS default app |
| `MainActivity` | Lifecycle, navigation shell, `render()`, activity results |

Methods used by only one layer stay `private`. A method becomes package-visible only
when another layer calls it.

Java sources use one statement per line with 4-space block indentation. After editing,
run (both tools only change whitespace between tokens):

```sh
python3 apps/dahoam-native/tools/format_java.py apps/dahoam-native/src/org/example/dahoam/*.java apps/dahoam-native/tests/*.java
python3 apps/dahoam-native/tools/wrap_java.py apps/dahoam-native/src/org/example/dahoam/*.java apps/dahoam-native/tests/*.java
```

Exceptions that are intentionally not surfaced go through `Logs.ignored(where, error)`,
which logs only the exception type (never its message), at most once a minute per call site.
