# Stock GVS SIP ownership — 2026-11-06

Read-only static inspection of the same retained GVS 4.6.4 APK identified in
[the settings investigation](gvs-settings-overlay.md). Focused REA responses are
private in `.local/gvs-sip-analysis/static-evidence.json`.

## Observations

- The APK manifest declares its own `visual_intercom.service.SipAccountService`
  alongside call/answer activities (prior package evidence
  `ev_811cea996ef7a8378f00bc3c9de4e98938efcbd8dcbe41f254a908485ec572fe`).
- That service manages local, server, cloud and proxy account paths. Its
  `loginSipAccount` passes configured account parameters to the APK's
  `PjsipBusiness.login`, or calls `loginLocalAccount` for a local address.
  Evidence: `ev_f56024ee689356f28fa0121f0b33b73b35e4420d7c01eea2e99c1a2fcd069bf2`,
  `ev_e48cb3d704c8994076c3ca0f2115c278425d2b4347e60ad9e4cc82522c1c7f59`.
- APK class `com.gvs.pjsip.PjsipService` contains account handling, outgoing and
  incoming call operations, hangup, DTMF and transfer methods. The name alone
  does not imply an independently installed Android service. Evidence:
  `ev_ed62871a94d75b9fc8185186712839f3a44ad0650d6e60065ec55335efa3669d`.
- `PjsipManager` owns an `org.pjsip.pjsua2.Endpoint`; its `init` calls libCreate,
  libInit, transportCreate and libStart and configures audio/video codecs.
  Evidence: `ev_3538b2ab43cb9989c1cec509c1261d88c251217969621b025f5972e82d223940`,
  `ev_889b3580981a44003379ac6512a8c204471b80710e0c3e673f6322dd46e5ee86`.
- Ordinary local ZIP inspection confirms `lib/armeabi-v7a/libpjsua2.so` is
  packaged in the original APK.
- Current repository `HardwareHelper.acquire` disables and force-stops the GVS
  package while Dahoam holds exclusive hardware ownership. This is source
  inspection, not a new live panel-state check.

## Conclusion and limits

The inspected SIP client/intercom implementation belongs to the GVS application,
including an embedded PJSIP engine. Its Android background service is a component
of that same package, not evidence of a separately installed system SIP backend.
Replacing the foreground/Home screen alone need not terminate background SIP;
the current exclusive takeover's package disable/force-stop does stop that
package's implementation. Dahoam does not inherit it automatically.

Android supplies underlying network/audio facilities; this investigation did not
audit every firmware daemon, external SIP server, proxy, or native-library call.
No current registration state, actual incoming call, background coexistence or
cross-app SIP API was tested. No device or configuration was changed.
