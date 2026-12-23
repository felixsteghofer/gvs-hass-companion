# GVS Hass Companion

**Turn your GVS Smart Touch S7 wall panel into a Home Assistant touch panel —
without giving up the KNX functions it already has.**

![Living room dashboard with scene shortcuts, lights, blinds and media controls](docs/images/room.png)

*Run a scene from the top row or tap a device for more controls. The panel
interface is currently in German.*

> This is an independent community project. It is not affiliated with, endorsed
> by or supported by GVS or Home Assistant / Nabu Casa. Product names are used
> only to describe compatibility. Modifying the panel is at your own risk.

## In short

The S7 is a KNX wall panel running Android. Out of the box it runs the GVS app,
which only knows the KNX objects your electrician commissioned in it. If the
rest of your home (Sonos, vacuum, calendars, cameras, Zigbee lights, …) lives in
Home Assistant, the panel can't show any of it.

This project replaces the GVS app's screen with a new panel app and adds a Home
Assistant integration that manages it:

| Part | What it is |
| --- | --- |
| **Panel app** | A native Android app that becomes the S7's home screen. It shows rooms, favorites and devices from Home Assistant **and** keeps talking to the KNX bus directly through the S7's own KNX module, just like the GVS app did. |
| **HA integration** | A Home Assistant custom integration. You pick what the panel shows, set it up, and install/update the panel app — all from a page in Home Assistant. |

### What you get on the wall

- **Home Assistant on the panel:** lights, covers, climate, media players,
  robot vacuums, weather, calendars, energy and more, laid out by floor and
  room, sized for touch at standing distance.
- **KNX keeps working locally.** Devices you link to the panel's existing KNX
  objects are switched directly on the bus, not through Home Assistant. If
  Home Assistant is down, those still work.
- **The S7's hardware keeps working:** the knob and buttons, the button and
  ambient LED ring, proximity wake, screen dimming and the local doorbell
  sound.
- **Optional extras:** SIP intercom calls with door video and door release.

| Lighting | Blinds |
| --- | --- |
| [![Lighting controls in dark mode with brightness buttons and a color temperature slider](docs/images/lighting.png)](docs/images/lighting.png) | [![Blind controls in light mode with a draggable window and slat presets](docs/images/blinds.png)](docs/images/blinds.png) |
| Dim a group of lights or adjust their color temperature. | Drag the blind to set its height or turn the S7 knob in 5% steps. |
| **Media player** | **Default screensaver** |
| [![Living room player with playback, volume, source and Sonos favorites controls](docs/images/media.png)](docs/images/media.png) | [![Default screensaver with a clock, weather forecast and sample agenda](docs/images/screensaver-default.png)](docs/images/screensaver-default.png) |
| Choose a source, play a Sonos favorite or turn the knob to adjust the volume. | Check the time, the forecast and how soon your next event starts. The preview uses sample data. |

<details>
<summary>Preview the optional Christmas animation on the screensaver</summary>

![Christmas screensaver with decorated trees above the clock and sample agenda](docs/images/screensaver.png)

</details>

### What you get in Home Assistant

The panel shows up as a device with:

- **Settings** (screen timeout, wake on approach, night dimming, LED
  brightness, knob behavior, …) you can change from HA or automations.
- **A speaker** (`media_player`) to play sounds and audio files on the panel.
- **A camera** using the panel's built-in camera (only on while you watch).
- **Lights** for the four button LEDs and the ambient ring.
- **An update entity** that installs new panel app versions.

### How it gets onto the panel

You don't need a computer or Android tools. After installing the integration,
you enable network ADB on the S7, enter its IP address on the panel page in
Home Assistant, and press **Install / update**. Home Assistant copies the app
over, keeps a backup of what was there, and starts the new app in a safe test
mode where it doesn't switch anything. When you're happy, you press **Use
panel app** to make it the home screen.

**Going back is one button:** **Use GVS app** hands the panel back to the stock
GVS app. The GVS app is never removed, and its KNX configuration is not
changed. A failed install rolls back to the previous state on its own.

### Before you try it

- So far this has been tested on **one S7** (Android 8.1, firmware
  `rk3326_32bit_GE2218`, GVS app 4.6.4). Other firmware versions may refuse the
  install; the installer checks this first and stops if anything doesn't match.
- You need Home Assistant 2026.11 or newer and the panel on the same network.
- The integration isn't in HACS yet; you build its archive from this
  repository (see [Build and validate](#build-and-validate)).

---

The sections below are the detailed reference. This repository also retains the
earlier NextFloor prototype and the S7 investigation behind it. Hosts ending in
`.example.invalid` and example entity IDs are placeholders. Private keys, APKs,
house plans, private screenshots, captured configuration and recovery backups stay under
ignored `.local/`; a clone does not include them.

## Configure a panel

In Home Assistant, open **Settings → Devices & services → GVS Hass Companion →
Configure → Open panel settings**, or use the link on the panel's device page.
The **Overview** tab tracks setup from installation through KNX mapping review.
Select **Open** next to a task to go straight to its settings.

![Home Assistant setup checklist for an example panel, including ETS import and KNX mapping review](docs/images/setup.png)

The other tabs let you configure the panel:

- **Show on panel:** entities, areas, floors, devices, labels, custom cards and
  calendars (HA calendars or ICS links; one HA calendar can be the default for
  new events created on the panel).
- **KNX:** shared ETS project, S7 selection and mapping review.
- **Doorbell:** local KNX trigger, sound and volume.
- **[SIP](docs/dahoam-sip.md):** edit two SIP server accounts and network
  settings on the connected panel. Saved passwords stay on the panel.
- **Maintenance:** install/update/recovery and optional non-admin panel access.

Sign in to Home Assistant on the panel and choose its panel profile under
**Einstellungen → Home Assistant**. Sign-in stays in the Android app's encrypted
storage. App updates use the retained signing identity to preserve it.
See [the integration guide](homeassistant/README.md) and
[installation and recovery](docs/panel-installation.md).

## Hardware and implementation

- Owner's S7: Android 8.1 / API 27, 32-bit Rockchip RK3326, Mali-G31,
  1440×720 display and 2 GB RAM.
- Native panel app: `org.example.dahoam`; source in `apps/dahoam-native`.
- Home Assistant integration: retained domain `dahoam`.
- Stock vendor app: `com.gvs.touchpanel` 4.6.4.
- Development AVD: `emulator-5580`, with only its absent KNX module mocked and
  Home Assistant live. Automated UI validation suppresses device commands.

The product name changes while installed identities and storage remain compatible.
See [the naming and wording audit](docs/product-naming.md) for retained technical
identifiers, terminology and the distinction from the earlier NextFloor app.

## Build and validate

Reuse the copied toolchain and retained debug keystore:

```sh
source .local/dahoam/build.env && python3 apps/dahoam-native/build.py
```

The signed APK is `.local/dahoam/build/gvs-hass-companion.apk`. The ignored
`build.env` supplies the owner-provided signing password; keys and credentials
are not included in Git. Package the integration with its installable app payload:

```sh
python3 homeassistant/package.py
```

The archive is `.local/companion/gvs-hass-companion.zip`.

Releases share one version across the integration and its bundled panel app. Add
notes to [CHANGELOG.md](CHANGELOG.md), then cut a tagged release with:

```sh
source .local/dahoam/build.env && python3 tools/release.py <X.Y.Z>
```

See [releasing](docs/releasing.md) for versioning and app reuse rules. See the
[native app guide](apps/dahoam-native/README.md),
[integration validation](homeassistant/README.md#validation-and-remaining-deployment)
and [AVD guide](docs/android-emulator.md) for detailed checks and development limits.

## Findings and retained prototypes

The chronological investigation and deployment log is kept locally and is not
part of the public repository; other documents may refer to it as "findings".

- [Native dashboard audit](docs/dahoam-native.md)
- [Local artifact inventory and recovery](docs/local-artifacts.md)
- [KNX hardware PoC](apps/knx-poc/README.md) and [results](docs/knx-poc-results.md)
- [S7 rotary extension investigation](docs/s7-rotary-extension.md)
- [Earlier NextFloor prototype](apps/nextfloor-native/README.md)

NextFloor retains the separate package `org.example.nextfloor`. The legacy
`bin/panel open` helper opens that prototype; it is not the current panel app's
installer. Set `GVS_ADB_SERIAL` before using this helper. Private original APKs,
source snapshots, plan exports and toolchain copies remain under
`.local/rea-gvs-s7/`; a clone alone does not contain them.

## License

[MIT](LICENSE). Bundled third-party components keep their own licenses: see
[the panel app's notices](apps/dahoam-native/THIRD_PARTY_NOTICES.txt) and
[the NextFloor prototype's licenses](apps/nextfloor-native/licenses/).
