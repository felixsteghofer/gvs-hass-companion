"""Badges: a short row of read-only entity states at the top of the panel's Favoriten page.

The admin picks entities on the panel page, in the order they appear, each with an
optional alias shown instead of the entity name. Their states reach the panel like
any selected entity (read only, never controls), so a badge can open its detail
view. Templates and conditions are not supported; a template sensor in HA can
prepare text such as the next waste collection.
"""
import re

MAX_BADGES = 12
MAX_ALIAS = 40
OPTION = "favorite_badges"
_ENTITY = re.compile(r"[a-z_]+\.[a-z0-9_]+")


def validate_badges(value):
    """Ordered badges as [{"entity_id", "name"?}]; plain entity IDs (0.1.63–0.1.65) are accepted too."""
    if not isinstance(value, list) or len(value) > MAX_BADGES:
        raise ValueError(f"Choose at most {MAX_BADGES} badges")
    result, seen = [], set()
    for item in value:
        if isinstance(item, str):
            item = {"entity_id": item}
        if not isinstance(item, dict) or set(item) - {"entity_id", "name"}:
            raise ValueError("Badges must be entity IDs")
        eid, name = item.get("entity_id"), item.get("name", "")
        if not isinstance(eid, str) or not _ENTITY.fullmatch(eid) or len(eid) > 255:
            raise ValueError("Badges must be entity IDs")
        if not isinstance(name, str) or len(name.strip()) > MAX_ALIAS:
            raise ValueError(f"Aliases have at most {MAX_ALIAS} characters")
        if eid in seen:
            continue
        seen.add(eid)
        result.append({"entity_id": eid, "name": name.strip()} if name.strip() else {"entity_id": eid})
    return result


def entry_badges(entry):
    """Stored badges; invalid stored data counts as none rather than failing the profile."""
    try:
        return validate_badges(entry.options.get(OPTION, []))
    except ValueError:
        return []


def describe(hass, entry):
    rows = []
    for badge in entry_badges(entry):
        state = hass.states.get(badge["entity_id"])
        rows.append({**badge, "available": state is not None,
                     "entity_name": state.attributes.get("friendly_name", badge["entity_id"]) if state else badge["entity_id"]})
    return rows
