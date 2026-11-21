"""Panel profiles, entity selection and explicit exact-match review."""

import copy
import probatio as vol

from homeassistant import config_entries
from homeassistant.core import callback
from homeassistant.helpers import selector

from .cards import profile_options
from .const import DOMAIN
from .selection import default_profile_options

class DahoamConfigFlow(config_entries.ConfigFlow, domain=DOMAIN):
    VERSION = 1
    MINOR_VERSION = 3

    async def async_step_user(self, user_input=None):
        """Manual setup; the panel address is optional and can be added later."""
        return await self._setup("user", user_input, ask_host=True)

    async def async_step_dhcp(self, discovery_info):
        """A device in GVS's MAC block (or a known panel) announced itself over DHCP."""
        from homeassistant.helpers.device_registry import format_mac
        mac, ip = format_mac(discovery_info.macaddress), discovery_info.ip
        # Known panel (by MAC, or adopt an older entry by its installer address): follow IP changes.
        await self.async_set_unique_id(mac)
        for entry in self._async_current_entries(include_ignore=False):
            # Older entries have no MAC yet: adopt the one whose stored or installer address matches.
            if entry.unique_id is None and ip in (entry.data.get("host"), self._installer_host(entry.entry_id)):
                self.hass.config_entries.async_update_entry(entry, unique_id=mac, data={**entry.data, "host": ip})
                return self.async_abort(reason="already_configured")
        self._abort_if_unique_id_configured(updates={"host": ip}, reload_on_update=False)
        self.discovered = {"host": ip, "mac": mac}
        self.context["title_placeholders"] = {"host": ip}
        return await self.async_step_discovery_confirm()

    def _installer_host(self, entry_id):
        from .deployment import KEY
        manager = self.hass.data.get(KEY)
        return (manager.records.get(entry_id, {}) if manager else {}).get("host")

    async def async_step_discovery_confirm(self, user_input=None):
        return await self._setup("discovery_confirm", user_input, ask_host=False)

    async def async_step_non_admin(self, user_input=None):
        users = [u for u in await self.hass.auth.async_get_users()
                 if u.is_active and not u.system_generated and not u.is_admin]
        options = [{"value": "", "label": "Administrators only"}] + [
            {"value": u.id, "label": u.name or u.id}
            for u in sorted(users, key=lambda u: (u.name or "").casefold())
        ]
        errors = {}
        if user_input is not None:
            owner = user_input["user_id"]
            if owner in {option["value"] for option in options}:
                step_id, setup, ask_host = self._panel_setup
                return await self._setup(step_id, setup, ask_host, owner=owner)
            errors["user_id"] = "invalid_panel_user"
        account = selector.SelectSelector(selector.SelectSelectorConfig(options=options, mode=selector.SelectSelectorMode.DROPDOWN))
        return self.async_show_form(step_id="non_admin", errors=errors,
                                    data_schema=vol.Schema({vol.Required("user_id", default=""): account}))

    async def _setup(self, step_id, user_input, ask_host, owner=None):
        errors = {}
        discovered = getattr(self, "discovered", {})
        if user_input is not None:
            host = discovered.get("host")
            if ask_host and user_input.get("host"):
                from .deployment import DeploymentError, target
                try:
                    host, _ = target(user_input["host"], 5555)
                except DeploymentError:
                    errors["host"] = "invalid_host"
            source_id = user_input.get("copy_from", "")
            source = self.hass.data.get(DOMAIN, {}).get(source_id) if source_id else None
            if source_id and source is None:
                errors["copy_from"] = "profile_unavailable"
            if not errors:
                if owner is None and user_input.get("allow_non_admin"):
                    self._panel_setup = (step_id, dict(user_input), ask_host)
                    return await self.async_step_non_admin()
                address = {"host": host, "port": 5555} if host else {}
                data = {"user_id": owner or "", **address}
                if source is not None:
                    options = copy.deepcopy(profile_options(source.entry))
                    options.pop("user_id", None)
                    data["initial_copy"] = {
                        "source": source_id, "inventory": copy.deepcopy(source.inventory),
                        "bell": copy.deepcopy(source.bell.desired)}
                else:
                    options = default_profile_options()
                return self.async_create_entry(title=user_input["name"], data=data, options=options,
                                               description_placeholders={"panel": user_input["name"]})
        values = user_input or {}
        fields = {vol.Required("name", default=values.get("name", "GVS Smart Touch S7" if discovered else vol.UNDEFINED)): str}
        if ask_host:
            fields[vol.Optional("host", default=values.get("host", ""))] = str
        sources = [{"value": pid, "label": panel.entry.title} for pid, panel in self.hass.data.get(DOMAIN, {}).items()]
        if sources:
            fields[vol.Optional("copy_from", default=values.get("copy_from", vol.UNDEFINED))] = selector.SelectSelector(
                selector.SelectSelectorConfig(options=sources))
        fields[vol.Optional("allow_non_admin", default=values.get("allow_non_admin", False))] = selector.BooleanSelector()
        return self.async_show_form(step_id=step_id, errors=errors, data_schema=vol.Schema(fields),
                                    description_placeholders={"host": discovered.get("host", "")})

    @staticmethod
    @callback
    def async_get_options_flow(config_entry):
        return DahoamOptionsFlow()


class DahoamOptionsFlow(config_entries.OptionsFlow):
    """Configure is an entry point; all editing belongs to the panel page."""

    async def async_step_init(self, user_input=None):
        # End the flow with an informational link. A form would add an empty
        # submit step, and async_create_entry would unnecessarily write options.
        return self.async_abort(
            reason="settings_on_panel_page",
            description_placeholders={
                "url": f"/dahoam/{self.config_entry.entry_id}",
                "panel": self.config_entry.title,
            },
        )
