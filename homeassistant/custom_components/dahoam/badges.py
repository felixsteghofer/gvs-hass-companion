"""Badges: a short row of read-only entity states at the top of the panel's Favoriten page.

The admin picks entities on the panel page. Their states reach the panel like
any selected entity (read only, never controls), so a badge can open its detail
view. Templates and conditions are not supported; a template sensor in HA can
prepare text such as the next waste collection.
"""
import re

MAX_BADGES = 12
OPTION = "favorite_badges"
_ENTITY = re.compile(r"[a-z_]+\.[a-z0-9_]+")


def validate_badges(value):
    if not isinstance(value, list) or len(value) > MAX_BADGES:
        raise ValueError(f"Choose at most {MAX_BADGES} badges")
    if any(not isinstance(e, str) or not _ENTITY.fullmatch(e) or len(e) > 255 for e in value):
        raise ValueError("Badges must be entity IDs")
    return list(dict.fromkeys(value))


def entry_badges(entry):
    """Stored badges; invalid stored data counts as none rather than failing the profile."""
    try:
        return validate_badges(entry.options.get(OPTION, []))
    except ValueError:
        return []


def describe(hass, entry):
    rows = []
    for eid in entry_badges(entry):
        state = hass.states.get(eid)
        rows.append({"entity_id": eid, "available": state is not None,
                     "name": state.attributes.get("friendly_name", eid) if state else eid})
    return rows
