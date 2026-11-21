import sys
from pathlib import Path
import unittest
from unittest.mock import patch
import tempfile
import contextlib
import io
sys.path.insert(0, str(Path(__file__).resolve().parents[1]))
import gvs_default
from gvs_default import restore, component, canonical, inspect, MARKER


class FakeAdb:
    def __init__(self):
        self.calls = []
        self.uid = '10123'
        self.selected = 'com.gvs.touchpanel/.SplashActivity'
        self.model = 'rk3326_32bit_GE2218'
        self.launch = 'Status: ok'
        self.adb_uid = '2000'

    def run(self, *args):
        self.calls.append(('adb',) + args)
        if args == ('root',): self.adb_uid = '0'
        if args == ('unroot',): self.adb_uid = '2000'
        return ''

    def shell(self, *args):
        self.calls.append(args)
        if args == ('id', '-u'): return self.adb_uid
        if args[:1] == ('getprop',): return self.model
        if args[:2] == ('pm', 'path'): return 'package:/data/app/example/base.apk'
        if args[:3] == ('pm', 'list', 'packages'): return 'package:org.example.dahoam'
        if args[:1] == ('stat',): return self.uid
        if args[:1] == ('cat',): return 'org.example.dahoam.hardware.v1'
        if args[:3] == ('cmd', 'package', 'query-activities'): return '1 activity found:\n  Activity #0:\n    priority=0\n    com.gvs.touchpanel/.SplashActivity'
        if args[:3] == ('cmd', 'package', 'resolve-activity'): return self.selected
        if args[:2] == ('am', 'start'): return self.launch
        return ''


class RollbackTest(unittest.TestCase):
    def test_order_and_retained_data(self):
        adb = FakeAdb(); waits = []
        self.assertEqual(restore(adb, True, waits.append), adb.selected)
        calls = adb.calls
        def index(prefix): return next(i for i, c in enumerate(calls) if c[:len(prefix)] == prefix)
        self.assertLess(index(('touch', MARKER)), index(('am', 'force-stop')))
        self.assertLess(index(('am', 'force-stop')), index(('pm', 'enable')))
        self.assertLess(index(('pm', 'enable')), index(('cmd', 'package', 'set-home-activity')))
        self.assertLess(index(('cmd', 'package', 'set-home-activity')), index(('am', 'start')))
        self.assertEqual(waits, [12])
        self.assertFalse(any(c[:2] in [('pm', 'clear'), ('pm', 'uninstall')] for c in calls))
        self.assertFalse(any('config.json' in str(c) or 'token' in str(c) for c in calls))

    def test_bad_storage_owner_stops_before_mutations(self):
        adb = FakeAdb(); adb.uid = '0'
        with self.assertRaises(RuntimeError): restore(adb, True, lambda _: None)
        self.assertEqual(len(adb.calls), 1)

    def test_wrong_home_does_not_launch(self):
        adb = FakeAdb(); adb.selected = 'com.android.launcher3/.Launcher'
        with self.assertRaises(RuntimeError): restore(adb, True, lambda _: None)
        self.assertFalse(any(c[:2] == ('am', 'start') for c in adb.calls))

    def test_no_custom_app_required(self):
        adb = FakeAdb(); restore(adb, False, lambda _: None)
        self.assertFalse(any(c[:1] in [('touch',), ('stat',)] for c in adb.calls))

    def test_preflight_is_read_only_and_model_bound(self):
        adb = FakeAdb(); inspect(adb)
        self.assertTrue(all(c[0] in ('getprop', 'pm', 'cmd') for c in adb.calls))
        adb.model = 'other'
        with self.assertRaises(RuntimeError): inspect(adb)

    def test_failed_apply_restores_shell_privilege(self):
        adb = FakeAdb(); adb.selected = 'com.android.launcher3/.Launcher'
        private = gvs_default.ROOT / '.local/dahoam'; private.mkdir(parents=True, exist_ok=True)
        with tempfile.TemporaryDirectory(dir=private) as work, patch.object(gvs_default, 'ROOT', Path(work)), patch.object(gvs_default, 'Adb', return_value=adb), patch.object(gvs_default, 'restore', side_effect=lambda client, installed: restore(client, installed, lambda _: None)), patch.object(sys, 'argv', ['rollback', '--serial', 'owner-selected', '--apply']):
            with self.assertRaises(SystemExit): gvs_default.main()
        self.assertEqual(adb.adb_uid, '2000')
        self.assertIn(('adb', 'unroot'), adb.calls)

    def test_default_cli_does_not_elevate_or_modify(self):
        adb = FakeAdb()
        with patch.object(gvs_default, 'Adb', return_value=adb), patch.object(sys, 'argv', ['rollback', '--serial', 'owner-selected']), contextlib.redirect_stdout(io.StringIO()):
            gvs_default.main()
        self.assertFalse(any(c[0] == 'adb' for c in adb.calls))
        self.assertFalse(any(c[0] in ('touch', 'chown', 'chmod', 'am') for c in adb.calls))

    def test_component_validation(self):
        self.assertEqual(canonical('com.gvs.touchpanel/.SplashActivity'), 'com.gvs.touchpanel/com.gvs.touchpanel.SplashActivity')
        for value in ['No activities found', 'com.other/.Home', 'com.gvs.touchpanel/.One\ncom.gvs.touchpanel/.Two']:
            with self.assertRaises(RuntimeError): component(value)


if __name__ == '__main__': unittest.main()
