# KNX mapper support — 2026-11-05

This is a mapping/configuration audit, not physical response verification.
The baseline is the owner's captured 34 S7 module objects, current HA registry,
46 enabled HA KNX scene/cover/climate configurations, original ETS ParameterRefs
and S7 application XML. Private inputs and reports remain in
`.local/companion/entity-types/` and `.local/ets-mapping/`.

| S7 objects / HA type | Result | Remaining requirement |
| --- | --- | --- |
| Light / switch | Identified switch, absolute brightness and percentage colour-temperature roles supported. Added the DPT 5.001 “Brightness dimming” alias. | Complete matching command/feedback roles, compatible bounds and names; relative dimming, RGB and other unresolved functions remain blocked. |
| Relative dimming | Identified DPT 3.007 and native ofun 3/5 c02 brighter/stop/darker payloads. APK offers bounded 250 ms pulses, automatic stop and cancellation. | HA 2026.11 KNX lights expose absolute brightness only. Relative-only channels remain unapprovable; DPT 3.007 is never matched as DPT 5.001. Physical response/delivery after connection loss remain unverified. |
| Scene | Implemented separate scene-module joining, address plus scene-number matching, automatic scene extraction during Dahoam-owned ETS project import, payload display and fingerprint validation. | Automatically retained scene evidence for the current parsed project. HA approval remains explicit; updated apps import compatible approvals automatically after sync. |
| Cover / blind / garage | Typed up/down, stop, stop/slat-step, position/tilt and feedback comparison. Position covers 12–14 require the identified application and APK adapter 2. Native position/tilt now convert closure to HA opening percentage. | Default HA polarity and complete roles must agree. Passive feedback is receive evidence; multiple/aggregate addresses must match exactly. Travel-time estimates are not feedback. Step/move-only 10/11, including garage, remain blocked pending full-travel dispatch verification. Physical direction, travel, stop and tilt remain untested. |
| Climate | Typed comparison of nested target/shift, heat/cool and operating-mode command/feedback roles. | S7 adjustment DPT 9.001 stays distinct from HA absolute target and DPT 9.002/6.010 shifts. Absolute/base-temperature, scale and bus mode conversions remain unverified; approvals stay blocked. APK serial mode ordinals are not raw DPT mode bytes. |
| Media | Automatic mapping not implemented. Native local module controls/feedback now support functions 25–29. | KNX-to-HA media routing semantics. A Sonos HA entity is not a KNX UI-store entity; names cannot establish its automation-backed address mapping. HA media control remains available. |
| Sensor / display | Automatic mapping not implemented. Native local typed readings now cover functions 30–42. | Mapping each read-only role, unit and scale to HA. A combined power/energy object can correspond to multiple HA sensors, conflicting with the current one-to-one control-route model. |
| Alarm | Not implemented. One captured alarm object. | Separate input and message roles, alarm-specific behavior and APK support; not a generic switch route. |
| 2-bit command | Automatic mapping not implemented. Native function 43 now exposes confirmed configured short/long module actions. | DPT 2.001 command/priority mapping semantics. Module short/long commands are not raw priority bytes or ordinary scene descriptors. |
| Unlinked/unnamed slots | Remain unresolved. | Four blank regular slots, one named dimmer with no linked addresses and one blank scene slot. Unnamed does not mean unused. |
| Other HA domains | No direct S7 mapping adapter. | Binary sensors, buttons, selects, text, weather and unrelated HA entities remain available through HA. Their mere presence does not mean the S7 has a corresponding route. YAML-only KNX configurations are not exposed through the current UI-store adapter. |

Scene matching previously failed in three places: only regular MD-7 channels
were joined, scene addresses/numbers were discarded, and every exact match
required switch feedback. Scenes actually occupy MD-9 instances 1–8 under a
shared scene channel, corresponding to local slots 1.121–1.128. The application
definition identifies P-28 as the 1–64 scene number and P-2 as the icon. HA's
parsed ETS project contains the address/DPT but not those parameter values.

Read-only comparisons establish four exact scene configurations: Alles aus,
Licht an, Licht aus and Cozy. In particular, **Licht an → KNX Wohnzimmer Licht an**
uses group address **5/0/1**, scene **20** on both sides. Licht aus uses the same
address with scene 21; Cozy uses scene 24. Matching only the address would confuse
these scenes. Three captured music scenes have no matching HA KNX scene entity.

Original and live parsed project metadata differ because of parser version and
language settings. ETS project GUID, last-modified revision, and every S7
communication object's module identity, number, role, datatype and address links
were compared before exporting the supplement against the current parsed result.
The supplement's project fingerprint includes the whole current parsed project;
a later parser change conservatively requires a fresh export.

Primary HA reference: [KNX scenes and domain configuration](https://www.home-assistant.io/integrations/knx/#scene).

After the owner restarted HA, native file-upload/options APIs imported the
supplement into the populated AVD profile. Live review confirms Licht an,
Licht aus and Cozy ready for approval; Alles aus is exact but outside sync.
The brightness alias also makes the Kücheninsel proposal ready. Existing three
approvals and all sync/account settings are unchanged. Final coverage is
3 approved, 4 ready, 6 needing attention and 21 unresolved, across 34 objects.
All 54 host tests, isolated browser checks, deployed-source/served-JavaScript
hash comparisons and the final HA configuration check passed. No scene was
activated and no physical-panel route was applied during that initial scene-matching audit.

Dahoam now owns its ETS project import (0.1.11). Scene details are extracted
inside that import and saved with the project in Dahoam storage. There is no
scene-parameter JSON workflow and no interception of HA's KNX importer. Existing
verified evidence and approvals remain valid. Existing installations can read
HA's parsed project until an own project is supplied. Updating HA's built-in
project alone does not extract new scene details for Dahoam. Invalid imports or
failed saves preserve the previous Dahoam project; the archive/password are not
retained. After the owner-authorized restart, 0.1.11 is active and the previous 0.1.10
runtime hook is no longer installed. Live checks preserved all seven approvals.
