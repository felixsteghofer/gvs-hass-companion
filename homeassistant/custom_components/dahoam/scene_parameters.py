"""Supplement the parsed ETS project with the S7 parameters it omits.

Only the identified S7 application is supported. P-2 is the icon, not the
scene number. P-28 is 1-based and defaults to 1 in this application.
"""

import re

from .model import digest

APPLICATION = "M-0085_A-0092-12-8192"


def extract_parameters(project, device_address, parameters):
    device = project.get("devices", {}).get(device_address, {})
    if device.get("application") != APPLICATION:
        raise ValueError("Unsupported S7 application")
    if not isinstance(parameters, list) or len(parameters) > 10000:
        raise ValueError("Invalid ETS parameters")
    values = {}
    pattern = re.compile(re.escape(APPLICATION) + r"_MD-9_M-23_MI-([1-8])_P-(1|28)_R-\2")
    for parameter in parameters:
        if not isinstance(parameter, dict):
            raise ValueError("Invalid ETS parameter")
        match = pattern.fullmatch(str(parameter.get("RefId", "")))
        if match:
            key = (int(match[1]), int(match[2]))
            if key in values:
                raise ValueError("Duplicate scene parameter")
            values[key] = parameter.get("Value")
    scenes = {}
    for instance in range(1, 9):
        name = values.get((instance, 1))
        if not isinstance(name, str) or not name.strip() or len(name) > 160:
            continue
        raw = values.get((instance, 28), "1")
        if isinstance(raw, bool) or not re.fullmatch(r"[0-9]{1,2}", str(raw)) or not 1 <= int(raw) <= 64:
            raise ValueError("Invalid scene number")
        scenes[f"1.{120 + instance}"] = {"name": name.strip(), "number": int(raw)}
    if not scenes:
        raise ValueError("No named S7 scenes in ETS parameters")
    return {"project_fingerprint": digest(project), "device_address": device_address,
            "source_fingerprint": digest(parameters), "scenes": scenes}


def validate_evidence(value, project, device_address, fingerprint=None):
    """Reject stale/cross-project evidence; never use a name to establish a route.

    Pass a precomputed ``fingerprint`` of ``project`` to avoid re-hashing a large project.
    """
    fingerprint = digest(project) if fingerprint is None else fingerprint
    if not isinstance(value, dict) or value.get("project_fingerprint") != fingerprint or value.get("device_address") != device_address:
        raise ValueError("Scene evidence belongs to a different ETS project or device")
    if project.get("devices", {}).get(device_address, {}).get("application") != APPLICATION:
        raise ValueError("Unsupported S7 application")
    source = value.get("source_fingerprint", "")
    if not isinstance(source, str) or not re.fullmatch(r"[0-9a-f]{64}", source):
        raise ValueError("Missing source fingerprint")
    scenes = value.get("scenes")
    if not isinstance(scenes, dict) or not 1 <= len(scenes) <= 8:
        raise ValueError("Invalid scene evidence")
    for uid, scene in scenes.items():
        if not re.fullmatch(r"1\.12[1-8]", uid) or not isinstance(scene, dict):
            raise ValueError("Invalid scene slot")
        if type(scene.get("number")) is not int or not 1 <= scene["number"] <= 64:
            raise ValueError("Invalid scene number")
        if not isinstance(scene.get("name"), str) or not scene["name"].strip() or len(scene["name"]) > 160:
            raise ValueError("Invalid scene name")
    return value
