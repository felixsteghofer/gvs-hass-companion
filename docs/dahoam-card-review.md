# Native dashboard review — 2026-11-05

This review covers the native Android implementation, not Lovelace execution.
Vacuum cards are excluded from the redesign scope and remain unchanged. Findings
below distinguish source inspection from runtime checks. Private per-card evidence,
configuration snapshots, logs and screenshots are under ignored
`.local/dahoam/card-review-20261105/`. No physical panel deployment is included.

## Touchpanel scope review — 2026-11-07

Removed the entire **Mehr für Zuhause** shortcut group from Home: Termine,
Wetter, Jetzt aktiv, Verläufe, Aktionen and Informationen. The floor/room tiles,
four existing category summaries and Geräte ohne Raum remain. Beleuchtung still
opens the active list when configured. This changes presentation only: saved
cards and their topic/detail renderers remain, along with existing navigation
routes. Calendar/weather/history/actions/information topics no longer have that
Home entry point; this deliberately reduces their discoverability.

The recommendations below supersede the earlier recommendation to keep energy
selectors visible merely because they occur in the saved configuration. They are
source-based product judgments, not usage telemetry. The November 5 inventory
below is historical; no fresh physical-panel configuration was read for this change.

| Content | Recommendation for the touchpanel now | Reason / later work |
| --- | --- | --- |
| Rooms, Favorites, lights, covers, climate, switches, scenes | Keep prominent | Immediate, bounded household actions with reported state. |
| Media, camera/babyphone, vacuum and basic mower controls | Keep where used | Useful short interactions; deeper media setup and robot administration belong in HA. Vacuum redesign remains deferred. |
| Important sensor/binary-sensor values | Keep selectively in rooms/Favorites | Temperature, open windows and relevant alerts are glanceable; a large generic sensor wall is not. |
| Current power / solar / grid / battery | Keep one compact overview if its roles are configured | Current values can answer a quick question. The existing Energie shortcut appears whenever any HA entity exists, even with no power roles; a future refinement should gate it on useful content. |
| Historical energy-use/solar graphs, energy date selector and comparison-year selector | Defer from the everyday panel UI | The retained snapshot has two usage graphs, two solar graphs and two selector cards. Date/period/year navigation adds taps and scrolling; source implements shared date state and generic charts, rather than a focused panel summary. Keep HA as the analytics surface for now. |
| Imported power-flow card | Consolidate with the current-power overview | It can be useful at a glance, but overlaps the separate role-based overview and includes auxiliary entity rows. Pick one clear current-state presentation before further polish. |
| General history/statistics | Keep opt-in sensor history; defer standalone analytics | Sensor details already load a 24-hour trend on request. Separate multi-series/statistics pages need a dedicated readable full-screen treatment before they deserve a main entry point. |
| Active list | Keep through Beleuchtung | It answers what is on; a second Home shortcut repeats that entry. The limited filter adapter still needs the previously identified rewrite. |
| Calendar and weather | Optional later | No retained specialist cards in the historical snapshot. A small next-event or weather summary could be useful once explicitly wanted; neither needs a generic collection tile now. |
| Generic information, static notes and action collections | Prefer named room/Favorites content | Keep concrete useful actions; avoid catch-all Home destinations. No further card relocation/removal is implemented in this pass. |
| Locks and alarms | Defer actionable cards | Current implementation is information-only. State readouts must not imply usable arming/unlocking controls. |

Proposed next scope: simplify Energie to a single current-state overview and hide
its historical/comparison cards from the active presentation, preserving their
saved definitions. That proposal is not implemented by the shortcut removal.

## Implemented follow-up

The follow-up native implementation retires runtime wrappers/navigation and dynamic
JS/Jinja summaries, retaining saved specs/audit provenance. Static notes, explicit
bounded service actions and canonical entity cards survive. The HA template-render
transport and heuristic script-summary renderer are removed. Custom mower map/zone
UI is deferred; ordinary mower controls and vacuum maps remain.

Climate details now separate reported temperature/activity, bounded single or paired
setpoints, HVAC mode, presets and supported fan modes. Fans expose advertised power,
percentage, preset, oscillation and direction capabilities. Camera snapshots use one
entity detail for discovered and picture-entity/glance cameras, retaining auxiliary
links and explicit HLS live entry. Sensors gain device-class labels, units/precision,
update times and opt-in history.

The local energy editor assigns distinct current W/kW/MW sensors to explicit roles;
it never accepts Wh/kWh counters as power or computes missing house consumption.
Existing imported flow definitions and HA-owned energy configuration remain.
Historical grid-import and solar queries are separated; exports and gas/water are
not added to grid usage, and external statistic IDs are supported.

Command schemas follow HA's [climate targets](https://www.home-assistant.io/actions/climate.set_temperature/),
[climate features](https://github.com/home-assistant/core/blob/dev/homeassistant/components/climate/const.py),
[fan features](https://github.com/home-assistant/core/blob/dev/homeassistant/components/fan/const.py),
and [camera features](https://github.com/home-assistant/core/blob/dev/homeassistant/components/camera/const.py).
The implementation continues to validate each selected entity, current source,
services, features, values and test mode at dispatch. Camera snapshots do not
automatically enable a camera or start video. Range thermostats have no inferred
scalar rotary action. Remaining work includes live fan/range coverage, WebRTC,
optional climate humidity/swing controls and the older persistence/render paths
listed in the performance audit.

## Recommended direction

Keep one compact entity tile and one capability-driven detail renderer per domain.
Room, Favorites and inventory views should use the same tile. Imported media
presentation templates now coalesce with generated player tiles and open the same
`MediaControls` detail view. Explicit imported service-action cards, attributes,
and history charts remain separate. Sonos favorites are an optional adapter inside
that player, not a second player card.

Standardize feedback before undertaking visual redesign: availability, confirmed
state and pending command feedback must remain visible, with the same control sizes
and labels. Room/inventory compact cards have 48 dp action rows; Favorites now has 64 dp
action rows and fills two viewport-height rows. Many detail controls use 56 dp or
larger targets. Compact tiles also lack a shared pending
indicator, and their action placement varies by capability. These are shared UX
work items; a per-device layout fork would compound them.

## Current saved configuration

An offline audit of the AVD's saved configuration and retained source inventory
found 1,872 source records: 122 retained, 199 replaced by native composition,
35 duplicates, 1,479 hidden/disabled/removed, and 37 without a separate exposed
native card. These counts include containers and historical generated entity
records; they are not counts of active physical devices or evidence of use frequency.
The 37 unmatched source records comprise sensor/binary-sensor records and one
input-boolean reference, not 37 unused renderer implementations.

The retained plan contains 109 standard entity cards and 13 specialist cards:
four picture cards, one vacuum card, one active-entity list, one energy date
selector, two energy-use graphs, two solar graphs, one year selector and one
power-flow card. Four media players are enabled in the entity model. Calendar,
weather, mower, standalone history/statistics cards, and general markdown/template
specialist cards do not occur as retained specialist cards in this snapshot.
Runtime inventory/favorites and generated entity details can still expose domains
without an imported specialist card.

## Card-by-card assessment

| Family | Assessment and next change |
| --- | --- |
| Lights | Keep. Shared native controls and advertised color modes are a good basis. Consolidate compact pending/unavailable feedback and detail spacing; verify RGB, HS/XY and color-temperature-only integrations separately. |
| Switches / input booleans | Keep. Simple, generic actions; use the same toggle state/pending treatment as lights. |
| Covers | Keep, then polish. Capability guards and separate position/tilt work generically. The HA visual detail and local KNX detail still have different layouts and units; do not infer KNX direction from HA percentages. |
| Climate | Native current/activity display, large single/range steppers and separate mode/preset/fan-mode choices. HA unit-system fallback replaces Celsius assumptions. Optional humidity/swing UX remains pending. |
| Media | Shared tile/detail path now enforced for imported media presentation templates. Offline/off/paused state is no longer replaced by stale track metadata. Stop and supported mute are available in details. Source, sound, repeat and shuffle need a compact secondary settings sheet; generic media-library browsing is absent. Sonos favorite browsing remains Sonos-only. |
| Fans | Native power, speed, preset, oscillation and direction sections follow advertised capabilities. Live fan UI/actuator coverage remains pending; command guards have model coverage. |
| Selects / numbers | Keep, polish. Native values/options and range guards are useful across HA instances. Long option lists need a searchable picker instead of expanded buttons. |
| Scenes / buttons | Keep. Explicit action semantics and no invented persistent on/off state. Retain separate physical-button confirmation policies. |
| Sensors / binary sensors | Native device-class labels, numeric precision/units, update times and opt-in history. Unknown/unavailable values remain explicit. Broader device-class icon/severity treatment can follow. |
| Cameras / picture cards | Canonical snapshot/live entry for discovered and picture-entity/glance cameras, preserving auxiliary entities. Overlay cards remain optional specialist views; native HLS is retained, WebRTC is pending. |
| Energy graphs / flow | Local searchable power-role mapping with unit checks and explicit unassigned roles. Grid-import and solar history are separated; no automatic household balance. Existing imported flow definitions and HA energy preferences remain. |
| History / statistics | Keep as reusable infrastructure. Data fetching and chart transformation already run off the UI thread. Statistic aggregation and large chart/layout application still need bounded UI work. Avoid treating cumulative recorder sums as interval consumption. |
| Active entity list | Keep, **rewrite query/results presentation**. Supports only a limited filter vocabulary and renders a short text-button list. Full registry scans/sorting still occur on the UI thread; results should be indexed and paginated. Unsupported filter keys must remain explicit. |
| Calendar | Defer specialist polish. Agenda supports bounded multi-calendar reads, but no creation/editing, combined source labels or robust all-day/time-zone UX. Useful for other HA installations; lack of current use alone is not a reason to delete the generic adapter. |
| Weather | Defer specialist polish. Daily forecast only, without capability-based hourly/twice-daily selection. A standard weather entity remains useful for other instances; do not pretend every provider offers daily forecasts. |
| Mower | Custom map/zone UI is deferred. Basic start/pause/dock controls remain; no custom map request is made by the normal renderer. |
| Markdown / JS-style template summaries | Dynamic summaries and runtime template rendering are retired. Static notes, canonical entities and explicit bounded service actions survive; raw imported definitions remain stored for recovery. |
| Locks / alarms | Information-only today. Proper state, arming/disarming, PIN handling and confirmation UX would require dedicated work. Do not present generic readouts as functional security controls. |
| Vacuum | Excluded from this review's redesign and code changes. |

## What to remove or defer

1. Retire imported layout-only wrappers, headings, area cards, greeting/badge and
   navigation cards from the active native presentation. Native composition already
   replaces them. Keep provenance in offline migration/audit tooling.
2. Remove reliance on JS-pattern summaries and generic template-card controls after
   migrating any retained content to typed summaries. They are unused as retained
   specialist cards in this snapshot and are the weakest portability layer.
3. Defer custom mower maps/zones and calendar/weather specialist enhancements from
   the first polished release. Keep basic domain recognition; do not delete useful
   generic chart or weather infrastructure solely because this house does not use it.
4. Keep energy date/year selectors: they are still retained in this configuration.
   Keep camera/image features, active lists and Sonos support for the same reason.

No saved cards, registry entities, local mappings or hidden records were deleted
by this review. “Unused” above is snapshot evidence, not telemetry or approval to
remove the owner's data.

## Performance audit

| Path | Thread/work today | Action |
| --- | --- | --- |
| HA HTTP/WebSocket/auth, image decode, recorder chart transforms | Background executors / OkHttp callbacks | Retain. Networking is not the main-thread issue identified here. |
| Registry merge, home plan/stats, search index/filter, arrangement/favorite saves | Workers | Retain stale-result guards. Full JSON trees are still mutable in some older edit paths, so worker snapshots are not universally immutable. |
| Display, rotary and button preferences | **Fixed:** detached small section; existing ordered worker merges into latest persisted config | Avoids whole-registry clone/validation and AtomicFile sync on a settings tap. Queued superseded preference edits are ignored. |
| Diagnostic preview writes | **Fixed:** separate diagnostics worker | Payloads are small fresh objects; disk sync no longer delays input dispatch. |
| Configuration import/export | **Fixed:** content-provider I/O, JSON parse/validation/serialization and backup writes on model worker | Non-cancellable progress prevents simultaneous local editing; registry publication defers until completion. Both old config and display data are backed up; a write failure attempts restoration. Two separate files are not a crash-atomic transaction. |
| Cold startup | UI thread reads/parses/validates config, displays and KNX cache; emulator KNX fixture load is also synchronous | High priority: staged loading shell plus one immutable initial model, then start controllers. |
| Entity mapping editor, companion apply, room/floor add/edit/remove, KNX binding edits | UI-thread full Config clone/validation and/or `Store.save`; display-card saves also synchronous | High priority: move complete edit transactions to the ordered model worker with revision checks. Merely queuing `store.save(config)` would race mutable UI data. |
| Render | Clears/rebuilds visible view tree; inventory scans/sorts, card-key hashing and some template/list scans on UI | High priority: per-view models and stable/recycled rows; update status/control leaves in place. Actual Android View creation stays on the UI thread, bounded per frame. |
| Search result application | Filtering is on worker; row construction stays on UI | Existing physical evidence records 159–240 ms result application. Paginate/recycle or split application by frame. This review does not claim a new physical benchmark. |
| Backlight readiness/off/on/hold | Synchronous local-socket calls from display lifecycle/handler paths; broker timeout 500 ms plus fallback 300 ms, connect also synchronous | High priority but separate hardware regression: use ordered I/O worker and cached readiness, retaining first-touch consumption, expiry, wake/handover and watchdog guarantees. |
| KNX command / lifecycle locks | Commands can synchronously write UART; readers and UI share synchronized KNX access | Audit contention and move transport writes/close to ordered transport work, preserving command-time permission and ownership checks. KNX receive-side cache persistence is already off main but holds its monitor. |
| Card callbacks | Calendar collection/sort, statistic reduction and result-view creation run on UI | Bound payloads/rows further and transform larger response models before UI delivery. Mower geometry and recorder point decoding already use transforms off main. |
| Notifications / shared preferences / framework calls | Binder and framework calls on UI | Keep calls infrequent; profile before moving lifecycle-sensitive calls. SharedPreferences `apply()` is asynchronous but initial loading can still wait. |

These are source-identified risks, not measured attribution of every frame stall.
A generic worker around mutable config would trade jank for lost edits; the larger
remaining changes should use detached transactions and explicit publish/revision
checks, as registry import already does.

## Notification fixes

The top-edge gesture now requests the notification panel rather than Quick
Settings. Android's status-bar expansion is a hidden platform API; this app targets
Android 8.1 and already declares `EXPAND_STATUS_BAR`. Failure is visible instead
of silently opening a different screen. Reference: [AOSP StatusBarManager](https://android.googlesource.com/platform/frameworks/base/+/5b44f9b4c2e8eb75b9566e0a16ecdbad1d840ab2/core/java/android/app/StatusBarManager.java).

The return notification is now posted on resume too, is independent of hardware
opt-out, and survives background activity destruction. Intent routing retains
single-task behavior. Explicit activity finishing removes it. KNX & Sicherung
also exposes notification status, notification permission settings, the shade and
Android Settings. Blocked app/channel notifications are reported rather than
silently assumed to work.

An app gesture cannot control Settings' own window or fix a vendor System UI.
The notification makes the return path available there; external shade behavior
requires runtime checks on the target OS.

## Validation

The retained-key APK builds, model checks (including new media/coalescing and
preference-patch isolation cases), signature verification and whitespace checks
passed. The AVD uses live HA and mocks only KNX; automated checks suppress commands.
Navigation checks passed for shade/notification return from Dahoam, from Android
Settings, and after background process termination. All four enabled players
opened through shared details without media commands. A display preference was
changed, persisted, restored and checked after restart; entity routes and KNX
permissions remained unchanged. Export and reimport of the same configuration
through Android DocumentsUI passed, with both recovery backups and routes checked.
The temporary Downloads export was removed after validation.

The first runtime attempt encountered an Android System UI ANR, not a captured
Dahoam exception; screenshots and timed-out commands are retained privately. A
normal AVD restart preserving data/sign-in restored responsiveness. This is bounded
AVD validation, not exhaustive UX coverage, a panel benchmark, or proof that the
vendor System UI behaves identically. File-provider failures, process death during
two-file import, and every other HA integration have not been runtime-tested.

Final AVD state: installed APK hash matches the signed build; live HA/sign-in
retained, KNX alone mocked, interaction_test=false. Original display preferences,
local bindings, routing and favorite/override fields were verified preserved.
