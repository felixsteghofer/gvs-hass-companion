# Local artifacts and recovery

All original `.local/rea-gvs-s7/` files were copied from the Home Assistant workspace;
the originals remain intact. SHA-256 copy integrity was checked for all 12,090 copied files.
`.local/artifact-manifest.json` records paths, sizes and hashes at migration time.
Builds/tests subsequently regenerate their own output files; the manifest is a
migration snapshot, not a claim that generated files never change.

| Path under `.local/rea-gvs-s7/` | Purpose |
| --- | --- |
| `touchpanel-4.6.4.apk` | Original unmodified vendor APK |
| `gvs-manifest.txt` | Captured vendor manifest |
| `S7.knxprod` | Official ETS database inspected with REA |
| `web/` | Downloaded configuration web assets |
| `native-debug.keystore` | Existing native-app signing identity |
| `native-build/nextfloor-native.apk` | Current native APK, with private plan bundled |
| `animation-update/nextfloor-native-before.apk` | Native 0.2.0 rollback APK |
| `animation-update/source-before.zip` | Exact source before 0.3.0 changes |
| `ux-update/nextfloor-native-before.apk` | Native 0.1.0 rollback APK |
| `ux-update/source-before.zip` | Earlier source snapshot |
| `animation-update/building.json`, `building-storage.json` | Private plan snapshots |
| `toolchain/` | Pinned Android tools and Java dependencies |
| `NextFloor/` | Reference upstream clone, commit `3f688bf385f18e84dfcb4f4c8d610d6fb8e01860` |
| `findings.md`, screenshots and update directories | Original investigation notes and validation artifacts |

## Native app rollback

To roll back 0.3.0 to the retained 0.2.0 APK while preserving app data:

```sh
adb -s panel.example.invalid:5555 install -r -d \
  .local/rea-gvs-s7/animation-update/nextfloor-native-before.apk
```

The saved APK has the same retained native signing key. `-d` applies to this
locally debuggable prototype. Uninstalling would erase the on-device sign-in/cache.

## Recovery limits

The vendor APK is backed up; a complete vendor configuration, firmware dump or
proven recovery boot procedure has not been captured. Do not equate APK rollback
with full device recovery. Existing GVS foreground self-launch is unchanged.

No Home Assistant token was exported from the panel for this migration. Private
artifacts may contain house geometry, entity names, device addresses and login UI
screenshots. Git ignores them and the keys. Local backups must include `.local/`
separately if preserving the complete workspace.

## Repository migration validation

The native APK was rebuilt and its v2/v3 signatures verified using this repository's
copied toolchain and original native key. Geometry and animation/cover host checks
passed from this path. The retained stock GVS APK signature verifies. No device change was made during
repository setup. Git contains source/docs only.
