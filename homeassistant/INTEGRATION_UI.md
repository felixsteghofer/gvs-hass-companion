# Panel configuration in Home Assistant

## Native Home Assistant controls (0.1.43)

The current panel page uses `ha-card`, `ha-tab-group` / `ha-tab-group-tab`,
`ha-button`, `ha-icon-button`, `ha-input`, `ha-select`, `ha-checkbox`, `ha-switch`,
`ha-slider`, `ha-alert` and `ha-dialog`. Existing entity/card forms and the media
browser remain HA selectors. Buttons use HA appearances rather than custom paint;
card borders, typography, colors and control focus states follow HA's theme.
The helpers operate only inside the companion's own elements. No global frontend
loader, DOM patch or additional frontend library is installed.

Control contracts were checked against the installed frontend 20261028.4:
text inputs use `accessible-label`, selects take option arrays and emit `selected`,
and newly rendered checkbox/button focus waits for their `updateComplete`.
Confirmation dialogs retain the safe default on Cancel, Escape or scrim dismissal.
The actions now say **Use gvs-hass-companion-app** and **Use gvs native app**.

KNX evidence tables/object rows and installer/checklist progress remain specialized
layouts using HA theme tokens. The progress component is not registered on the
installed frontend's initial panel route; no private bundle imports are added.
Native HA controls are frontend internals, so future frontend releases still need
a compatibility check. No backend schema, profile or approval migration is needed.

The real-HA browser suites cover native controls, mapping submission and preserved
drafts, media navigation, card/target save and reload, canceled installer actions,
mobile tabs and HA's menu button. The small standalone validator fixture supplies
explicit DOM stubs for HA controls; its screenshots are not evidence of HA styling.
All test instances and media are synthetic on loopback. Private evidence stays under
`.local/companion/`.


As of 0.1.40, all editing is on the admin-only panel page at
`/dahoam/<entry-id>`. Configure offers one link to that panel, and the device
page links to the same destination. Editors load only when their tab opens.
HA Updates remains a shortcut to the shared installer transaction.

The notes below record the earlier options-dialog design, superseded by the
[panel page](README.md#one-configuration-surface-0140). The custom options-field
loader is no longer registered or shipped; its host remains only in isolated
browser test fixtures.

Companion 0.1.18 moves mapping review and Doorbell into the selected panel's
native **Configure** options flow. The normal menu now offers Entities to sync,
HA ↔ KNX mappings, Doorbell, Panel connection settings and ETS project. Mapping
and bell views use that entry's profile ID; they do not fetch a profile list,
choose a default profile or change the browser location. The old
`/dahoam-mapping/<profile-id>` custom panel is no longer registered.

Version 0.1.19 uses HA's large dialog preset for mapping review: 1024 px on a
desktop, bounded by HA's own viewport rules. The selected panel's object list is
shown beside one comparison. Search/status filters, Previous/Next and keyboard
navigation let the owner review objects without scrolling through all tables.
Selections and approval-removal drafts survive navigation and filtering. Bulk
ready selection affects only objects in the current search/filter. The
list and evidence panes scroll independently on desktop; mobile uses compact
native status/object dropdowns and one comparison. Returning to the menu or
opening Doorbell restores the dialog's original width.

Version 0.1.28 renames and reorders that menu (Entities on panel, Cards,
Doorbell, KNX mappings, ETS project (shared), KNX device & account, Install &
update) and adds HA's per-option menu descriptions. Step IDs are unchanged.

## Integration patterns reviewed

- [Home Assistant options flows](https://contributors.home-assistant.io/core/integrations/options-flow/)
  provide entry-scoped configuration dialogs. This is the appropriate home for
  the existing sync-target picker, account settings and ETS upload.
- [ZHA device bindings](https://github.com/home-assistant/frontend/blob/20261028.4/src/panels/config/integrations/integration-panels/zha/zha-device-binding.ts)
  keep protocol-specific configuration within integration/device management.
  Dahoam follows the same contextual principle: the selected panel supplies the
  identity, rather than asking for it again in a separate workspace.
- [Matter lock management](https://github.com/home-assistant/frontend/blob/20261028.4/src/panels/config/integrations/integration-panels/matter/dialog-matter-lock-manage.ts)
  uses a focused dialog for a richer device task. Dahoam likewise retains its
  evidence comparisons and audio-selection controls inside a configuration dialog.
- [KNX](https://www.home-assistant.io/integrations/knx/)
  uses a dedicated integration panel for broader project/entity management.
  Dahoam's panel-specific mapping task does not need that additional destination.

These are design references, not a claim that those integrations use Dahoam's
custom form-field implementation.

## Implementation and compatibility

HA's standard selectors cannot render the existing per-role address comparisons,
batch approvals and bell transfer status together. A small `WorkspaceSelector`
therefore serializes a `dahoam_workspace` form field. Its matching
`ha-selector-dahoam_workspace` web component is registered through the public
`frontend.add_extra_js_url` module mechanism. It embeds the existing editors;
there are no integration-card overrides, global DOM searches, global click
interceptors, iframes or frontend patches.

The field follows only its own composed ancestors to the containing `ha-dialog`
and sets its public `width` property to `large` for mappings. It restores the
previous value when detached. This uses the dialog's
[documented width preset](https://github.com/home-assistant/frontend/blob/20261028.4/src/components/ha-dialog.ts)
without changing other dialogs or HA's mobile/fullscreen behavior.

The custom selector dispatch behavior was checked against
[HA frontend 20261028.4](https://github.com/home-assistant/frontend/blob/20261028.4/src/components/ha-selector/ha-selector.ts),
the version pinned by HA Core 2026.11.0. Custom selector rendering is a frontend
implementation detail, so a future HA frontend update needs a compatibility
check. Standard menu/form behavior remains owned by Home Assistant.

The field reports pending/saving state to HA's form. **Back to panel settings**
refuses pending edits or an in-progress save; use **Submit mappings**, **Save to
panel** or the view's discard control first. Pending state fails schema validation,
so HA displays the warning without recreating the editor or losing its draft.
Closing with the native cancel button follows HA's usual form behavior. Returning
to the menu does not update entry options: an older dialog cannot overwrite a
newer mapping, sync selection or connection setting. Mapping writes
continue through the existing administrator-only atomic validator. Doorbell
writes retain the existing administrator, revision, inventory and ETS checks.

There is no data migration, APK change or change to mapping compatibility,
approval storage, sync targets or panel synchronization. Frontend modules and
the integration manifest use version 0.1.20. An integration update requires an
HA restart and a frontend refresh to load the new module and translations.

## Native bell media picker (0.1.20)

Doorbell uses HA's `ha-selector` with a media selector, which loads the native
media picker and its dialog. Its MIME allowlist covers MP3, WAV, OGG, M4A, AAC
and FLAC, including Python/HA aliases such as `audio/mp4a-latm` for M4A.
Folders remain browsable. Video, images and other audio MIME types are hidden.
The local picker's `show-dialog` parameters start navigation at
`media-source://media_source` with `minimumNavigateLevel=1`. Streams, radio,
TTS and other providers are outside that navigation boundary because the bell
requires a downloadable local file. No global event handlers or HA component
patches are installed. See the pinned [native picker implementation](https://github.com/home-assistant/frontend/blob/20261028.4/src/components/ha-media-item-picker.ts)
and [dialog parameters](https://github.com/home-assistant/frontend/blob/20261028.4/src/components/media-player/show-media-browser-dialog.ts).

Selection changes only the draft; cancellation retains the pending sound.
Status polls with unchanged revision/evidence preserve the picker and its
callback. Upload remains available. The existing backend verifies local source,
file size and audio type; the panel still validates actual decodability and the
two-minute duration before replacing its working configuration. MIME filtering
cannot establish codec support or duration. No playback occurs when selecting.

## Local validation

The existing mapping and Doorbell browser suites use synthetic records and the
real mapping validator. `test_workspace_ha_browser.mjs` additionally starts a
disposable HA Core instance on loopback and opens its installed frontend in
Chrome. It verifies the actual native Configure dialog, scoped submission,
preserved drafts after validation errors, menu navigation, Doorbell, the native
target picker, mobile layout and absence of the old panel route. The real media
picker check covers all six audio formats, rejection of video/images/AIFF,
folder/back navigation, local navigation boundary, selection, cancellation and
status polling while open. Test media is synthetic and is never played.

Use the existing Python 3.14 HA environment with the requirements pinned by the
installed frontend and built-in base integration manifests, plus Playwright:

```sh
PLAYWRIGHT_MODULE=.local/companion/selection-editor/browser/node_modules/playwright/index.mjs \
  node homeassistant/tests/test_workspace_ha_browser.mjs
```

The server uses synthetic mapping evidence and no KNX gateway or owner HA
connection. Runtime storage, generated test authentication, screenshots and
browser artifacts stay under ignored `.local/companion/integration-ui/`.
