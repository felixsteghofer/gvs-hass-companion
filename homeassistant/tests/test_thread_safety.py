"""Lease timers must run on the event loop: HA runs undecorated callables in a worker thread."""
from types import SimpleNamespace
from unittest.mock import patch

import pytest
from homeassistant.core import HomeAssistant, is_callback

from custom_components.dahoam import Panel


@pytest.mark.asyncio
@pytest.mark.parametrize("module,attribute", [("leds", "leds"), ("audio", "audio"), ("cameras", "camera")])
async def test_receiver_lease_expiry_is_a_loop_callback(tmp_path, module, attribute):
    hass = HomeAssistant(str(tmp_path))
    try:
        panel = Panel(hass, SimpleNamespace(entry_id="p", title="Panel", options={}, data={"user_id": "owner"}))
        scheduled = []
        with patch(f"custom_components.dahoam.{module}.async_call_later", lambda hass, delay, action: scheduled.append(action) or (lambda: None)):
            receiver = getattr(panel, attribute)
            (receiver.heartbeat if hasattr(receiver, "heartbeat") else receiver.lease)()
        expiry = [action for action in scheduled]
        assert expiry and all(is_callback(action) for action in expiry)
    finally:
        await hass.async_stop(force=True)
