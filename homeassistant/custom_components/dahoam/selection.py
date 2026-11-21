"""Persistent entity rules behind HA's native object and target selectors."""

import copy
import re

TARGET_KEYS = ("entity_id", "device_id", "area_id", "floor_id", "label_id")
LEGACY_KEYS = ("entities", "areas", "labels", "exclude", "dependencies", "controls")
PREDICATE_KEYS = ("domains", "excluded_domains", "entity_categories", "integrations", "device_classes")
DOMAIN_LABELS = {
    "light": "Lights", "cover": "Blinds & covers", "climate": "Heating & climate",
    "switch": "Switches", "fan": "Fans", "media_player": "Media players",
    "scene": "Scenes", "button": "Buttons", "vacuum": "Vacuums",
    "lawn_mower": "Lawn mowers", "sensor": "Sensors", "binary_sensor": "Binary sensors",
    "camera": "Cameras", "image": "Images", "weather": "Weather", "calendar": "Calendars",
    "number": "Numbers", "select": "Selections", "input_boolean": "Toggle helpers",
    "input_button": "Button helpers", "input_number": "Number helpers", "input_select": "Selection helpers",
    "lock": "Locks", "alarm_control_panel": "Alarms", "humidifier": "Humidifiers",
    "water_heater": "Water heaters", "valve": "Valves", "remote": "Remotes", "siren": "Sirens",
    "automation": "Automations", "script": "Scripts", "update": "Updates",
}


def default_profile_options():
    """An empty native target selects nothing."""
    return {"sync_targets": {}}


def migrate_sync_targets(options, entities, devices, areas):
    """Keep positive scopes; retire the old filter/preset layers."""
    result = copy.deepcopy(dict(options))
    if "sync_targets" in result:
        targets = normalize_target(result["sync_targets"])
    else:
        targets = {}
        include, _ = profile_rules(options)
        for rule in include:
            positive = False
            for key in TARGET_KEYS:
                ids = rule["targets"].get(key, [])
                if ids:
                    targets.setdefault(key, []).extend(ids)
                    positive = True
            if rule.get("area_assigned"):
                targets.setdefault("area_id", []).extend(areas)
                positive = True
            if not positive:
                selected, _ = selected_entities({"include_rules": [rule], "exclude_rules": []}, entities, devices, areas)
                targets.setdefault("entity_id", []).extend(sorted(selected))
        targets = {key: list(dict.fromkeys(values)) for key, values in targets.items() if values}
    for key in (*LEGACY_KEYS, "include_rules", "exclude_rules", "selection_domains"):
        result.pop(key, None)
    result["sync_targets"] = targets
    return result


def static_ids(value):
    values = [value] if isinstance(value, str) else value
    if not isinstance(values, list) or len(values) > 16384:
        raise ValueError("Expected a list of static IDs")
    if any(not isinstance(v, str) or not v or len(v) > 255 or any(mark in v for mark in ("{{", "{%", "{#")) for v in values):
        raise ValueError("Templates and empty IDs are not supported")
    return list(dict.fromkeys(values))


def normalize_target(target, nested=False):
    if not isinstance(target, dict) or set(target) - set(TARGET_KEYS) - ({"exclude"} if not nested else set()):
        raise ValueError("Invalid target fields")
    result = {key: static_ids(value) for key, value in target.items() if key in TARGET_KEYS}
    if target.get("exclude"):
        if not any(result.values()):
            raise ValueError("Target exceptions need a positive target")
        result["exclude"] = normalize_target(target["exclude"], nested=True)
    return result


def normalize_rules(rules):
    if not isinstance(rules, list) or len(rules) > 64:
        raise ValueError("Expected at most 64 rules")
    normalized = []
    for rule in rules:
        if not isinstance(rule, dict) or set(rule) - {"name", "targets", "area_assigned", *PREDICATE_KEYS}:
            raise ValueError("Invalid rule fields")
        domains = static_ids(rule.get("domains", []))
        predicates = {key: static_ids(rule.get(key, [])) for key in PREDICATE_KEYS}
        if any(not re.fullmatch(r"[a-z][a-z0-9_]*", value) for values in predicates.values() for value in values):
            raise ValueError("Invalid predicate value")
        if set(predicates["entity_categories"]) - {"primary", "diagnostic", "config"}:
            raise ValueError("Invalid entity category")
        assigned = rule.get("area_assigned", False)
        if not isinstance(assigned, bool):
            raise ValueError("Area assignment must be a boolean")
        targets = normalize_target(rule.get("targets", {}))
        if not any(predicates.values()) and not assigned and not any(targets.get(key) for key in TARGET_KEYS):
            raise ValueError("Choose a predicate or target in every rule")
        name = rule.get("name", "")
        if not isinstance(name, str) or len(name) > 120:
            raise ValueError("Invalid rule name")
        result = {"name": name.strip(), "domains": domains, "targets": targets}
        result.update({key: value for key, value in predicates.items() if key != "domains" and key in rule})
        if "area_assigned" in rule:
            result["area_assigned"] = assigned
        normalized.append(result)
    return normalized


def profile_rules(options):
    """Migrate the view without rewriting storage or changing old membership."""
    if "sync_targets" in options:
        target = normalize_target(options["sync_targets"])
        return (normalize_rules([{"targets": target}]) if any(target.get(key) for key in TARGET_KEYS) else []), []
    if "include_rules" in options:
        include = copy.deepcopy(options["include_rules"])
    else:
        target = {}
        for key, value in (("entity_id", list(options.get("entities", [])) + list(options.get("dependencies", []))),
                           ("area_id", options.get("areas", [])), ("label_id", options.get("labels", []))):
            if value:
                target[key] = list(dict.fromkeys(value))
        include = [{"name": "Existing selection", "targets": target}] if target else []
    if "exclude_rules" in options:
        exclude = copy.deepcopy(options["exclude_rules"])
    else:
        excluded = options.get("exclude", [])
        exclude = [{"name": "Existing exclusions", "targets": {"entity_id": list(excluded)}}] if excluded else []
    return normalize_rules(include), normalize_rules(exclude)


def _compile_target(target):
    result = {key: set(target.get(key, [])) for key in TARGET_KEYS}
    if target.get("exclude"):
        result["exclude"] = _compile_target(target["exclude"])
    return result


def _target_matches(target, eid, entity, device, area):
    labels = set(entity.get("labels", [])) | set(device.get("labels", [])) | set(area.get("labels", []))
    match = (eid in target["entity_id"] or entity.get("registry_id") in target["entity_id"] or "all" in target["entity_id"]
             or entity.get("device_id") in target["device_id"] or device.get("parent_device_id") in target["device_id"]
             or (entity.get("area_id") or device.get("area_id")) in target["area_id"]
             or area.get("floor_id") in target["floor_id"] or bool(labels & target["label_id"]))
    return match and not (target.get("exclude") and _target_matches(target["exclude"], eid, entity, device, area))


def selection_rows(options, entities, devices, areas):
    """One evaluator for both the panel and the editor's exact preview."""
    include, exclude = profile_rules(options)
    allowed_domains = set() if "sync_targets" in options else set(static_ids(options.get("selection_domains", [])))

    def compile_rules(rules):
        return [dict({key: set(r.get(key, [])) for key in PREDICATE_KEYS}, target=_compile_target(r["targets"]),
                     scoped=any(r["targets"].get(key) for key in TARGET_KEYS), area_assigned=r.get("area_assigned", False)) for r in rules]

    include, exclude = compile_rules(include), compile_rules(exclude)
    for eid, entity in entities.items():
        device = devices.get(entity.get("device_id"), {})
        area = areas.get(entity.get("area_id") or device.get("area_id"), {})
        domain = eid.split(".", 1)[0]

        def matches(rule):
            return ((not rule["domains"] or domain in rule["domains"])
                    and domain not in rule["excluded_domains"]
                    and (not rule["entity_categories"] or (entity.get("entity_category") or "primary") in rule["entity_categories"])
                    and (not rule["integrations"] or entity.get("platform") in rule["integrations"])
                    and (not rule["device_classes"] or (entity.get("device_class") or entity.get("original_device_class")) in rule["device_classes"])
                    and (not rule["area_assigned"] or bool(area))
                    and (not rule["scoped"] or _target_matches(rule["target"], eid, entity, device, area)))

        included = [index for index, rule in enumerate(include) if matches(rule)]
        excluded = [index for index, rule in enumerate(exclude) if matches(rule)]
        disabled = bool(entity.get("disabled_by"))
        type_allowed = not allowed_domains or domain in allowed_domains
        yield eid, {"included_by": included, "excluded_by": excluded, "disabled": disabled,
                    "type_allowed": type_allowed, "selected": bool(included) and not excluded and not disabled and type_allowed}


def selected_entities(options, entities, devices, areas):
    """OR between targets, optional type restriction, then exclusions win."""
    chosen = {eid for eid, row in selection_rows(options, entities, devices, areas) if row["selected"]}
    # HA user permissions and supported actions are still checked downstream.
    return chosen, set(chosen)
