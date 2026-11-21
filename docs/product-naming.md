# Product names and UI wording

The display name is **GVS Hass Companion**. The project/archive slug is
**`gvs-hass-companion`**. The display name reads naturally in Home Assistant and
Android; the lowercase hyphenated form is used for downloadable filenames.

The solution contains a **panel app** and a **Home Assistant integration**.
Dahoam was the previous name of this solution. NextFloor is an earlier, separate
prototype retained in this repository; it has its own Android identity and is not
renamed into the current app. “Home Assistant Android app” refers to the separate
official Android client when it appears in older setup notes.

## Wording audit

| Previous wording | Current wording | Reason |
| --- | --- | --- |
| Dahoam / Dahoam Panels | GVS Hass Companion | One product name in Android, Home Assistant and setup guidance. |
| Dahoam panels | Panels | The page already belongs to the integration; each row identifies its panel. |
| Dahoam app | Panel app | Short, contextual label for the update entity and maintenance tasks. |
| Activate Dahoam | Use gvs-hass-companion-app | Describes selecting the default Home app; it does not imply product licensing. |
| Restore GVS / GVS is Home | Use gvs native app / GVS app selected | Describes returning hardware control and selecting the vendor app, rather than restoring firmware. |
| Normal operation: the panel controls devices | Panel app active; existing test-mode policy kept | Selecting the app does not override an owner's existing test policy. |
| On the panel / entities on the panel | Configured for this panel | HA knows the selected content; an offline panel may not have received it yet. |
| GVS panel found | GVS device found | DHCP identifies the manufacturer; the S7 compatibility check happens later. |
| Dahoam → KNX-Zuordnung → Doorbell | Panel page → Doorbell | Reflects the consolidated settings surface. |
| Profil: [opaque ID] | Profil-ID: [ID] | Clearly identifies technical diagnostic information. |

Panel profiles, custom cards, ETS projects, mappings and receiver names retain
their existing meanings. A profile is a saved configuration for one panel; it is
not an HA login. The panel account identifies who may connect to that profile;
changing it does not sign Android in as that user. Mapping approval and panel sync
are separate from a verified physical response.

## Compatibility identities

This is a display-name change, without a storage or installation migration:

- HA domain and source folder: `dahoam` / `homeassistant/custom_components/dahoam`.
- Existing HA entity IDs, unique IDs, profile IDs and owner-selected panel names.
- Page URLs `/dahoam`, WebSocket commands `dahoam/*`, element names and store keys.
- Android package `org.example.dahoam`, preferences, Keystore aliases, signing
  identity, notification-channel IDs and hardware/installer protocol paths.
- Source directory `apps/dahoam-native`, toolchain/environment variable names,
  diagnostic log tags and ignored `.local/dahoam/` recovery paths.

Changing these identifiers would need explicit migrations and could otherwise
create duplicate HA devices or a second Android app with separate sign-in.
Existing custom user names and imported project names are not branding and remain
as entered. Historical findings describe the names used when they were observed.
The workspace directory is retained so existing local scripts and recovery paths
continue to work.

`homeassistant/package.py` writes `.local/companion/gvs-hass-companion.zip`.
The signed Android build adds `.local/dahoam/build/gvs-hass-companion.apk`; the
identical `dahoam.apk` remains available to the retained installer tooling.
