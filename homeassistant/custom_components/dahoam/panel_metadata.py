"""ETS labels and receive-only bell routes, independent of HA actuator approvals."""
import re

from .model import address, digest


def channel_metadata(channel):
    """Only an identified one-bit status object may drive a local bell."""
    name = re.sub(r"^KNX Channel \d+-", "", channel.get("name", "")).strip()
    received = []
    if str(channel["inventory"].get("ofun")) == "2" and not channel["unknown"]:
        for obj in channel["objects"]:
            flags = obj.get("flags", {})
            if (obj.get("function_text", "").strip().casefold() == "switch, status"
                    and obj.get("dpts") == [{"main": 1, "sub": 1}]
                    and flags.get("communication") is True and flags.get("write") is True):
                received.extend(address(a) for a in obj.get("group_address_links", []))
    return {"uid": channel["uid"], "name": name,
            "receive_addresses": sorted(set(received)),
            "fingerprint": digest({"uid": channel["uid"], "application": channel.get("application"),
                                   "objects": channel["objects"], "function": channel["inventory"].get("ofun")})}
