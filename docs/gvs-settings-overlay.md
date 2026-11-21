# Stock GVS swipe-down settings — 2026-11-06

Read-only static inspection of retained `com.gvs.touchpanel` 4.6.4 APK,
SHA-256 `8a6958b1bec2b914d26de1b3e223b3d2130a7d640bd79caef34587bcaf9b9edc`.
Complete focused REA responses are retained privately in
`.local/gvs-settings-overlay/static-evidence.json`.

## Observed in shipped code

- `MainActivity.dispatchTouchEvent` passes input to
  `ShortcutSettingDragHelper.shouldInterceptTouchEvent` before ordinary dispatch.
  Evidence: `ev_f011e68048de4cea533a67f06ef3258dae6c198bf603cdc7e564bb190beed4d9`.
- The helper uses a top-edge region (constructor fallback 20 dp; the actual
  caller may override it), Android touch slop and `VelocityTracker`. It changes
  the view's expansion during dragging. On release, slow drags settle according
  to the halfway point; sufficiently fast drags settle according to direction.
  Fully expanded content receives touch events. Evidence:
  `ev_39e6e54426d19cdaee76b107532d1302278b83f239ee9c986d0dabdd2a3731a6`,
  `ev_37b1bd18f595daa657f4cc3825e9e60f6a68ed17074a6000edd65f583fde1ab9`.
- `ShortcutSettingsFragment.onViewCreated` binds a RecyclerView of shortcuts,
  clock/date, brightness slider and system-volume slider to GVS view models and
  LiveData. Evidence:
  `ev_2c3ac1cd00074b3940f44da6263d6da85bc62d0e6ce7bf536fa605307a1f516b`.
- `ShortcutSettingsViewModel` initially constructs Wi-Fi, Bluetooth, proximity
  sensing, automatic brightness, sound mute, microphone, cleaning mode and
  settings items. This is the initial list, not a runtime visibility inventory.
  Evidence: `ev_11b4878719e026882a6308c3d1baa963ce8b24d30fbc3dde244c355f01722725`.
- Click handlers call GVS Wi-Fi/Bluetooth/brightness models, write GVS proximity
  and mute preferences, and route to cleaning/settings screens. Some additional
  switch cases exist; their presence does not establish visible options.
  Settings navigation may require the configured password. Evidence:
  `ev_08bf347379efb29d4e0d2eee4afc8f35425b4a962779fd45f09dbbc4c7ff09b0`.
- The inspected manifest declares SettingsActivity/MainActivity without an
  exported entry point; the launcher/Home entry is SplashActivity. The inspected
  MainActivity.onNewIntent handles page navigation, not a shade-open request.
  Evidence: `ev_811cea996ef7a8378f00bc3c9de4e98938efcbd8dcbe41f254a908485ec572fe`,
  `ev_8cb49338a9c7d7afab169033a576a508911431b6d230a012823813a3306030ba`.

## Reuse assessment

The inspected path is an in-app shade, not Android's notification shade or a
standalone exported overlay. No supported external shade API was established by
this focused inspection. Embedding its fragment would require porting GVS
resources/models and dependencies; displaying the original UI would retain its
vendor behavior and options. Removing options in that APK would be vendor-app
modification, whose compatibility and complete configuration recovery remain
unverified.

Recommended implementation is a Dahoam-owned pull-down with the same interaction
pattern, connected to Dahoam's existing display/audio/settings ownership. Suggested
controls are brightness/automatic brightness, audio volume, cleaning lock and a
full-settings shortcut, with connection status and an optional explicit Android
notifications shortcut. Audio mute/volume semantics must be chosen deliberately:
bell volume and receiver volume are already separate settings.

Current Dahoam `MainActivity.systemShadeGesture` recognizes a top-edge swipe and
calls `expandNotificationsPanel`; replacing that call with the app shade is the
natural entry point. This is a proposal, not an implemented change.

## Limits

No physical panel or AVD was accessed, no settings were changed, and no APK was
modified. Static decompilation does not verify rendering, exact installed layout,
gesture feel, current visible buttons or runtime behavior. Broad REA class search
failed inventory validation; focused class/method calls succeeded, aided by a
local DEX-string candidate search. This investigation did not enumerate every
reflection, router or service path and does not prove no private entry point exists.
