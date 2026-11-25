# S7 virtual Android device on Apple Silicon

The local AVD `GVS_S7_API_27` uses Google's AOSP Android 8.1/API 27 ARM64
system image, a 1440×720 landscape display, four virtual CPU cores and 2048 MB
RAM. It has no Google Play Services. Emulator binaries, downloads, disk images,
screenshots and app data stay under ignored `.local/android-emulator/`.
The existing Homebrew platform tools are reused through a local SDK symlink;
the native app's copied build toolchain and signing identity are reused unchanged.

## Start and install

From this repository root:

```sh
./bin/s7-emulator start
./bin/s7-emulator status
./bin/s7-emulator install path/to/app.apk
./bin/s7-emulator launch org.example.nextfloor/.MainActivity
```

Use the package/activity from your APK's manifest. The retained private prototype
can have a different package from a fresh build of the redacted source.
`launch` starts a fresh activity with `interaction_test=true`, suppressing device
commands in apps that implement that flag, including NextFloor. The flag does not
add command suppression to arbitrary third-party apps. The emulator has its own
app storage and sign-in; physical-panel credentials have not been copied.

The ADB serial is **`emulator-5580`**. The wrapper always selects this serial.
The emulator window is independent of an IDE. To stop it:

```sh
./bin/s7-emulator stop
```

## Debug

Build a debuggable APK, install it, and launch its activity. In Android Studio,
select `emulator-5580` as the deployment device and use **Attach debugger to
Android process**. Android Studio is optional and was not installed by this setup.

```sh
./bin/s7-emulator adb logcat
./bin/s7-emulator adb shell pidof org.example.nextfloor
./bin/s7-emulator adb forward tcp:8700 jdwp:APP_PID
```

Replace `APP_PID` with the returned process ID. A Java debugger can attach to
`localhost:8700` (for example, `/opt/homebrew/opt/openjdk@21/bin/jdb -attach
localhost:8700`). The process must be running and debuggable. Remove the forwarding
when finished:

```sh
./bin/s7-emulator adb forward --remove tcp:8700
```

For startup breakpoints, set Android's wait-for-debugger flag before launching,
then attach and resume:

```sh
./bin/s7-emulator adb shell am set-debug-app -w org.example.nextfloor
./bin/s7-emulator launch org.example.nextfloor/.MainActivity
# Attach the debugger in your IDE, then resume execution.
./bin/s7-emulator adb shell am clear-debug-app
```

`10.0.2.2` inside the emulator addresses this Mac's loopback interface. LAN services
are reachable through the emulator's network when the host network allows them.

## Fidelity and limits

| Property | Physical S7 | Local AVD |
| --- | --- | --- |
| Android | 8.1.0 / API 27 | 8.1.0 / API 27 |
| Display | 1440×720, 224 × 223 dpi physical (163 × 82 mm) | 1440×720, landscape, window at the panel's physical size |
| RAM | 2 GB | 2048 MB |
| CPU | RK3326, 32-bit userspace | ARM64 virtual CPU, ARM64-only app ABI |
| GPU | Mali-G31 | Mac host graphics through emulator translation |
| Density | 160 (reported by `wm density`) | 160 |
| KNX / peripherals | UART and vendor integration | Not emulated |
| Vendor OS / app | Rockchip system, GVS | AOSP; no GVS package |

Pure Java/Kotlin Android apps, including the native GLES prototype without native
libraries, can run here. An APK containing only `armeabi-v7a` native libraries
cannot run on this image; include `arm64-v8a` for emulator development and retain
`armeabi-v7a` for panel builds. This is an app development environment, not an
emulation of Rockchip hardware or vendor firmware. It does not establish panel
performance, 32-bit native compatibility, exact WebView behavior, GVS shared-system
UID behavior, UART permissions, or physical KNX responses.

Android sees the same 1440×720 pixels and density 160 on both, so the app's
layout matches the panel. The panel's glass is denser (224 dpi), so its controls
are physically smaller than the 160 density suggests. `start` therefore sizes the
emulator window to the panel's physical width on the Mac's main display. It
computes the size from that display's dimensions, so touch targets look as large
as on the panel. The emulator ignores `-scale`, its stored zoom and resize
requests from System Events, so `start` prints the target size in points, for
example `892 x 446 pt` on a 4K 27″ display. Drag the window corner to that
width; the emulator keeps the aspect ratio.
`./bin/s7-emulator start --fit-window` keeps the emulator's automatic window
size. The emulator still reports 160 dpi for `xdpi`/`ydpi`; the app does
not use those values.

## Stock GVS installation check — 2026-11-16

An ADB install of the verified original GVS 4.6.4 APK (`com.gvs.touchpanel`)
on `GVS_S7_API_27` failed with `INSTALL_FAILED_NO_MATCHING_ABIS`. The APK
contains 64 native libraries, all under `armeabi-v7a`, and the running AVD
reported only `arm64-v8a`. Package Manager confirmed the stock app was absent
after the attempt.

The stock APK also declares the `android.uid.system` shared UID. Its signing
certificate differs from the AVD's Android framework certificate, a separate
compatibility issue identified by signature inspection. The install attempt
did not reach a shared-UID rejection. The original APK remains in the ignored
artifact directory documented in [local artifacts](local-artifacts.md).

The splash activity calls `InitApplicationViewModel.initApplication`,
which initializes MMKV before starting asynchronous setup. The APK ships MMKV
only for ARM32, alongside the native SIP and media libraries. An ARM64 port
would need compatible replacements for the native features it exercises.
REA evidence: `ev_e5b71b14f67b1222b81060ef7ccbdfda73dafbea8fd4ef49d64e3c115e57d985`
and `ev_23870c32784675a67765f3befaae778030274a5097333dab6d7bfc49ddbb9aad`.

The startup coroutine also calls helpers for changing the boot animation
and disabling ADB (`classes4.dex` offsets `0x48aa14` and `0x48acda`).
The latter issues `settings put global adb_enabled 0` if reached
(REA `ev_c73bdb2f39537920aba722bd5e06cf047307ff46e9007537fca2955f3108bfcb`).
These are static call sites. Whether the operations would take effect on
an emulator was not tested. A separate ARM32-capable test image would let us
keep the existing native libraries while investigating those platform
dependencies.

### Stock GVS test AVD

The emulator-only GVS APK retains the original package, version, resources
and all 64 native libraries. The patch removes `android.uid.system` and the
Home intent category, and replaces the two identified startup calls with DEX
no-ops. The APK was aligned and verified with a separate emulator signing
identity. The retained stock APK supplies the unchanged source and recovery
copy. The test AVD started as a fresh install with no vendor object data.

`GVS_Stock_API_28_TCG` (`emulator-5584`) uses Google's Android 9 Google APIs
x86 image and the Apple Silicon [x86 TCG emulator build](https://github.com/fredyshox/android-emulator-m1-x86/releases/tag/0.2).
The running guest reported `x86,armeabi-v7a,armeabi` and
`libndk_translation.so`. The test image required one virtual CPU, a copy of
the vendor partition with forced userdata encryption removed, and the
emulator encryption feature disabled. The original vendor image is retained.
The Google x86 emulator under Rosetta stalled before completing guest boot.

The native emulator booted, but two ADB installs lost their Package Manager
connection while Android services were timing out. A separate userdata copy
contained the byte-verified APK and its ARM libraries. Android parsed the
manifest during startup and then rejected the app directory because the
package was absent from its installation records. A separate Package
Installer session was created, but its write and commit commands timed out.
Package registration and first launch remain unverified.

The patched APK, patch source, launch script, images and logs are under
`.local/android-emulator/gvs-stock-check/`. The original S7 development
AVD uses its own SDK and data directory.

### 32-bit ARM Android 8.1 guest

A separate QEMU Raspberry Pi 3 guest boots the ARM32
[LineageOS 15.1 image](https://konstakang.com/devices/rpi3/LineageOS15.1/)
with its original ARMv7 kernel. The archive matched the author's published
checksum. UTM's QEMU 7.2 runs the guest under TCG. Local boot stubs hand off
to AArch32 and start all four Cortex-A53 cores. The guest uses the Pi model's
1 GiB of RAM and its software-rendered 800×480 framebuffer. The original
Pi backlight device-tree overlay resolved the Android display startup stall.

The guest reported API 27 and `armeabi-v7a,armeabi`. Package Manager installed
the patched GVS 4.6.4 APK from a separately staged, byte-verified copy and
reported `primaryCpuAbi=armeabi-v7a`. The app process ran and the splash
screen rendered. Its attempt to open the absent KNX UART blocked further
startup in the initial run.

The KNX mock now uses the PL011 UART, exposed to GVS as `/dev/ttyS0`.
The mini-UART caused an interrupt storm when the native serial library
opened it. The synthetic empty KNX project uses one outstanding frame and
waits for the matching GVS acknowledgment. GVS acknowledged the global
metadata and both configuration-completion frames. Runtime logging also
observed `PanelDispatcher.onInitSuccess` for the KNX platform.

GVS subsequently failed during router-provider initialization with
`HandlerException: Init provider failed!`. Its crash reporter separately
raised a null-array exception while checking external-storage files.
The test ramdisk grants the declared read/write storage and development
secure-settings permissions and allows the requested overlay/write-settings
app operations before launching GVS. In the final retry, activity readback
continued to identify SplashActivity and screenshots showed the GVS logo or
a black framebuffer. A usable dashboard was not verified.

This guest uses a synthetic empty project and the Pi board's backlight
driver. It does not establish Rockchip/Mali or physical-panel behavior.
The final launcher is headless, starts GVS on boot, and captures bounded
startup diagnostics. `pi-screenshot.py` saves its framebuffer.

The USB network device appeared in the guest but the forwarded ADB endpoint
stayed offline. Package installation and verification used the local serial
console before that UART was assigned to the KNX mock.
The guest images, launch scripts and evidence are under
`.local/android-emulator/gvs-arm32/`.

## Recreate and troubleshoot

Requires Apple Silicon macOS, Python 3, `curl`, and an existing `adb` installation.
Run `./bin/s7-emulator setup` to download and verify the pinned official packages
and create the local SDK/AVD. Downloads total approximately 750 MB; extracted
images and writable data require several GB. Google's Android SDK licence applies.
The setup preserves an existing AVD configuration and app data.

The package SHA-1 values in the script come from Google's repository metadata:

- [Emulator package index](https://dl.google.com/android/repository/repository2-3.xml)
- [AOSP system image index](https://dl.google.com/android/repository/sys-img/android/sys-img2-1.xml)

The emulator log is `.local/android-emulator/emulator.log`. Default launches use
host graphics and cold boot, preserving installed apps/data without snapshots.
Additional emulator flags can be passed after `start`, for example
`./bin/s7-emulator start -no-window` for a headless instance. Stop an existing
instance before changing launch options. A boot timeout leaves the emulator running
for inspection. If a download is interrupted, resume it with `curl -C -` or remove
only that incomplete archive before rerunning setup; checksum verification rejects
incomplete files.

References: [AVD configuration](https://developer.android.com/studio/run/managing-avds),
[command-line emulator](https://developer.android.com/studio/run/emulator-commandline),
[debugging](https://developer.android.com/studio/debug),
[emulator networking](https://developer.android.com/studio/run/emulator-networking).

## macOS audio hang workaround

The S7 launcher uses `-no-audio`, and the AVD template disables local audio
output. A native emulator crash report captured a virtual CPU blocked in
CoreAudio output startup, with the main loop/other CPUs waiting on the emulator
I/O lock; the hang watchdog then terminated the emulator. Disabling local audio
avoids that host driver path. This does not change live HA/Sonos service calls
or sound played by remote speakers. The host graphics backend stays enabled.
Existing AVD data, Android Keystore and installed APK identity are retained.

Validation after the change: 61 switches between **KNX & Sicherung** and
**Home Assistant**, the same app process throughout, live HA retained, and no
new app crash/ANR or emulator hang marker. This is bounded validation, not a
guarantee against every future emulator issue. Private crash reports/logs stay
under ignored `.local/`.
