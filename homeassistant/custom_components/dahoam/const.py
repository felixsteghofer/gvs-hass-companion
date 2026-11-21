"""Companion protocol constants."""

PRODUCT_NAME = "GVS Hass Companion"
PRODUCT_SLUG = "gvs-hass-companion"

# Retained for installed profiles, entity IDs, API clients and stored configuration.
DOMAIN = "dahoam"
PROTOCOL = 1
SIGNAL = "dahoam_profile_changed"
MAX_OBJECTS = 128
OFFLINE_GRACE = 30  # seconds; covers the APK resubscribing after an invalidate


def connectivity_signal(entry_id):
    return f"dahoam_connectivity_{entry_id}"


def panel_device_info(panel):
    """One HA device per panel profile, shared by its audio, LED and camera entities."""
    mac = getattr(panel.entry, "unique_id", None)
    # A discovered panel's MAC lets HA's DHCP watcher follow its address changes.
    connections = {("mac", mac)} if isinstance(mac, str) and len(mac) == 17 and mac.count(":") == 5 else set()
    return {
        "connections": connections,
        "identifiers": {(DOMAIN, panel.entry.entry_id)},
        "name": panel.entry.title, "manufacturer": "GVS", "model": "Smart Touch S7",
        # Shown as a button on the device page; opens this panel's settings page.
        "configuration_url": f"homeassistant://dahoam/{panel.entry.entry_id}",
    }
