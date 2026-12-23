# Changelog

Each release has one version for the Home Assistant integration and the panel
app it bundles. The panel app keeps the version of the release that last changed
it, noted under each heading. See [releasing](docs/releasing.md).
Release notes up to 0.1.44 are in [the integration README](homeassistant/README.md).

## Unreleased

## 0.1.92 — 2026-12-23

_Panel app 0.1.92._

- Preview any holiday animation from the Calendar tab. One 16-second loop plays
  on the selected panel, even if the animation is disabled. Touch to dismiss.

## 0.1.91 — 2026-12-23

_Panel app 0.1.90 (unchanged)._

- Move the four holiday animation controls from device Configuration to the
  Calendar tab below Birthday animations. Panel preferences are preserved.
  The four holiday switch entities are removed. Presence screensaver stays
  on the device page.

## 0.1.90 — 2026-12-23

_Panel app 0.1.90._

- The screensaver automatically shows Christmas, New Year and Easter animations
  on the corresponding dates. Four Home Assistant switches per panel control
  Christmas, New Year’s Eve, New Year’s Day and Easter independently. All four
  default to on. Birthday greetings and previews take priority.

## 0.1.89 — 2026-12-23

_Panel app 0.1.88 (unchanged)._

- Keep the SIP tab connected when the panel also syncs a shopping list.

## 0.1.88 — 2026-12-23

_Panel app 0.1.88._

- A separate SIP tab in Home Assistant edits both server accounts and network
  settings on a connected panel. Saved passwords stay encrypted on the panel.

## 0.1.87 — 2026-12-23

_Panel app 0.1.87._

- The panel header now shows slow syncs, sync errors with a retry action and
  available panel app updates. Quick background syncs stay silent.

## 0.1.86 — 2026-12-20

_Panel app 0.1.85 (unchanged)._

- Recheck panel mappings when KNX finishes loading so a startup warning clears automatically.

## 0.1.85 — 2026-12-14

_Panel app 0.1.85._

- Preview a saved birthday animation on the selected panel from Home
  Assistant’s Calendar tab. One loop plays for 16 seconds or until dismissed.

## 0.1.84 — 2026-12-14

_Panel app 0.1.83 (unchanged)._

- Keep the system partition read-only during app updates and rollback when
  the two boot files already match. Retry busy read-only remounts after boot
  file changes and log the failing phase and remount error for diagnosis.

## 0.1.83 — 2026-12-14

_Panel app 0.1.83._

- Choose Fireworks or Teddy and balloons per name in the panel’s Home
  Assistant Calendar tab. The presence screensaver celebrates matching
  all-day 🎂 events with a personalized greeting.

## 0.1.82 — 2026-12-14

_Panel app 0.1.82._

- Both screensaver layouts show current outdoor conditions and temperature
  above tomorrow’s weather and temperature range.

## 0.1.81 — 2026-12-14

_Panel app 0.1.81._

- Optional presence screensaver shows a dimmed clock and the panel calendar
  while the dedicated KNX proximity input is on. Enable it in Display settings or HA.

## 0.1.80 — 2026-12-06

_Panel app 0.1.80._

- **Hidden navigation leaves an icon rail.** Swiping the sidebar away or
  using the menu button no longer hides the navigation completely. A narrow
  bar with just the icons stays at the left edge, and tapping an icon opens
  that page. Swipe right on the bar or use the menu button to bring the labels
  back.

## 0.1.79 — 2026-12-04

_Panel app 0.1.79._

- **Vacuum from Favoriten or Geräte uses the robot card.** A vacuum opened
  from a favorite or the device list showed the old Reinigen/Pause/Stopp
  buttons when the home page had no robot card for it. It now gets the full
  card (rooms, order and room settings, map, maintenance). For Dreame the map
  camera is `camera.<robot>_map`.

## 0.1.78 — 2026-12-04

_Panel app 0.1.78._

- **Dreame: drag rooms into order.** In *Bearbeiten*, drag a room by its handle
  (⋮⋮) instead of tapping ↑/↓; the other rooms slide aside. Screen readers
  still get "früher/später reinigen" actions.

## 0.1.77 — 2026-12-04

_Panel app 0.1.77._

- **Dreame: room order and per-room settings on the panel.** Rooms appear in
  the robot's cleaning order. *Bearbeiten* turns them into a list: move a room
  with ↑/↓ and *Reihenfolge speichern*. Tap a room to set its mode (Saugen,
  Wischen or both), suction, passes and wetness. Both are locked while the
  robot is on a job. Room settings need the map camera (e.g.
  `camera.winky_map`) in the panel profile.

## 0.1.76 — 2026-12-04

_Panel app 0.1.75 (unchanged)._

- **Show on panel: Save stays available.** Removing a second entity, area or
  exclusion no longer greys out *Save* and *Discard*. HA's buttons toggled
  when handed an empty value; the KNX and doorbell editors had the same risk.

## 0.1.75 — 2026-12-04

_Panel app 0.1.75._

- **Media player: icons instead of words.** *Sonos-Favoriten* gets a heart
  icon, and the mute button is now a speaker icon (crossed out in amber while
  muted). The *Quelle · Auswählen* button is gone; the current source still
  shows as a badge.
- **Robot vacuums: a real panel card.** The map sits beside the controls. On
  the Dreame, rooms are big tap-to-select chips, and one main button reads
  *Alles reinigen*, *2 Räume reinigen*, *Pause* or *Fortsetzen* to match.
  Station, stop and find are icon buttons. Suction is a row of choices.
  Battery, the last run, errors, low water and remaining brush, filter and
  sensor life show at a glance (amber when due). Room cleaning now also works
  when the Dreame uses per-room settings: those settings then apply, and the
  pass count is hidden. Cleaning mode, water level, carpet mode, spot cleaning,
  the live camera and the raw entity list are gone from the panel; use HA or
  the robot's app for them.

## 0.1.74 — 2026-12-04

_Panel app 0.1.73 (unchanged)._

- **Show on panel: removing entities works again.** Clicking × on an entity,
  area, device or label in the entity picker now removes it, including
  entities Home Assistant no longer finds. Save to apply.

## 0.1.73 — 2026-12-02

_Panel app 0.1.73._

- **Room scenes: choose how they appear.** Each room shows its scenes as a
  *Leiste* (one row above the devices that scrolls sideways when there are
  more than four), as *Kacheln* after the devices, or not at all
  (*Ausgeblendet*). Choose under *Raum bearbeiten* → *Szenen*, or in the room
  itself.
- **Room scenes: their own section while arranging.** Long-press a device or a
  scene to arrange the room. The scenes now sit in a *Szenen* section of their
  own instead of mixing into the device grid: tap a scene to hide or show it,
  drag its handle to sort. Scenes keep their own order, starting from the
  room's previous one.
- **Last scene run is highlighted.** In the scene bar, the Home Assistant scene
  that was run most recently in the room is highlighted for 12 hours. Scenes
  run directly over KNX aren't tracked.

## 0.1.72 — 2026-12-02

_Panel app 0.1.72._

- **Favorites badges: drag to sort.** In *Badges bearbeiten*, drag a badge by
  its handle to a new place. Tapping the handle still offers *Nach vorn* and
  *Nach hinten*.
- **Choose what tapping a badge does.** Tap a badge in the editor to set its
  tap action: automatic (as before), open details, nothing, or a direct
  control the device offers, such as switching a light, opening a cover or
  running a scene. Actions that need confirmation still ask. A long press
  always opens details.
- **Choose a badge icon.** Pick one from the icon grid, or keep *Auto*.
- **Show only while active.** A badge for a light, switch, cover, window
  sensor, player and similar can be set to appear only while it is on or
  open.
- **Badges show their state.** Badges for devices that are on or open light up
  amber, and devices that are off are dimmed. The badge row fades at the edge
  when more badges are hidden.
- **Badges on Zuhause and in every room.** Each room and the *Zuhause* page
  can have their own badges, set up like on *Favoriten*: arrange the page
  (long-press a room tile on *Zuhause*, or a device in a room), then tap
  *Badges bearbeiten*. In a room, the picker lists that room's devices first.
  Removing a room removes its badges.
- **Room header.** A back arrow before the room name returns to *Zuhause*,
  in place of the *‹ Alle Räume* button. *Raum bearbeiten* appears only while
  the room is arranged, next to *Badges bearbeiten*. The menu and back icons
  in the header are smaller and sharp-edged.
- **Dialogs match the panel style.** Confirmations, pickers and forms across
  settings, cameras, SIP, lighting, energy and the KNX device form now use the
  panel's light or dark dialog style. The KNX device form has labelled fields.
- **The calendar no longer jumps at midnight.** Opening *Kalender* still
  starts on today. While it stays open, the day you picked stays selected;
  at midnight only the "today" marker moves to the new day.

## 0.1.71 — 2026-12-02

_Panel app 0.1.71._

- The panel calendar opens on today and moves to the new day at midnight.
  You can still browse other dates while the calendar is open.

## 0.1.70 — 2026-11-25

_Panel app 0.1.70._

- **Favorites badges are set up on the panel.** On *Favoriten*, long-press a
  card to arrange the page, then tap *Badges bearbeiten* in the header. Add
  badges with the device search, give each an optional alias, move them up or
  down and remove them. They are saved with the panel's own settings.
- **KNX badges.** A badge can show a local KNX device directly, and an HA
  entity whose source is KNX shows its KNX value. KNX badges stay visible
  while Home Assistant is offline. Tapping one opens the device.
- **Badges left the panel page in Home Assistant.** The *Favorites badges*
  section and its setting are gone; badges set up there are not carried over.
  Entities that were only on the panel because of a badge no longer are.

## 0.1.69 — 2026-11-25

_Panel app 0.1.68 (unchanged)._

- **Badge aliases can be saved again.** In 0.1.68 the alias field on the
  panel page no longer reacted, so Save stayed disabled and the panel kept
  showing entity names. Typing now enables Save straight away. Only the drag
  handle moves a row, so selecting text in the alias field doesn't.

## 0.1.68 — 2026-11-25

_Panel app 0.1.68._

- **Panel app updates check free storage first.** Before anything on the
  panel changes, the installer removes old installer copies. It then needs
  room for the APK three times over plus Android's reserve. If that isn't
  available, it stops with "Not enough storage", and GVS, Home and the
  installed app stay untouched.
- **Badges are sorted by drag and drop.** On the panel page, each badge is
  one line: handle, name, alias and remove.

- **Panel app updates no longer fill the panel's storage.** Each update kept
  a copy of the new APK and a backup of the old one (about 64 MB each) in its
  job folder on the panel, and nothing removed them. After 25 updates, /data
  was 93 % full: the 0.1.67 install, and then its rollback, failed with
  `INSTALL_FAILED_INSUFFICIENT_STORAGE`, leaving GVS as Home. Finished jobs
  now drop their APK copies. A job that still needs recovery keeps them.

## 0.1.67 — 2026-11-25

_Panel app 0.1.67._

- **Favorites badges are small pills.** The page title always stays whole,
  and the badges scroll beside it.
- **Scenes, scripts and buttons as badges** show their name, not their last
  run time. They run on tap when the panel may control them; a long press
  opens their details.
- **Badge aliases and order.** On the panel page under *Show on panel →
  Favorites badges*, each badge has an optional alias, for example "Licht an"
  instead of "KNX Wohnzimmer Licht an". Up and down buttons set the order.
  Saved badges from 0.1.63–0.1.65 keep working.

## 0.1.66 — 2026-11-25

_Panel app 0.1.66._

- **No more periodic flicker on Favoriten, Geräte, room and detail pages.**
  Every KNX telegram, including cyclic values from objects not shown, used to
  rebuild the whole page. Each rebuild laid the tiles out 1 px differently for
  one frame, so a title such as "Wohnbereich Licht" briefly jumped to one line
  about every 10 s, and the cover bars re-animated. These pages now refresh
  only for the KNX objects they show, and for connection changes.
- **KNX details use the same name as the tile.** An unnamed ETS placeholder
  such as "..." shows as "Licht 1.8".

## 0.1.65 — 2026-11-25

_Panel app 0.1.65._

- **Event sensors read as events.** A sensor with `summary` and `label`
  attributes, such as the next waste collection, shows "Restmüll", "In 5
  Tagen" and the day in its details, instead of a countdown number and chart.
- **Sensor details with a 24-hour chart fit on one screen.** The chart is
  shorter.

## 0.1.64 — 2026-11-25

_Panel app 0.1.64._

- **Room lighting details fit on one screen** with color temperature shown.
  The card name is the page title, power and brightness sit side by side, and
  the rooms move to a footer line.
- **The development AVD can match the panel's physical size.**
  `bin/s7-emulator start` prints the window size, in points, that shows the
  1440×720 screen at the panel's real 163 mm width on the Mac's main display.

## 0.1.63 — 2026-11-25

_Panel app 0.1.63._

- **Device details fit on one screen** at the default control size. Back,
  rotary hint, favorite and settings moved into the page header, and the
  device name is now the page title instead of "Gerät im Detail". Covers,
  climate, and HA and KNX media no longer need scrolling. All media buttons,
  shuffle and repeat included, now fit beside the volume.
- **Room lighting cards** use the same large Aus | Ein control as single
  lights.
- **The rotary hint is shorter**, for example "Lautstärke ±1 %". It names the
  device when the knob controls another one.
- **Favorites badges.** Choose entities under *Show on panel → Favorites
  badges* on the panel page. They appear as small badges in the header of the
  panel's Favoriten page, showing icon, name and state, and tapping one opens
  its details. A sensor with `summary` and `label` attributes shows those, for
  example "Restmüll · In 5 Tagen". Badge entities are read only. Unless they
  are already shown, they stay out of Geräte and the room counts. Unavailable
  badges are hidden.

## 0.1.62 — 2026-11-25

_Panel app 0.1.62._

- **Fewer duplicate devices** on the panel. A KNX module object that has no room
  and no name of its own on the panel, and is not linked to an HA entity, is hidden
  when a device the panel already shows has the same name, for example a second
  module channel of the same spots or a KNX copy of a garage door that comes
  through Home Assistant. Give it a room or a name in the panel settings to show
  it again.
- **Geräte** no longer lists entities that Home Assistant hides or marks as
  diagnostic, matching the room pages. They still appear when you open a single
  device or the maintenance list, and favourites you picked stay.
- **Larger controls**: the S7 screen has about 224 dpi but reports 160, so
  everything was drawn about 30 % too small. The panel now draws at 125 % by
  default. Choose 100, 115, 125 or 140 % under **Einstellungen → Darstellung →
  Größe der Bedienelemente**, or with the new **Control size** entity in Home
  Assistant. At larger sizes floors on Home are stacked, and long room names
  shrink to fit instead of breaking mid-word.
- **Rooms show scenes as one row of buttons** above the devices, named without
  the room ("Licht an" instead of "KNX Wohnzimmer Licht an"). Hold a scene
  button for its details. In edit mode scenes stay tiles, so they can still be
  ordered and hidden.
- **Switches and toggle helpers** use the large Aus | Ein control in their
  detail view, like lights.
- **Home** shows what is going on: Beschattung "3 offen · 16 zu" or "Alle
  geschlossen", Raumklima "Ø 21,8 °C · 2 heizen", Energie the current solar,
  grid or house power when power sensors are assigned. Room tiles add "2 Lichter
  an" and open windows or doors, temperatures use a decimal comma, and rooms
  with nothing to show are hidden. Energie only appears with assigned power
  sensors or energy cards.

## 0.1.61 — 2026-11-25

_Panel app 0.1.61._

- **Sensors** (HA): the detail shows the last 24 hours right away. Numbers get a
  large value with its age, Minimum/Durchschnitt/Maximum (time-weighted) and the
  chart. Binary sensors get a coloured state (open/detected in amber, closed in
  green), a 24-hour timeline of active periods and a count such as "2× geöffnet ·
  1 Std 40 Min offen". "seit …" comes from the last real change in the history,
  because HA resets it on every restart. The header icon follows the device class
  (window, temperature, smoke, wind …).
- **Media players**: repeat is now a single icon next to shuffle that cycles
  off → all → one track, instead of the "Wiederholen" chip row.
- **Shopping list**: removed the "Synchronisiert mit … in Home Assistant" hint.

## 0.1.60 — 2026-11-25

_Panel app 0.1.60._

- **Media players** (HA): the detail fits on one screen. Now playing with album
  art, a transport row with shuffle, volume with ±5 % buttons and mute, repeat as
  Aus/Alle/Titel chips, and source selection beside it.
- **KNX Heizen/Kühlen**: room temperature, a setpoint stepper on the object's grid
  (0.5 or 1 °C), and highlighted mode and profile choices. Choices the panel's
  protection status blocks are shown as locked. The tile shows "29,1 °C · Ziel 22,5
  · Heizen" with −/+.
- **KNX sensors**: readings as large value tiles in German number format, with
  large energy totals in kWh. A limit state appears as a coloured badge. Tiles get
  type icons (PV, energy, wind, alarm) and a compact summary such as "482 W ·
  21.958 kWh". Value senders get a primary "Kurz ausführen" button. Unknown object
  types say so instead of "Status noch nicht gemeldet".

## 0.1.59 — 2026-11-25

_Panel app 0.1.59._

- **Lights** (HA and KNX): a large **Aus | Ein** switch that also works when the
  state is unknown, and brightness presets (10–100 %). KNX colour temperature
  uses the warm-to-cool gradient in Kelvin, like HA lights.
- **Scenes**: one large "Szene ausführen" button instead of a small button
  under a meaningless status line.
- **KNX media** (e.g. Sonos via the module): now playing, a large
  back/play-pause/next row, volume −/mute/+ with the slider, and playback and
  playlist choices. Technical source codes such as "ZPSTR_CONNECT" are not shown
  as titles.

## 0.1.58 — 2026-11-24

_Panel app 0.1.58._

- **Raffstores and shutters** (HA and KNX): the detail view shows a drawn window
  with the blind's position and slat angle; tap or drag it to set the position.
  Large Öffnen/Stopp/Schließen buttons, quick positions (Offen, 75/50/25 %, Zu)
  and slat presets (Waagrecht, Halb, Geschlossen). Tiles show a position bar and
  plain wording ("19 % offen", "Geschlossen", "Öffnet …"). Garage doors and gates
  get their own icon.
- **Room temperature**: the detail view shows the room temperature large with a
  Heizt/Kühlt/Ruht badge (and humidity if reported), a compact −/+ group for the
  target, and operating modes, profiles and fan modes as tappable chips. Tiles
  read "22,1 °C · Ziel 22 · heizt" and have −/+ on the tile. Profiles such as
  economy, standby and building_protection are translated.
- Lights with unknown state show **Ein** and **Aus** instead of no control.
  Placeholder names ("…") fall back to a readable name, and sensors get icons by
  type (windows, temperature, power, battery, presence).

- **Neuer Termin** on the panel picks date and time inside the dialog instead of
  opening Android's date and time pickers: a month grid with Heute, Morgen and
  Übermorgen shortcuts, a start time with large −/+ buttons (hold to repeat,
  15-minute steps) and duration chips. The end follows the start, and a summary line shows the
  result. All-day events use **Von** and **Bis** fields: tap the first day,
  then the last day. The dialog keeps its size when switching modes.

## 0.1.57 — 2026-11-24

_Panel app 0.1.57._

- Einkaufsliste: the keyboard closes as soon as an item is submitted (Done key
  or **Hinzufügen**), instead of staying open until Home Assistant replies.

## 0.1.56 — 2026-11-24

_Panel app 0.1.56._

- New **Einkaufsliste** page on the panel, shown once a list is chosen. It shows
  one Home Assistant to-do list: add items, tick them off (and back), and clear
  done items. Changes made anywhere (panel, HA app, voice, automations) appear
  on the panel straight away. The sidebar entry shows the number of open items.
- Choose the list under the new **Shopping list** tab on the HA panel page. Only
  lists that allow adding and checking off items can be chosen; clearing done
  items also needs delete support. The panel account needs control permission
  to change the list. Interaction test mode never changes the list.

## 0.1.55 — 2026-11-24

_Panel app 0.1.55._

- The panel's Kalender page has three views, switched at the top and remembered
  on the panel: **Monat + Tag** (month overview beside the day's agenda),
  **Monat** (full month with event titles in each day) and **Woche** (seven day
  columns). Tapping a day in Monat or Woche opens it in Monat + Tag.
- Calendars have their own **Calendar** tab on the HA panel page. Adding or
  editing a calendar opens a dialog, and the default calendar for new events is
  chosen from a list of calendars that accept events (or none).

- Calendar page: the header shows the date under a weekday instead of repeating
  it, and the new-event dialog spaces its date and time buttons.

## 0.1.54 — 2026-11-24

_Panel app 0.1.54._

- New **Calendar** page on the panel, in its own sidebar entry. It shows a month
  overview with coloured markers beside an agenda for the chosen day and the
  following week, and appears once a calendar is configured.
- Choose calendars per panel under **Show on panel → Calendar**: any number of
  Home Assistant calendars and ICS/webcal links (up to eight), each with a colour.
  ICS links are read by Home Assistant and never sent to the panel.
- Mark one Home Assistant calendar as the default to create events from the
  panel (**Neuer Termin**). Saving checks that the calendar accepts new events;
  the panel account also needs control permission for it. Interaction test mode
  never creates events.
- The integration now requires `ical` (the library HA's own calendars use).

## 0.1.53 — 2026-11-18

_Panel app 0.1.53._

- The panel app uses physical positions in its button and lighting settings
  and describes the button and ring lighting switches as defaults.

## 0.1.52 — 2026-11-18

_Panel app 0.1.48 (unchanged)._

- Panel access defaults to **Administrators only**. Opt in to choose a regular
  HA user during setup or under **Maintenance → Panel access**. New copies set
  access independently of their source profile.
- The four button lights use their rotary-module positions in their display
  names. Existing entity IDs continue to work.
- Lighting configuration switches identify the panel defaults. Direct HA
  light overrides continue to take precedence.

## 0.1.51 — 2026-11-18

_Panel app 0.1.48 (unchanged)._

- Returning to Doorbell refreshes KNX evidence before the trigger and sound
  controls can be edited, so a mapping save on the KNX tab cannot leave a fresh
  Doorbell draft using old evidence.

## 0.1.50 — 2026-11-18

_Panel app 0.1.48 (unchanged)._

- Doorbell identifies its receiver status independently of the panel connection
  and refreshes its trigger picker as soon as KNX inventory is approved.
- Panel settings look up the HA device by identifier and config entry.
- Added a repeatable first-run browser check for release archives on disposable HA.

## 0.1.49 — 2026-11-18

_Panel app 0.1.48 (unchanged)._

- An interrupted **Check connection** can be retried after Home Assistant
  restarts. Interrupted installation jobs still use **Reconnect to installation**.
- A panel signed in with its designated non-admin account can report its KNX
  inventory. An administrator reviews and approves the report on the panel's
  **KNX** tab before it is used for mapping or doorbell setup.
- Installer confirmations show the effective address and ADB port. Unrelated
  settings saves preserve the checked endpoint, and a new DHCP address waits
  until any open transaction is resolved.
- KNX review can remove or replace an approval for a missing object. Leaving an
  editor after confirming **Discard** clears its draft. A failed panel-content
  save keeps the selection available for retry.
- Setup guides owners through sign-in and configuration before the test-mode
  preview and activation. HA-only setup can finish without importing ETS.
  Overview shows the recorded Home selection, reported command mode, and receiver
  readiness separately.
- Doorbell explains missing KNX trigger prerequisites beside the picker and
  links to KNX setup. Sound controls wait for an eligible trigger, while an
  existing bell can still be turned off if its trigger becomes unavailable.

## 0.1.48 — 2026-11-17

_Panel app 0.1.48._

- The panel app has a launcher icon: an adaptive icon with the same S7 panel art
  on Home Assistant blue, instead of Android's default robot. It shows in the
  Home-app chooser, Settings → Apps and recents.
- `tools/deploy_ha.py` waits for panel receivers and KNX mappings after the
  restart instead of checking once, checks the served brand icons, and has
  `--verify-only` to rerun the checks after the restart without changes.
## 0.1.47 — 2026-11-17

_Panel app 0.1.45 (unchanged)._

- New brand icon: the S7 front on Home Assistant blue, with the wide screen
  showing a connected house beside the dial and its LED ring.
## 0.1.46 — 2026-11-17

_Panel app 0.1.45 (unchanged)._

- The integration ships its own brand icon (`brand/icon.png`, `icon@2x.png`):
  the app's home glyph on its cyan. HA shows it on the Panel app update entity,
  the integration and device pages instead of "icon not available".
- `tools/deploy_ha.py <version>` deploys a retained release to HA with backup,
  configuration check, restart and verification. It accepts any newer installed
  version instead of one hard-coded predecessor. Reinstalls and downgrades need
  `--reinstall`/`--downgrade`. `--check-only` is read-only.

## 0.1.45 — 2026-11-17

_Panel app 0.1.45._

- Versioned releases: `tools/release.py` bumps the version, builds or reuses the
  panel app, packages the integration, retains the release under
  `.local/releases/<version>/` and tags `v<version>` locally.
- The panel APK carries the release version (`versionName`) and a monotonic
  `versionCode` instead of the fixed `0.1.0`/`1`. Dev builds are labelled
  `<version>+dev.<commit>`.
- The **Panel app** update entity and the panel page show app versions instead of
  APK hash prefixes. The installed version is read with **Check connection**;
  the APK digest remains the identity check. Pre-release builds still show their
  hash until updated.
- The panel app shows its version under **Einstellungen → Android**.
