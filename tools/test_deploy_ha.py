"""Version rule for tools/deploy_ha.py (no HA access)."""
from pathlib import Path
import sys

sys.path.insert(0, str(Path(__file__).resolve().parent))
from deploy_ha import decide  # noqa: E402


def test_upgrades_and_skipped_versions_proceed():
    assert decide('0.1.44', '0.1.45') is None
    assert decide('0.1.43', '0.1.45') is None
    assert decide('0.1.99', '0.2.0') is None


def test_same_version_needs_reinstall():
    assert 'already installed' in decide('0.1.45', '0.1.45')
    assert decide('0.1.45', '0.1.45', reinstall=True) is None


def test_older_target_needs_downgrade():
    assert 'older' in decide('0.1.45', '0.1.44')
    assert 'older' in decide('0.1.45', '0.1.44', reinstall=True)
    assert decide('0.1.45', '0.1.44', downgrade=True) is None
    # Numeric, not string, comparison.
    assert decide('0.1.9', '0.1.10') is None


def test_unreadable_installed_version_is_never_overridden():
    for installed in (None, '', 'dev', '0.1'):
        assert 'no readable version' in decide(installed, '0.1.45', reinstall=True, downgrade=True)
    assert 'not X.Y.Z' in decide('0.1.44', 'latest')


def page(connected=True, mapping='ready', **receivers):
    rec = {'audio': True, 'leds': True, 'camera': True, 'bell': True}
    rec.update(receivers)
    return {'title': 'Hall', 'connected': connected, 'mapping': {'status': mapping}, 'receivers': rec}


def test_recovery_waits_for_receivers_that_were_on():
    from deploy_ha import not_recovered
    before = {'p': page(), 'avd': page(audio=False)}
    assert not_recovered(before, {'p': page(), 'avd': page(audio=False)}) == []
    assert not_recovered(before, {'p': page(camera=False), 'avd': page(audio=False)}) == ['Hall: camera receiver']
    # A receiver that was already off before the restart is not required.
    assert not_recovered({'avd': page(audio=False)}, {'avd': page(audio=False)}) == []
    assert not_recovered(before, {'p': page(connected=False), 'avd': page(audio=False)}) == ['Hall: panel offline']
    assert not_recovered(before, {'p': page(mapping='loading'), 'avd': page(audio=False)}) == ['Hall: KNX mapping loading']
    # Offline before the restart: only the mapping must be ready.
    assert not_recovered({'p': page(connected=False)}, {'p': page(connected=False, leds=False)}) == []
