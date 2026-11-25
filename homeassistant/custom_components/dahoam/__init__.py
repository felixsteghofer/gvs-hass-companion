"""Companion per-panel profiles and filtered state streaming."""

import asyncio
import copy

from homeassistant.core import callback
from homeassistant.helpers import area_registry as ar, device_registry as dr, entity_registry as er, floor_registry as fr
from homeassistant.helpers.dispatcher import async_dispatcher_send
from homeassistant.helpers.event import async_call_later
from homeassistant.helpers.storage import Store

from .const import DOMAIN, OFFLINE_GRACE, SIGNAL, connectivity_signal
from .audio import AudioReceiver, register_audio
from .leds import LedReceiver, register_leds
from .cameras import CameraReceiver, register_camera
from .bell import BellConfig, register_bell

PLATFORMS = ["media_player", "light", "camera", "binary_sensor", "update", "switch", "number", "select"]
from .model import digest, selected_entities
from .selection import migrate_sync_targets


async def async_setup(hass, config):
    from .scene_capture import async_setup_capture
    await async_setup_capture(hass)
    from .websocket import register
    hass.data.setdefault(DOMAIN, {})
    register(hass)
    from .cards import register as register_cards
    register_cards(hass)
    register_audio(hass)
    register_leds(hass)
    register_camera(hass)
    register_bell(hass)
    from .panel_settings import register_settings
    register_settings(hass)
    from .calendars import register_calendars
    register_calendars(hass)
    from .shopping import register_shopping
    register_shopping(hass)
    from .mapping_workspace import async_register_workspace
    await async_register_workspace(hass)
    from .deployment import async_setup_deployment
    await async_setup_deployment(hass)
    from .health import setup_installation_health
    setup_installation_health(hass)
    from .panel_page import async_register_page
    await async_register_page(hass)
    return True


async def async_migrate_entry(hass, entry):
    """→ 1.3: room-lighting cards live in options, edited on the panel page.

    0.1.30 (1.2) stored cards as config subentries; they move back into options with
    their IDs and order. Options cards come first, matching how 1.2 read them, so the
    profile revision sent to the panel is unchanged. 1.1 entries already keep cards
    in options and only get the version bump.
    """
    if entry.version > 1:
        return False
    if entry.minor_version < 3:
        from .cards import entry_cards
        options = dict(entry.options)
        cards = entry_cards(entry)
        if cards or "cards" in options:
            options["cards"] = cards
        # Update options first, so the cards are never absent from both places.
        hass.config_entries.async_update_entry(entry, options=options, minor_version=3)
        for subentry_id, sub in list(entry.subentries.items()):
            if sub.subentry_type == "card":
                hass.config_entries.async_remove_subentry(entry, subentry_id)
    return True


async def async_setup_entry(hass, entry):
    runtime = Panel(hass, entry)
    await runtime.load()
    if "initial_copy" in entry.data:
        from .profiles import initialize_copy
        await initialize_copy(hass, runtime)
    options = migrate_sync_targets(entry.options, *runtime.registry())
    if options != dict(entry.options):
        hass.config_entries.async_update_entry(entry, options=options)
    hass.data.setdefault(DOMAIN, {})[entry.entry_id] = runtime
    entry.async_on_unload(entry.add_update_listener(options_changed))
    from .health import setup_panel_health
    entry.async_on_unload(setup_panel_health(hass, runtime))
    await adopt_address(hass, entry)
    await hass.config_entries.async_forward_entry_setups(entry, PLATFORMS)
    return True


async def adopt_address(hass, entry):
    """Seed or follow the panel address from setup/DHCP for Install & update."""
    from .deployment import KEY
    manager = hass.data.get(KEY)
    if manager is not None and entry.data.get("host"):
        await manager.adopt_host(entry.entry_id, entry.data["host"], entry.data.get("port", 5555))


async def options_changed(hass, entry):
    await adopt_address(hass, entry)
    panel = hass.data.get(DOMAIN, {}).get(entry.entry_id)
    if panel:
        panel.clear_previous_account_inventory()
    if panel and panel.audio.connection is not None and not panel.permits(panel.audio.user):
        panel.audio.disconnect()
    if panel and panel.leds.connection is not None and not panel.permits(panel.leds.user):
        panel.leds.disconnect()
    if panel and panel.camera.connection is not None and not panel.permits(panel.camera.user):
        panel.camera.disconnect()
    if panel and panel.bell.connection is not None and not panel.permits(panel.bell.user):
        panel.bell.disconnect()
    async_dispatcher_send(hass, SIGNAL, entry.entry_id)


async def async_unload_entry(hass, entry):
    if not await hass.config_entries.async_unload_platforms(entry, PLATFORMS):
        return False
    panel = hass.data[DOMAIN].pop(entry.entry_id, None)
    if panel:
        panel.stop_offline_timer()
        panel.audio.disconnect()
        panel.leds.disconnect()
        panel.camera.disconnect()
        panel.bell.disconnect()
    async_dispatcher_send(hass, SIGNAL, entry.entry_id)
    return True


class Panel:
    def __init__(self, hass, entry):
        self.hass = hass
        self.entry = entry
        self.audio = AudioReceiver(hass, self)
        self.leds = LedReceiver(hass, self)
        self.camera = CameraReceiver(hass, self)
        self.bell = BellConfig(hass, self)
        from .panel_settings import PanelSettings
        self.settings = PanelSettings(hass, self)
        self.inventory = {}
        self._inventory_request = None
        self._inventory_lock = asyncio.Lock()
        self.last_seen = None
        self._sessions = set()
        self._offline_timer = None
        self.store = Store(hass, 1, f"{DOMAIN}.{entry.entry_id}")

    async def load(self):
        await self.bell.load()
        saved = await self.store.async_load() or {}
        self.inventory = saved.get("inventory", {})

    async def inventory_update(self, inventory):
        async with self._inventory_lock:
            await self._save_inventory(inventory)
            if self._inventory_request and self._inventory_request["objects"] == self.inventory:
                self._inventory_request = None

    async def _save_inventory(self, inventory):
        if self.inventory != inventory:
            saved = copy.deepcopy(inventory)
            await self.store.async_save({"inventory": saved})
            self.inventory = saved

    @property
    def account_id(self):
        return self.entry.options.get("user_id", self.entry.data.get("user_id", ""))

    def clear_previous_account_inventory(self):
        if self._inventory_request and self._inventory_request["user_id"] != self.account_id:
            self._inventory_request = None

    def stage_inventory(self, user, objects):
        """Stage a report from the designated account for explicit admin approval."""
        if not objects or user.id != self.account_id:
            return
        if objects == self.inventory:
            self._inventory_request = None
            return
        self._inventory_request = {"user_id": user.id, "objects": objects,
                                   "revision": digest({"profile": self.entry.entry_id, "account": user.id, "objects": objects})}

    @property
    def pending_inventory(self):
        request = self._inventory_request
        if request and request["user_id"] == self.account_id and request["objects"] != self.inventory:
            return request
        return None

    async def approve_inventory(self, revision):
        async with self._inventory_lock:
            request = self.pending_inventory
            if not request or request["revision"] != revision:
                return False
            await self._save_inventory(request["objects"])
            if self._inventory_request is request:
                self._inventory_request = None
        async_dispatcher_send(self.hass, SIGNAL, self.entry.entry_id)
        return True

    @property
    def connected(self):
        """A profile stream is open, or closed only moments ago (APK resubscribe)."""
        return bool(self._sessions) or self._offline_timer is not None

    @callback
    def session_started(self, token):
        self.stop_offline_timer()
        self._sessions.add(token)
        async_dispatcher_send(self.hass, connectivity_signal(self.entry.entry_id))

    @callback
    def session_ended(self, token):
        if token not in self._sessions:
            return
        self._sessions.discard(token)
        if not self._sessions:
            self._offline_timer = async_call_later(self.hass, OFFLINE_GRACE, self._went_offline)

    @callback
    def _went_offline(self, _now):
        self._offline_timer = None
        async_dispatcher_send(self.hass, connectivity_signal(self.entry.entry_id))

    @callback
    def stop_offline_timer(self):
        if self._offline_timer is not None:
            self._offline_timer()
            self._offline_timer = None

    def permits(self, user):
        return user is not None and (user.is_admin or user.id == self.account_id)

    @callback
    def registry(self):
        """Shared metadata for runtime selection and the admin editor."""
        entities = {e.entity_id: {"entity_id": e.entity_id, "name": e.name, "original_name": e.original_name,
                    "platform": e.platform, "unique_id": e.unique_id, "device_id": e.device_id,
                    "device_class": e.device_class or e.original_device_class,
                    "registry_id": e.id, "area_id": e.area_id, "labels": sorted(e.labels), "disabled_by": e.disabled_by,
                    "hidden_by": e.hidden_by, "entity_category": e.entity_category, "icon": e.icon}
                    for e in er.async_get(self.hass).entities.values()}
        # State-only entities have stable HA identities too.
        for state in self.hass.states.async_all():
            model = entities.setdefault(state.entity_id, {"entity_id": state.entity_id, "platform": "", "disabled_by": None})
            if not model.get("device_class"):
                model["device_class"] = state.attributes.get("device_class")
        devices = {d.id: {"id": d.id, "name": d.name_by_user or d.name, "area_id": dr.async_get_effective_area_id(self.hass, d),
                          "parent_device_id": getattr(d, "parent_device_id", None), "labels": sorted(d.labels)}
                   for d in dr.async_get(self.hass).devices}
        areas = {a.id: {"area_id": a.id, "name": a.name, "floor_id": a.floor_id, "icon": a.icon, "labels": sorted(a.labels)}
                 for a in ar.async_get(self.hass).areas.values()}
        return entities, devices, areas

    @callback
    def snapshot(self, user):
        """Only selected/permitted records ever cross the panel connection."""
        entities, devices, areas = self.registry()
        selected, controls = selected_entities(self.entry.options, entities, devices, areas)
        from .cards import validate_cards, dependencies, resolved_cards, entry_cards, profile_options
        from .calendars import panel_sources
        from .shopping import panel_info
        from .badges import entry_badges
        cards = validate_cards(entry_cards(self.entry))
        required = dependencies(cards, entities, devices)
        selected |= required
        controls |= required
        # Badge entities are read only and, unless otherwise selected, kept out of the panel's device lists.
        badges = [b for b in entry_badges(self.entry) if b["entity_id"] in entities]
        badge_only = {b["entity_id"] for b in badges} - selected
        selected |= badge_only
        selected = {eid for eid in selected if user is None or user.permissions.check_entity(eid, "read")}
        controls = {eid for eid in controls & selected if user is None or user.permissions.check_entity(eid, "control")}
        device_ids = {entities[eid].get("device_id") for eid in selected}
        area_ids = {entities[eid].get("area_id") or devices.get(entities[eid].get("device_id"), {}).get("area_id") for eid in selected}
        area_ids.update(c["room"] for c in cards)
        area_rows = [a for aid, a in areas.items() if aid in area_ids]
        floor_ids = {a["floor_id"] for a in area_rows}
        floors = [{"floor_id": f.floor_id, "name": f.name, "icon": f.icon} for f in fr.async_get(self.hass).floors.values() if f.floor_id in floor_ids]
        registry = []
        for eid in sorted(selected):
            registry.append(dict(entities[eid], dahoam_control=eid in controls, dahoam_badge_only=eid in badge_only))
        return {"protocol": 1, "profile_id": self.entry.entry_id, "name": self.entry.title,
                "revision": digest(profile_options(self.entry)), "floors": floors, "areas": area_rows,
                "entities": registry, "devices": [d for did, d in devices.items() if did in device_ids],
                "states": [state.as_dict() for eid in sorted(selected) if (state := self.hass.states.get(eid)) is not None],
                "controls": sorted(controls),
                "cards": resolved_cards(cards, entities, devices, selected, controls, areas),
                "calendars": panel_sources(self.hass, self.entry, user),
                "shopping_list": panel_info(self.hass, self.entry, user),
                "badges": [b for b in badges if b["entity_id"] in selected]}
