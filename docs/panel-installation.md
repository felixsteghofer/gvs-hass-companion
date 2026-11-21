# Panel installation through GVS Hass Companion

The companion supplies an administrator-only installation workspace on the
**panel page → Maintenance → Install & update**. Open the page from
**Settings → Devices & services → GVS Hass Companion → Configure → Open panel settings**
or the link on the panel’s device page.
It uses direct network ADB from HA. It needs neither a desktop installer nor a
separate HA App/ADB server. Upgrade, recovery and normal reboot startup were
validated on the owner’s S7 on 2026-11-10. Fresh installation on another panel and
the wider firmware compatibility matrix remain unverified.

## Owner flow

1. Install the packaged integration, restart HA, and add a named panel profile.
   Access defaults to **Administrators only**. Choose **Allow a non-admin panel
   login** if the panel will sign in with a regular HA user.
2. Open **Maintenance** on the panel page and enable network ADB on the panel. Enter its host/IP and port (normally 5555),
   choose **Check connection**, and accept any panel authorization prompt.
   The checked endpoint persists across unrelated settings edits. A new DHCP
   address for a known panel is followed after any open transaction is resolved,
   using the checked ADB port.
3. Choose **Install / update** and confirm the described changes. HA transfers
   the APK, root boot service and panel transaction script. The panel retains its
   previous APK and boot files before handing over hardware. The confirmation
   shows the effective address and port and must be repeated if either changes.
4. Installation opens the panel app in durable interaction-test mode. It checks fresh
   runtime reports for KNX, rotary, backlight and hardware ownership, with KNX
   mocking off. No installation check actuates building devices.
5. Sign in to HA on the panel and select this profile. If you use a designated
   non-admin account, open the panel page's **KNX** tab as an HA administrator
   and approve the reported KNX inventory before setting up mappings or the
   doorbell. Configure sync targets, cards and panel preferences normally.
6. Preview the panel and check its content while device commands are suppressed.
   Choose **Use gvs-hass-companion-app** and confirm. (Only needed after a first installation:
   later updates return an active panel to normal operation automatically, see below.) This selects the panel app as Home and leaves
   installation test mode. A test-mode marker that existed before activation is
   respected; remove an intentionally retained test policy separately if needed.

ETS import is optional for HA-only setup. Overview reports the selected Home app
from the last recorded installation separately from command mode, which is
reported by connected panel receivers when available.

Supported provisioning currently requires the observed `rk3326_32bit_GE2218`,
Android API 27, installed stock GVS app, Permissive SELinux and firmware allowing
root ADB and `/system` remounts. Preflight does not change SELinux or remount
filesystems. Writable-system capability is ultimately established by the actual
transaction. These checks are compatibility gates, not evidence that every
firmware with matching properties has been validated. The AVD is deliberately
rejected before root requests; its absent hardware must never be commissioned.

## Runtime and recovery

The root broker remains compiled in the APK and started by the small init service.
A 32-bit ARM helper performs only root-authorized `/system` remounts. It rejects
other targets, invalid modes and unsupported flag bits, preserves existing VFS
flags, and avoids the S7 toybox bug that sends `dirsync` as ext4 filesystem data.
Its source is `apps/dahoam-native/deployment/remount-system.S`; the existing clang
assembles it without an NDK or new downloaded toolchain. The generated binary
stays under `.local/` and is independently hashed in the integration payload.
The ordinary dashboard keeps its app UID. Broker protocol 2 checks compatibility
before acquisition and honors `/data/local/dahoam-installer/maintenance`. Existing
UID authentication, exclusive UART ownership, lease expiry and independent
watchdog behavior remain in place. Release signature verification/pinning is
explicitly deferred; payload hashes detect damaged transfers, not an untrusted
release producer.

The HA deployment manager serializes ADB activity because root/unroot restarts
adbd. It creates a private HA-owned ADB key, uses legacy-size file-sync frames for the
S7 daemon, checks a fingerprint derived from
panel serial and firmware before mutations, and verifies payload hashes. Checks
and staging errors restore the original ADB privilege through a fresh connection.
Once detached launch is attempted, the panel job owns privilege cleanup:
restarting adbd prematurely kills its root descendants on this firmware. If the
launch response is lost, HA reconnects and checks the persisted startup marker
without replaying the operation. An unreadable or missing marker leaves startup
uncertain; HA reports the uncertainty and leaves ADB privilege unchanged to protect
any running transaction and watchdog. It stores job/target
metadata using HA's private atomic Store, independently of profile options.
Closing the panel page or WebSocket does not cancel an installation.
If HA restarts during **Check connection**, run the check again to verify the
panel and restore a current connection record.

Actual mutation runs as a detached panel transaction. The launcher waits for an
explicit on-panel startup acknowledgement before closing its shell connection.
An unresolved acknowledgement is reported without claiming either successful
startup or that no installation started. Its private root-owned
directory is `/data/local/dahoam-installer/jobs/<job-id>/`. It records the exact
previous APK, boot files, Home/vendor state and the two noncredential policy
markers. It does not export or copy authentication, SIP secrets or app data.
Policy marker backups distinguish present, absent and not-yet-recorded states.
Recovery preserves the current marker when its original state was not recorded,
including older journals without explicit absence records.
Panel-local backups persist for manual recovery; automatic retention cleanup is
not implemented. Sufficient panel free space is required for both candidate and
previous APKs.

A transaction lock prevents overlapping installers, including another HA host.
A separate watchdog recovers a killed/hung transaction. The boot wrapper checks
an active transaction before executing APK code after reboot. Recovery closes the
app's UARTs, stops the broker, enables GVS and selects its discovered Home activity,
restores the previous APK/boot files where available, and leaves a durable hardware
opt-out. On a failed first install, the new app may remain installed with its data;
GVS is selected and Dahoam hardware remains opted out. Recovery does not silently
reactivate a failed deployment. Existing configuration and sign-in stay on-device.

The original `/system` read-only mount flag is restored when recorded. Failure to
complete recovery retains the active transaction and backups. **Reconnect to
installation** reads its result without resending an install. **Retry recovery**
reexecutes the saved recovery for that job after confirmation. **Use GVS app**
stops Dahoam hardware use and selects GVS as Home while retaining app data and boot
files; the durable opt-out prevents reacquisition on reboot. The existing
`bin/s7-gvs-default` remains an independent host rollback path.

The transaction also records the original ADB UID and restores ordinary adbd on
exit when it was temporarily elevated, independently of HA's normal cleanup.
A crash during the initial preflight/staging window before the detached transaction
starts can still interrupt that cleanup. No permanent network port other than existing ADB is opened by this
installer. Local KNX/hardware recovery does not depend on HA remaining available.

## Packaging and development validation

Build the APK with the retained toolchain/key, then run
`python3 homeassistant/package.py`. The generated ZIP under ignored
`.local/companion/` includes the APK, boot files, remount helper and an exact SHA-256 manifest.
Package generation replaces the ZIP atomically. `--integration-only` is available
for development without a panel binary; deployment then reports a missing payload.
No signing key or private panel configuration is included.

Validation includes the native compilation/model suite and retained-key APK
verification, the HA suite, the loopback Android HA transport suite, full shell
transactions on a disposable host filesystem with Android command stubs,
transfer/identity/root-restoration failure tests, restart reconciliation and
admin checks. Real isolated HA browser checks cover the installed options form,
address rejection, a refused loopback ADB connection, polling/draft stability,
cancelled mutation confirmations, mobile layout and return navigation.

The API 27 AVD verifies pure-Python ADB connection/file transfer, provisioning's
wrong-hardware rejection, and an in-place APK update retaining encrypted sign-in,
configuration and live HA with only KNX mocked. Validation uses interaction-test
mode, then restores normal mode and stops the app to release shared endpoints.
The owner-authorized deployment on 2026-11-10 additionally verified the live HA
installer’s transfer/install/activation path, exact installed APK hash, retained
encrypted sign-in and local configuration, physical KNX/rotary/backlight readiness,
normal reboot startup and adbd UID 2000 restoration. A remount compatibility
failure exercised retained-APK/boot-file recovery after correcting its helper.
Kernel logs established the toybox `dirsync` bug; the bounded native remount helper
was verified directly in RW and RO modes before installation resumed.

Observed later on 2026-11-10: after the panel's 08:34 reboot (`ro.boot.veritymode`
enforcing), the system block device itself was read-only (`blockdev --getro` 1,
`/sys/block/mmcblk0/mmcblk0p11/ro` 1). Every writable remount then fails with EROFS
regardless of flags, so a 0.1.24 install and its recovery both stopped at
`remount_system rw` with no panel changes (APK, boot files and `/data` untouched;
GVS restored as Home). The earlier RW successes ran before that reboot, so the flag
had evidently been cleared then; what cleared it is not established. From 0.1.25
the transaction lifts the block flag only when set, records `system-block-was-ro`
in the job and restores it after the read-only remount. HA recovery also refreshes
the job's verified `transaction.sh`/`remount-system`, so a job stuck on an older
installer recovers with the current one. Covered by host-side transaction tests;
initially unverified on the panel. Deployment of companion 0.1.26 on 2026-11-10
subsequently recovered that retained job and completed installation/activation
through HA. Final physical checks verified the system mount and its underlying
block device were read-only again. The two interruption fixes in 0.1.26 passed
isolated regression tests; those faults were not injected on physical hardware.

A normal reboot is not a power-loss or interrupted-install reboot test. No
actuator response or arbitrary firmware coverage is claimed. Stock GVS APK, its
configuration, signing identity and firmware image were not replaced. Only the
requested app, companion integration and additive boot/broker support were
deployed; no remote publication occurred. Private recovery and evidence remain
under `.local/companion/panel-installer/deployment-20261109/` (deployment began
on November 9 and completed November 10).

## Updates (companion 0.1.38)

With the app installed, **Install / update** and the **Panel app** update entity run
the `update` transaction: payload transfer, backups, handover, installation and
validation with commands suppressed, exactly as an installation. If the panel's Home
app was the panel app before the update, the script then reapplies the activation step
(Home, markers, the owner's interaction-test policy) and ends `activated`; otherwise
it ends `installed_test_mode`. Failures recover to the previous app and GVS. The
update branch was validated in a host sandbox with stubbed Android commands and
on the owner’s physical panel on 2026-11-11 with companion 0.1.41. The update
returned the active app to normal mode, retained sign-in, and restored ordinary
ADB access and read-only system state.

## Discovery (companion 0.1.39)

HA discovers GVS devices through DHCP by the MAC block `1C:87:76:8…` and offers them
as "GVS panel (<address>)". Adding one stores its address for Install & update; the
connection check still verifies the S7 model, API level and firmware before any
change. Panels keep being found after address changes.
