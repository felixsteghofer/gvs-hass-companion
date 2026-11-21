"""One-time profile copies through HA's config-entry and Store APIs."""
import copy
import re

from homeassistant.exceptions import ConfigEntryNotReady

from .bell import copy_asset
from .const import DOMAIN


async def initialize_copy(hass, panel):
    pending = panel.entry.data.get("initial_copy")
    if pending is None:
        return
    source = hass.data.get(DOMAIN, {}).get(pending["source"])
    if source is None:
        raise ConfigEntryNotReady("The source profile must be loaded to finish its copy")
    desired = copy.deepcopy(pending["bell"])
    try:
        if desired is not None and desired.get("asset"):
            asset = desired["asset"]
            if not re.fullmatch(r"[a-f0-9]{64}", asset["sha256"]):
                raise ValueError("Invalid source asset")
            copied = await hass.async_add_executor_job(copy_asset,
                source.bell.directory / asset["sha256"], panel.bell.directory, asset["name"])
            if copied != asset:
                raise ValueError("Source asset changed")
        await panel.inventory_update(copy.deepcopy(pending["inventory"]))
        await panel.bell.store.async_save({"desired": desired, "acknowledged": ""})
    except (OSError, ValueError) as error:
        raise ConfigEntryNotReady("Could not finish copying the source profile's doorbell") from error
    panel.bell.desired = desired
    panel.bell.acknowledged = ""
    # Remove the initialization request only after every durable copy succeeded.
    # Reloading/restarting this profile must never overwrite subsequent edits.
    hass.config_entries.async_update_entry(panel.entry,
        data={key: value for key, value in panel.entry.data.items() if key != "initial_copy"})
