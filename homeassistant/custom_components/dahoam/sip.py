"""Live SIP editor. Only the panel persists accounts and credentials."""
import asyncio
import uuid

import probatio as vol
from homeassistant.components import websocket_api
from homeassistant.core import callback

from .const import DOMAIN

NETWORK = {"enabled": bool, "local_port": int, "local_tls_port": int, "stun": str, "ice": bool}
ACCOUNT = {"enabled": bool, "register": bool, "domain": str, "port": int, "transport": str,
           "username": str, "auth_user": str, "realm": str, "name": str, "proxy": str, "expires": int}
ERRORS = {
    "permission": "Grant microphone permission on the panel before enabling SIP.",
    "busy": "Finish the current call before changing SIP settings.",
    "changed": "Settings changed on the panel. Reload before saving.",
    "account": "Enable at least one account to use SIP.",
    "password": "Re-enter or clear the saved password when changing server or login details.",
    "invalid": "Check the SIP domains, usernames, proxies, STUN server and port numbers.",
}


def validate(config, *, writing):
    """Allow only server settings. Never return credentials, even from a faulty client."""
    def fields(data, schema):
        if not isinstance(data, dict) or data.keys() != schema.keys():
            raise ValueError("Incomplete SIP settings.")
        for key, kind in schema.items():
            value = data[key]
            if type(value) is not kind or (kind is str and len(value) > 512):
                raise ValueError("Invalid SIP field.")
            if kind is int:
                low, high = (60, 86400) if key == "expires" else (1 if key == "port" else 1024, 65535)
                if not low <= value <= high:
                    raise ValueError(f"{key} must be between {low} and {high}.")

    fields(config, NETWORK | {"revision": str, "accounts": list})
    if len(config["accounts"]) != 2:
        raise ValueError("Expected two SIP account slots.")
    for account in config["accounts"]:
        fields(account, ACCOUNT | ({"password": str, "clear_password": bool} if writing else {"has_password": bool}))
        if account["transport"] not in ("UDP", "TCP", "TLS"):
            raise ValueError("Choose UDP, TCP or TLS.")
        if writing and account["clear_password"] and account["password"]:
            raise ValueError("Choose either a new password or removal.")
        if writing and account["enabled"] and not (account["domain"] and account["username"]):
            raise ValueError("Enter a domain and username for each enabled account.")


async def exchange(settings, config):
    connection, subscription = settings.session or (None, None)
    if not settings.available or connection is None or subscription not in connection.subscriptions:
        raise ValueError("Panel offline. Open the panel app and reload SIP settings.")
    if getattr(connection.subscriptions[subscription], "sip_panel", None) is not settings.panel:
        raise ValueError("Reconnect the panel to this profile.")
    if not settings.panel.permits(connection.user) or not settings.sip_supported:
        raise ValueError("Update the panel app and reconnect to configure SIP.")
    if settings.sip_pending:
        raise ValueError("A SIP request is already in progress.")
    request = uuid.uuid4().hex
    event = {"kind": "sip", "profile_id": settings.panel.entry.entry_id, "request": request}
    if config is not None:
        validate(config, writing=True)
        if settings.sip_editor != (connection, subscription, config["revision"]):
            raise ValueError("Reload SIP settings for the current panel connection.")
        event["config"] = config
    future = asyncio.get_running_loop().create_future()
    settings.sip_pending = (connection, subscription, request, future)
    try:
        try:
            connection.send_event(subscription, event)
        except Exception:
            raise ValueError("Panel disconnected. Reload SIP settings.") from None
        response = await asyncio.wait_for(future, 10)
    except TimeoutError:
        raise ValueError("No confirmation from the panel. Reload to check its settings.") from None
    finally:
        settings.sip_pending = None
    if isinstance(response.get("error"), str):
        raise ValueError(ERRORS.get(response["error"], "The panel could not access SIP settings."))
    validate(response, writing=False)
    settings.sip_editor = (connection, subscription, response["revision"])
    return response


@websocket_api.websocket_command({vol.Required("type"): "dahoam/sip/result", vol.Required("profile_id"): str,
                                  vol.Required("subscription"): int, vol.Required("request"): str,
                                  vol.Required("result"): dict})
@callback
def sip_result(hass, connection, msg):
    panel = hass.data.get(DOMAIN, {}).get(msg["profile_id"])
    pending = panel.settings.sip_pending if panel and panel.permits(connection.user) else None
    if (pending and pending[:3] == (connection, msg["subscription"], msg["request"])
            and panel.settings.session == pending[:2] and msg["subscription"] in connection.subscriptions
            and not pending[3].done()):
        pending[3].set_result(msg["result"])
    connection.send_result(msg["id"], {})
