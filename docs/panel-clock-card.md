# Built-in date/time card

The clock is built into Home and available without adding a Home Assistant
entity or using an add-card button. Its local settings survive HA registry sync
and participate in the normal configuration backup/import.

The everyday card shows a large 24-hour clock, German weekday/date and optional
seconds on the panel's rounded surface with cyan accents. It has no time-source
status caption. Its settings wheel appears only in edit mode.

Long-press the clock to enter Home editing, then tap its surface to hide/show it.
Hidden clocks are dimmed and available again in edit mode: long-press a room to
enter that mode and tap the clock to show it. Choose Fertig to leave editing.
This uses the same stable card identity and panel_layout visibility storage as
other cards. Room and Favorites placements use the same visibility preference.

In edit mode the wheel opens settings for visibility, optional room/Favorites
placement, seconds and time source. Einstellungen → Darstellung → Lokale Karten
also opens these settings, including when the clock is hidden. Hiding replaces
removal; the clock remains built in and recoverable.

## Panel time zone

The clock settings include a searchable **Android-Zeitzone** selector. It
starts with Android's current zone and displays its current UTC offset. Search
by city, region, exact zone ID or the German time-zone name. Selecting a row
changes only the dialog draft; **Speichern** applies the chosen zone. Cancel
leaves the system and all clock preferences unchanged. Explicitly selecting the
current zone also pins that zone. Saving other clock options without choosing a
zone does not change system time settings.

This is a panel-wide Android setting, not a separate card time-zone override.
The S7's existing UID-authenticated helper validates exact installed zone IDs,
requires current hardware ownership and rejects test-mode writes. It disables
only automatic time-zone selection, sets the zone through Android AlarmManager
and verifies both settings. UTC clock synchronization remains unchanged. Failed
writes attempt to restore the prior zone and automatic-zone policy; incomplete
recovery is reported explicitly. No timezone is silently substituted with GMT.
After success the app clears its prior KNX clock sample so it cannot display a
sample from the previous local zone while waiting for fresh feedback.

The zone is stored by Android and survives app restarts/upgrades independently
of configuration exports; the clock does not store a competing copy. Summer and
winter time follow Android's installed time-zone data. If direct saving is
unavailable (for example, an AVD without the S7 helper), the dialog offers the
real Android date/time settings. It does not simulate a successful zone change.

## Time source and limits

Automatic mode (**Automatisch · KNX, HA, Android**) selects, in order:

1. Validated live system datetime feedback with
   `uid=0.1,ofun=0,a01=YYYYMMDD0dHHmmss` (Monday 1 through Sunday 7).
   Readings advance with Android elapsed time and expire after 30 seconds.
2. A valid timezone from the current module session's ETS global configuration:
   `utc`, `summer`, `ustarttime`, `uendtime`. Android UTC supplies the instant;
   the module's offset and custom daylight-saving rules supply local time.
3. Home Assistant's configured `time_zone`, retrieved through the existing
   authenticated `get_config` request on connection. Android UTC supplies the
   instant; the installed region rules supply local time.
4. Android's clock and system timezone.

The settings show the current source and enable the Android timezone selector
when all automatic sources are unavailable. Choosing **Android verwenden** explicitly enables Android time and
its selector even when KNX or HA is available. The everyday card has no source caption.
The settings update while open as feedback expires or availability changes.

Invalid datetime feedback discards the sample. Reinitialization and disconnect
clear session timezone data too; stored object metadata cannot masquerade as a
live timezone. Only the four selected global fields are retained by the clock.
Invalid or incomplete ETS data falls back to Android. ETS rules use the verified
GVS index table and zero-based month/week/weekday convention (week 4 means last).
They do not modify Android's system timezone or the process-wide default.

The clock never sets Android UTC or introduces a new KNX command. Existing
periodic panel-to-module clock synchronization keeps its command and cadence,
formatting Android UTC using the selected ETS, HA or Android timezone.
Received datetime samples are never echoed into that synchronization.
Module feedback does not establish an independent KNX bus time authority.
The model rejects unverified alternative wire formats.

Visible text updates once per second without rebuilding the dashboard. Updates
pause when the Activity pauses or the display is blank; waking refreshes from
current time. Colors follow the panel's light/dark appearance.

Host model checks cover parsing, invalid dates/weekdays, leap days/year rollover,
staleness/disconnect/reset, source choice, default availability, visibility
persistence and HA registry preservation. The initial release passed 72 API 27
layout combinations plus live-HA UI validation with only KNX mocked.
Private rollback and evidence remain under ignored `.local/dahoam/`.

The 2026-11-08 S7 deployment observed valid current-session ETS timezone/DST
metadata (UTC+01:00 at verification), with no fresh datetime feedback in the
post-update sample. The active source was therefore KNX_ZONE. Live HA AVD checks
with only KNX mocked covered fresh datetime priority, in-dialog expiry to ETS,
Android fallback and the explicit Android choice; physical UI validation checked
the actual ETS source and Android selector availability. No physical datetime
feedback or induced physical module-disconnect transition was claimed.

HA timezone IDs must exactly match an installed IANA timezone; missing, invalid
or unsupported IDs fall through to Android without silent GMT substitution.
HA defaults do not write Android system settings. The value belongs to the
current authenticated connection and is discarded on disconnect/server change;
reconnecting retrieves it again. A timezone changed in HA during an existing
connection is picked up on the next reconnect. Explicit Android mode keeps the
user's chosen Android timezone regardless of automatic source availability.
