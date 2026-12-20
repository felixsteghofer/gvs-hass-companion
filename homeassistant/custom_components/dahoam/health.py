"""Repair issues for problems that stop a panel from working as configured.

Checks are read-only. They run when HA starts, when KNX loads, when a profile's options or
the shared ETS project change, and when an installer record changes.
"""
from homeassistant.components import persistent_notification
from homeassistant.config_entries import SIGNAL_CONFIG_ENTRY_CHANGED, ConfigEntryChange, ConfigEntryState
from homeassistant.core import callback
from homeassistant.helpers import issue_registry as ir
from homeassistant.helpers.debounce import Debouncer
from homeassistant.helpers.dispatcher import async_dispatcher_connect
from homeassistant.helpers.start import async_at_started

from .const import DOMAIN, SIGNAL, PRODUCT_NAME
from .deployment import ATTENTION, KEY, SIGNAL_DEPLOYMENT
from .knx import mapping_review
from .model import approvable, approval_record, approved_mappings

GLOBAL = {"ets_project_missing": "ets_project_missing", "knx_not_loaded": "knx_not_loaded"}
S7 = {"s7_device_missing", "s7_device_ambiguous", "s7_channels_missing"}


def issue(hass, issue_id, active, key, placeholders=None, severity=ir.IssueSeverity.WARNING):
    if active:
        ir.async_create_issue(hass, DOMAIN, issue_id, is_fixable=False, severity=severity,
                              translation_key=key, translation_placeholders=placeholders or {})
    else:
        ir.async_delete_issue(hass, DOMAIN, issue_id)


def renewals(report, approved):
    """Approvals whose fingerprint changed while the same pair still matches the same way.

    Renewed only when the entity and KNX object are unchanged, the candidate is still
    exact (or needs exactly the saved exceptions), and nothing else competes for the
    object. Anything else stays for the owner to review.
    """
    candidates = [c for c in report["candidates"] if approvable(c)]
    result = {}
    for entity_id, saved in approved.items():
        row = next((c for c in candidates if c["entity_id"] == entity_id and c["uid"] == saved.get("uid")), None)
        if row is None or saved.get("fingerprint") == row["fingerprint"]:
            continue
        record = approval_record(row)
        if record.get("exceptions") != saved.get("exceptions"):
            continue
        if sum(c["uid"] == row["uid"] for c in candidates) != 1:
            continue
        if any(eid != entity_id and other.get("uid") == row["uid"] for eid, other in approved.items()):
            continue
        result[entity_id] = record
    return result


async def async_check_panel(hass, panel):
    entry = panel.entry
    entity_ids = {e["entity_id"] for e in panel.snapshot(None)["entities"]}
    report = await mapping_review(hass, dict(entry.options), panel.inventory, entity_ids)
    if hass.data.get(DOMAIN, {}).get(entry.entry_id) is not panel:
        return
    status = report["status"]
    for global_status, key in GLOBAL.items():
        if status == global_status:
            issue(hass, key, True, key)
        elif status in {"ready", *S7, "ets_project_missing"}:
            issue(hass, key, False, key)
    # A profile whose panel never connected has no module inventory to compare yet.
    commissioned = bool(panel.inventory)
    placeholders = {"panel": entry.title}
    issue(hass, f"s7_{entry.entry_id}", commissioned and status in S7,
          "s7_device_ambiguous" if status == "s7_device_ambiguous" else "s7_not_found", placeholders)
    approved = entry.options.get("approved", {})
    if status == "ready" and commissioned:
        renewed = renewals(report, approved)
        if renewed:
            approved = dict(approved, **renewed)
            # The options listener re-runs this check; the write itself is the only change.
            hass.config_entries.async_update_entry(entry, options=dict(entry.options, approved=approved))
            names = ", ".join(sorted(renewed))
            persistent_notification.async_create(hass,
                f"After the ETS/HA KNX configuration changed, {len(renewed)} KNX mapping approval(s) of **{entry.title}** "
                f"were renewed automatically because the same entity and KNX object still match completely: {names}.",
                title=f"{PRODUCT_NAME}: mappings renewed", notification_id=f"dahoam_renewed_{entry.entry_id}")
    invalid = sorted(set(approved) - {c["entity_id"] for c in approved_mappings(report, approved)}) if status == "ready" else []
    issue(hass, f"approvals_{entry.entry_id}", commissioned and bool(invalid), "approvals_invalid",
          dict(placeholders, count=str(len(invalid)), entities=", ".join(invalid[:10])))


@callback
def check_installations(hass):
    manager = hass.data.get(KEY)
    panels = hass.data.get(DOMAIN, {})
    for profile, panel in panels.items():
        record = manager.records.get(profile, {}) if manager else {}
        issue(hass, f"installation_{profile}", record.get("status") in ATTENTION and not record.get("running"),
              "installation_attention", {"panel": panel.entry.title}, ir.IssueSeverity.ERROR)


@callback
def setup_panel_health(hass, panel):
    """Return an unsubscribe callback; HA calls it when the entry unloads."""
    async def check():
        await async_check_panel(hass, panel)

    # HassJob runs a plain lambda in the executor, so every target here is async or @callback.
    debouncer = Debouncer(hass, None, cooldown=5, immediate=False, function=check)

    async def started(_hass):
        await debouncer.async_call()

    @callback
    def changed(entry_id):
        if entry_id == panel.entry.entry_id:
            hass.async_create_task(debouncer.async_call())

    @callback
    def knx_changed(change, entry):
        # KNX can finish setup (or retry successfully) after the startup check.
        if change is ConfigEntryChange.UPDATED and entry.domain == "knx" and entry.state is ConfigEntryState.LOADED:
            debouncer.async_schedule_call()

    unsubscribe_knx = async_dispatcher_connect(hass, SIGNAL_CONFIG_ENTRY_CHANGED, knx_changed)
    unsubscribe = async_dispatcher_connect(hass, SIGNAL, changed)
    cancel_start = async_at_started(hass, started)
    check_installations(hass)

    @callback
    def stop():
        unsubscribe_knx()
        unsubscribe()
        cancel_start()
        debouncer.async_cancel()
        for prefix in ("s7", "approvals", "installation"):
            ir.async_delete_issue(hass, DOMAIN, f"{prefix}_{panel.entry.entry_id}")
    return stop


@callback
def setup_installation_health(hass):
    @callback
    def changed():
        check_installations(hass)
    return async_dispatcher_connect(hass, SIGNAL_DEPLOYMENT, changed)
