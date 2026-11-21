from custom_components.dahoam import review_ui
from custom_components.dahoam.model import review
from test_model import channels, config


def test_readable_address_comparison_and_escape_names():
    candidate = review("light.test", config(), channels())[0]
    snapshot = {"entities": [{"entity_id": "light.test", "name": "Lamp | <script> [link](url)"}]}
    row = next(iter(review_ui.catalog({"candidates": [candidate]}, snapshot, {}, {}).values()))
    comparison = review_ui.detail(row)
    assert "`0/0/1`" in comparison and "`0/0/2`" in comparison
    assert "Power feedback" in comparison and "switch_state" not in comparison
    assert "<script>" not in comparison and "\\|" in comparison and "\\[link\\]" in comparison
    assert "none" not in comparison and "What needs checking" not in comparison


def test_partial_comparison_shows_both_conflicting_addresses():
    changed = config(); changed["data"]["knx"]["ga_switch"]["state"] = "0/0/3"
    candidate = review("light.test", changed, channels())[0]
    row = next(iter(review_ui.catalog({"candidates": [candidate]}, {"entities": []}, {}, {}).values()))
    comparison = review_ui.detail(row)
    assert "`0/0/3` | `0/0/2` | Different" in comparison
    assert not row["can_approve"]


def test_overview_groups_counts_and_keeps_device_details_out():
    candidate = review("light.test", config(), channels())[0]
    report = {"status": "ready", "candidates": [candidate], "unresolved": ["cover.test"]}
    rows = review_ui.catalog(report, {"entities": []}, {}, {})
    overview = review_ui.overview(report, rows, {})
    assert "| Ready to approve | 1 |" in overview and "| No HA match | 1 |" in overview
    assert "light.test" not in overview and "switch_state" not in overview
    assert "additional function or payload support" in review_ui.detail(rows["cover.test"])


def test_duplicate_exact_slots_go_to_attention():
    candidate = review("light.test", config(), channels())[0]
    other = dict(candidate, entity_id="light.other")
    rows = review_ui.catalog({"candidates": [candidate, other]}, {"entities": []}, {}, {})
    assert all(row["group"] == "attention" and not row["can_approve"] for row in rows.values())


def test_knx_first_coverage_counts_each_object_once_and_ignores_extra_ha_entities():
    candidate = review("light.test", config(), channels())[0]
    report = {"status": "ready", "candidates": [candidate, dict(candidate, entity_id="light.other", status="partial")],
              "unresolved": ["sensor.extra"] * 110, "knx_objects": [
                  {"uid": "1.1", "name": "Lamp", "function": "2", "ets_channel": True, "roles": ["switch"], "unknown": []},
                  {"uid": "1.2", "name": "Blind", "function": "14", "ets_channel": True, "roles": [], "unknown": ["Movement"]},
                  {"uid": "3.1", "name": "Unnamed KNX object", "function": "46", "ets_channel": False, "roles": [], "unknown": []}]}
    rows = review_ui.catalog(report, {"entities": []}, {}, {})
    listed = [r for r in rows.values() if r.get("list_entry")]
    assert len(listed) == 3
    assert rows["knx:1.1"]["group"] == "ready"
    assert len(rows["knx:1.1"]["candidate_keys"]) == 2
    assert "sensor.extra" not in rows
    overview = review_ui.overview(report, rows, {})
    assert "3 KNX module objects" in overview
    assert "| Ready to approve | 1 |" in overview and "| No HA match | 2 |" in overview
    assert "Movement" in review_ui.detail(rows["knx:1.2"])
    assert "not assumed to be unused" in review_ui.detail(rows["knx:3.1"])


def test_match_outside_sync_is_approvable_and_adds_the_entity_to_the_panel():
    candidate = dict(review("light.test", config(), channels())[0], in_sync=False)
    row = review_ui.catalog({"candidates": [candidate]}, {"entities": []}, {}, {})["light.test|1.1"]
    assert row["group"] == "ready" and row["can_approve"] and row["adds_to_panel"]
