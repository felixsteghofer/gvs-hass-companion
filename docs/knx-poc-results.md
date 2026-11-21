# Native KNX PoC results — 2026-11-03

## Conclusion

An independently implemented Android client can use this S7's built-in KNX
hardware and its existing commissioned objects. The GVS Android process is not
required to execute the tested commands. Existing KNX module firmware and its
ETS configuration remain in use.

Both Android apps can open the UART and send commands concurrently, but their
readers consume parts of the same stream. This caused malformed frames and
missing replies. Reliable coexistence needs one serial owner with an explicit
client interface, or controlled handover. Simultaneous direct access is not a
reliable operating architecture.

## Measured comparison

| Test | GVS process | Observation |
| --- | --- | --- |
| Ordinary probe, no UART open | Running | Framework class and read/write permission checks passed |
| Open/configure/close only | Running | UART opened at 115200 through Android framework, under ordinary app UID |
| Configuration discovery | Temporarily suspended | 34 unique module-reported objects; completion marker received; 111 valid received frames; zero rejected frames |
| One configured light ON then OFF | Temporarily suspended for each command | Both commands acknowledged; HA independently reported off → on → off |
| Silent second reader for five seconds | Running | Probe consumed replies without transmitting; GVS logged a malformed response and repeated transmissions |
| Same configured light ON then OFF | Running | HA reported both changes, but the OFF run rejected two frames in the probe and GVS logged three malformed responses |
| Recovery after stopping probe | Resumed and reopened | Seven transmissions and seven receives in the recovery window; zero malformed responses; final light state off |

The final probe ran under its own ordinary application UID, with no root,
system shared UID, platform signing, GVS libraries or network permission.
HA was used for mapping inspection and independent state observation; no HA
light service was called to perform these switches. Bus feedback was observed
through HA; the investigation does not substitute that for a human visual
confirmation of the lamp.

All physical commands were limited to the single owner-specified test light.
Its initial state was off and was restored to off. Other configured objects
were enumerated, not physically exercised. No temporary group addresses or new
ETS configuration were needed.

## What remains native

The PoC implements the module protocol itself: framing, CRC8, sequence numbers,
initialization, configuration collection, acknowledgements, clock sync and
configured-object on/off. It relies on Android's existing serial driver and
the KNX module's existing firmware, not the GVS Android implementation.

Thus replacing the GVS UI/backend is feasible for these tested operations.
Implementing all GVS capabilities, every KNX datatype or a generic KNXnet/IP
gateway has not been demonstrated. The observed interface uses configured
object UIDs/functions, not arbitrary KNX group addresses. Existing hardware
firmware and commissioning must be preserved.

For parallel UIs, a shared serial backend is an architectural next step, not
an implemented result. Integrating the unchanged stock app with such a backend
would require a suitable vendor API or a separate supported adaptation; neither
has been established by this PoC.

## Isolation, recovery and evidence

The runner's ordinary force-stop isolation attempt aborted because the vendor
process immediately restarted. Temporary root ADB was then used only to suspend
and resume the vendor process for exclusive tests and to retain a coherent
private vendor app-data snapshot. The probe itself remained unprivileged.
No APK, launcher, firmware or persistent vendor setting was changed. The probe
was installed separately and the existing native app's sign-in was untouched.
After testing, the probe was stopped, GVS resumed/reopened, and ADB restored to
its ordinary shell UID. The probe remains installed for review.

The private snapshot is a recovery artifact, not a tested complete vendor
configuration restore procedure. Full original APK and retained signing
identities remain separate and unchanged. No vendor replacement was attempted.

REA/JADX method evidence, corroborating DEX disassembly and the protocol report
remain under `.local/knx-poc-analysis/`. Runtime reports, UART captures, target
mapping, independent HA observations and recovery logs remain under
`.local/knx-poc/`. These contain private configuration and must not be published.
Addresses, entity IDs and commissioned object identities are omitted here.

An initial discovery implementation rejected valid incoming frame number zero.
The receiver and ACK encoder were corrected; generated command numbers still
cycle from 1 to 100. The successful discovery results above are from that
corrected build. Protocol checks cover CRC vectors, corruption rejection,
fragmentation/resynchronization and numbering. The build's APK signature was
verified. See [source and reproduction](../apps/knx-poc/README.md).

The HA mapping was inspected through its supported KNX configuration WebSocket
command, as defined by the [Home Assistant KNX WebSocket implementation](https://github.com/home-assistant/core/blob/dev/homeassistant/components/knx/websocket.py).
