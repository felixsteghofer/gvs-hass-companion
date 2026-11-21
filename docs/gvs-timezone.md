# Original GVS date/time and time-zone behavior

Static inspection of the owner's retained GVS 4.6.4 APK, SHA-256
`8a6958b1bec2b914d26de1b3e223b3d2130a7d640bd79caef34587bcaf9b9edc`.
No GVS launch, settings change, panel access or deployment was performed for this
investigation. Static behavior and historical configuration are distinguished
from live execution below.

## Manual Android setting

The Date/time settings fragment opens TimeZoneSettingsFragment. Its own screen
has a searchable list, Cancel and Confirm. A selection is kept in selectedTimeZone;
Confirm calls DatetimeViewModel.setTimeZone, which updates DateTimeLiveDatas'
time-zone settings value. BroadcastSettingsLiveData forwards that write to the
backing settings-value object. The final setter calls
`AlarmManager.setTimeZone(timeZone.getID())` and catches/logs exceptions.
It observes `android.intent.action.TIMEZONE_CHANGED` for updates.

The stock manifest declares sharedUserId=android.uid.system and requests
SET_TIME_ZONE, SET_TIME and WRITE_SECURE_SETTINGS. This is the privileged stock
path; Dahoam's ordinary app UID instead uses the existing authenticated helper.
A manifest permission request alone is not a new runtime grant verification.

The stock date/time screen disables its manual time-zone button while automatic
date/time is enabled. The underlying automatic-date/time settings binding is
`auto_time`. This differs from Dahoam's independent manual-zone selection, which
leaves network clock synchronization unchanged and disables only auto_time_zone.
The reviewed manual stock setter itself contains no auto_time_zone write.

Evidence:

- Manifest: `ev_ca62a33460dcf9e2e992a189271ac1b6f47c2c88b19acdb13cf624b01a314daa`.
- Picker/Confirm: `ev_0a0648588de6687ab2bbeb27f7a1c230df842a7fc8511ad98bbd5b79c9580da6`,
  `ev_a11f95f3af1d97eeecc209fbe900432a026ad90fda27d7590f87be639e4329f9`.
- ViewModel write: `ev_3931235674b6874e01e71d22d5795053bce591c9212bdee147ba0481b4584304`.
- Settings-value forwarding: `ev_489c15d1a49153403413e31cb7b107697b9ef0ec0a158702bcaca3e4d4148edd`.
- Automatic-mode UI gating: `ev_31b13172cbf92c7b3a1c102fd7d4de048f7dad7f6238b0c6fdeb79c0ac07ec89`.
- The anonymous backing setter was unavailable through REA's class lookup. Retained
  classes4.dex matches the APK member byte-for-byte. DEX code at 0x4185d0 invokes
  method index 0x63 at 0x41860c; the exact APK method table resolves it to
  android.app.AlarmManager.setTimeZone. The broadcast construction is at 0x418630;
  auto_time binding construction is at 0x418018. These are direct DEX observations,
  not decompiler Java or runtime observations.

## App-specific configured zone

GVS separately constructs a SimpleTimeZone from configured data and calls
`TimeZone.setDefault(stz)` plus appTimeZoneLiveData.setValue. This changes the
GVS process's default zone; it does not call AlarmManager or change Android's
persist.sys.timezone on that path.

Initialization observes saved home-location configuration. Valid UTC-offset and
DST configuration there sets the process zone and marks hasSetConfigByServer.
On module initialization, ETS is used as the fallback when that flag is false.
The ETS path reads the module's time-zone index and DST start/end configuration.
The fixed table maps index 15 to UTC+01:00, labelled Amsterdam/Berlin/Bern/Rome/Vienna.
It creates a GMT+01:00 SimpleTimeZone and applies configured start/end rules.
It is not simply an IANA Europe/Berlin system setting.

After configuring the process zone, GVS determines whether daylight saving is
currently active. If the module's DST flag is enabled, it sends that active/inactive
status to the module. Tick/time-change observers send subsequent status changes.
This is separate from receiving a live KNX date/time value.

Evidence:

- Configuration precedence and initialization:
  `ev_9542fc86d6fe8afa53d693eb786bf38d6272a8d06c0b3faf43dcb06bd9f83cc1`.
- ETS table/index mapping:
  `ev_99099d959341e389299d84198068240123cad5c20a78b64a3d5dd6053af36f7c`.
- DST rule parsing:
  `ev_c77760f81fb1b8357e73467f5d295188437ce6c4471c2663937746565055415c`.
- Process-local default and initial DST notification:
  `ev_979f4a27ddf050fae1ff41764f7abc10a26d8c53966a091181ba64f46bfd276c`.
- Subsequent DST observation:
  `ev_af5e860b1aed9f00ed4953ed13a59bb3434bcb311a8ad85cb71826616a9d7890`.

## Retained owner configuration and interpretation

Two retained module-discovery captures contain only these relevant fields:

| Field | Retained value | Interpretation in the reviewed GVS code |
| --- | --- | --- |
| utc | 15 | Central European base offset, UTC+01:00 |
| ustarttime | 2:4:6:02:00 | Last Sunday of March at 02:00 |
| uendtime | 9:4:6:03:00 | Last Sunday of October at 03:00 |

The month is zero-based; week 4 means the last week, and weekday 6 maps to Sunday.
These are historical configuration observations, not a fresh commissioning read
or proof of the current module DST-enable flag. The configured rules are consistent
with Central European time and European daylight saving.

This provides a plausible explanation for GVS being able to show local time even
while Android was set to Asia/Shanghai: the app can apply its own configured zone.
Which home-location configuration actually took precedence in the owner's last
GVS session was not inspected, and its prior on-screen time was not observed in
this investigation. The configured zone/DST fields do not establish availability
of dynamic KNX date/time feedback; the earlier bounded receiver check remains
separate evidence.

Private method Evidence, exact DEX verification and selected historical fields
are retained under ignored `.local/gvs-timezone/`. An initial provider class-search
inventory validation failed; focused method inspection and exact DEX verification
answered this scoped question. No complete whole-app audit is claimed.
