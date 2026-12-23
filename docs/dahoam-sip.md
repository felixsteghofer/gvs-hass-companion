# Dahoam SIP / intercom

Dahoam has its own native SIP endpoint, independent of Home Assistant and the
original GVS package. Open **Einstellungen → SIP & Türsprechanlage**. SIP is off
by default. Enabling it requires microphone permission and at least one enabled
account. No existing vendor account or credential is copied automatically.

## Physical settings migration — 2026-11-06

The owner-requested AVD settings transfer is complete. The panel now has the
AVD's enabled SIP account, early-media/network/caller settings and encrypted
Access API configuration, including decline synchronization. SIP registration on
the physical panel and a read-only Access reader lookup passed. No call or door
operation was tested. The AVD app remains stopped to avoid a duplicate endpoint;
its saved settings/sign-in are intact. The panel retained its own HA login.

## Home Assistant setup

Open **GVS Hass Companion → Configure → Open panel settings → SIP** as an
administrator. Update both the integration and the panel app. Keep the app
connected to the selected profile and grant microphone access on the panel
before enabling SIP. The tab reads both accounts and the network settings
directly from the panel. Caller rules, door codes and media settings remain in
the native editor.

Use secure connections to HA from both the browser and the panel. A new
password passes through HA during a save. The integration does not persist it
or retrieve saved passwords. Leave the password blank to keep it, or select
**Clear saved password** to remove it. Changing the server, transport or login
requires re-entering or clearing the saved password.

**Save SIP settings** asks the connected app to validate, store and reload
the configuration. No changes are queued offline. After a disconnect, timeout
or local change, reload before editing again. Check registration separately
on the panel. Test mode blocks registration and calls.

## Accounts and network

Two accounts can be configured, each with display name, SIP domain/registrar,
SIP username, optional authentication username and realm, password, transport
(UDP/TCP/TLS), registrar port, optional outbound proxy and registration interval.
Disable registration for a direct local SIP identity. Default account selection
for outgoing calls is explicit in the dial dialog; there is no actuator fallback.
Use the SIP server's actual domain and certificate name for TLS.

Global settings expose local UDP/TCP and TLS SIP ports, optional STUN, ICE, preferred audio codec
(PCMA, PCMU, Opus or G.722) and optional mandatory SRTP media encryption. TLS
certificate and hostname verification remain enabled. Only transports selected
by enabled accounts are opened; TLS-only accounts do not open UDP/plain TCP. TURN and external/cloud
account provisioning are not implemented. Host inputs currently accept DNS names
and IPv4, not IPv6 literals or arbitrary URI parameters.

## Calls

The foreground service owns registration and survives dashboard navigation.
There is no boot receiver. Enabled SIP is restored when Dahoam next starts;
The service requests restart after ordinary process reclamation; force-stop
requires reopening the app. This is not a push-
woken or guaranteed always-on telephone service.

Incoming calls open a full-screen native dialog in the dashboard activity,
keeping its hardware lease and blocking underlying rotary/button actions. The
call screen provides accept/reject controls and a call
notification. Only one call is supported at a time. Calls have microphone mute,
a DTMF keypad and an optional confirmed door-release button. Door release sends
only the configured DTMF sequence to the current established call; it does not
send KNX or HA commands. The default DTMF method is RFC 4733/RFC 2833 telephone
events; SIP INFO is optional. Late notifications and stale screens cannot control
a later call because commands are bound to a per-call identity.

Incoming video is optional and receive-only. The local camera remains disabled;
no camera permission is requested. The optional **Kameravorschau vor dem Annehmen
(Early Media)** setting requests the offered video while an incoming call rings.
It is disabled by default and enabled on the owner AVD. The call stays unanswered;
audio is receive-only and the microphone is explicitly muted until answering.
Answering restores send/receive audio and clears preview muting; video stays
receive-only. Rejection and DTMF restrictions still apply during the preview.
The SDK video-acceptance policy must prepare receive-only video before the initial
183 response so ICE candidates are available; enabling video only in early-media
call parameters was insufficient for the AVD's NAT path.

G3 pre-answer H.264 video was owner-confirmed on 2026-11-06, with runtime
IncomingEarlyMedia, connected video ICE, decoded 960×1280 frames and a muted
microphone. The successful preview test ended by declining; the answer transition
from this final preview build was not separately observed.
The current call UI uses the speaker output.
Settings include ring timeout, ring volume, conversation gain and echo cancellation.
Ringing uses the Android default ringtone. Android's current audio route, stream
volume and focus still affect speaker output. SIP audio focus is provided by the
SDK's Android service and AndroidX media compatibility layer.

Manual answering is the default. Optional automatic answering requires explicitly
listed full SIP identities. A separate option restricts all incoming calls to that
list. Comparison is exact, including the URI scheme and any explicit port. A SIP
From address by itself does not authenticate a door station. Automatic answering
starts the microphone after one second for a listed caller.

## Storage and validation

The entire SIP configuration, including account passwords, is encrypted with a
separate Android Keystore AES-GCM key. It is outside dashboard import/export and
Home Assistant credentials. Editing a saved account shows an empty password field;
leaving it empty retains the password, with an explicit removal checkbox. The
account editor blocks screenshots/autofill. The native engine uses a buffer-backed
configuration with no linphonerc destination; SDK log collection/logcat output is
disabled. No passwords are included in status messages.

Saving reconnects SIP and ends an active call. Disabling stops the endpoint.
Interaction-test mode suppresses registration, outgoing/accepted calls, microphone
use and DTMF. The test flag is shared with the existing app interaction mode and
is rechecked before every call command. Tests never import the owner's GVS SIP
credentials.

The app bundles Linphone SDK 5.4.129 with Android 8.1-compatible shared libraries
for the S7 and AVD. Artifact checksums are in `apps/dahoam-native/sip-lock.json`;
Android audio-focus dependencies are in `media-lock.json`. All downloaded artifacts
remain in ignored `.local/`. The SDK's GPL/commercial licensing is recorded in the
app's third-party notices. No app or dependency was remotely published.

Native model tests validate bounded settings, caller restrictions, URI injection,
DTMF and default opt-in behavior. An emulator-only engine check is available via
`sip_self_test=true` together with `interaction_test=true` at app startup. It uses
no accounts and disables every SIP transport and media endpoint; its bounded
report is `files/sip-engine-check.json`. This check does not verify actual calls.

Live MikoPBX registration and owner-confirmed Mac-to-AVD receive-only H.264 video
were verified on 2026-11-06. The AVD requires ICE on both its SIP settings and its
PBX endpoint; the Docker PBX also needs a reachable LAN ICE host candidate. Without
this, its receive-only video was forwarded to the emulator-private address.
The current private PBX configuration maps the Docker bridge candidate to the LAN
host and must be reviewed if the container address changes. See findings for the
bounded evidence and configuration scope.

The incoming-call alert clears on answer; quiet endpoint/media service notifications
remain as required by their foreground services. Credential-free live media stats
are available with `adb shell dumpsys activity service org.example.dahoam/.SipService`.
Two-way audio, echo cancellation, remote DTMF, G3-originated video and physical-panel
behavior remain separate end-to-end checks. No physical deployment is implied.

SDK references: [Android integration](https://wiki.linphone.org/xwiki/wiki/public/view/Lib/Getting%20started/Android/), [Core API](https://download.linphone.org/releases/docs/liblinphone/5.4/java/org/linphone/core/Core.html), [account authentication API](https://download.linphone.org/releases/docs/liblinphone/5.4/java/org/linphone/core/Factory.html).

## KNX-to-G3 call trigger

An optional **G3-Anruf durch KNX-Klingel** card is available on the SIP settings
tab and beside the local KNX bell settings. Assign the ETS receive route under
System → KNX-Klingel; the local sound can stay disabled. Configure the Access API
origin (`https://host:12445`), Reader ID, API token and optional SHA-256 certificate
fingerprint. The token needs `view:device` for connection checks and `edit:device`
for triggering; no door-unlock permission is needed. Blank token editing retains
the existing secret; changing the origin requires re-entering it. The complete
Access configuration is separately encrypted using Android Keystore and excluded
from dashboard exports. The editor blocks screenshots/autofill.

**Verbindung prüfen** performs a read-only device lookup. **Testanruf starten**
explicitly confirms and triggers the G3's configured recipients, potentially
including mobile phones. Actual KNX indications require a still-valid ETS route,
live module state, a noninitial `1` telegram and normal interaction mode. Identical
UART retransmissions, rapid presses, overlapping API requests and an already-active
SIP call do not generate additional calls. The call pause defaults to 10 seconds
(3–120 configurable). A missing/disabled local bell audio file does not block the
Access action. Closing the owning activity or changing settings invalidates queued
work. No remote call action is armed by default.

The API sends exactly one `POST /api/v1/developer/devices/:device_id/doorbell`
with `{}`. It neither cancels existing doorbell sessions nor overrides the reader's
recipient/directory configuration. HTTPS requests have bounded timeouts/response
size, do not follow redirects and do not retry automatically; an uncertain network
failure must not silently produce another call. Without a configured certificate
fingerprint the normal TLS trust/hostname checks apply. With one, the exact valid
leaf certificate is authenticated by SHA-256 and bound to the configured host;
there is no global trust-all mode. No token or raw API error is logged.

Primary reference: [UniFi Access API reference, §8.4](https://assets.identity.ui.com/unifi-access/api_reference.pdf),
Access 4.0.10+. A private downloaded copy is under
`.local/dahoam/access-api-research/`. The owner AVD is configured with the matching retained KNX receive route and the
Access action enabled; local tone remains disabled. A live API-triggered G3 call
was owner-confirmed, and interaction-test KNX injections were verified suppressed.
Physical KNX-to-G3 operation and S7 deployment remain separate steps.

## Stop ringing across recipients

UniFi Access already stops the other recipient when the owner answers on the
phone or AVD, or declines in the Access phone app; all three paths were live-tested.
For the missing AVD-decline direction, enable **Ablehnen am Panel beendet das
G3-Klingeln überall** and enter the exact **G3 SIP-Absender** shown on its incoming
call. The owner AVD has this configured. The Access API token still only needs its
existing device permissions.

An explicit decline of that incoming caller sends a global reader doorbell cancel.
Answers keep their native Access behavior and ongoing media. Other callers,
remote call endings and ordinary connected-call hangups do not send this cancel.
Test mode blocks it. Pending cancellation is discarded after a new SIP call,
service reload, configuration change or expired dispatch window. It is never
retried automatically. Access's endpoint targets the reader's current ringing
session rather than accepting a request ID, so exact atomic cancellation against
a simultaneous new doorbell request is not available through this API.

All four answer/decline directions between the AVD and Access phone recipient were
verified on 2026-11-06. Physical-panel deployment remains separate.

## S7 Rockchip H.264 compatibility

An owner-triggered G3 incoming early-media call on the physical S7 exposed an
inconsistent decoded size: Linphone reported 240×320 while the Rockchip AVC
decoder output was 960×1280. Reception continued at roughly 18–32 fps. This is
evidence of a decoder size/crop mismatch; it does not by itself establish that
network loss is absent or visually verify a corrected picture.

The SDK's [MediaCodecH264Decoder](https://github.com/BelledonneCommunications/mediastreamer2/blob/master/src/videofilters/h26x/media-codec-h264-decoder.cpp)
already restarts MediaCodec with the dimensions from new SPS parameter sets on
listed Rockchip platforms. The S7's `rockchip`/`rk3326` combination is missing.
`sip.py` enables that existing workaround in the pinned ARMv7 library by replacing
its unique, same-length `rk3368` device-table literal with `rk3326`. This is a
compatibility patch for this fixed S7 build: RK3368 loses its table entry, other
ABIs are byte-for-byte upstream, and no machine instructions or ELF offsets move.
The original SDK archive remains intact. A full input-library SHA-256 and exact
offset/literal guards reject SDK changes until this patch is reviewed. An SDK
upgrade should replace this alias with an upstream RK3326 table entry.

The retained binary's constructor was checked against the upstream exact/weak
device-match behavior. Packaging checks verified that precisely two bytes change,
unknown inputs fail closed, and all other native libraries remain unchanged.
A fresh owner-triggered call after deployment reported 960×1280 consistently
(the initial zero-fps sample followed by reception up to about 31 fps), matching
the hardware output. The stale 240×320 metadata was gone. The owner confirmed the preview is now clean.

## Full-height preview and bell audio focus

The call dialog places status and scrollable call controls beside the camera
viewport, leaving its full height available for portrait video. “Video maximieren”
hides that column; “Bedienung” or a tap on the video restores it. Navigation bars
are immersive, and no image crop/zoom is introduced. Stale-call guards, secure
window flags and the confirmed door-release action are retained.

The physical panel's bell route, selected private clip and enable flag were valid.
Its last saved local bell volume was 100%; Android's speaker media volume was
3/15 and voice volume 4/5, neither muted. Captured events showed local audio
playing before the SIP preview, then pausing when the SDK requested exclusive
audio focus. The separate app SIP ringtone also lost focus. Local bell playback
resumed only after the call ended. Configuration validity alone did not verify
audibility.

SIP now owns one transient audio-focus request throughout ringing, early media
and conversation. The SDK's duplicate focus requests are disabled through its
[documented configuration](https://wiki.linphone.org/xwiki/wiki/public/view/Lib/Getting%20started/Android/#HAudiofocus).
The pinned SDK 5.4.129 has an exception in
`AudioHelper.requestRingingAudioFocus`: disabling native ringing bypasses that
configuration flag. A guarded build-time class patch removes only the four-byte
`iload_1; ifeq` bypass, leaving the config check and all bytecode/stack-map offsets
in place. Full input class/JAR hashes and exact instruction bytes guard SDK
upgrades. All other classes remain unchanged; the retained SDK archive is intact.
`python3 apps/dahoam-native/sip_compat_test.py` checks both SDK compatibility
patches, unrelated members and rejection of unreviewed inputs.

Focus is released on call end/shutdown; external focus loss stops the ringtone
and pauses a connected call. Obsolete focus callbacks cannot affect a new
request. The incoming SIP ringtone uses the enabled local bell clip/volume when
available, otherwise the Android default, while respecting SIP ring-volume zero.
It plays on the voice communication stream, explicitly selects the built-in
speaker through the Android 8-compatible AudioManager speakerphone route, and
owns/restores Android communication mode and the prior speaker setting. The
panel framework lacks MediaPlayer.setPreferredDevice; that API is not used.
The SDK call-service subclass promotes itself immediately on creation/start and
is not sticky, preventing a foreground-promotion timeout during crash recovery.
Answering stops the ringtone while preserving call focus. SIP takes over any
already-playing local KNX bell so it cannot resume late after the call ends.
Standalone KNX ringing and normal HA media playback retain their existing paths.

Physical verification on 2026-11-06: the owner confirmed both the larger video
and the working bell. Logs show the 1140×720 viewport, selected local clip at
volume 1.0 and retained app audio focus during incoming early media. The process
survived the call; ringing/focus were released afterward and normal live panel
connections recovered. The no-core foreground-service recovery test also passed.
