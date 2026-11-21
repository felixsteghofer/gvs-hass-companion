"""Small review views for HA's native menus, lists and Markdown tables."""

from collections import Counter
import html
import re

ROLE_LABELS = {
    "switch": "Power", "switch_state": "Power feedback",
    "brightness": "Brightness", "brightness_state": "Brightness feedback",
    "color_temp": "Colour temperature", "color_temp_state": "Colour temperature feedback",
    "scene": "Scene activation",
    "move": "Up / down", "stop": "Stop", "step": "Stop / slat step",
    "position": "Position", "position_state": "Position feedback",
    "tilt": "Tilt", "tilt_state": "Tilt feedback",
    "relative_brightness": "Relative dimming (DPT 3.007)",
    "temperature_state": "Current temperature",
    "target_temperature": "Absolute target temperature", "target_temperature_state": "Target temperature feedback",
    "setpoint_shift": "Setpoint shift", "setpoint_shift_state": "Setpoint shift feedback",
    "setpoint_adjustment": "S7 setpoint adjustment (DPT 9.001)",
    "setpoint_adjustment_state": "S7 adjustment feedback",
    "heat_cool": "Heating / cooling", "heat_cool_state": "Heating / cooling feedback",
    "operation_mode": "Operating mode", "operation_mode_state": "Operating mode feedback",
}
GROUP_LABELS = {"ready": "Ready to approve", "staged": "Pending save", "attention": "Needs attention", "unresolved": "No HA match", "approved": "Already approved"}
STATUS_HELP = {
    "s7_device_ambiguous": "Multiple GVS S7 devices were found in ETS. Choose this panel under S7 device on the KNX tab.",
    "s7_device_missing": "No compatible GVS S7 device was found in the ETS project.",
    "knx_not_loaded": "The KNX integration is not loaded. Set it up in Home Assistant first.",
    "ets_project_missing": "Import the ETS project on the KNX tab to compare addresses.",
    "s7_channels_missing": "No S7 channels are available. Check the ETS individual address and connect the panel profile to upload its KNX inventory.",
    "knx_version_unsupported": "This KNX integration version cannot provide the required project data.",
}
WARNING_LABELS = {
    "colour-temperature conversion requires review": "The colour-temperature scale needs to be checked.",
    "colour-temperature bounds differ or are missing": "The colour-temperature limits differ or are missing.",
    "colour-temperature bounds are invalid": "The colour-temperature limits are invalid.",
    "Panel module name is empty; ETS name is shown": "The panel module reports no name. The ETS channel name is shown; this does not approve an actuator route.",
    "ETS and captured panel names differ": "The ETS channel name differs from the panel's current name.",
    "S7 has additional unresolved functions": "The S7 channel has additional functions that are not yet supported.",
}


def md(value):
    """Treat names and warnings as data inside Markdown, including table cells."""
    return re.sub(r"([\\`*_{}\[\]()#+.!|>~-])", r"\\\1", html.escape(" ".join(str(value).split())))


def title(entity):
    return entity.get("name") or entity.get("original_name") or entity.get("entity_id", "Unknown entity")


def code(value):
    return "`" + " ".join(str(value).replace("`", "'").split()) + "`"


def short_channel(name):
    return re.sub(r"^KNX Channel \d+-", "", name)


def catalog(report, snapshot, approved, staged):
    entities = {e["entity_id"]: dict(e) for e in snapshot["entities"]}
    for state in snapshot.get("states", []):
        entity = entities.get(state["entity_id"])
        if entity is not None and not (entity.get("name") or entity.get("original_name")):
            entity["name"] = state.get("attributes", {}).get("friendly_name")
    from .model import approvable, approval_record
    exact_counts = Counter(c["uid"] for c in report["candidates"] if approvable(c))
    rows = {}
    for candidate in report["candidates"]:
        row = dict(candidate)
        key = row["entity_id"] + "|" + row["uid"]
        row.update(key=key, entity_name=title(entities.get(row["entity_id"], {"entity_id": row["entity_id"]})), channel_name=short_channel(row["name"]))
        eligible = approvable(row)
        evidence = approval_record(row) if eligible else {"uid": row["uid"], "fingerprint": row["fingerprint"]}
        row["approved"] = approved.get(row["entity_id"]) == evidence
        row["staged"] = staged.get(row["entity_id"]) == evidence
        row["blockers"] = []
        if exact_counts[row["uid"]] > 1 or row["status"] == "ambiguous":
            row["blockers"].append("More than one mapping matches. This needs a manual check.")
        if any(eid != row["entity_id"] and value["uid"] == row["uid"] for eid, value in approved.items()):
            row["blockers"].append("This KNX object is already approved for another HA entity. Revoke that approval first.")
        if row.get("exceptions") is not None and not row.get("supports_exceptions"):
            row["blockers"].append("Approving with exceptions needs the updated panel app. Update the panel, let it reconnect, then refresh.")
        # Approving an entity outside the sync targets also adds it to the panel.
        row["adds_to_panel"] = not row.get("in_sync", True)
        row["can_approve"] = eligible and not row["blockers"]
        row["group"] = ("approved" if row["approved"] and row["can_approve"] else "staged" if row["staged"] and row["can_approve"] else "ready" if row["can_approve"] else "attention")
        rows[key] = row
    if "knx_objects" in report:
        candidates = list(rows.values())
        for row in candidates:
            row["list_entry"] = False
        for obj in report["knx_objects"]:
            matches = [row for row in candidates if row["uid"] == obj["uid"]]
            group = ("approved" if any(r["group"] == "approved" for r in matches) else
                     "staged" if any(r["group"] == "staged" for r in matches) else
                     "ready" if any(r["group"] == "ready" for r in matches) else
                     "attention" if matches else "unresolved")
            key = "knx:" + obj["uid"]
            rows[key] = dict(obj, key=key, entity_id="", entity_name=obj["name"], channel_name=obj["name"],
                             group=group, can_approve=False, list_entry=True, candidate_keys=[r["key"] for r in matches])
        return rows
    for entity_id in report.get("unresolved", []):
        rows[entity_id] = {"key": entity_id, "entity_id": entity_id,
                           "entity_name": title(entities.get(entity_id, {"entity_id": entity_id})), "group": "unresolved", "can_approve": False}
    return rows


def overview(report, rows, staged, notice=""):
    sections = [notice] if notice else []
    if report["status"] != "ready":
        sections.append(STATUS_HELP.get(report["status"], "Review data is currently unavailable."))
    detection = report.get("device_detection", {})
    if detection.get("address"):
        sections.append("ETS S7: " + code(detection["address"]) + (" · automatically detected" if detection["status"] == "automatic" else " · selected device"))
    counts = Counter(row["group"] for row in rows.values() if row.get("list_entry", True))
    if "knx_objects" in report:
        sections.append(f"**{len(report['knx_objects'])} KNX module objects → Home Assistant**")
        sections.append("Each KNX object is counted once. Extra HA entities do not require a KNX mapping. Approved routes are distinct from proposed matches.")
    lines = ["| Review status | KNX objects |", "| :--- | ---: |"]
    lines.extend(f"| {label} | {counts[group]} |" for group, label in GROUP_LABELS.items() if counts[group])
    if not rows:
        lines.append("| No entities to review | 0 |")
    sections.append("\n".join(lines))
    if staged:
        sections.append(f"**{len(staged)} approval{'s' if len(staged) != 1 else ''} selected.** Save them when you have finished reviewing.")
    else:
        sections.append("Open a group, then choose a device to compare its addresses.")
    return "\n\n".join(sections)


def choice_label(row):
    if row.get("list_entry"):
        return f"{row['uid']} · {row['channel_name']}"
    suffix = " · Selected" if row.get("staged") else ""
    if row["group"] == "unresolved":
        return row["entity_name"]
    return f"{row['uid']} · {row['channel_name']} → {row['entity_name']}{suffix}"


def format_addresses(values):
    if not values:
        return "—"
    return ", ".join(f"`{value // 2048}/{(value % 2048) // 256}/{value % 256}`" for value in sorted(values))


def detail(row, notice=""):
    if row.get("list_entry"):
        reason = ("This module object has no linked regular S7 channel in the imported ETS data. Its function/address mapping needs additional support."
                  if not row.get("ets_channel") else
                  "The current automatic matcher does not support all of this channel's communication-object roles. No safe HA match can be proposed yet."
                  if row.get("unknown") or not row.get("roles") else
                  "No enabled HA KNX entity matched the supported group-address roles. Check the HA KNX configuration and linked ETS addresses.")
        lines = [f"**KNX {code(row['uid'])} · {md(row['channel_name'])}**", f"Module function: {code(row.get('function', ''))}", "**No HA match**", reason]
        if row.get("unknown"):
            lines.append("Unresolved ETS functions: " + ", ".join(md(v) for v in row["unknown"]))
        if row["name"] == "Unnamed KNX object":
            lines.append("This slot is unnamed. Verify whether it is used; an unnamed slot is not assumed to be unused.")
        return "\n\n".join(lines)
    lines = [f"**KNX {code(row.get('uid', ''))} · {md(row.get('channel_name', ''))}**", f"Home Assistant: **{md(row['entity_name'])}** · {code(row['entity_id'])}"]
    if notice:
        lines.insert(0, "**" + md(notice) + "**")
    if row["group"] == "unresolved":
        domain = row["entity_id"].split(".", 1)[0]
        reason = ("Scene, cover, climate and media mapping need additional function or payload support."
                  if domain in ("scene", "cover", "climate", "media_player") else
                  "No supported address match was found. Check that this entity is configured in HA's KNX UI and that the corresponding S7 channel has linked addresses.")
        lines.extend(["**No matching KNX object**", reason])
        return "\n\n".join(lines)
    state = "Selected for approval" if row.get("staged") else GROUP_LABELS[row["group"]]
    lines.extend([f"KNX: **{md(row['channel_name'])}** · Object {code(row['uid'])}", f"**{state}**"])
    addresses = row.get("addresses", {})
    roles = set(addresses) | set(row.get("matching", [])) | set(row.get("conflicts", [])) | set(row.get("missing", [])) | set(row.get("extra", []))
    table = ["| Function | HA address | KNX address | Result |", "| :--- | :--- | :--- | :--- |"]
    ordered = [r for r in ROLE_LABELS if r in roles] + sorted(roles - set(ROLE_LABELS))
    for role in ordered:
        values = addresses.get(role, {})
        result = "✓ Match" if role in row.get("matching", []) else "Different" if role in row.get("conflicts", []) else "Missing in KNX" if role in row.get("missing", []) else "KNX only"
        table.append(f"| {md(ROLE_LABELS.get(role, role.replace('_', ' ')))} | {format_addresses(values.get('ha', []))} | {format_addresses(values.get('knx', []))} | {result} |")
    lines.append("\n".join(table))
    if "scene_number" in row:
        number = row["scene_number"]
        lines.append(f"Scene number (1–64): HA {md(number['ha'])} · S7 {md(number['knx'])}")
    warnings = list(row.get("blockers", [])) + [WARNING_LABELS.get(w, "Additional configuration needs review: " + w.replace("ga_", "").replace("_", " ")) for w in row.get("warnings", [])]
    if warnings:
        lines.append("**What needs checking**\n\n" + "\n".join("- " + md(w) for w in warnings))
    if row["can_approve"] and not row.get("approved"):
        lines.append("Adding this mapping selects it for approval. Nothing is saved until you choose **Save approvals**.")
    elif row["group"] == "attention":
        lines.append("This mapping cannot be approved until the differences are resolved.")
    return "\n\n".join(lines)
