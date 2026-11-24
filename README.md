# GVS Hass Companion

**GVS Hass Companion** (`gvs-hass-companion`) connects the GVS Smart Touch S7 to
Home Assistant through a native panel app and a companion integration. It provides
panel content selection, reviewed local KNX mappings, doorbell setup, audio,
camera and LED receivers, and app installation/update tools.

> This is an independent community project. It is not affiliated with, endorsed
> by or supported by GVS or Home Assistant / Nabu Casa. Product names are used
> only to describe compatibility. Modifying the panel is at your own risk.

This repository also retains the earlier NextFloor prototype and owner-authorized
S7 investigation. Hosts ending in `.example.invalid` and example entity IDs are
placeholders. Private keys, APKs, house plans, screenshots, captured configuration
and recovery backups stay under ignored `.local/`; share Git content rather than
the entire workspace directory; a clone does not include them.

## Configure a panel

In Home Assistant, open **Settings → Devices & services → GVS Hass Companion →
Configure → Open panel settings**, or use the link on the panel's device page.
The panel page is the single configuration surface:

- **Show on panel:** entities, areas, floors, devices, labels, custom cards and
  calendars (HA calendars or ICS links; one HA calendar can be the default for
  new events created on the panel).
- **KNX:** shared ETS project, S7 selection and mapping review.
- **Doorbell:** local KNX trigger, sound and volume.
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
