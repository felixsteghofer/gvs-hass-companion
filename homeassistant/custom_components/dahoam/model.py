"""Pure profile selection and conservative ETS address matching.

Names are evidence for review only. No route is approved by this module.
"""

import hashlib
import json
import re

from .selection import selected_entities
from .mapping_semantics import S7_ROLES, semantic_warnings, typed_entity_roles


def digest(value):
    return hashlib.sha256(json.dumps(value, sort_keys=True, separators=(",", ":")).encode()).hexdigest()


def address(value):
    """Normalize all ETS group address display styles to the 16-bit value."""
    if isinstance(value, bool) or value is None:
        raise ValueError("Invalid group address")
    parts = str(value).split("/")
    if len(parts) == 3:
        main, middle, sub = map(int, parts)
        if not (0 <= main <= 31 and 0 <= middle <= 7 and 0 <= sub <= 255):
            raise ValueError("Invalid group address")
        return main * 2048 + middle * 256 + sub
    if len(parts) == 2:
        main, sub = map(int, parts)
        if not (0 <= main <= 31 and 0 <= sub <= 2047):
            raise ValueError("Invalid group address")
        return main * 2048 + sub
    result = int(value)
    if not 0 <= result <= 65535:
        raise ValueError("Invalid group address")
    return result


# Only roles whose S7 communication-object meanings have been identified.
ROLE_NAMES = {
    "switch": "switch", "switch, status": "switch_state",
    "brightness value": "brightness", "brightness, status": "brightness_state",
    "brightness dimming": "brightness",
    "percentage colour temperature": "color_temp", "percentage colour temperature, status": "color_temp_state",
}
GA_ROLES = {"ga_switch": "switch", "ga_brightness": "brightness", "ga_color_temp": "color_temp", "ga_scene": "scene"}
LEGACY_ROLES = {"address": "switch", "state_address": "switch_state", "brightness_address": "brightness",
                "brightness_state_address": "brightness_state", "color_temperature_address": "color_temp",
                "color_temperature_state_address": "color_temp_state"}


def entity_roles(config, domain=None):
    """Read the UI store shape; preserve unsupported configuration as a warning."""
    data = config.get("data", {})
    knx = data.get("knx", data)
    roles, unsupported, handled = typed_entity_roles(knx, domain, address)
    for key, value in knx.items():
        if key in handled:
            continue
        if key in GA_ROLES and isinstance(value, dict):
            role = GA_ROLES[key]
            for suffix, field in (("", "write"), ("_state", "state")):
                if value.get(field) is not None:
                    roles[role + suffix] = {address(value[field])}
            if value.get("passive"):
                unsupported.append(key + ": passive addresses")
            if key == "ga_scene" and (value.get("state") is not None or value.get("dpt") not in (None, "17.001", "18.001")):
                unsupported.append("scene datatype or state configuration requires review")
            if key == "ga_color_temp" and str(value.get("dpt", "")).replace("DPT-", "") not in ("5.001", "percent"):
                unsupported.append("colour-temperature conversion requires review")
        elif key in LEGACY_ROLES and value is not None:
            values = value if isinstance(value, list) else [value]
            roles[LEGACY_ROLES[key]] = {address(v) for v in values}
        elif key == "scene_number":
            if type(value) is not int or not 1 <= value <= 64:
                unsupported.append("invalid HA scene number")
        elif value is not None and (key.startswith("ga_") or "address" in key or key == "color"):
            unsupported.append(key)
    return roles, unsupported


def compatible(entity_id, function):
    domain = entity_id.split(".", 1)[0]
    return (domain in ("light", "switch") and str(function) in ("1", "2", "3", "4", "5", "6", "7", "8", "9")) or (domain == "cover" and str(function) in ("10", "11", "12", "13", "14")) or (domain == "climate" and str(function) == "19") or (domain == "scene" and str(function) == "44")


def panel_channels(project, device_address, inventory, scene_evidence=None):
    """Join regular S7 ETS channel instances to observed module slots."""
    device = project.get("devices", {}).get(device_address, {})
    if (device.get("manufacturer_name") or "").casefold() != "gvs" or "S7" not in (device.get("hardware_name") or "").upper():
        return []
    result = []
    for channel_id, channel in device.get("channels", {}).items():
        match = re.search(r"MD-7_M-21_MI-(\d+)_", channel_id)
        if not match:
            continue
        uid = "1." + match[1]
        observed = inventory.get(uid)
        if not observed:
            continue
        roles, objects, unknown = {}, [], []
        for object_id in channel.get("communication_object_ids", []):
            obj = project.get("communication_objects", {}).get(object_id)
            if not obj or not obj.get("group_address_links"):
                continue
            objects.append(obj)
            text = obj.get("function_text", "").strip().lower()
            typed = {S7_ROLES[(text, dpt.get("main"), dpt.get("sub"))]
                     for dpt in obj.get("dpts", []) if (text, dpt.get("main"), dpt.get("sub")) in S7_ROLES}
            role = ROLE_NAMES.get(text)
            expected_dpt = (1, 1) if role and role.startswith("switch") else (5, 1)
            valid_dpt = any((dpt.get("main"), dpt.get("sub")) == expected_dpt for dpt in obj.get("dpts", []))
            if len(typed) == 1 and len(obj.get("dpts", [])) == 1:
                roles.setdefault(typed.pop(), set()).update(address(a) for a in obj["group_address_links"])
            elif role and valid_dpt and len(obj.get("dpts", [])) == 1:
                roles.setdefault(role, set()).update(address(a) for a in obj["group_address_links"])
            else:
                unknown.append(obj.get("function_text", obj.get("name", "unknown")))
        name = channel.get("name", "")
        expected = name.split("-", 1)[-1].strip()
        actual = observed.get("title", "").strip()
        result.append({"uid": uid, "name": name, "roles": roles, "objects": objects,
                       "unknown": unknown, "name_agrees": actual == expected,
                       "inventory": observed, "application": device.get("application")})
    # Scenes use their own module instances, collected under one ETS channel.
    # The parsed project has addresses/DPTs but omits scene-number parameters.
    from .scene_parameters import validate_evidence
    try:
        supplement = validate_evidence(scene_evidence, project, device_address)
    except ValueError:
        supplement = None
    scene_objects = {}
    for channel in device.get("channels", {}).values():
        for object_id in channel.get("communication_object_ids", []):
            match = re.search(r"/MD-9_M-23_MI-([1-8])_O-2-0_R-1$", object_id)
            if match:
                scene_objects.setdefault("1." + str(120 + int(match[1])), []).append(object_id)
    for uid, object_ids in scene_objects.items():
        observed = inventory.get(uid)
        if not observed or str(observed.get("ofun")) != "44":
            continue
        roles, objects, unknown = {}, [], []
        for object_id in object_ids:
            obj = project.get("communication_objects", {}).get(object_id)
            if not obj or not obj.get("group_address_links"):
                continue
            objects.append(obj)
            if obj.get("function_text", "").strip().lower() in ("scene", "scene control") and {"main": 18, "sub": 1} in obj.get("dpts", []):
                roles.setdefault("scene", set()).update(address(a) for a in obj["group_address_links"])
            else:
                unknown.append(obj.get("function_text", "Unknown scene datatype"))
        scene = supplement["scenes"].get(uid) if supplement else None
        result.append({"uid": uid, "name": observed.get("title", ""), "roles": roles,
                       "objects": objects, "unknown": unknown, "name_agrees": bool(scene and scene["name"] == observed.get("title", "").strip()),
                       "inventory": observed, "scene_parameters": scene,
                       "scene_source": supplement["source_fingerprint"] if supplement else None})
    return result


# Roles a light approval may leave out. Switch and its feedback must always match;
# the panel then never sends or reads an excepted role for that object.
EXCEPTABLE = {"light": {"brightness", "brightness_state", "color_temp", "color_temp_state"}}
BOUND_WARNINGS = {"colour-temperature bounds differ or are missing", "colour-temperature bounds are invalid"}


def exceptions_for(candidate):
    """Sorted roles to leave out for a partial light match, or None if not approvable that way."""
    domain = candidate["entity_id"].split(".", 1)[0]
    if candidate["status"] != "partial" or domain not in EXCEPTABLE or not {"switch", "switch_state"} <= set(candidate["matching"]):
        return None
    differing = set(candidate["conflicts"]) | set(candidate["missing"]) | set(candidate["extra"])
    if not differing or not differing <= EXCEPTABLE[domain]:
        return None
    # Bounds only matter for colour-temperature commands; any other warning still blocks.
    if any(w not in BOUND_WARNINGS or "color_temp" not in differing for w in candidate["warnings"]):
        return None
    return sorted(differing)


def approvable(candidate):
    """Exact, or a partial light match the panel app can run with explicit exceptions."""
    return candidate["status"] == "exact" or (candidate.get("exceptions") is not None and candidate.get("supports_exceptions"))


def approval_record(candidate):
    record = {"uid": candidate["uid"], "fingerprint": candidate["fingerprint"]}
    if candidate["status"] != "exact":
        record["exceptions"] = list(candidate["exceptions"])
    return record


def approved_mappings(report, approved):
    """Revalidate evidence and reject both directions of ambiguous assignment.

    Exception approvals reach the panel as status "exact_with_exceptions": apps that do
    not know the exception list only apply "exact" and therefore ignore them safely.
    """
    candidates = [c for c in report["candidates"] if approvable(c)]
    result = []
    for c in candidates:
        if (sum(other["uid"] == c["uid"] for other in candidates) == 1
                and sum(other["uid"] == c["uid"] for other in approved.values()) == 1
                and approved.get(c["entity_id"]) == approval_record(c)):
            result.append(c if c["status"] == "exact" else dict(c, status="exact_with_exceptions"))
    return result


# A proposal needs at least one matching command address. Shared feedback or central
# addresses (one heat/cool status for every room, one colour-temperature status reused
# by a neighbour) are not evidence that a channel controls this entity.
PRIMARY_ROLES = {"light": {"switch", "brightness"}, "switch": {"switch"}, "cover": {"move", "position"},
                 "climate": {"target_temperature", "setpoint_shift", "operation_mode"}, "scene": {"scene"}}


def review(entity_id, config, channels):
    domain = entity_id.split(".", 1)[0]
    roles, unsupported = entity_roles(config, domain)
    result = []
    for channel in channels:
        if not compatible(entity_id, channel["inventory"].get("ofun")):
            continue
        common = set(roles) & set(channel["roles"])
        matching = sorted(role for role in common if roles[role] == channel["roles"][role])
        if not matching or (domain in PRIMARY_ROLES and not PRIMARY_ROLES[domain] & set(matching)):
            continue
        conflicts = sorted(role for role in common if roles[role] != channel["roles"][role])
        missing = sorted(set(roles) - set(channel["roles"]))
        extra = sorted(set(channel["roles"]) - set(roles))
        knx_config = config.get("data", {}).get("knx", config.get("data", {}))
        warnings = list(unsupported) + semantic_warnings(domain, knx_config, channel)
        payload = None
        domain = entity_id.split(".", 1)[0]
        if domain == "scene":
            number = config.get("data", {}).get("knx", config.get("data", {})).get("scene_number")
            scene = channel.get("scene_parameters")
            payload = {"ha": number, "knx": scene["number"] if scene else None}
            if scene is None:
                warnings.append("Scene details are unavailable for this project; import the ETS project under the panel’s KNX settings")
            elif type(number) is int and number != scene["number"]:
                # KNX scenes share one group address and differ only by number: another
                # scene on the same address is not a candidate for this slot.
                continue
            elif type(number) is not int:
                warnings.append("scene numbers differ or are invalid")
        if "color_temp" in roles:
            knx_config = config.get("data", {}).get("knx", config.get("data", {}))
            try:
                if (float(knx_config.get("color_temp_min", -1)), float(knx_config.get("color_temp_max", -1))) != (float(channel["inventory"].get("ospmin", -2)), float(channel["inventory"].get("ospmax", -2))):
                    warnings.append("colour-temperature bounds differ or are missing")
            except (ValueError, TypeError):
                warnings.append("colour-temperature bounds are invalid")
        if not channel["name_agrees"]:
            warnings.append("Panel module name is empty; ETS name is shown" if not channel["inventory"].get("title", "").strip() else "ETS and captured panel names differ")
        if channel["unknown"]:
            warnings.append("S7 has additional unresolved functions")
        required = ({"scene"} if domain == "scene" else
                    {"position", "position_state"} if domain == "cover" and str(channel["inventory"].get("ofun")) in ("12", "13", "14") else
                    {"move", "position_state"} if domain == "cover"
                    else {"target_temperature", "target_temperature_state"} if domain == "climate" else {"switch", "switch_state"})
        if domain in ("cover", "climate") and required - set(matching):
            warnings.append("Required matching roles: " + ", ".join(sorted(required - set(matching))))
        exact = required <= set(matching) and not (conflicts or missing or extra or warnings)
        # Capability flags the panel app adds to its inventory are not address evidence.
        evidence = {"entity_id": entity_id, "config": config, "channel": channel["objects"],
                    "inventory": {k: v for k, v in channel["inventory"].items() if k != "route_roles"}}
        if domain in ("cover", "climate"):
            evidence.update(application=channel.get("application"), adapter_version=2)
        if domain == "scene":
            # Only this slot's scene evidence; a hash of all S7 parameters would invalidate
            # every scene approval on any unrelated project change or re-import.
            evidence.update(scene_parameters=channel.get("scene_parameters"))
        result.append({"entity_id": entity_id, "uid": channel["uid"], "name": channel["name"],
                       "status": "exact" if exact else "partial", "matching": matching,
                       "conflicts": conflicts, "missing": missing, "extra": extra,
                       "warnings": warnings, "fingerprint": digest(evidence),
                       "addresses": {role: {"ha": sorted(roles.get(role, set())), "knx": sorted(channel["roles"].get(role, set()))}
                                     for role in sorted(set(roles) | set(channel["roles"]))}})
        if payload is not None:
            result[-1]["scene_number"] = payload
        result[-1]["exceptions"] = exceptions_for(result[-1])
        result[-1]["supports_exceptions"] = str(channel["inventory"].get("route_roles")) == "1"
        if domain == "cover":
            result[-1]["adapter_version"] = 2
    exacts = [item for item in result if item["status"] == "exact"]
    if len(exacts) > 1:
        for item in exacts:
            item["status"] = "ambiguous"
    return result
