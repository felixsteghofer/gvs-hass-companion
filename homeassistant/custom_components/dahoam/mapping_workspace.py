"""One admin mapping workspace: current evidence, issues and atomic submission."""

import copy
from collections import Counter
import json
from pathlib import Path

import probatio as vol
from homeassistant.components import websocket_api
from homeassistant.components.http import StaticPathConfig

from .const import DOMAIN
from .knx import mapping_review
from .model import approval_record, digest
from .selection import normalize_target
from . import review_ui


# Module import runs in HA's executor; never read files on the event loop.
VERSION = json.loads((Path(__file__).parent / "manifest.json").read_text())["version"]


class WorkspaceError(ValueError):
    """A stale or invalid draft must not write any profile options."""


def revision(options, inventory):
    return digest({"options": options, "inventory": inventory})


def removals(value):
    if not isinstance(value, list) or len(value) > 128 or any(not isinstance(v, str) or not v or len(v) > 255 for v in value):
        raise WorkspaceError("Invalid approval removals")
    return list(dict.fromkeys(value))


async def prepare(hass, panel):
    options, inventory = copy.deepcopy(dict(panel.entry.options)), copy.deepcopy(panel.inventory)
    stamp = revision(options, inventory)
    snapshot = panel.snapshot(None)
    report = await mapping_review(hass, options, inventory, {e["entity_id"] for e in snapshot["entities"]})
    if revision(dict(panel.entry.options), panel.inventory) != stamp or hass.data.get(DOMAIN, {}).get(panel.entry.entry_id) is not panel:
        raise WorkspaceError("The profile or module inventory changed. Refresh the review before submitting.")
    if {e["entity_id"] for e in panel.snapshot(None)["entities"]} != {e["entity_id"] for e in snapshot["entities"]}:
        raise WorkspaceError("Sync membership changed while loading evidence. Refresh before submitting.")
    entities, devices, areas = panel.registry()
    # The workspace is admin-only; include names for candidates outside sync too.
    named = []
    for eid, entity in entities.items():
        state = hass.states.get(eid)
        device = devices.get(entity.get("device_id"), {})
        area = areas.get(entity.get("area_id") or device.get("area_id"), {})
        name = entity.get("name") or (state.attributes.get("friendly_name") if state else None) or entity.get("original_name") or eid
        named.append(dict(entity, entity_id=eid, name=name, area_name=area.get("name", ""), device_name=device.get("name") or ""))
    return {"panel": panel, "options": options, "inventory": inventory, "revision": stamp,
            "report": report, "snapshot": dict(snapshot, entities=named)}


def renewable(row, approved, revoked):
    """Same entity and KNX object, saved with evidence that no longer matches."""
    saved = approved.get(row["entity_id"])
    return (row["entity_id"] not in revoked and saved is not None and saved["uid"] == row["uid"]
            and saved.get("fingerprint") != row["fingerprint"] and row["can_approve"])


def role_labels(roles):
    return [review_ui.ROLE_LABELS.get(role, role.replace("_", " ").capitalize()) for role in roles or []]


def catalog(context, revoked):
    approved = dict(context["options"].get("approved", {}))
    if set(revoked) - set(approved):
        raise WorkspaceError("An approval selected for removal no longer exists. Refresh the review.")
    effective = {eid: a for eid, a in approved.items() if eid not in revoked}
    return review_ui.catalog(context["report"], context["snapshot"], effective, {}), effective


def module_label(function):
    code = int(function) if str(function).isdigit() else -1
    return "Light / switch" if 1 <= code <= 9 else "Blind / cover" if 10 <= code <= 14 else "Heating / climate" if 17 <= code <= 24 else "Media" if code == 29 else "Scene" if code == 44 else "KNX module object"


def issue_summary(obj):
    function = obj.get("function")
    if function in ("10", "11", "12", "13", "14"):
        return "No complete cover match: compare up/down, separate stop or stop/step, position/tilt feedback and HA inversion. Estimated travel time alone is not feedback."
    if function in tuple(str(n) for n in range(17, 25)):
        return "No compatible climate match: absolute targets, setpoint shifts and S7 adjustment are distinct. Temperature scales/base and mode conversions must be verified before APK routing."
    if function == "29":
        return "Media mapping needs a verified KNX command adapter; the APK does not support media routes. HA media control remains available."
    if function in ("30", "41", "46"):
        return "Sensor/display and alarm objects need typed read-only or alarm semantics; the APK does not support these HA-to-KNX routes."
    if function == "43":
        return "This is a 2-bit command object, not a scene. Its payload/control adapter is not yet supported."
    if not obj.get("ets_channel"):
        return "No linked S7 channel is available in the ETS data for this module object."
    if obj.get("unknown") or not obj.get("roles"):
        return "The automatic matcher does not yet support all communication-object functions for this channel."
    return "No enabled HA KNX entity matches the supported group-address roles."


def view(context, revoked=()):
    rows, _ = catalog(context, revoked)
    entities = {e["entity_id"]: e for e in context["snapshot"]["entities"]}
    approved = context["options"].get("approved", {})
    objects = []
    saved_by_uid = {}
    for eid, approval in approved.items():
        saved_by_uid.setdefault(approval["uid"], []).append(
            {"entity_id": eid, "name": entities.get(eid, {}).get("name", eid), "removing": eid in revoked})
    for obj in context["report"].get("knx_objects", []):
        root = rows["knx:" + obj["uid"]]
        candidates = []
        for key in root["candidate_keys"]:
            row = rows[key]
            entity = entities.get(row["entity_id"], {})
            issues = list(row["blockers"]) + [review_ui.WARNING_LABELS.get(w, w) for w in row["warnings"]]
            if row["conflicts"]:
                issues.append("Different addresses: " + ", ".join(review_ui.ROLE_LABELS.get(role, role.replace("_", " ")) for role in row["conflicts"]))
            if row["missing"]:
                issues.append("Missing KNX roles: " + ", ".join(review_ui.ROLE_LABELS.get(role, role.replace("_", " ")) for role in row["missing"]))
            if row["extra"]:
                issues.append("Additional KNX roles: " + ", ".join(review_ui.ROLE_LABELS.get(role, role.replace("_", " ")) for role in row["extra"]))
            candidates.append({"key": key, "entity_id": row["entity_id"], "name": row["entity_name"],
                "area": entity.get("area_name", ""), "device": entity.get("device_name", ""),
                "fingerprint": row["fingerprint"], "status": row["status"], "approved": row["approved"] and row["can_approve"],
                # An outdated approval of this same entity and object can be renewed in place.
                "renew": renewable(row, approved, revoked),
                "exceptions": row.get("exceptions") if row["status"] != "exact" else None,
                "exception_labels": role_labels(row.get("exceptions")) if row["status"] != "exact" else [],
                "adds_to_panel": row.get("adds_to_panel", False),
                "can_approve": row["can_approve"] and (row["entity_id"] not in approved or row["entity_id"] in revoked
                                                       or renewable(row, approved, revoked)),
                "in_sync": row.get("in_sync", True), "issues": list(dict.fromkeys(issues)),
                "addresses": [{"role": role, "label": review_ui.ROLE_LABELS.get(role, role.replace("_", " ").capitalize()),
                               "ha": values.get("ha", []), "knx": values.get("knx", []), "match": role in row["matching"]}
                              for role, values in row.get("addresses", {}).items()]})
            if "scene_number" in row:
                candidates[-1]["scene_number"] = row["scene_number"]
        valid = {c["entity_id"] for c in candidates if c["approved"]}
        saved = [dict(row, valid=row["entity_id"] in valid) for row in saved_by_uid.pop(obj["uid"], [])]
        for candidate in candidates:
            if candidate["entity_id"] in approved and not candidate["approved"] and candidate["entity_id"] not in revoked:
                old_uid = approved[candidate["entity_id"]]["uid"]
                if old_uid != obj["uid"]:
                    candidate["issues"].append("This HA entity already has an approval for KNX " + old_uid + ". Remove that approval before reassigning it.")
            if not candidate["can_approve"] and not candidate["approved"] and not candidate["issues"]:
                # A disabled checkbox must always say why.
                candidate["issues"].append("Not approvable in its current state. Refresh the review; if it persists, check the HA KNX configuration.")
        issues = [] if candidates else [issue_summary(obj)]
        if obj.get("unknown"):
            issues.append("Unresolved ETS functions: " + ", ".join(obj["unknown"]))
        if obj["name"] == "Unnamed KNX object":
            issues.append("Unnamed slot: check whether it is used. It is included in coverage.")
        if any(not a["valid"] and not a["removing"] for a in saved):
            issues.append("A saved approval no longer has valid matching evidence. Remove it or resolve the differences before relying on it.")
        status = "approved" if any(c["approved"] for c in candidates) else "ready" if any(c["can_approve"] for c in candidates) else "attention" if candidates else "unresolved"
        objects.append({"uid": obj["uid"], "name": obj["name"], "function": obj["function"], "kind": module_label(obj["function"]),
                        "ets_name": obj.get("ets_name", ""), "module_name": obj.get("module_name", obj["name"]),
                        "status": status, "candidates": candidates, "issues": issues, "saved": saved})
    for uid, saved in sorted(saved_by_uid.items()):
        objects.append({"uid": uid, "name": "Missing KNX object", "kind": "Saved approval",
                        "status": "attention", "candidates": [],
                        "issues": ["This object is absent from the recorded panel inventory. Remove its saved approval to reassign the HA entity."],
                        "saved": [dict(row, valid=False) for row in saved]})
    return {"profile_id": context["panel"].entry.entry_id, "name": context["panel"].entry.title,
            "revision": context["revision"], "objects": objects,
            "counts": dict(Counter(obj["status"] for obj in objects)),
            "detection": context["report"].get("device_detection", {}), "status": context["report"]["status"],
            "status_message": review_ui.STATUS_HELP.get(context["report"]["status"], "")}


def apply_draft(hass, context, proposals, revoked):
    rows, effective = catalog(context, revoked)
    if not isinstance(proposals, list) or len(proposals) > 128:
        raise WorkspaceError("Invalid proposal list")
    if not proposals and not revoked:
        raise WorkspaceError("Select at least one mapping or approval removal")
    seen_entities, seen_objects, added = set(), set(), []
    for proposed in proposals:
        if (not isinstance(proposed, dict) or not {"entity_id", "uid", "fingerprint"} <= set(proposed) <= {"entity_id", "uid", "fingerprint", "exceptions"}
                or any(not isinstance(proposed[k], str) for k in ("entity_id", "uid", "fingerprint"))
                or "exceptions" in proposed and not (isinstance(proposed["exceptions"], list) and all(isinstance(r, str) for r in proposed["exceptions"]))):
            raise WorkspaceError("Invalid mapping proposal")
        eid, uid = proposed["entity_id"], proposed["uid"]
        row = rows.get(eid + "|" + uid)
        if row is None or not row["can_approve"] or row["fingerprint"] != proposed["fingerprint"]:
            raise WorkspaceError("A proposal changed or is incompatible. Refresh and review the current evidence.")
        # Exceptions need explicit consent to exactly the roles the panel will leave out.
        expected = row["exceptions"] if row["status"] != "exact" else None
        if (sorted(proposed["exceptions"]) if "exceptions" in proposed else None) != expected:
            raise WorkspaceError("The roles left out of this mapping changed. Review the comparison again.")
        # Renewing replaces only the same entity/object pair's outdated fingerprint.
        if eid in seen_entities or uid in seen_objects or eid in effective and effective[eid]["uid"] != uid:
            raise WorkspaceError("A KNX object and HA entity can each have only one approved mapping. Remove an existing approval before reassigning it.")
        seen_entities.add(eid); seen_objects.add(uid)
        effective[eid] = approval_record(row)
        if row.get("adds_to_panel"):
            added.append(eid)
    if len({a["uid"] for a in effective.values()}) != len(effective):
        raise WorkspaceError("A KNX object already has another approval")
    panel = context["panel"]
    if revision(dict(panel.entry.options), panel.inventory) != context["revision"]:
        raise WorkspaceError("The profile changed. Refresh before submitting.")
    options = dict(context["options"], approved=effective)
    if added:
        # "Add to panel and approve": the entity joins the sync targets in the same write.
        targets = copy.deepcopy(dict(options.get("sync_targets", {})))
        targets["entity_id"] = sorted(set(targets.get("entity_id", [])) | set(added))
        exclude = targets.get("exclude")
        if isinstance(exclude, dict) and exclude.get("entity_id"):
            # An explicit exclusion would keep the entity off the panel; approving lifts it.
            exclude["entity_id"] = [e for e in exclude["entity_id"] if e not in added]
            if not any(exclude.values()):
                targets.pop("exclude")
        options["sync_targets"] = normalize_target(targets)
    hass.config_entries.async_update_entry(panel.entry, options=options)
    # No await after writing: render the committed state without another I/O race.
    context = dict(context, options=options, revision=revision(options, context["inventory"]))
    return view(context)


def get_panel(hass, msg):
    panel = hass.data.get(DOMAIN, {}).get(msg["profile_id"])
    if panel is None:
        raise WorkspaceError("Panel profile is unavailable")
    return panel


@websocket_api.require_admin
@websocket_api.websocket_command({vol.Required("type"): "dahoam/mapping/get", vol.Required("profile_id"): str,
                                  vol.Optional("revocations", default=[]): list})
@websocket_api.async_response
async def workspace_get(hass, connection, msg):
    try:
        context = await prepare(hass, get_panel(hass, msg))
        connection.send_result(msg["id"], view(context, removals(msg.get("revocations", []))))
    except WorkspaceError as error:
        connection.send_error(msg["id"], "review_changed", str(error))


@websocket_api.require_admin
@websocket_api.websocket_command({vol.Required("type"): "dahoam/mapping/submit", vol.Required("profile_id"): str,
                                  vol.Required("revision"): str, vol.Required("proposals"): list,
                                  vol.Optional("revocations", default=[]): list})
@websocket_api.async_response
async def workspace_submit(hass, connection, msg):
    try:
        context = await prepare(hass, get_panel(hass, msg))
        if msg["revision"] != context["revision"]:
            raise WorkspaceError("The profile or inventory changed. Refresh before submitting.")
        result = apply_draft(hass, context, msg["proposals"], removals(msg.get("revocations", [])))
        connection.send_result(msg["id"], result)
    except WorkspaceError as error:
        connection.send_error(msg["id"], "review_changed", str(error))


async def async_register_workspace(hass):
    # The panel page lazily imports its editors. Every URL carries the release
    # version, so browsers may cache them safely without a global frontend loader.
    folder = Path(__file__).parent / "frontend"
    await hass.http.async_register_static_paths([
        StaticPathConfig(f"/dahoam/{name}", str(folder / name), cache_headers=True)
        for name in ("mapping-workspace.js", "bell-workspace.js", "sip-workspace.js", "deployment-workspace.js", "ha-ui.js")])
    for handler in (workspace_get, workspace_submit):
        websocket_api.async_register_command(hass, handler)
