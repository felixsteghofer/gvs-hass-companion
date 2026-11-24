"""Panel page: checklist rules and every write path (synthetic data only)."""
import copy
from types import SimpleNamespace
from unittest.mock import AsyncMock, Mock, patch

import pytest

from custom_components.dahoam import panel_page
from custom_components.dahoam.panel_page import PageError, checklist


def state(**over):
    base = {"title": "Hall", "connected": True, "last_seen": "2026-11-11T08:00:00+00:00", "entities": 125, "cards": [{"id": "c"}],
            "deployment": {"status": "activated", "mode": "active", "app_sha256": "a" * 64},
            "mapping": {"status": "ready", "approved": 12, "ready": 0, "attention": 6, "outdated": 0, "detection": {"status": "automatic"}},
            "bell": {"status": "saved", "online": True}}
    base.update(over)
    return base


def test_checklist_all_done_and_next_step():
    c = checklist(dict(state(), project={"source": "dahoam", "name": "Dahoam"}))
    assert c["done"] == c["total"] == 6 and c["next"] is None
    # Completed steps report their result, not the instruction.
    assert {i["id"]: i["detail"] for i in c["items"]} == {
        "install": "Panel app installed.", "activate": "Panel app selected as Home.",
        "signin": "Signed in and connected.", "entities": "125 entities configured for this panel.", "project": "“Dahoam” imported.",
        "mappings": "12 approved · 0 ready to review · 6 need attention", "doorbell": "Configured and saved on the panel.", "cards": "1 custom card.",
        "calendar": "Optional: Home Assistant calendars or ICS links.",
        "shopping": "Optional: one Home Assistant to-do list, kept in sync with the panel."}
    assert [i["id"] for i in c["items"]] == ["install", "signin", "entities", "project", "mappings", "activate", "doorbell", "cards", "calendar", "shopping"]


def test_checklist_reports_test_mode_open_mappings_and_new_panels():
    c = checklist(state(deployment={"status": "installed_test_mode", "mode": "test", "app_sha256": "a" * 64},
                        mapping={"status": "ready", "approved": 9, "ready": 2, "outdated": 1, "detection": {"status": "automatic"}}))
    items = {i["id"]: i for i in c["items"]}
    assert not items["activate"]["done"] and "test mode with commands suppressed" in items["activate"]["detail"]
    assert not items["mappings"]["done"] and "2 ready to review · 1 outdated" in items["mappings"]["detail"]
    assert c["next"] == "mappings" and c["done"] == 4
    fresh = checklist(state(connected=False, last_seen=None, entities=0, cards=[], deployment={},
                            mapping={"status": "ets_project_missing", "detection": {}}, bell={"status": "unmanaged"}))
    items = {i["id"]: i for i in fresh["items"]}
    assert items["signin"]["detail"].startswith("On the panel: Settings") and items["entities"]["detail"] == "No entities are configured for this panel yet."
    assert items["install"]["detail"].startswith("Open Install & update") and items["cards"]["detail"].startswith("Optional")
    # A panel not installed through HA (e.g. the AVD) skips activation instead of blocking setup.
    assert items["activate"]["skipped"] and fresh["total"] == 3 and fresh["done"] == 0 and fresh["next"] == "install"
    ambiguous = checklist(state(mapping={"status": "s7_device_ambiguous", "detection": {"status": "ambiguous"}}))
    assert [i["id"] for i in ambiguous["items"]][4] == "s7" and ambiguous["next"] == "s7"


@pytest.mark.parametrize("status,project", [
    ("ets_project_missing", {}),
    ("knx_not_loaded", {"source": "dahoam", "name": "Imported project"}),
])
def test_ha_only_setup_can_finish_with_optional_knx_and_doorbell_pending(status, project):
    record = state(mapping={"status": status}, project=project, bell={"status": "unmanaged"})
    preview = checklist(dict(record, deployment={"mode": "test", "app_installed": True}))
    assert preview["next"] == "activate" and preview["done"] == 3 and preview["total"] == 4
    check = checklist(record)
    assert check["next"] is None and check["done"] == check["total"] == 4
    assert next(i for i in check["items"] if i["id"] == "project")["done"] == bool(project)


def test_command_mode_uses_connected_receiver_evidence():
    user = object()
    receiver = SimpleNamespace(connection=object(), user=user, state={"test_mode": True})
    camera = SimpleNamespace(connection=None)
    panel = SimpleNamespace(connected=True, permits=lambda candidate: candidate is user, leds=receiver, camera=camera)
    assert panel_page.command_mode(panel) == "test"
    camera.connection = object(); camera.user = user; camera.state = {"test_mode": False}
    assert panel_page.command_mode(panel) == "unknown"
    receiver.state["test_mode"] = False
    assert panel_page.command_mode(panel) == "normal"
    panel.connected = False
    assert panel_page.command_mode(panel) == "unknown"


def page(options=None):
    entry = SimpleNamespace(entry_id="p", title="Hall", data={"user_id": "owner"}, options=options or {"sync_targets": {}, "approved": {}})
    panel = SimpleNamespace(entry=entry, registry=lambda: ({"scene.on": {}, "scene.off": {}}, {}, {"living": {}, "kitchen": {}}))
    def update(e, options): e.options = options
    users = {"owner": SimpleNamespace(id="owner", name="Panel", is_active=True, system_generated=False),
             "sys": SimpleNamespace(id="sys", name="Supervisor", is_active=True, system_generated=True)}
    hass = SimpleNamespace(config_entries=SimpleNamespace(async_update_entry=Mock(side_effect=update)),
                           auth=SimpleNamespace(async_get_user=AsyncMock(side_effect=lambda uid: users.get(uid))), data={"dahoam": {"p": panel}})
    return hass, panel


CARD = {"name": "Living", "scene_on": "scene.on", "scene_off": "scene.off", "areas": ["living"], "room": "living", "favorite": True}


@pytest.mark.asyncio
async def test_writes_validate_and_keep_unrelated_options():
    hass, panel = page({"sync_targets": {}, "approved": {"light.a": {"uid": "1.1", "fingerprint": "f"}}, "user_id": "owner"})
    with patch.object(panel_page, "overview", AsyncMock(return_value={"ok": True})):
        await panel_page.page_targets.handler(hass, panel, {"sync_targets": {"area_id": ["living"]}})
        assert panel.entry.options["sync_targets"] == {"area_id": ["living"]} and panel.entry.options["approved"]
        with pytest.raises(PageError):
            await panel_page.page_targets.handler(hass, panel, {"sync_targets": {"entity_id": "{{ bad }}"}})
        await panel_page.page_card.handler(hass, panel, {"card": dict(CARD, advanced={"relative_dimming": {}}), "card_id": ""})
        first = panel.entry.options["cards"][0]
        assert first["name"] == "Living" and first["relative_dimming"] == {} and "advanced" not in first
        await panel_page.page_card.handler(hass, panel, {"card": dict(CARD, name="Kitchen", room="kitchen"), "card_id": ""})
        await panel_page.page_card.handler(hass, panel, {"card": dict(CARD, name="Renamed"), "card_id": first["id"]})
        assert [c["name"] for c in panel.entry.options["cards"]] == ["Renamed", "Kitchen"]
        with pytest.raises(PageError, match="rooms"):
            await panel_page.page_card.handler(hass, panel, {"card": dict(CARD, room="garage"), "card_id": ""})
        with pytest.raises(PageError, match="no longer exists"):
            await panel_page.page_card.handler(hass, panel, {"card": CARD, "card_id": "gone"})
        await panel_page.page_card_delete.handler(hass, panel, {"card_id": first["id"]})
        assert [c["name"] for c in panel.entry.options["cards"]] == ["Kitchen"]
        await panel_page.page_account.handler(hass, panel, {"user_id": ""})
        assert panel.entry.options["user_id"] == ""
        with pytest.raises(PageError):
            await panel_page.page_account.handler(hass, panel, {"user_id": "sys"})
        detected = {"status": "ambiguous", "address": None, "candidates": [{"address": "1.1.10", "name": "A"}, {"address": "1.1.11", "name": "B"}]}
        with patch.object(panel_page, "async_s7_detection", AsyncMock(return_value=detected)):
            with pytest.raises(PageError):
                await panel_page.page_s7.handler(hass, panel, {"address": "1.1.99"})
            await panel_page.page_s7.handler(hass, panel, {"address": "1.1.11"})
        assert panel.entry.options["knx_device"] == "1.1.11" and panel.entry.options["approved"]


@pytest.mark.asyncio
async def test_project_import_hides_parser_details_and_password():
    hass, panel = page()
    importer = SimpleNamespace(import_project=AsyncMock(side_effect=ValueError("secret parser detail")))
    from custom_components.dahoam.scene_capture import KEY
    hass.data[KEY] = importer
    with patch.object(panel_page, "overview", AsyncMock(return_value={})):
        with pytest.raises(PageError) as raised:
            await panel_page.page_project.handler(hass, panel, {"file_id": "f", "password": "pw"})
    assert "secret" not in str(raised.value) and "pw" not in str(raised.value)
    importer.import_project.assert_awaited_once_with("f", "pw")


def test_device_page_links_to_the_panel_page():
    from custom_components.dahoam.const import panel_device_info
    info = panel_device_info(SimpleNamespace(entry=SimpleNamespace(entry_id="abc", title="Hall")))
    assert info["configuration_url"] == "homeassistant://dahoam/abc"
