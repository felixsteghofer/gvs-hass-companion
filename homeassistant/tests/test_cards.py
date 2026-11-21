from types import SimpleNamespace
from unittest.mock import AsyncMock, patch

import pytest
from homeassistant.core import HomeAssistant
from homeassistant.components.knx.const import KNX_MODULE_KEY
from custom_components.dahoam.cards import validate_cards, members, dependencies, resolved_cards, plan, execute, relative_routes, card_action
from custom_components.dahoam.model import digest
from custom_components.dahoam.panel_page import PageError, save_card


def card(**extra):
    return dict(id="living", type="room_lighting", name="Living", room="living", favorite=True,
                scene_on="scene.on", scene_off="scene.off", areas=["living"], **extra)


def test_selection_placement_and_validation():
    c = card(exclude_entities=["light.excluded"])
    entities = {"light.direct": {"area_id": "living"}, "light.inherited": {"device_id": "d"},
                "light.override": {"device_id": "d", "area_id": "other"}, "light.excluded": {"area_id": "living"},
                "light.config": {"area_id": "living", "entity_category": "config"},
                "light.disabled": {"area_id": "living", "disabled_by": "user"}, "scene.on": {}, "scene.off": {}}
    devices = {"d": {"area_id": "living"}}
    lights = ["light.direct", "light.inherited"]
    assert members(c, entities, devices) == lights
    needed = dependencies([c], entities, devices)
    assert needed == set(lights + ["scene.on", "scene.off"])
    assert not resolved_cards([c], entities, devices, needed - {"scene.off"}, needed, {"living": {}})
    view = resolved_cards([c], entities, devices, needed, {"scene.on"}, {"living": {}})[0]
    assert view["lights"] == lights and view["controllable"] == [] and view["scene_on_allowed"] and not view["scene_off_allowed"]
    for value in [[c, c], [dict(c, type="arbitrary")], [dict(c, favorite="yes")], [dict(c, scene_off="script.off")]]:
        with pytest.raises(ValueError):
            validate_cards(value)


@pytest.mark.asyncio
async def test_scene_and_relative_plans_keep_individual_states_and_permissions(tmp_path):
    hass = HomeAssistant(str(tmp_path))
    try:
        c = card(relative_dimming={"light.knx": "obj"})
        for eid, state, attrs in [("scene.on", "unknown", {}), ("scene.off", "unknown", {}),
                ("light.knx", "on", {"supported_color_modes": ["brightness"]}),
                ("light.ha", "on", {"supported_color_modes": ["color_temp"], "brightness": 140, "min_color_temp_kelvin": 2200, "max_color_temp_kelvin": 6000}),
                ("light.off", "off", {"supported_color_modes": ["brightness"]}),
                ("light.binary", "on", {"supported_color_modes": ["onoff"]})]:
            hass.states.async_set(eid, state, attrs)
        selected = {"scene.on", "scene.off", "light.knx", "light.ha", "light.off", "light.binary"}
        panel = SimpleNamespace(entry=SimpleNamespace(options={"cards": [c]}), snapshot=lambda user: {
            "controls": sorted(selected), "cards": [dict(c, lights=sorted(selected - {"scene.on", "scene.off"}))]})
        assert (await plan(hass, panel, None, "living", "off"))[0]["target"] == {"entity_id": "scene.off"}
        with patch("custom_components.dahoam.cards.relative_routes", AsyncMock(return_value={"light.knx": "1/2/3"})):
            calls = await plan(hass, panel, None, "living", "brighter")
        assert calls == [{"domain": "knx", "service": "send", "data": {"address": "1/2/3", "payload": 9}, "stop": {"address": "1/2/3", "payload": 0}},
            {"domain": "light", "service": "turn_on", "target": {"entity_id": "light.ha"}, "data": {"brightness_step_pct": 5}}]
        temp = await plan(hass, panel, None, "living", "temperature", 3000)
        assert len(temp) == 1 and temp[0]["target"] == {"entity_id": "light.ha"}
        for value in [True, float("nan"), 500]:
            with pytest.raises(ValueError): await plan(hass, panel, None, "living", "temperature", value)
        with patch("custom_components.dahoam.cards.relative_routes", AsyncMock(return_value={})):
            with pytest.raises(ValueError): await plan(hass, panel, None, "living", "brighter")
        selected.remove("scene.off")
        with pytest.raises(ValueError): await plan(hass, panel, None, "living", "off")
    finally:
        await hass.async_stop()


@pytest.mark.asyncio
async def test_relative_object_validation_excludes_shared_addresses():
    obj = {"device_address": "1.1.1", "text": "Channel A", "dpts": [{"main": 3, "sub": 7}],
           "flags": {"write": True, "communication": True}, "group_address_links": ["1/2/3", "1/2/4"]}
    anchor = dict(obj, dpts=[{"main": 5, "sub": 1}], group_address_links=["1/1/1"])
    project = {"communication_objects": {"relative": obj, "absolute": anchor, "other": dict(obj, group_address_links=["1/2/3"])}}
    knx = SimpleNamespace(config_store=SimpleNamespace(get_entity_config=lambda eid: {"data": {"knx": {"ga_brightness": {"write": "1/1/1"}}}}))
    hass = SimpleNamespace(data={KNX_MODULE_KEY: knx})
    c = card(relative_dimming={"light.test": "relative"})
    with patch("custom_components.dahoam.scene_capture.async_project", AsyncMock(return_value=project)):
        assert await relative_routes(hass, c, ["light.test"]) == {"light.test": "1/2/4"}
        anchor["device_address"] = "1.1.2"
        assert await relative_routes(hass, c, ["light.test"]) == {}
        anchor["device_address"] = "1.1.1"
        obj["dpts"] = [{"main": 3, "sub": 8}]
        assert await relative_routes(hass, c, ["light.test"]) == {}


@pytest.mark.asyncio
async def test_stop_is_attempted_after_start_failure_and_dry_run_never_calls_services():
    service = AsyncMock(side_effect=[RuntimeError("lost start reply"), None])
    hass = SimpleNamespace(services=SimpleNamespace(async_call=service))
    calls = [{"domain": "knx", "service": "send", "data": {"address": "1/2/3", "payload": 9}, "stop": {"address": "1/2/3", "payload": 0}}]
    with pytest.raises(RuntimeError): await execute(hass, calls)
    assert service.await_count == 2 and service.await_args_list[-1].args[2]["payload"] == 0
    c = card()
    panel = SimpleNamespace(entry=SimpleNamespace(entry_id="p", options={"cards": [c]}), permits=lambda user: True, snapshot=lambda user: {"controls": ["scene.on"]})
    hass.data = {"dahoam": {"p": panel}}
    connection = SimpleNamespace(user=SimpleNamespace(), send_result=lambda *a: None, send_error=lambda *a: pytest.fail(str(a)))
    msg = dict(id=1, profile_id="p", card_id="living", revision=digest(c), action="on", interaction_test=True)
    with patch("custom_components.dahoam.cards.plan", AsyncMock(return_value=calls)), patch("custom_components.dahoam.cards.execute", AsyncMock()) as run:
        await card_action.__wrapped__(hass, connection, msg)
        run.assert_not_awaited()


def test_panel_page_card_saving_keeps_ids_order_and_other_options():
    c, k = card(), dict(card(), id="kitchen", name="Kitchen", room="kitchen")
    entry = SimpleNamespace(options={"cards": [c, k], "approved": {"scene.on": {"uid": "1.1"}}}, subentries={})
    panel = SimpleNamespace(entry=entry, registry=lambda: ({"scene.on": {}, "scene.off": {}}, {}, {"living": {}, "kitchen": {}}))
    value = {key: v for key, v in c.items() if key not in ("id", "type")}
    saved = save_card(panel, dict(value, name="Changed", advanced={"relative_dimming": {}}), "living")
    assert [x["id"] for x in saved["cards"]] == ["living", "kitchen"]
    assert saved["cards"][0]["name"] == "Changed" and "advanced" not in saved["cards"][0]
    assert saved["approved"] == entry.options["approved"]
    with pytest.raises(PageError):
        save_card(panel, dict(value, room="garage", advanced={}))
    added = save_card(panel, dict(value, name="New", room="kitchen", advanced={}))
    assert added["cards"][-1]["name"] == "New" and added["cards"][-1]["id"] not in ("living", "kitchen")
    assert entry.options["cards"] == [c, k]  # Validation alone never persists a draft.


@pytest.mark.asyncio
async def test_migration_moves_0130_card_subentries_back_without_changing_the_revision():
    from unittest.mock import Mock
    from custom_components.dahoam import async_migrate_entry
    from custom_components.dahoam.cards import entry_cards, profile_options
    cards = [card(), dict(card(), id="kitchen", name="Kitchen", room="kitchen")]
    subs = {f"s{i}": SimpleNamespace(subentry_type="card", data=c, title=c["name"], unique_id=c["id"]) for i, c in enumerate(cards)}
    entry = SimpleNamespace(version=1, minor_version=2, options={"approved": {}}, subentries=subs)
    before = digest(profile_options(entry))
    writes = []
    def update(e, options, minor_version):
        writes.append(bool(e.subentries))  # options are written while subentries still exist
        e.options, e.minor_version = options, minor_version
    def remove(e, subentry_id): e.subentries = {k: v for k, v in e.subentries.items() if k != subentry_id}
    hass = SimpleNamespace(config_entries=SimpleNamespace(async_update_entry=Mock(side_effect=update), async_remove_subentry=Mock(side_effect=remove)))
    assert await async_migrate_entry(hass, entry)
    assert entry.minor_version == 3 and entry.options["cards"] == cards and not entry.subentries
    assert entry_cards(entry) == cards and digest(profile_options(entry)) == before and writes == [True]
    legacy = SimpleNamespace(version=1, minor_version=1, options={"cards": [cards[0]]}, subentries={})
    assert await async_migrate_entry(hass, legacy)
    assert legacy.minor_version == 3 and legacy.options["cards"] == [cards[0]]
    assert not await async_migrate_entry(hass, SimpleNamespace(version=2, minor_version=0))


@pytest.mark.asyncio
async def test_explicit_paired_channels_share_one_individual_destination():
    base = {"text": "Light", "flags": {"write": True, "communication": True}}
    objects = {}
    for index in (1, 2):
        objects[f"relative{index}"] = dict(base, device_address=f"1.1.{index}", dpts=[{"main": 3, "sub": 7}], group_address_links=["1/2/3", "1/2/4"])
        objects[f"absolute{index}"] = dict(base, device_address=f"1.1.{index}", dpts=[{"main": 5, "sub": 1}], group_address_links=["1/1/1"])
    objects["unrelated"] = dict(base, device_address="1.1.3", dpts=[{"main": 3, "sub": 7}], group_address_links=["1/2/4"])
    knx = SimpleNamespace(config_store=SimpleNamespace(get_entity_config=lambda eid: {"data": {"knx": {"ga_brightness": {"write": "1/1/1"}}}}))
    hass = SimpleNamespace(data={KNX_MODULE_KEY: knx})
    c = card(relative_dimming={"light.test": ["relative1", "relative2"]})
    with patch("custom_components.dahoam.scene_capture.async_project", AsyncMock(return_value={"communication_objects": objects})):
        assert await relative_routes(hass, c, ["light.test"]) == {"light.test": "1/2/3"}
        c["relative_dimming"]["light.test"] = "relative1"
        assert await relative_routes(hass, c, ["light.test"]) == {}


@pytest.mark.asyncio
async def test_real_knx_schema_and_handler_with_mocked_telegram_queue(tmp_path):
    from homeassistant.components.knx.services import SERVICE_SEND_SCHEMA, service_send_to_knx_bus
    from xknx.telegram import IndividualAddress
    hass = HomeAssistant(str(tmp_path))
    queue = AsyncMock()
    hass.data[KNX_MODULE_KEY] = SimpleNamespace(xknx=SimpleNamespace(current_address=IndividualAddress("1.1.1"), telegrams=queue))
    hass.services.async_register("knx", "send", service_send_to_knx_bus, schema=SERVICE_SEND_SCHEMA)
    calls = [{"domain": "knx", "service": "send", "data": {"address": f"1/2/{i}", "payload": 9}, "stop": {"address": f"1/2/{i}", "payload": 0}} for i in range(1, 6)]
    try:
        await execute(hass, calls)
        assert queue.put.await_count == 10
        assert [c.args[0].payload.value.value for c in queue.put.await_args_list[:5]] == [9] * 5
        assert [c.args[0].payload.value.value for c in queue.put.await_args_list[5:]] == [0] * 5
    finally:
        await hass.async_stop()


@pytest.mark.asyncio
async def test_failure_on_one_target_does_not_skip_other_stops():
    observed = []
    async def service(domain, name, data, **kwargs):
        observed.append((data["address"], data["payload"]))
        if data["address"] == "1/2/1" and data["payload"] == 0:
            raise RuntimeError("stop failed")
    hass = SimpleNamespace(services=SimpleNamespace(async_call=service))
    calls = [{"domain": "knx", "service": "send", "data": {"address": f"1/2/{i}", "payload": 1}, "stop": {"address": f"1/2/{i}", "payload": 0}} for i in (1, 2)]
    with pytest.raises(RuntimeError):
        await execute(hass, calls)
    assert ("1/2/1", 0) in observed and ("1/2/2", 0) in observed
