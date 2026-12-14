"""Config-entry diagnostics: profile shape and live status, never credentials."""
from homeassistant.components.diagnostics import async_redact_data

from .cards import entry_cards
from .const import DOMAIN

REDACT = {"user_id", "host", "address", "password", "token", "url", "birthdays"}


async def async_get_config_entry_diagnostics(hass, entry):
    panel = hass.data.get(DOMAIN, {}).get(entry.entry_id)
    options = dict(entry.options)
    result = {
        "entry": {"title": entry.title, "version": entry.version,
                  "options": async_redact_data({k: v for k, v in options.items() if k not in ("approved", "cards")}, REDACT)},
        "approvals": len(options.get("approved", {})),
        "cards": [{"id": c.get("id"), "type": c.get("type"), "areas": len(c.get("areas", []))} for c in entry_cards(entry)],
    }
    if panel is None:
        return result | {"loaded": False}
    snapshot = panel.snapshot(None)
    result |= {
        "loaded": True,
        "connected": panel.connected,
        "last_seen": panel.last_seen,
        "receivers": {name: getattr(panel, name).connection is not None for name in ("audio", "leds", "camera", "bell")},
        "selected_entities": len(snapshot["entities"]),
        "controllable_entities": len(snapshot["controls"]),
        "domains": sorted({e["entity_id"].split(".", 1)[0] for e in snapshot["entities"]}),
        "knx_inventory_objects": len(panel.inventory),
        "bell_configured": bool(panel.bell.desired),
        "bell_acknowledged": bool(panel.bell.acknowledged),
        "panel_settings": {"reported": sorted(panel.settings.reported), "pending": sorted(panel.settings.pending),
                           "available": panel.settings.available},
    }
    return result
