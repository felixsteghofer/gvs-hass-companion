# S7 camera (0.1.16)

The existing panel device gets one **Camera** entity. On the S7, enable
**Settings → Home Assistant → Kamerafreigabe aktivieren** and grant camera
permission. Sign-in and the selected panel profile are reused. Disabling sharing
or revoking permission stops capture and makes the entity unavailable.

Capture is demand-only: opening an HA live MJPEG view starts the camera; the last
viewer closing releases it. Concurrent viewers share one capture. Idle image and
thumbnail requests return a neutral placeholder, never open the camera, and do
not preserve a room image after the stream closes. An explicit snapshot while
idle therefore also returns the placeholder. A dashboard configured to show live
video counts as a viewer for as long as it keeps that stream connected.

The initial preset is at most **640×480, 5 fps, video only**. The legacy Camera1
HAL feeds NV21 buffers on a worker thread; JPEG encoding and outbound frames also
stay off the UI thread. The preview surface/EGL context and camera are released
when capture stops. A live-sharing notification is shown while the camera is
active. There is no recording, motion detector, continuous still polling,
prebuffer, or new panel network listener. HLS/RTSP/WebRTC and audio are not
advertised by this camera platform.

Frames travel over the existing authenticated HA WebSocket. The companion
validates the profile/connection, stream identity, sequence and frame size. It
keeps one latest frame in memory, fans it out to viewers and clears it on stop.
Slow clients time out; Android limits outstanding frames and transport buffering.
Frame traffic never updates HA entity state or recorder attributes. Stale frames
already in flight after a normal stop are discarded without invalidating the
idle source connection.

A stream lease is renewed every two seconds and expires on Android after seven
seconds without renewal. Disconnect, profile/permission changes, disabling sharing,
activity destruction and interaction-test mode also close capture. The source's
45-second status lease controls entity availability. Cached thumbnails never
renew a stream lease. Camera registry/entity access remains subject to HA's
normal authenticated camera API permissions.

The bundled SIP engine remains receive-only. Its original startup camera probes
are replaced by an ABI-compatible empty capture-device list, so adding CAMERA
permission does not make SIP open the camera during app startup. This is local
app code, independent of the camera entity's capture path; G3 incoming video still
uses the previously verified H.264 decoder. The upstream SDK archive is retained,
and original JAR hashes guard the compatibility step.

Private physical verification and performance evidence belong under ignored
`.local/dahoam/panel-camera/`. No real camera frame is included in the integration;
`camera_idle.jpg` is a generated solid-color placeholder.

Verified on the physical S7 on 2026-11-06: 10 idle thumbnails did not start
capture; two simultaneous live viewers shared one camera; capture continued for
the remaining viewer and stopped after the last closed. A 640×480 received JPEG
was inspected. The app survived, counters stayed frozen after stop, and
CameraService reported no active camera. Short sampling measured app CPU share
of total device capacity at 3.04% idle versus 11.26% streaming. This is an
observed live cost, not a zero-overhead claim; no comprehensive UI benchmark was
performed. The camera entity is `camera.gvs_smart_touch_s7_camera` on the owner's
existing device.
