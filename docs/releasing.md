# Releasing GVS Hass Companion

## Versioning

One product version, kept in
`homeassistant/custom_components/dahoam/manifest.json`, covers the integration and
the panel app it bundles. Releases are tagged `v<version>` (SemVer `X.Y.Z`).

- **The integration is the distribution channel.** The panel app ships inside the
  integration package and is installed or updated from Home Assistant (the
  **Panel app** update entity or panel page → Maintenance). Users never pick an
  APK version themselves, so the integration version is the only one they choose.
- **The panel app keeps the version of the release that last changed it.**
  `tools/release.py` rebuilds the APK only when `apps/dahoam-native` changed since
  the previous tag, excluding its README and the per-job installer `deployment/transaction.sh`.
  HA ships that script directly on each installation. A change to that script
  alone reuses the previous release's APK, as do integration-only changes.
  An integration-only release therefore doesn't offer a pointless panel update.
  `payload.json` records `release` (integration) and `app_version` separately.
- **Android version code:** `major × 1 000 000 + minor × 1 000 + patch`
  (0.1.45 → 1045). It only increases, as Android expects. Rollback installs use
  `pm install -r -d`, so downgrades still work.
- **Dev builds** (`build.py` without `--version`) are named
  `<manifest version>+dev.<commit>[.dirty]` with that version's code. HA shows them
  as an update to the bundled release, because the APK digest differs.
- **Detection:** **Check connection** reads `versionName`/`versionCode` with
  `dumpsys package` and the APK SHA-256. The digest decides whether the panel
  runs the bundled build. The version is the label. APKs built before this
  scheme (versionCode 1) are shown by hash prefix until the first update.

The protocol between app and integration is still negotiated per feature
(`protocol`, optional fields). Lockstep versions don't replace that, because a
panel can run an older app until someone updates it.

## Cutting a release

1. Commit your work. Add notes under `## Unreleased` in `CHANGELOG.md` and commit
   them.
2. Run:

   ```sh
   source .local/dahoam/build.env && python3 tools/release.py 0.1.45
   ```

   The tool:
   - refuses uncommitted changes in `apps/dahoam-native`, `homeassistant` or the
     changelog (`--allow-dirty` only covers unrelated files)
   - runs the HA test suite (`--skip-tests` skips it). The APK build always runs
     the Java model suite.
   - bumps `manifest.json` and the `?v=` cache-busting imports in the frontend
   - builds the APK with the retained key, or reuses the previous one
     (`--rebuild-app` forces a build)
   - packages the integration into `.local/releases/<version>/` along with
     `dahoam.apk`, `app-version.json`, `SHA256SUMS` and `release.json`, and copies
     it to `.local/companion/gvs-hass-companion.zip`
   - moves the changelog notes under the version heading, commits
     `Release <version>` and creates an annotated tag `v<version>`

   If any step fails, the version bump is reverted and nothing is retained.
   Nothing is pushed or deployed.
3. Run [first-run release acceptance](../homeassistant/README.md#first-run-release-acceptance)
   against the packaged version. Run the other browser suites if the frontend
   changed (see the [integration README](../homeassistant/README.md#validation-and-remaining-deployment)).
4. Deploy to HA:

   ```sh
   python3 tools/deploy_ha.py 0.1.45 --check-only
   python3 tools/deploy_ha.py 0.1.45
   ```

   The tool backs up whatever version is installed, both locally and on HA. It
   swaps the folder only if HA still has that version, then checks the
   configuration, restarts HA and verifies the files, served modules, profiles,
   panel reconnection and repairs. Evidence goes to
   `.local/releases/<version>/deployments/<timestamp>/`. It refuses when:
   - the same version is already installed (`--reinstall` allows it)
   - the target is older than the installed version (`--downgrade` allows it)
   - the installed integration has no readable version (never allowed)

   It never installs the panel APK. Update the panel afterwards from the
   **Panel app** update entity, following AGENTS.md for which panels you may
   update.

Keep `.local/releases/` along with the signing keystore. The next release can
only reuse an unchanged APK from the previous release's folder there. Without it,
the tool rebuilds the APK under the new version.

## Possible later steps

- A Git remote with CI that builds the integration-only archive and attaches it
  to a GitHub release, plus `hacs.json`, so HACS can deliver updates. The signed
  APK still has to come from the owner's machine, because the keystore doesn't
  leave `.local/`.
- Report the app version over the Home Assistant WebSocket session (gated on a
  protocol field the integration advertises), so HA knows the installed version
  without an ADB check.
