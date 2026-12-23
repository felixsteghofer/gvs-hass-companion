# GVS Hass Companion for Home Assistant

Home Assistant 2026.11 integration for the native panel app. It provides one
profile per panel, selected registry/state streaming and ETS mapping review.

Release notes from 0.1.45 on are in [CHANGELOG.md](../CHANGELOG.md).

## Holiday screensaver animations

Open **Calendar → Holiday animations** below **Birthday animations** on the
Home Assistant panel page. Choose Christmas, New Year’s Eve, New Year’s Day
and Easter independently. All four default to on. The connected panel stores
your choices and needs app 0.1.90 or later. The main **Presence screensaver**
switch remains on the device page.

With panel app 0.1.92 or later, select **Preview** beside any holiday to play
one 16-second loop on this panel. Touch the screen to stop early. Previews
work even when the screensaver or the individual animation is off. They leave
the live clock, calendar and saved settings unchanged.

Christmas runs December 24–26, New Year’s Eve on December 31, New Year’s Day
on January 1 and Easter on Easter Sunday and Monday. Birthday greetings and
previews take priority. Switching off a holiday leaves the regular screensaver
in place.

## Overview text layout (0.1.44)

Overview cards keep their label, value and details on separate lines. The generic
native-card/grid styling no longer overrides their column layout. The real-HA
browser check measures the text positions and overflow at 390, 640, 960 and 1440 px.
This is an integration stylesheet correction; the panel APK and installer payload
are unchanged from 0.1.43.

## Home Assistant controls and remembered dashboard (0.1.43)

The panel page and its mapping, Doorbell and maintenance editors now use HA's
native cards, tabs, action/icon buttons, text fields, dropdowns, checkboxes,
switches, volume slider, alerts and confirmation dialogs. Entity/card forms and
the media picker continue to use HA selectors. HA supplies control appearance,
keyboard behavior and theme colors. Protocol evidence tables, object rows, setup
steps and progress retain their task-specific layouts with HA theme tokens.

The Home-app actions are **Use gvs-hass-companion-app** and **Use gvs native app**.
Their behavior and installed identities are unchanged. The bundled Android app
remembers its last dashboard across restarts and in-place updates; settings and
transient dialogs keep the preceding dashboard. Removed rooms fall back to Home.

Validated with 197 HA tests, the Java model suite and signed build, three real-HA
browser suites and two standalone validator suites. AVD checks visibly verified
restart/update persistence with sign-in and configuration preserved; the AVD is
back on Home in normal mode with live HA and mocked KNX. The integration was then
deployed to the owner's HA on 2026-11-11: all 49 files matched, configuration check
passed, HA restarted, profiles were preserved, and the physical panel reconnected
with all four receivers. The AVD was already offline before that HA restart. This
HA deployment made the new app available without installing it on the panel. The
owner then started the physical app update through HA; its transaction completed
in active mode with the bundled hash, all four receivers and 16 synced settings.
No physical command or UI test was issued during that follow-up.
See [the UI implementation notes](INTEGRATION_UI.md).

## Panel settings in Home Assistant (0.1.42)

Sixteen panel-local settings appear as **configuration entities on the panel's device
page**: screen timeout, wake on approach, approach sensitivity, dark theme, rotary
direction, counts per step and step size, button lights, ambient light ring, button
lights showing device state, night dimming, LED brightness, night and standby
brightness, and night dimming start and end.

- The panel stays the owner. Its app reports these values about every 30 s, within a
  second after a local change, and right after applying a change from HA
  (`dahoam/settings/sync`). HA's request reaches the panel immediately through a
  `settings` event on its profile stream, sent only to sessions that synced settings,
  so older apps never receive it.
- Values are validated in HA and again by the panel's own settings validators; only
  this fixed set of keys is accepted either way. A change the panel keeps refusing is
  dropped after a few reports and the panel's value is shown again.
- Entities are unavailable while the panel is offline or runs an app without settings
  sync. Values set on the panel outside HA's list (e.g. a 45 s timeout) are shown as
  their own option. The panel page's Maintenance tab shows the sync state and links to
  the device page.

Needs the app build bundled with this release on the panel (update via the Dahoam app
update entity). Validation: 197 isolated HA tests, the Java model suite with a new
settings test, five browser suites, and an end-to-end AVD run against live HA.

## Product name and wording (0.1.41)

**GVS Hass Companion** is the display name of the integration and native panel
app; `gvs-hass-companion` is the project/archive slug. The integration archive is
`.local/companion/gvs-hass-companion.zip`. Existing installations retain the
`dahoam` domain, page/API routes, profile/unique IDs and Android package/signing
identity. No profile, sign-in or storage migration is needed. Existing panel and
ETS project names remain owner-controlled.

UI wording now distinguishes the **panel app** from the **GVS app**. **Use panel
app** selects it as Home and preserves an existing test-mode policy. **Use GVS
app** returns hardware control to the vendor app. Entity counts say **Configured
for this panel**, since configuration is not proof that an offline panel received
it. Discovery says **GVS device** until the S7 connection check succeeds.
See [the wording audit and compatibility identities](../docs/product-naming.md).
Validated locally with the native signed build, retained identity checks, 179 HA
tests, three real-HA browser suites and an AVD in-place upgrade with sign-in and
live HA preserved. Deployed to the owner's HA and physical S7 on 2026-11-11:
all 45 integration files matched, the configuration check passed, and the HA
update transaction returned the panel to its previous active mode. Exact APK hash,
retained sign-in, hardware readiness, ordinary ADB and read-only system state were
verified. Both profiles reconnected with unchanged revisions and no companion
repairs. Private recovery/evidence is retained under
`.local/companion/branding-0.1.41-20261111/deployment/`.
Earlier release notes below retain the labels used at that release.

## One configuration surface (0.1.40)

The **panel page** is the single place to edit a panel's settings. Open it from
**Configure → Open panel settings** or the link on the panel's device page.
Configure shows a link for that panel rather than a second set of editors:

- **Show on panel:** entity targets and custom cards.
- **KNX:** shared ETS project import, S7 selection and mapping review.
- **Doorbell:** trigger, sound and volume.
- **Maintenance:** install/update/recovery and the panel account.

HA's **Updates** entry still installs through the same transaction and reports
progress. Android sign-in and local hardware setup stay on the panel. Closing
Configure never saves or overwrites settings. No data migration is needed.
Earlier release notes below describe the UI at that release; current navigation
is through the panel page.

Also fixed: the page keeps success-message text out of its WebSocket requests,
allowing HA to accept settings saves. Synthetic card and target edits are checked
after reloading the page. Validation: 179 isolated HA tests and five loopback
browser suites. Deployed to the owner's HA OS 2026.11.1 on 2026-11-11:
all 45 files matched, configuration check passed, profile revisions and the app
payload stayed unchanged, and both profiles reconnected. The physical panel
remains in normal operation. A stale KNX-startup repair cleared after reloading
the companion profiles once KNX was ready. Recovery is retained under ignored
`.local/companion/configuration-0.1.40-20261111/`.

## Discovery and guided first setup (0.1.39)

- **Discovery.** HA's DHCP watcher recognises GVS devices by their MAC block
  (`1C:87:76:8…`, registered to Guangzhou Video-Star Electronics) and shows them under
  **Settings → Devices & services → Discovered** as "GVS panel (<address>)". Confirming
  asks for a name, optionally settings to copy, and the panel account; nothing is
  installed. Other GVS devices in the same block can appear too; the installer's
  connection check rejects anything that is not a supported S7 before any change.
- **Known panels follow address changes.** A discovered panel's MAC becomes the entry's
  unique ID and a device connection, so HA's `registered_devices` DHCP tracking updates
  its address; Install & update uses the new address (the panel identity check still
  guards every operation, and a running operation is never redirected). Entries from
  before discovery are adopted by matching their stored or installer address.
- **Manual setup** takes an optional panel address, validated like the installer's.
- **Guided setup.** After adding a panel, HA links to **/dahoam**, which lists every
  panel with its setup progress and next step; the panel page checklist then guides
  through installing, signing in on the panel (by the owner) and configuring.

Validation: 184 isolated HA tests (discovery, adoption, IP follow-up, address
validation, installer address handling, manifest matchers, device connections) and a
real-HA browser run with an actual DHCP discovery: discovered card, confirm dialog and
the panels list.

## Updates keep the panel's mode; install from the update entity (0.1.38)

- **Update instead of reinstall.** When the app is already installed, **Install /
  update** runs the new `update` transaction: same payload transfer, backup, rollback
  and validation with commands suppressed as an installation. Afterwards a panel that
  ran Dahoam as its Home app returns to normal operation by itself (with the owner's
  own test-mode policy kept, if set). A panel that was on GVS, and every first
  installation, still ends in test mode and needs **Activate Dahoam**. A failure
  restores the previous app and GVS as before.
- **Dahoam app update entity can install.** Settings → Updates (or the entity) offers
  **Install** with HA's own confirmation; it runs the same update (or the first
  installation) with progress, and fails with the installer's message on rollback. It
  needs one earlier **Check connection** so HA knows the panel's address and identity.
- The panel transaction script gains the `update` action; `install`, `activate`,
  `restore` and recovery are unchanged. HA transfers the script with each operation.

Validation: 178 isolated HA tests, including the real transaction script run in a
sandbox for updates of an active panel, of an active panel with an owner test policy,
of a panel on GVS, and a plain install; plus the installer, panel page and workspace
browser suites. Not yet run on the physical panel.

## Panel page polish (0.1.37)

Completed checklist steps now state their result instead of the instruction (for
example "Normal operation: the panel controls devices.", "“Dahoam” imported.",
"Signed in and connected."). On narrow screens the page shows HA's own menu button,
which opens the sidebar as on other HA pages.

## Panel page with setup checklist (0.1.36)

Each panel has its own page at `/dahoam/<entry id>` (admin-only, not in the
sidebar). Open it from the panel's **device page** (the link HA shows for the device)
or **Configure → Panel page**. Tabs:

- **Overview:** connection and receivers, app build and mode (normal / test mode /
  GVS), entities and custom cards on the panel, KNX mapping counts, and a **setup
  checklist** with progress: install the app, turn on normal operation, sign in and
  choose the profile, choose what the panel shows, import the ETS project (and choose
  the S7 if the project has several), review KNX mappings; doorbell and custom cards
  are optional. The next open step has a **Start** button that opens the right tab.
  Activation is skipped for panels not installed through HA (e.g. the AVD).
- **Show on panel:** HA's native target picker for the panel's entities, and custom
  cards with add, edit (HA form, KNX dimming under Advanced) and delete.
- **KNX:** ETS project status and import, S7 device (detected or chosen), and the
  mapping editor.
- **Doorbell** and **Maintenance** (install & update, panel account) embed the
  existing editors.

All writes use the same validation as the options flow (shared card saving) and write
the entry options once. The checklist is computed by HA from the same data as the
Mappings view and the installer. Configure keeps working as before.

Also: the install progress list now keeps the planned phase order when polling
misses a short phase, and shows such phases as passed.

Validation: 173 isolated HA tests (checklist rules, every page write path, password
and parser-detail hiding, device-page link) and five browser suites, including a new
real-HA page suite (device-page and Configure links, checklist, native target picker
and card form, KNX, doorbell, maintenance, tab history, mobile, admin-only).

## Install & update progress (0.1.35)

**Configure → Install & update** now shows where the panel stands and what an
operation is doing:

- **Builds:** installed and bundled app build with "Up to date" / "Update available".
- **Steps:** Check connection → Install/Update app → Activate, each done, current or
  pending. After an install the Activate step is flagged "Test mode: commands are
  suppressed", and the recommended next action is highlighted directly below.
- **Progress:** a determinate bar and phase list built from the real transaction
  phases (install: connecting, transferring, preparing, handover, installing,
  validating, installed), with time per phase, elapsed time on the server clock and
  an estimate from the last successful run of the same action. Failures and recovery
  phases are marked; finished runs stay visible with their total time.
- The installer record now keeps a phase timeline, per-action durations and the
  panel's mode (test / active / GVS); a later Check connection keeps the mode, the
  installed build and the timing history.

Also fixed: the audio, LED and camera receiver lease timers ran their disconnect in a
worker thread (HA logged a thread-safety error when a receiver timed out, e.g. during
an app reinstall). They now run on the event loop.

Validation: 168 isolated HA tests (phase timeline, durations, mode, loop-safe lease
timers) and the real-HA installer browser suite with running, finished and failed
progress states on desktop and mobile.

## Add to panel, approve with exceptions, auto-renew (0.1.34)

- **Add to panel and approve (default).** An exact match whose HA entity is not on the
  panel yet is now ready instead of blocked: "Exact match · not on the panel yet".
  Submitting approves it and adds the entity to the panel's sync targets in the same
  write (an explicit exclusion of that entity is lifted). **Select ready proposals**
  includes these.
- **Approve with known exceptions.** A partial *light* match can be approved when
  switch and switch feedback match and every difference is in brightness or
  colour-temperature roles. The card shows "Approve without: …"; the approval stores
  exactly those roles and the submission must name them. It reaches the panel as
  status `exact_with_exceptions`; the app then never sends or reads the excepted S7
  keys for that object (`c03`/`c02` brightness, `a02` brightness feedback, `c04`
  colour temperature, `a04` colour-temperature feedback). Apps older than this
  release ignore such mappings. Exception approvals need the updated app: it
  advertises support per light object with `route_roles`, which is excluded from the
  evidence fingerprint so no existing approval changes. Bulk selection skips them.
- **Auto-renew after re-import or HA KNX changes.** The background check renews an
  approval when its fingerprint changed but the same HA entity and KNX object still
  match completely (or need exactly the saved exceptions) and nothing else competes
  for that object. It writes once and posts a notification listing the renewed
  entities. Anything else stays for review and in Repairs.

Validation: 165 isolated HA tests (exception eligibility, consent, capability gating,
fingerprint stability, add-to-panel with exclusions, renewal rules and the health
check) and all four browser suites.

## Matcher fixes and approval renewal (0.1.33)

An audit against the owner's live review (35 S7 objects, 38 candidates) found:

- **Scene approvals broke on every ETS re-import.** Their fingerprint included a hash
  of all S7 parameters, so any re-import invalidated every scene approval even when the
  scene itself was unchanged. The fingerprint now covers only that slot's scene evidence
  (address, number, name) plus the HA configuration, like lights and covers. This
  changes scene fingerprints once; renew scene approvals after updating.
- **Outdated approvals could not be renewed.** An approval of the same HA entity and KNX
  object with an outdated fingerprint locked the checkbox until the approval was
  removed. It now shows "Approval outdated · select to renew" and is replaced in one
  submission. Reassigning to a different object still requires removing it first.
- **Noise candidates.** A proposal now needs at least one matching *command* address
  (light: switch/brightness; switch: switch; cover: move/position; climate:
  target/setpoint shift/operation mode; scene: scene). Shared feedback or central
  addresses alone no longer create candidates; live, this removed ten thermostats
  matched only through the central heat/cool status and two lights matched only
  through a neighbour's feedback address. Scenes on the same shared address with a
  different scene number are different scenes and are no longer listed (six rows).
  Live candidates: 38 → 20, with no exact match lost.
- **Configure → KNX disagreed with the Mappings view** ("1 ready" vs "Ready 0"). The
  summary computed its own count without the sync-target and assignment rules. It now
  uses the Mappings view itself and also reports outdated approvals.
- **Disabled checkboxes without a reason.** Every candidate that cannot be approved now
  states why.

Validation: 159 isolated HA tests (new: shared-feedback and central-climate cases from
the live data, scene re-import stability, renewal, summary counts) and all four
browser suites.

## Renamed to Custom cards (0.1.32)

The Configure item and its steps are now called **Custom cards** (Edit or delete a
custom card, Add custom card). Text only; step IDs, stored options and the panel
profile are unchanged.

## Cards back in Configure (0.1.31)

0.1.30's card subentries made the integration page worse: HA grouped the panel
device under "devices that don't belong to a sub-entry" and showed each card like a
device of its own. Cards are panel settings, so they are back in **Configure →
Cards**:

- **Cards** lists the panel's cards, then **Edit or delete a card** (choose one, then
  **Edit** or **Delete** with a confirmation) and **Add card**. The editor keeps the
  collapsed **Advanced** section for KNX relative dimming and an optional
  **Exclude lights** field. An edited card keeps its position; new cards go last.
- **Migration to entry 1.3** moves 0.1.30 card subentries back into options with
  their IDs and order, writing options before removing the subentries. The profile
  revision the panel sees is unchanged. 1.1 entries only get the version bump.
- Copying a panel copies its cards in options, with their IDs.

The rest of 0.1.30 (KNX submenu, Account, add flow) is unchanged.

Validation: 156 isolated HA tests and both real-frontend browser suites. The
workspace suite starts real HA with a 1.2 entry holding a card subentry, asserts the
migration back to options, checks the integration page has no subentry grouping or
Add card button, and opens the card through Cards → Edit.

## Cards as subentries, KNX submenu and guided add flow (0.1.30)

- *Superseded by 0.1.31; cards are back in Configure.* **Cards are config subentries.** Room-lighting cards appear under their panel on
  the integration page as **Card** entries. **+ Add card** creates one, the gear icon
  edits it, and HA's own menu deletes it. The KNX relative-dimming routes sit in a
  collapsed **Advanced** section. The Cards item is gone from **Configure**.
- **Migration (entry 1.1 → 1.2)** moves existing cards from options into subentries
  with the same card IDs, names and order. The profile revision sent to the panel is
  computed over the same card list, so it does not change and the panel's cached
  cards stay valid. If any card failed validation, all cards stay in options, where
  they are still read; nothing is dropped. **Downgrading** to 0.1.29 or earlier after
  migration needs the retained pre-deployment options restored, or the cards vanish.
- **Configure** now has five items: **Entities on panel**, **Doorbell**, **KNX**,
  **Account** and **Install & update**. **KNX** opens a submenu with a status line
  (ETS project, detected S7, valid approvals and ready proposals) and **Mappings**,
  **ETS project (shared)** and **S7 device**. Mappings returns to this submenu.
  Importing an ETS project also returns there instead of closing the dialog; it no
  longer writes an options snapshot.
- **Add panel** asks for the name first, then **Copy settings from**, then the
  account. Copies include card subentries with their IDs. After creation HA shows
  the next steps (install, sign in and choose the profile, choose entities, add cards).
- 0.1.29's blocking read of the bundled payload manifest on the event loop is
  fixed: the digest is cached at startup and refreshed off the loop after installs.

Not included: automatic profile binding on the panel. It needs an APK change; the
panel still chooses its profile under Settings → Home Assistant.

Validation: 156 isolated HA tests and both real-frontend browser suites. The
workspace suite now creates a 1.1 entry with a legacy card, asserts HA migrated it
to a subentry, and opens the native Add card dialog.

## Device page: app build, repairs and doorbell entities (0.1.29)

Each panel device gains HA-native entities and Home Assistant repair issues:

- **Dahoam app** (`update`, configuration). It compares the installed APK with the
  build bundled in this integration package by the first 12 characters of their
  SHA-256; the app reports no version of its own. The installed build is read
  during **Check connection** and recorded after a successful install; a rollback or
  recovery clears it until the next check. The entity has **no install action**, so
  automations cannot start an installation. Install from **Configure → Install &
  update**, which keeps its check, suppressed-command validation and separately
  confirmed activation.
- **Doorbell sound** (`switch`) and **Doorbell volume** (`number`, 0–100 %, step 5),
  both configuration entities. They show HA's desired doorbell settings and save
  through the same checked path as **Configure → Doorbell** (current revision, ETS
  evidence and receive route). The `panel_status` attribute shows `pending` until the
  panel confirms. They are unavailable until a doorbell trigger and sound have been
  configured; choosing the trigger and the sound stays in the Doorbell view.
- **Repairs** (Settings → System → Repairs), read-only and rechecked when HA has
  started, when a profile or the shared ETS project changes, and when an installer
  record changes:
  - no Dahoam ETS project, or KNX integration not loaded (once for all panels);
  - S7 not found, or several S7 devices to choose from (per panel);
  - approved KNX mappings that no longer match (per panel, with the entity IDs);
  - an interrupted or failed installation/recovery (per panel, error severity).
  Panels that have never connected (no module inventory) are not checked for S7 or
  mapping issues.

Panel-local settings (display timeout, wake on approach, theme, receiver toggles)
are not yet mirrored to HA; that needs an APK protocol change.

Validation: 153 isolated HA tests and both real-frontend browser suites on a
disposable loopback HA. Deployed to the owner's HA on 2026-11-10 (see findings).

## HA-style panel settings (0.1.28)

**Configure** now lists, in order: **Entities on panel**, **Cards**, **Doorbell**,
**KNX mappings**, **ETS project (shared)**, **KNX device & account** and
**Install & update**, each with a one-line description. Step IDs, stored options
and the workspace views are unchanged; only labels, order and form text changed.

- The panel account is a dropdown of active HA users (system users hidden) with
  **Administrators only** as the empty choice. A stored ID that no longer matches
  a user stays selected as **Unknown or removed user**.
- The unreachable menu-based mapping wizard (`review_*` and `revoke` steps) is
  removed; the mapping workspace remains the only mapping editor.
- The panel device reports manufacturer **GVS**, model **Smart Touch S7** and
  gains a diagnostic **Connected** binary sensor. It is on while the APK holds the
  profile stream, and turns off 30 s after the last stream closes so that a normal
  resubscribe after an invalidate does not flap.
- **Download diagnostics** on the entry returns profile shape, counts, receiver and
  connection status. The account ID is redacted; tokens, hosts and media URLs are
  not included.
- The manifest no longer links to the KNX integration's documentation.

Validation: 148 isolated HA tests and both real-frontend browser suites
(`test_workspace_ha_browser.mjs`, `test_deployment_ha_browser.mjs`) on a
disposable loopback HA. Deployed to the owner's HA on 2026-11-10; the physical
panel's Connected sensor reported on and the AVD profile's off (AVD not running).

## Copy an existing profile (0.1.27)

When adding a Dahoam panel, **Copy settings from** creates an independent copy of
a loaded profile. It retains sync targets, cards, mapping approvals, ETS scene
evidence, permissions, commissioned inventory and the managed doorbell policy
with its own audio-file copy. A supplied non-empty HA user ID overrides copied
permissions. Installation addresses/jobs, receiver sessions and acknowledgements
are independent. Later changes to either profile do not update the other.

Use separate profiles for the physical panel and AVD so their exclusive audio,
camera, LED and bell receivers can remain connected simultaneously. The owner's
AVD selects **GVS S7 AVD**, copied from **GVS Smart Touch S7**. HA stays live;
only the absent KNX module is mocked. Automated UI checks suppress commands;
normal AVD operation enables real HA commands.

## Focused mapping review (0.1.19)

The mapping dialog now uses HA's large desktop width (1024 px instead of 580 px).
A compact object list sits beside one comparison, so changing objects does not
require scrolling through every address table. Search and status filters narrow
the list; **Previous / Next** and the list's arrow keys move through it. Pending
selections remain selected while reviewing other objects. Desktop list and
evidence panes scroll independently; mobile uses compact status/object pickers.
**Select ready proposals** selects only eligible objects matching the current
search/filter. **Submit mappings** still saves the selected batch explicitly. Doorbell and other
settings retain their normal dialog width. Matching and approval rules are unchanged.

## Integrated panel configuration (0.1.18)

Open a panel's **Configure → HA ↔ KNX mappings** or **Configure → Doorbell**.
Both views now live inside Home Assistant's native integration options dialog,
automatically scoped to that panel. There is no mapper dashboard, page route or
second panel selector. Search, address comparisons, batch submission and bell
media uploads remain available. **Back to panel settings** returns to the
Configure menu after changes have been saved or discarded; it never rewrites profile options. See [UI design and the
integration patterns reviewed](INTEGRATION_UI.md).

Version 0.1.20 uses Home Assistant's native media picker for bell sounds, limited
to local MP3, WAV, OGG, M4A, AAC and FLAC media. Folder browsing and direct
uploads are available; the panel still validates the actual file before use.
Version 0.1.20 was deployed to the owner's HA on 2026-11-07. Source and served
frontend resources match the tested package; existing settings/assets are preserved.

## Panel-local doorbell (0.1.17)

**Configure → Doorbell** lets you choose a compatible ETS receive
object, browse local HA media or upload audio, set volume/enablement and save to
the selected panel. Status distinguishes pending configuration from confirmed
panel-local storage. The APK downloads over its existing authenticated connection;
ADB and the audio receiver toggle are not required. The Android bell file picker
is removed. See [doorbell setup, limits and synchronization](DOORBELL.md).

## On-demand S7 camera (0.1.16)

One camera entity on the existing panel device streams only while HA has a live
viewer. Idle thumbnails do not open the sensor. Enable sharing and camera
permission on the S7. See [camera behavior and performance limits](CAMERA.md).

## Physical panel LED lights (0.1.15)

Four RGB button lights and one Ambient ring light are enabled on the existing
panel device, with 30 optional pixel entities disabled by default. They support
RGB/brightness, software transitions/effects and a **Panel default** effect to
restore local policy. Audio receiver enablement is independent. See
[LED controls, state/availability semantics and ambient ideas](LED_LIGHTS.md).

## Panel audio receiver (0.1.13)

Each panel profile now owns an `Audio` media-player entity with a stable unique ID
and device-registry association. It stays unavailable until an enabled APK receiver
connects and supplies a validated playback status. On the APK, sign in, select the
profile and enable **Settings → Home Assistant → Audioempfänger**. One receiver
connection may own each profile; another active connection is rejected.

HA can play HTTP(S) audio or media-source audio, browse HA audio sources, resume,
pause, stop, set player volume and mute. For example, after using the actual entity
ID assigned by HA:

```yaml
action: media_player.play_media
target:
  entity_id: media_player.example_panel_audio
data:
  media_content_type: music
  media_content_id: media-source://media_source/local/example.mp3
```

Media-source URLs are resolved/signed by HA before sending them to the player.
The panel must reach the resulting media URL. The APK never attaches HA bearer
credentials to audio fetches. Playback URLs, signed query strings and tokens are
not stored in the integration's audio state or diagnostic attributes.

The protocol uses `dahoam/audio/subscribe` (protocol 1, profile ID) and
`dahoam/audio/status` (subscription ID, playback state, volume, mute, test-mode,
error and optional command acknowledgement). Receiver events carry bounded audio
commands; they never carry KNX commands. A 45-second status lease and socket
cleanup remove availability and fail outstanding requests. Commands have a
10-second acknowledgement timeout, an eight-command pending limit and no retry.
Acknowledgement means the player accepted the operation; `playing` is reported
separately by Android. Decode/network failures appear as `playback_error`.

Interaction-test mode rejects commands without playing audio. Announcements,
queues and seeking are not advertised. Version 0.1.14 also supplies ETS labels and
one-bit receive-route metadata for the APK’s local KNX bell; this does not create
or approve an HA actuator route. The bell plays a panel-local file without HA. This is an extension of
the integration's earlier read-only profile protocol; audio-output commands are
now supported, while its ETS mapper remains read-only toward actuators.

## Install and select sync targets

1. Run `python3 homeassistant/package.py` and extract the resulting archive from
   `.local/companion/` into the HA configuration directory. Restart HA.
2. Add **GVS Hass Companion** under **Settings → Devices & services**. Open the **panel page → Maintenance** to connect over network ADB and provision the APK/hardware service, then sign in on the panel. See [installation and recovery](../docs/panel-installation.md).
   Panel access defaults to **Administrators only**, including when copying
   settings from a different panel. To use a regular HA user, choose
   **Allow a non-admin panel login** when adding the panel or under
   **Maintenance → Panel access**.
3. Open the **panel page → Show on panel**. This form contains one native HA
   **Target / Add target** field (**Ziel hinzufügen** in German). Mix entities,
   devices, areas, floors and labels in that same field, then save.
4. Selected targets add together. An area/device/label selects all its enabled
   entities, including future entities joining that target. Empty targets select
   nothing. Only exceptions explicitly added inside HA's native target picker
   apply; there are no separate rule lists, category filters or default presets.
5. The S7 ETS individual address is detected automatically when the imported
   project contains one compatible GVS S7. The **KNX** tab shows
   the detected address; with multiple S7 devices, choose from a device picker.
6. In the APK, choose this profile under **Settings → Home Assistant →
   Panel-Profil aus HA auswählen**. The profile controls which entities are
   considered for sync; HA account permissions and supported actions still apply.
   Every selected entity is eligible for HA control subject to these checks.

Version 0.1.5 removes the custom sidebar editor. Migration retains the positive
areas/floors/devices/entities from existing include rules, and removes old
exclusion lists, type restrictions and technical presets. The former "all assigned
areas" rule becomes the current area IDs, visible directly in the target picker;
new areas can be added there or selected through a floor. Rules that only named
an entity type become explicit current entity targets. Account, KNX settings and
mapping approvals remain intact. Existing native target values are not reset.
New profiles start empty. No Android sign-in or local KNX route is changed.

The APK receives only the selected registry rows and states. Registry changes
refresh selected membership, including inherited device areas. This is a sync/UX
preference, not an HA account security boundary. Disabled entities are omitted.
The mapping protocol issues no KNX actuator commands. The separate administrator-only panel installer can install/update the APK and provision its root hardware service after explicit confirmation. Its opt-in audio
entity sends audio playback commands to the registered APK receiver.

## Review KNX mappings

The APK supplies a bounded inventory of local module IDs, names, function codes
and bounds when connecting. Only an administrator connection may replace this
matching evidence; it is stored in HA's `.storage/dahoam.<profile-id>`.

Open the **panel page → KNX → Mappings**. The mapper is scoped to that panel. Every captured KNX object appears once
in the compact object list. Choose an object to compare its HA proposals,
addresses, compatibility issues and saved approval in the adjacent pane. Search
or filter that list by status; **Previous / Next** reviews the matching objects
without a per-object wizard or staging submenu.

Select compatible proposals with their checkboxes, then use the always-visible
**Submit mappings** button. That click persists the reviewed approvals directly
and updates the counts and row statuses in place. Changing tabs does not save pending selections; save or discard mapping changes first. There is no hidden Save
approvals step. Mark an existing approval for removal on its row and submit that
change through the same button. Clear selections cancels unsubmitted changes.
Nothing is written just by selecting a checkbox or previewing an approval removal.

Submission rechecks current ETS/configuration evidence, fingerprints, selected
sync membership, profile/inventory revision and one-to-one assignments, then
writes the batch atomically. Changed, conflicting, unsupported or out-of-sync
proposals cannot be submitted. Extra HA entities do not count as coverage gaps.
Names are labels for review, not evidence for automatic address mapping.
The mapping workspace is admin-only. Mapping review does not issue actuator commands or apply APK
routes directly; updated panels apply compatible approved routes after synchronization, as described below and in the fixed footer.
The native sync-target selector remains unchanged.

Exact approval supports the identified switch, absolute-brightness (including
the S7's DPT 5.001 “Brightness dimming” role) and percentage colour-temperature
roles for compatible light/switch objects. Colour-temperature datatype and bounds
must agree. Passive addresses, unknown functions, missing feedback, ambiguous
slots and partial matches are not approvable.

Scene matching joins S7 scene instances to slots 1.121–1.128 and compares both
the scene address and the 1-based scene number. A scene needs no switch feedback.
The workspace displays scene numbers separately from group addresses.

Under **panel page → KNX → ETS project**, upload the original `.knxproj` and its
password if protected. Dahoam parses and stores its own project and includes
scene details automatically. This is one ordinary project import, without a
separate scene-data file, export utility or per-panel scene setup. The project
is shared by companion panel profiles. The archive and password are not retained.

Version 0.1.11 removes the runtime hook introduced in 0.1.10. It neither wraps
nor replaces HA's built-in KNX importer and never writes its project or device
configuration. Parsing runs on the companion's worker through the xknxproject library;
the resulting project and scene metadata are saved together in the companion's own Store.
Invalid files, passwords or save failures leave the previous Dahoam project and
approvals unchanged. A project change rechecks existing approvals normally.

Existing verified scene data and approvals are retained automatically. Until a
companion-owned project is imported, existing installations can continue reading
HA's parsed project as a fallback. Future uploads through HA's built-in KNX
screen do not extract additional scene details for Dahoam; use the companion's own
**ETS project** entry for mapper project updates. No HA system changes or process
hooks are involved.

The identified S7 application `M-0085_A-0092-12-8192` is supported: P-28 is the
1–64 scene number (default 1), while P-2 is the icon. Names are a consistency
check; neither names nor shared addresses establish scene identity.

Version 0.1.12 adds typed cover, climate and relative-dimming comparisons.
Position covers (functions 12–14) can be approved when the identified S7 application,
complete command/feedback roles, default HA polarity and APK cover adapter 2 agree.
Passive feedback addresses are compared as receive addresses; passive command
addresses, unmatched aggregate feedback and travel-time estimates cannot substitute
for matching direct control/feedback. Stop and stop/slat-step remain distinct.
Step/move-only covers and garage routes (10/11) stay blocked until full-travel
module dispatch is verified. Physical movement has not been tested.

The updated APK converts KNX closure percentage to HA opening percentage for both
position and tilt, including rotary/button controls. Position-capable Open/Close
uses direct position endpoints. The mapper requires the APK's advertised adapter
version, so an older APK cannot acquire these new approvals.

Climate proposals now compare nested absolute-target/setpoint-shift addresses and
heating/cooling/operating modes separately. The captured S7 adjustment uses DPT
9.001; HA's shift uses DPT 9.002 or 6.010 and needs a base-temperature conversion.
Scale/base and bus mode conversion remain unverified, so climate approval stays
blocked rather than treating an equal address as an equivalent command.

Relative dimming DPT 3.007 is recognized separately from DPT 5.001 absolute
brightness. The updated APK supports bounded 250 ms brighter/darker pulses followed
by stop for functions 3/5. Cancellation/disconnect attempts stop before releasing
the connection; no delivery is guaranteed after connection loss. No absolute
brightness feedback is invented. HA 2026.11 KNX light configuration exposes absolute
brightness only, so relative-only channels cannot be approved as equivalent HA
light routes. Media, sensor/display, alarm and 2-bit command routes still need APK
adapters.
YAML entities not exposed by HA's KNX UI configuration store remain unresolved.
See [the entity-type audit](../docs/knx-mapper-support.md) for coverage and blockers.

After approval, the selected panel profile automatically synchronizes and the
updated app imports compatible approved routes after its registry merge. There
is no separate Apply button or confirmation dialog. Updates also apply after
reconnect or manual synchronization. Each mapping is checked for compatibility,
existing assignments and current profile control permission. Nonconflicting approvals apply together; conflicting,
unavailable or unauthorized mappings are skipped and reported while registry
sync completes. Duplicate/ambiguous approval batches are rejected. Retry
synchronization after resolving local conflicts or completing KNX discovery. Old/disconnected profile snapshots
cannot publish a mapping result.

Applying an approved mapping selects direct local KNX control immediately. There
is no additional per-object enable checkbox. The route uses the app's existing
capability, hardware-ownership, protection and interaction-test gates;
revoking an HA approval prevents future imports but does not rewrite a locally
applied route. Edit that route on the panel if necessary. Profile selection
governs HA data/control; local KNX routes operate independently once mapped.

## Protocol and compatibility

Authenticated WebSocket commands on the existing HA connection:

- `dahoam/profiles`: profiles available to the current user.
- `dahoam/subscribe`, `profile_id`, optional `inventory`: subscription with an
  initial `snapshot`, selected `state` updates and `invalidate` events. Empty
  profiles have no state-change listener. Standard `unsubscribe_events` cleans up.
- `dahoam/review`, `profile_id`: administrator-only mapping evidence report.

The KNX review adapter is isolated in `knx.py`. It depends
on `KNX_MODULE_KEY`, `project.get_knxproject()` and
`config_store.get_entity_config()`. These are HA internals, not a promised stable
API. These accesses are read-only. `scene_capture.py` handles only the companion's own
explicit project uploads using HA's public `process_uploaded_file` helper and the
xknxproject reader. It does not intercept file uploads or alter any HA method.
Unsupported versions/project absence are reported without name-based fallback.
The integration targets the 2026.11 API, including `probatio` schemas.

## Validation and remaining deployment

Create an isolated environment under `.local/` with Python 3.14, install
`homeassistant==2026.11.0 pytest pytest-asyncio`, then run:

```sh
PYTHONDONTWRITEBYTECODE=1 .local/companion/venv/bin/python -m pytest homeassistant/tests -q -p no:cacheprovider -o asyncio_default_fixture_loop_scope=function
python3 apps/dahoam-native/build.py
```

The Android build requires the retained keystore and its password environment
variables, as described in the app README. Tests cover combined rules, legacy selection conversion, permissions,
filtered streaming/cleanup, dynamic membership, fingerprints, ambiguity and native atomic mapping
application. They use synthetic data in an isolated host HA runtime, never HA
fixtures on the owner's AVD.

On 2026-11-05 the integration was installed on the owner's HA OS 2026.11.0 and
the **Dahoam AVD Test** profile connected from the AVD with live HA and only KNX
mocked. Its initial selection has eight entities; live review offered two exact
matches and six partial candidate rows, with no approvals applied. HA setup,
options, mapping review, initial filtered sync and the final config check passed.
Broader live state-event coverage and physical actuator behavior remain unverified.
Version 0.1.23 adds an administrator-only network ADB installation workspace.
See [installation scope and validation](../docs/panel-installation.md); physical
upgrade, recovery and normal reboot startup were validated on the owner’s S7
on 2026-11-10. Fresh installation and broader firmware coverage remain unverified. Health entities, automatic
dependency analysis and central layout/button editing remain future increments. No remote publication or firmware/vendor change is part
of this implementation.

### Mapping workspace browser checks

With Playwright installed under ignored `.local/`, run
`PLAYWRIGHT_MODULE=<path-to-playwright/index.mjs> node homeassistant/tests/test_mapping_browser.mjs`.
This uses a temporary loopback server, synthetic records and the real mapping
validation/submission code. It never contacts the owner's HA or AVD. Screenshots
and test logs belong in `.local/companion/mapping-workspace/`. The runner uses
the installed macOS Chrome executable.

### First-run release acceptance

Run this against a retained release archive after packaging it:

```sh
PLAYWRIGHT_MODULE=<path-to-playwright/index.mjs> \
  node homeassistant/tests/test_first_run_ha_browser.mjs <release-version>
```

The check starts disposable HA on loopback, creates a profile through DHCP
discovery, and restarts HA during a simulated connection check. After retrying
and simulating the test-mode install, it checks non-admin inventory reporting,
admin approval, panel mapping sync, and the Doorbell trigger and save flow.
ADB, ETS/KNX and the panel session are synthetic. Screenshots and the result
are written under ignored `.local/companion/first-run/`.

## HA-owned custom cards (0.1.21)

**Panel page → Show on panel → Custom cards** manages typed cards for this panel. The first type,
**Room lighting**, selects an On scene, an Off scene, HA areas containing lights,
a display room and Favorites placement. Area membership is resolved on HA using
entity-area overrides and inherited device areas. Disabled/configuration entities
and explicit exclusions are omitted. Card dependencies join the profile stream;
HA read/control permissions still apply. Existing sync targets are preserved.

The APK caches these definitions for presentation; HA remains their owner. A card
has a stable ID within its profile, surviving renames, placement changes and APK
upgrades. Older APKs ignore the optional `cards` snapshot field. Updated APKs
render the card in its configured room and Favorites. No Lovelace dashboard or
helper entity is required. This is an extensible typed-card collection, not an
arbitrary action/script editor.

Power uses the selected scenes. Actual light feedback determines the toggle:
any on → Off scene; all off → On scene; incomplete feedback → explicit On/Off.
Scene activation never fabricates a persistent state. Brighter/Darker adjusts only
currently lit, compatible lights. Individual HA brightness steps are available
for ordinary dimmers. Optional explicitly reviewed KNX routes use ETS object IDs
(single string, or a list for paired channels), validated against the entity's
absolute brightness configuration and writable DPT 3.007 objects on the actuator.
Only addresses whose writable receiver set exactly equals the selected objects
are eligible; shared room addresses are excluded. A configured invalid route
fails visibly rather than switching transports. KNX sends raw brighter/darker
payloads 9/1 followed by stop 0, with a 250 ms pulse interval after starts. Stop is
attempted on failure/cancellation too; bus delivery and physical response are not
inferred. No automatic command retry is performed.

Details include the light list and a Kelvin control when currently lit lights
support a common range. It sends to supported, currently lit members only.
`dahoam/cards/action` validates profile access, card revision, membership,
permissions and current state on HA; `interaction_test` defaults to true and
returns the selected calls without dispatch. Production callers explicitly send
false. Client disconnection cannot leave a pulse waiting for a client-side stop.

Validation used 113 isolated HA tests, native model/build/signature checks, the
loopback HA transport suite, actual retained ETS/light metadata, live HA profile
and scene dry runs, and an API 27 AVD with live HA and mocked KNX. The native card
was visually inspected and its power action dry-run checked. All seven configured
lights were off during live validation, so lit-member temperature/dimming planning
was covered with isolated synthetic states rather than physical actuation.
Physical panel APK deployment and rendering were verified on 2026-11-08; physical
dimming behavior remains unverified.
Recovery and private configuration/evidence: `.local/companion/room-lighting-20261108/`.

### Bounded dimming execution (0.1.22)

Each KNX target now owns its concurrent start/250 ms/stop lifecycle, independently
of the other targets. A failed target cannot skip another target's stop. Service
data is detached before dispatch. Unexpected execution failures log their
traceback on HA and return a specific card error; profile settings are unchanged.
The native app repeats acknowledged steps while the dim button is held and stops
scheduling on release/cancellation. All 115 isolated HA tests pass, including the
actual KNX service schema/handler with a mocked telegram queue. One separately
authorized physical dim-down test returned success; HA reported brightness
changes for two of five selected dimmers at the follow-up. Sustained physical
response on every channel is not claimed.

## Panel installation (0.1.23)

**Panel page → Maintenance → Install & update** connects directly from HA to network ADB,
checks the supported S7 model/API/SELinux configuration, and installs the APK and
root boot service. It also offers activation, reconnecting to interrupted jobs,
recovery retry and Use GVS app. Installation validates with commands suppressed;
activation is a separate confirmed operation. Sign in on the panel afterwards.
No desktop ADB binary, Supervisor access or additional HA App is required.

`python3 homeassistant/package.py` now includes the existing
`.local/dahoam/build/dahoam.apk`, boot files, fixed-path ARM remount helper, transaction script and SHA-256
manifest. `--apk PATH` selects a different retained-key build.
`--integration-only` explicitly produces a development ZIP without the payload.
APKs and generated archives remain under ignored `.local/`; the reusable source
does not contain a binary or household configuration.

Read [installation, update and recovery behavior](../docs/panel-installation.md)
for supported firmware limits, interrupted-job behavior and validation evidence.
