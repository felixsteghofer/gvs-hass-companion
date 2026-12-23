"""One Configure entry point and safe closure of independently saved panel settings."""

import json
from pathlib import Path
from types import SimpleNamespace
from unittest.mock import AsyncMock, patch

import pytest
from custom_components.dahoam.config_flow import DahoamOptionsFlow
from custom_components.dahoam.mapping_workspace import async_register_workspace


@pytest.mark.asyncio
async def test_configure_links_to_selected_panel_and_never_overwrites_options():
    entry = SimpleNamespace(entry_id="hall", title="Hall panel", options={"approved": {}})
    flow = DahoamOptionsFlow()
    flow.handler = entry.entry_id
    flow.hass = SimpleNamespace(config_entries=SimpleNamespace(async_get_known_entry=lambda _: entry))
    form = await flow.async_step_init()
    assert form["type"] == "abort" and form["reason"] == "settings_on_panel_page"
    assert form["description_placeholders"] == {"url": "/dahoam/hall", "panel": "Hall panel"}
    assert "data_schema" not in form and "data" not in form
    assert "menu_options" not in form
    entry.options = {"approved": {"light.new": {"uid": "1.1"}}, "sync_targets": {"area_id": ["new"]}}
    closed = await flow.async_step_init({})
    assert closed["type"] == "abort" and closed["reason"] == "settings_on_panel_page"
    assert "data" not in closed and "light.new" in entry.options["approved"]
    # No alternate writable options flows remain.
    assert {name for name in dir(flow) if name.startswith("async_step_")} == {"async_step_init"}


@pytest.mark.asyncio
async def test_workspace_registers_editors_without_a_global_options_loader():
    hass = SimpleNamespace(http=SimpleNamespace(async_register_static_paths=AsyncMock()))
    with patch("custom_components.dahoam.mapping_workspace.websocket_api.async_register_command") as register:
        await async_register_workspace(hass)
    from custom_components.dahoam.mapping_workspace import VERSION
    manifest = json.loads((Path(__file__).resolve().parents[1] / "custom_components/dahoam/manifest.json").read_text())
    assert VERSION == manifest["version"]
    from custom_components.dahoam.const import DOMAIN, PRODUCT_NAME
    assert manifest["name"] == PRODUCT_NAME == "GVS Hass Companion"
    assert manifest["domain"] == DOMAIN == "dahoam"  # Existing profile and entity identities survive branding.
    assert register.call_count == 2
    paths = hass.http.async_register_static_paths.call_args.args[0]
    assert {p.url_path for p in paths} == {"/dahoam/mapping-workspace.js", "/dahoam/bell-workspace.js", "/dahoam/sip-workspace.js", "/dahoam/deployment-workspace.js", "/dahoam/ha-ui.js"}
    # Versioned URLs make long-lived browser caching safe for every page load.
    assert all(p.cache_headers for p in paths)
