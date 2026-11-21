# Panel-local doorbell (0.1.17)

Open **GVS Hass Companion → Configure → Open panel settings → Doorbell**. The editor is on
the panel page and already scoped to that panel. Choose the KNX receive object, browse Home Assistant's
local media folders or upload audio from your browser, set the bell volume and
enable setting, then **Save to panel**. Saving never plays sound, initiates an
Access/SIP call, sends KNX writes or programs the module.

If no trigger is available, the editor shows the next KNX setup step beside the
picker. Sound selection becomes available when an eligible receive object is
found. You can still turn off and save an enabled bell if its configured trigger
becomes unavailable.

Only identified communication/write-enabled DPT 1.001 **Switch, status** receive
objects on S7 function 2 are eligible. The new selector requires exactly one
receive address on the object: the UART supplies object identity, not the
originating group address, so several addresses on one object cannot be
independently filtered. Commission missing addresses in ETS and synchronize the
panel. No HA switch entity, actuator approval or sync-target inclusion is needed.
An existing KNX-triggered Access door-intercom call uses this same receive route;
changing the route also changes that trigger. Saving itself never starts a call.

Companion 0.1.20 uses Home Assistant's native media picker, filtered to MP3,
WAV, OGG, M4A, AAC and FLAC audio MIME types. It starts in local media and
supports folders/back navigation; video, images and other audio types are hidden.
Choosing a sound edits the draft only. Closing the picker retains the draft;
use **Save to panel** to apply it. Codec and duration checks remain on the panel.

Home Assistant keeps an immutable private copy of the selected sound, including
when it was selected from Media. Subsequent source-file changes do not replace
the bell silently; select the source again and save to update it. Only local HA
media files are offered; streams and other integrations' remote media are not
supported for offline bell storage. Uploads and media files must be nonempty
audio files up to 16 MB. Android additionally checks audio presence and duration
(up to two minutes) before applying the configuration.

The selected APK profile synchronizes over its existing authenticated dashboard
WebSocket, independently of the optional audio receiver toggle. One panel
connection owns each profile's bell, with a 45-second status lease. Downloads use
48 KiB chunks, one request at a time, with session/profile/revision checks,
bounded waits and SHA-256 verification. Disconnect, profile changes or a newer
configuration abort an obsolete transfer. Failed transfers retry after a pause;
no sound or actuator command is retried. A single AtomicFile settings commit
follows validation; previous working settings and sound remain until then. Old
working sound files are retained locally for recovery.

- **Pending:** HA saved the desired settings; the panel has not acknowledged
  local storage yet. An offline panel picks them up after reconnecting.
- **Saved on panel:** the panel acknowledged the committed revision, file
  presence and compatible local route. The acknowledgement survives HA restarts
  and panel disconnects; connection status is shown separately. A later panel
  report of missing/changed settings clears it. This does not prove audible output.
- **Error:** transfer/storage, unsupported audio or unavailable route prevented
  application. The previous working configuration remains stored; an ETS change
  can independently block that old route through the existing safety check.

The panel ordinarily checks every 15 seconds; a successful apply reports back
immediately. The workspace refreshes status every five seconds without changing
unsaved drafts. Concurrent HA edits and changed profile/inventory/ETS evidence
are rejected at save time. Configuration editing and file selection are
administrator-only; panel polling/downloads require the profile's authenticated
user. Full file paths and HA credentials never enter this protocol.

Before the first HA save, existing panel-local bell settings remain unmanaged
and unchanged. Once managed for the selected profile, the panel displays the
sound/settings and directs edits to HA. The Android bell file picker is removed;
existing sound files/sign-in remain intact. Dashboard configuration backup
import/export remains separate and still uses its existing document workflow.

The bell runtime is unchanged: individual live 1 indications restart playback;
0, initial state and immediate UART retransmissions do not ring. It runs without
HA/network while the panel app has exclusive KNX access. Interaction-test mode suppresses sound and
Access triggers; configuration transfer itself is allowed in that mode.

HA stores settings in `.storage/dahoam.bell.<profile-id>` and the current sound
under `.storage/dahoam-bell-<profile-id>/`. Include both in backups. They are
separate from mapping approvals and the panel's dashboard JSON export.

The new endpoints are `dahoam/bell/get`, `dahoam/bell/save`,
`dahoam/bell/poll` and `dahoam/bell/chunk`. The native app retains compatibility
with older companion versions: an unsupported bell command leaves existing
bell settings untouched. Install the updated integration and restart HA to make
the new workspace/protocol available, and upgrade the APK in place with the
retained signing identity to enable panel synchronization.
