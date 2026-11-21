"""Read-only compatibility boundary for Home Assistant's KNX internals."""

from homeassistant.helpers import entity_registry as er

from .model import panel_channels, review


def detect_s7(project, selected=""):
    """Use an unambiguous ETS identity; never guess between multiple panels."""
    candidates = [{"address": address, "name": device.get("name") or device.get("hardware_name", "GVS S7")}
                  for address, device in project.get("devices", {}).items()
                  if (device.get("manufacturer_name") or "").casefold() == "gvs"
                  and "S7" in (device.get("hardware_name") or "").upper()]
    candidates.sort(key=lambda device: tuple(map(int, device["address"].split("."))))
    addresses = {candidate["address"] for candidate in candidates}
    address = candidates[0]["address"] if len(candidates) == 1 else selected if selected in addresses else None
    return {"status": "automatic" if len(candidates) == 1 else "selected" if address else "ambiguous" if candidates else "missing",
            "address": address, "candidates": candidates}


async def async_s7_detection(hass, options):
    try:
        from .scene_capture import async_project
        project = await async_project(hass)
        return detect_s7(project, options.get("knx_device", "")) if project else {"status": "unavailable", "address": None, "candidates": []}
    except (AttributeError, ImportError, TypeError):
        return {"status": "unavailable", "address": None, "candidates": []}


async def mapping_review(hass, options, inventory, entity_ids):
    """Unsupported versions/entities are visible failures, never name guesses."""
    objects = [{"uid": uid, "name": obj.get("title", "").strip() or "Unnamed KNX object",
                "function": str(obj.get("ofun", "")), "ets_channel": False, "roles": [], "unknown": []}
               for uid, obj in sorted(inventory.items(), key=lambda item: tuple(map(int, item[0].split("."))))]
    detection = {"status": "unavailable", "address": None, "candidates": []}
    def report(status, candidates=None, unresolved=None):
        return {"status": status, "candidates": candidates or [], "unresolved": unresolved or [],
                "knx_objects": objects, "device_detection": detection}
    try:
        from homeassistant.components.knx.const import KNX_MODULE_KEY
        knx = hass.data.get(KNX_MODULE_KEY)
        if knx is None:
            return report("knx_not_loaded")
        from .scene_capture import async_project
        project = await async_project(hass)
        if not project:
            return report("ets_project_missing")
        detection = detect_s7(project, options.get("knx_device", ""))
        if not detection["address"]:
            return report("s7_device_ambiguous" if detection["status"] == "ambiguous" else "s7_device_missing")
        from .scene_capture import KEY
        evidence = options.get("scene_parameters")
        if capture := hass.data.get(KEY):
            evidence = await capture.evidence(project, detection["address"], evidence)
        channels = panel_channels(project, detection["address"], inventory, evidence)
        from .panel_metadata import channel_metadata
        by_uid = {channel["uid"]: channel for channel in channels}
        for obj in objects:
            if channel := by_uid.get(obj["uid"]):
                metadata = channel_metadata(channel)
                obj.update(ets_channel=True, roles=sorted(channel["roles"]), unknown=channel["unknown"],
                           module_name=inventory[obj["uid"]].get("title", "").strip(),
                           ets_name=metadata["name"], receive_addresses=metadata["receive_addresses"],
                           fingerprint=metadata["fingerprint"])
                obj["name"] = metadata["name"] or obj["name"]
        # Coverage starts with every module object, searching all enabled HA KNX
        # entities. Sync selection is reported separately and never expanded here.
        search_ids = set(entity_ids) | {e.entity_id for e in er.async_get(hass).entities.values()
                                       if e.platform == "knx" and not e.disabled_by}
        candidates, unresolved = [], []
        for entity_id in sorted(search_ids):
            try:
                config = knx.config_store.get_entity_config(entity_id)
                matches = review(entity_id, config, channels)
            except (KeyError, ValueError, TypeError):
                matches = []
            except Exception:  # KNX raises its own ConfigStoreException for YAML/non-KNX entities.
                matches = []
            for match in matches:
                match["in_sync"] = entity_id in entity_ids
            candidates.extend(matches)
            if not matches:
                unresolved.append(entity_id)
        return report("ready" if channels else "s7_channels_missing", candidates, unresolved)
    except (AttributeError, ImportError, TypeError):
        return report("knx_version_unsupported")
