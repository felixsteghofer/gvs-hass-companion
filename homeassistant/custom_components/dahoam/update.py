"""Panel app version compared with the build bundled in this integration release.

Release APKs carry the release version that last changed the panel app; the APK
digest remains the identity check. Pre-release builds are shown by digest.

Install runs the same transaction as Install & update: a fresh identity check, the
payload transfer, validation with commands suppressed and automatic rollback on
failure. An update returns a panel that ran the panel app as Home to normal operation; a
first installation stays in test mode until activated on the panel page.
"""
from homeassistant.components.update import UpdateEntity, UpdateEntityFeature
from homeassistant.const import EntityCategory
from homeassistant.exceptions import HomeAssistantError
from homeassistant.helpers.dispatcher import async_dispatcher_connect

from .const import DOMAIN, panel_device_info
from .deployment import KEY, SIGNAL_DEPLOYMENT, DeploymentError, app_versions

SUCCESS = {"installed_test_mode", "activated"}


async def async_setup_entry(hass, entry, async_add_entities):
    async_add_entities([PanelAppUpdate(hass.data[DOMAIN][entry.entry_id])])


class PanelAppUpdate(UpdateEntity):
    _attr_has_entity_name = True
    _attr_name = "Panel app"
    _attr_icon = "mdi:package-up"
    # No brands image exists for this domain; without this HA shows a broken picture.
    _attr_entity_picture = None
    _attr_should_poll = False
    _attr_entity_category = EntityCategory.CONFIG
    _attr_supported_features = UpdateEntityFeature.INSTALL | UpdateEntityFeature.PROGRESS
    _attr_release_summary = ("Installs the build bundled with this integration over network ADB. The panel is validated "
                             "with commands suppressed, rolls back on failure and returns to normal operation if it was active. "
                             "Versions follow the integration release that last changed the panel app.")

    def __init__(self, panel):
        self.panel = panel
        self._attr_unique_id = f"{panel.entry.entry_id}_app_update"
        self._attr_device_info = panel_device_info(panel)

    async def async_added_to_hass(self):
        self.async_on_remove(async_dispatcher_connect(self.hass, SIGNAL_DEPLOYMENT, self.async_write_ha_state))

    @property
    def _manager(self):
        return self.hass.data.get(KEY)

    @property
    def _record(self):
        manager = self._manager
        return manager.records.get(self.panel.entry.entry_id, {}) if manager else {}

    @property
    def available(self):
        return self._manager is not None and self._manager.bundled_app() is not None

    def _versions(self):
        manager = self._manager
        if manager is None:
            return {"installed_app_version": None, "bundled_app_version": None, "app_current": False}
        return app_versions(self._record, manager.bundled_app(), manager.bundled_version())

    @property
    def installed_version(self):
        return self._versions()["installed_app_version"]

    @property
    def latest_version(self):
        return self._versions()["bundled_app_version"]

    @property
    def in_progress(self):
        record = self._record
        return bool(record.get("running") and record.get("action") in ("install", "update"))

    @property
    def update_percentage(self):
        """Share of the planned installer phases reached so far."""
        record = self._record
        if not self.in_progress:
            return None
        planned = ["connecting", "transferring", "preparing", "handover", "installing", "validating", "done"]
        reached = [phase for phase, _ in record.get("phases", []) if phase in planned]
        return round(100 * (planned.index(reached[-1]) + 0.5) / len(planned)) if reached else 0

    @property
    def has_update(self):
        # Any difference from the bundled build is an update, including downgrades
        # after installing an older integration release: the panel follows HA.
        versions = self._versions()
        return bool(versions["installed_app_version"] and versions["bundled_app_version"] and not versions["app_current"])

    def version_is_newer(self, latest_version, installed_version):
        return self.has_update

    async def async_install(self, version, backup, **kwargs):
        manager, record = self._manager, self._record
        if manager is None or not record.get("host"):
            raise HomeAssistantError("Open the panel page → Maintenance and run Check connection once first.")
        action = "update" if record.get("app_installed") or record.get("app_sha256") else "install"
        profile = self.panel.entry.entry_id
        try:
            await manager.start(profile, action, confirm=True)
        except DeploymentError as error:
            raise HomeAssistantError(str(error)) from None
        task = manager.tasks.get(profile)
        if task is not None:
            await task
        result = manager.records.get(profile, {})
        if result.get("status") not in SUCCESS:
            raise HomeAssistantError(result.get("error") or "The panel installation did not finish. See the panel page → Maintenance.")
