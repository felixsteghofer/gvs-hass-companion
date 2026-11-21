# NextFloor Native for the GVS S7

A small native Android/OpenGL ES viewer for the existing NextFloor integration.
The room geometry and entity mappings come from NextFloor; the integration and its
editor remain the source of truth. No Home Assistant configuration changes are required.

## Implemented

- NextFloor-style collapsible left rail with live-plan floor previews, elevation
  ordering, cyan selection and an **Alle Etagen** building overview on every cold start.
- Combined building rendering at the configured floor elevations, with optional
  exploded storeys. Tap a floor in the overview to open it.
- Roof sections and solar panels from the live plan. Selecting a floor smoothly
  lifts/fades the roof and other floors while the camera fits the selected floor;
  selecting a room animates the camera closer. Interrupted transitions resume from
  their current position. Roof visibility and animations are settings.
- Native blind slats and sectional garage doors at their mapped openings. Tap their
  percentage badges for controls. Blinds support position and slat-angle sliders
  when advertised by HA; the current garage entity supports Open/Stop/Close only.
  Surfaces interpolate between reported positions, without inventing travel times
  or unreported positions.
- All floors in the supplied building JSON, room labels, cutaway walls, openings,
  and simplified furniture. Ground-plane polygons support concave outlines.
- One-finger orbit/tilt, two-finger pan/pinch zoom, double-tap reset, top-down mode.
- Room selection and native entity detail/control panels. Light/switch/fan power,
  light brightness, supported cover actions/position, and climate setpoints.
- Direct light control: tap a lamp marker on an individual floor. The app sends an
  explicit on/off command from the known live state, blocks duplicate pending taps,
  and waits for actual HA state feedback before changing the displayed lamp state.
  Unknown/unavailable/offline states cannot send a command. A missing confirmation
  clears the pending indicator after seven seconds; no command is automatically retried.
- Contextual room inspector, custom rounded controls, dark/cyan styling and a
  settings dialog. Sign-in, GVS return, room labels, exploded floors and diagnostics
  live in settings; technical render statistics are hidden by default.
- Home Assistant OAuth sign-in with PKCE, encrypted refresh-token storage using
  Android Keystore, WebSocket reconnection, live states, and NextFloor plan updates.
- Area membership resolved from the live entity/device registries. Commands use
  entity IDs and are sent only following a user interaction while connected.
- Cached plan preview is explicitly labelled offline. No fake entity states.
- GVS return action in settings; no launcher replacement, boot takeover, or firmware changes.

The renderer uses the platform OpenGL ES API directly. Only the sign-in screen uses
the existing WebView; the floor viewer and controls do not. It renders on demand,
not continuously while idle. The APK has no native ABI-specific libraries.

## Build on this Mac

Requires Python 3.9+, JDK 21 and the Android SDK licence terms applicable to the
downloaded Google build tools. Apple Silicon also needs Rosetta for the macOS SDK
executables. No global SDK or Gradle installation is performed.

```sh
python3 apps/nextfloor-native/prepare.py
python3 apps/nextfloor-native/build.py .local/rea-gvs-s7/building-storage.json
python3 apps/nextfloor-native/test.py .local/rea-gvs-s7/building-storage.json
```

`NEXTFLOOR_JDK` overrides `/opt/homebrew/opt/openjdk@21`. `NEXTFLOOR_WORKDIR`
overrides `.local/rea-gvs-s7`. Tools, private plan, signing key, APK and generated
files stay in that ignored workspace. `prepare.py` downloads pinned files over
verified TLS and checks their hashes. Android archive SHA-1 values are from Google's
SDK repository metadata. Java dependency SHA-256 values are pinned locally.

The plan input can be NextFloor's building document, a backup's `building` member,
or a read-only HA storage snapshot. Do not edit HA storage. A real house plan is
bundled in this device's prototype APK, so keep that APK private. The reusable source
contains no house data or credentials.

This is a **debug-signed prototype**, with backup disabled. Keep the local keystore
to install updates without clearing app data. Production hardening should remove
debuggable mode and use a dedicated release signing key.

Set `NEXTFLOOR_KEYSTORE_PASSWORD` in your local environment before building;
`NEXTFLOOR_KEY_PASSWORD` defaults to the same value. Restore the retained keystore
if it is missing; the build does not generate or replace signing identities.
The redacted source uses `org.example.nextfloor`, a separate application ID from
the original private installation. Updates require both the original application
ID and signing identity; the generic build does not replace that installation.

## Install and use

```sh
adb connect panel.example.invalid:5555
adb -s panel.example.invalid:5555 install -r .local/rea-gvs-s7/native-build/nextfloor-native.apk
adb -s panel.example.invalid:5555 shell am start -n org.example.nextfloor/.MainActivity
```

The initial view shows the whole building and renders the imported plan without
credentials. Open **Einstellungen** using the gear, choose **Bei Home Assistant
anmelden**, enter your HA base URL, and sign in on the panel. No server address is
preconfigured. `https://ha.example.invalid` is a documentation placeholder. TLS verification
is never disabled by the app. The callback uses `http://localhost:55882/callback`,
intercepted inside the login view, with random state validation and PKCE S256.
The app receives its own login credentials; it never uses the MCP access token.

After sign-in, it reads `nextfloor/building/get`, subscribes to
`nextfloor/building/subscribe`, reads live state/service/registry data, and subscribes
to state changes. Visual changes rebuild only affected cached meshes; nonvisual sensor changes do
not wake the renderer. Camera, floor, roof and position animation use GPU transforms.
The app disconnects while in the background and refreshes credentials on return.
Editing remains in NextFloor's HA editor. No `building/save` is issued by this app.

## Rollback

Open the gear and choose **Zur GVS-Oberfläche wechseln**. Android Back closes the
room inspector, returns from a floor to the building, then returns to GVS. Alternatively:

```sh
adb -s panel.example.invalid:5555 shell monkey -p com.gvs.touchpanel -c android.intent.category.LAUNCHER 1
```

To remove the prototype and its private cache/token, run:

```sh
adb -s panel.example.invalid:5555 uninstall org.example.nextfloor
```

Removing the app erases its on-device credentials, but does not revoke the HA
refresh token server-side. Revoke the app's session in your HA profile as well.
The GVS package, Android settings, firmware and NextFloor configuration are unchanged.

For the 0.3.0 animation/cover update, the previous 0.2.0 APK and source are privately
retained under `.local/rea-gvs-s7/animation-update/`. The exact APK rollback (preserving app data) is:

```sh
adb -s panel.example.invalid:5555 install -r -d .local/rea-gvs-s7/animation-update/nextfloor-native-before.apk
```

The `-d` flag is allowed here because this is a debuggable prototype and the saved
APK is signed by the same retained local key. No production/vendor package is downgraded.

## Validation and limits

On the GVS S7 (Android 8.1/API 27, Mali-G31), the initial 0.1.0 ground floor scene with
2,032 triangles measured 295 frames over 5,017 ms: **58.8 fps**, with a mean
GPU-synchronized draw duration of **13.46 ms** during an automated camera rotation.
After authentication and the camera-fitting update, the upper-floor scene with
1,526 triangles measured 281 frames over 5,009 ms: **56.1 fps**, with a mean
GPU-synchronized draw duration of **13.89 ms**. This is a short prototype benchmark,
not a guarantee for all scenes or sustained use.
Initial preview process PSS was approximately 22 MB before opening login WebView.
All supplied room polygons and synthetic/reversed/concave cases passed the
host-side area/triangulation checks. APK signature verification and installation passed.

During the 0.2.0 UI iteration, the combined building with 4,852 triangles measured
234 frames over 5,028 ms: **46.5 fps**, mean GPU-synchronized draw **17.60 ms**.
Removing an editor-only grid helper afterward does not add geometry. The 0.2.0 APK
was installed, stayed authenticated, and opened all floors by default. Expanded and
collapsed navigation, overview-to-floor picking, room picking, settings rendering,
modal dismissal and context panels were checked on the actual panel. Android's
SurfaceView/dialog compositing issue is handled by freezing the GL surface into a
native bitmap while a dialog is open and restoring live rendering on dismissal.

The host tests additionally check shared-storey/exploded elevation transforms,
lifted mesh vertices, valid light targets including LED strips, and known-state
on/off command selection. A device-side interaction test identified
`light.example_one` → `turn_off` and `light.example_two` → `turn_on` from actual lamp
marker taps, with commands suppressed during those checks.
The owner then tested normal mode on the panel and confirmed that tapping a lamp
switched the physical light and updated its icon from live Home Assistant feedback.

For safe interaction validation, launch a fresh activity with `--ez interaction_test
true`. The status badge explicitly says **Interaktionstest · keine Befehle**. All
app controls then log intended commands instead of sending them. Stop/relaunch with
`--ez interaction_test false` for normal operation; the mode is not persisted.

Start a fresh activity with `--ez benchmark true` to run the five-second test.
Results appear under the `NextFloorPerf` log tag. It changes only the viewer camera.

The 0.3.0 whole-building scene includes the supplied roof sections, solar modules and
cover models. A five-second rotating-camera test measured
229 frames in 5,000 ms: **45.8 fps**, mean GPU-synchronized draw **15.16 ms**,
6,478 triangles, **zero buffer uploads and zero floor rebuilds** during the test.
Host tests cover interruptible/settling tweens, roof continuity/finite vertices,
actual solar-module counts, cover geometry and unknown-state guards. On-device
checks exercised position, tilt and stop controls in command-suppressed test mode;
physical blind/garage movement is not claimed as tested.

Furniture is deliberately simplified. Imported mesh packs, photographs, particles,
weather, shadows, advanced lighting, plugin scripts and complete editor parity are
not implemented. Roof rendering supports gable, flat, pent and parapet sections; complex hip or
mansard roofs, dormers and custom cutouts are not reproduced. Contact swings and
custom wall styling remain simplified. Entity
controls are limited to the domains listed above. There are no lock, alarm-disarm
or arbitrary-script controls. Some entities may require additional permission.

Owner sign-in, live plan retrieval, entity states, room control rendering and
refresh-token persistence across reinstall/restart, all-floor rendering and the
GVS return button were verified on the actual instance. Notebook-driven interaction
checks suppressed device commands; the owner separately confirmed physical lamp
switching and live icon updates in normal mode. Do not describe cached preview data as live.

The GVS application was observed bringing itself to the foreground during testing.
This prototype does not disable that existing behavior; persistent kiosk operation
requires a separate decision about the vendor application's foreground management.

## Sources and dependencies

- [NextFloor](https://github.com/therealMRBK/NextFloor): JSON model and WebSocket
  protocol reference. NextFloor remains separately installed and MIT licensed.
- [Home Assistant authentication](https://developers.home-assistant.io/docs/auth_api/)
  and [WebSocket API](https://developers.home-assistant.io/docs/api/websocket/).
- OkHttp 3.14.9 and Okio 1.17.2, Apache License 2.0. Their licence and dataset notice
  are bundled in the APK's `assets/licenses`. The host-only tests use JSON-java
  20240303; Android's built-in `org.json` is used in the app.
