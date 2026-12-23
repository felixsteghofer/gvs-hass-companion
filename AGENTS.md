# GVS S7 workspace

Read README.md and the local-only .local/docs/findings.md before device changes. This repository concerns
the owner's owner-authorized S7 at panel.example.invalid and native app org.example.nextfloor.

- Keep all keys, APKs, real house plans, screenshots, caches and captured configs
  under ignored .local/. Never stage private material or print key/token bytes.
- Preserve native-debug.keystore for upgrades; it is distinct from the vendor
  signing material described in .local/docs/vendor-app-signing.md. Do not regenerate it over the retained identity.
- Dev APK builds: `source .local/dahoam/build.env && python3 apps/dahoam-native/build.py`.
  The ignored build.env holds the owner-provided debug keystore password; keep it
  out of Git and logs.
- Releases: notes go under "## Unreleased" in CHANGELOG.md; cut them with
  tools/release.py (see docs/releasing.md). Don't bump manifest.json by hand.
  Keep .local/releases/ along with the keystore. Deploy to HA with
  tools/deploy_ha.py (run --check-only first); it never installs the APK.
  Record deployments in the local-only .local/docs/findings.md, not in Git.
- Reuse the copied toolchain. No firmware/launcher/vendor-app change is implied by
  ordinary native-app development. Follow the user's explicit scope for such work.
- Before vendor-app modifications, retain exact original APK and object-level
  configuration recovery; read .local/docs/vendor-app-signing.md first. Patch
  compatibility and a complete vendor configuration recovery procedure remain unverified.
- Use interaction_test true for notebook-driven UI command validation unless actual
  physical operation is explicitly needed and authorized. Never confuse dry-run
  service selection with a verified physical response.
- Use the AVD only until the owner explicitly requests physical panel deployment.
  Mock only its absent KNX module; HA and all other connections must stay live.
  Do not run HA fixture/demo smoke scripts on the owner's AVD. Keep sign-in intact
  across updates/restarts. Owner-authorized default AVD operation enables real HA
  commands (interaction_test false), while KNX remains mocked. For automated UI
  command validation explicitly set interaction_test true; do not actuate devices
  merely to verify a UI or launch-mode change.
- Use the separate HA profile GVS S7 AVD for the emulator and GVS Smart Touch S7
  for the physical panel. Their audio, camera, LED and bell receivers are exclusive
  per profile; separate profiles allow both dashboards to run concurrently.
- Preserve HA sign-in on the panel; do not export its tokens. HA OS is ha.example.invalid;
  a separate host at secondary-ha.example.invalid hosts a different HA container.
- Document observations versus inference and incomplete coverage. Existing GVS
  foreground self-launch remains unchanged. No remote publication without a request.

## README screenshots

- Whenever a change affects a screen shown in README.md, refresh every affected
  screenshot in the same change. Check shared navigation, themes and labels
  across all images. Update captions and alt text to match.
- Keep raw captures and review copies under ignored `.local/`. Inspect each
  image at full size and check its metadata. Generic room names are fine.
  Use sample data for calendars and other personal content. Never expose
  credentials, real network addresses, personal names, camera feeds or plans.
- Show the owner the exact replacements before pushing. Only owner-approved
  public documentation images may go in `docs/images/`. Link to those copies
  from README.md and verify all images render without `.local/` before pushing.
