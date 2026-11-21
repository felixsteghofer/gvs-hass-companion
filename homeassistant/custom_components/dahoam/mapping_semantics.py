"""Typed KNX roles for the S7; address equality never implies payload equality."""

# Function text alone is insufficient: the ETS object must advertise the exact DPT.
S7_ROLES = {
    ("up/down", 1, 8): "move",
    ("stop", 1, 7): "stop",
    ("stop/slat adj.", 1, 7): "step",
    ("blind position", 5, 1): "position",
    ("blind position, status", 5, 1): "position_state",
    ("slat position", 5, 1): "tilt",
    ("slat position, status", 5, 1): "tilt_state",
    ("relative dimming", 3, 7): "relative_brightness",
    ("brightness dimming", 3, 7): "relative_brightness",
    ("heating/cooling mode", 1, 100): "heat_cool",
    ("heating/cooling mode, status", 1, 100): "heat_cool_state",
    ("current setpoint adjustment", 9, 1): "setpoint_adjustment",
    ("current setpoint adjustment, status", 9, 1): "setpoint_adjustment_state",
    ("operation mode", 20, 102): "operation_mode",
    ("operation mode, status", 20, 102): "operation_mode_state",
}
COVER_GA = {
    "ga_up_down": ("move", "1.008"), "ga_stop": ("stop", "1.007"),
    "ga_step": ("step", "1.007"), "ga_position_set": ("position", "5.001"),
    "ga_position_state": ("position", "5.001"), "ga_angle": ("tilt", "5.001"),
}
CLIMATE_GA = {
    "ga_temperature_current": ("temperature", "9.001"),
    "ga_temperature_target": ("target_temperature", "9.001"),
    "ga_setpoint_shift": ("setpoint_shift", None),
    "ga_operation_mode": ("operation_mode", "20.102"),
    "ga_heat_cool": ("heat_cool", "1.100"),
}


def dpt(value):
    """Canonicalize the explicit selector datatype without guessing subtypes."""
    value = str(value).removeprefix("DPT-")
    try:
        main, sub = value.split(".")
        return f"{int(main)}.{int(sub):03d}"
    except (ValueError, TypeError):
        return value


def typed_entity_roles(knx, domain, normalize):
    """Parse HA's UI store. Passive feedback listens; passive commands do not write."""
    roles, warnings, handled = {}, [], set()
    mapping = COVER_GA if domain == "cover" else CLIMATE_GA if domain == "climate" else {}

    def read(key, value):
        role, expected = mapping[key]
        if value is None:
            return
        if not isinstance(value, dict):
            warnings.append(key + ": invalid address configuration")
            return
        if value.get("dpt") is not None and expected and dpt(value["dpt"]) != expected:
            warnings.append(key + ": incompatible datatype")
        if key == "ga_setpoint_shift":
            warnings.append("Setpoint shift requires a base-temperature conversion; S7 adjustment is not an absolute HA target")
            if dpt(value.get("dpt")) not in ("6.010", "9.002"):
                warnings.append("Unsupported setpoint-shift datatype")
        if value.get("write") is not None:
            roles.setdefault(role, set()).add(normalize(value["write"]))
        feedback = ([value["state"]] if value.get("state") is not None else []) + list(value.get("passive") or [])
        if key in ("ga_up_down", "ga_stop", "ga_step", "ga_position_set"):
            if feedback:
                warnings.append(key + ": passive command addresses require review")
        elif feedback:
            roles.setdefault(role + "_state", set()).update(normalize(v) for v in feedback)

    for key in mapping:
        if key in knx:
            handled.add(key)
            read(key, knx[key])
    if domain == "climate" and "target_temperature" in knx:
        handled.add("target_temperature")
        target = knx["target_temperature"]
        if not isinstance(target, dict):
            warnings.append("Invalid nested target-temperature configuration")
        else:
            for key, value in target.items():
                if key in CLIMATE_GA:
                    read(key, value)
                elif value is not None and (key.startswith("ga_") or "address" in key):
                    warnings.append("target_temperature: " + key)
    return roles, warnings, handled


def semantic_warnings(domain, knx, channel):
    roles = channel["roles"]
    warnings = []
    if domain == "cover":
        if str(channel["inventory"].get("route_adapter")) != "2":
            warnings.append("Update the APK: cover routes require adapter 2 for opening/closure conversion and full-travel commands")
        if channel.get("application") != "M-0085_A-0092-12-8192":
            warnings.append("Cover conversion is only identified for S7 application M-0085_A-0092-12-8192")
        function = str(channel["inventory"].get("ofun"))
        if function in ("10", "11"):
            warnings.append("Step/move cover: short and long serial commands differ; full-travel dispatch is not yet verified")
        if function in ("12", "13", "14") and not {"position", "position_state"} <= roles.keys():
            warnings.append("Position cover needs a direct position command and feedback")
        for key in ("invert_updown", "invert_position", "invert_angle"):
            if knx.get(key, False) is not False:
                warnings.append(key + ": inverted or invalid HA polarity is not equivalent to the S7 route")
        if not ({"stop", "step"} & roles.keys()):
            warnings.append("Cover needs an identified stop or stop/step command")
        if "position_state" not in roles:
            warnings.append("Cover needs direct position feedback; travel-time estimation is not feedback")
        if str(channel["inventory"].get("ofun")) == "14" and not {"position", "position_state", "tilt", "tilt_state"} <= roles.keys():
            warnings.append("Blind needs position and tilt commands with feedback")
    if domain == "climate":
        # The captured S7 object is deliberately distinct from both HA target and
        # shift. Its DPT 9.001 does not establish a Kelvin delta/base conversion.
        warnings.append("S7 setpoint adjustment scale/base and climate mode conversions are not yet verified for APK routing")
    if "relative_brightness" in roles:
        warnings.append("Relative dimming uses DPT 3.007 start/stop steps; HA KNX lights expose absolute brightness, not this payload")
    return warnings
