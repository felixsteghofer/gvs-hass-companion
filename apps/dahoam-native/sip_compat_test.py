"""Regression checks against the pinned, privately cached SIP SDK."""
import io
from pathlib import Path
import unittest
import zipfile

import sip


class SipCompatibilityTest(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        artifact = Path(__file__).resolve().parents[2] / '.local/dahoam/sip-runtime/sdk.aar'
        if not artifact.exists():
            raise unittest.SkipTest('Build once to cache the pinned SIP SDK')
        cls.archive = zipfile.ZipFile(artifact)

    @classmethod
    def tearDownClass(cls):
        cls.archive.close()

    def test_focus_patch_only_removes_native_ringing_bypass(self):
        original = self.archive.read('classes.jar')
        with zipfile.ZipFile(io.BytesIO(original)) as before, zipfile.ZipFile(io.BytesIO(sip.app_owned_audio_jar(original))) as after:
            replaced = {name for name in before.namelist() if name.startswith('org/linphone/mediastream/video/capture/hwconf/AndroidCameraConfiguration') and (name.endswith('/AndroidCameraConfiguration.class') or '/AndroidCameraConfiguration$' in name)}
            self.assertEqual(len(replaced), 3)
            self.assertEqual(set(before.namelist()) - replaced, set(after.namelist()))
            for name in before.namelist():
                if name in replaced:
                    continue
                a, b = before.read(name), after.read(name)
                if name == 'org/linphone/core/tools/audio/AudioHelper.class':
                    self.assertEqual(len(a), len(b))
                    self.assertEqual(b[0x2df4:0x2df8], b'\0' * 4)
                    self.assertEqual(a[:0x2df4], b[:0x2df4])
                    self.assertEqual(a[0x2df8:], b[0x2df8:])
                    with self.assertRaises(RuntimeError):
                        sip.audio_focus_workaround(b)
                else:
                    self.assertEqual(a, b, name)

    def test_video_patch_only_changes_armv7_device_literal(self):
        for name in self.archive.namelist():
            if not name.startswith('jni/') or name.endswith('/'):
                continue
            a = self.archive.read(name)
            b = sip.s7_decoder_workaround(name, a)
            if name == 'jni/armeabi-v7a/libmediastreamer2.so':
                self.assertEqual(len(a), len(b))
                self.assertEqual(b[0x1105b3:0x1105ba], b'rk3326\0')
                self.assertEqual(a[:0x1105b3], b[:0x1105b3])
                self.assertEqual(a[0x1105ba:], b[0x1105ba:])
                with self.assertRaises(RuntimeError):
                    sip.s7_decoder_workaround(name, b)
            else:
                self.assertEqual(a, b, name)

    def test_unreviewed_inputs_fail_closed(self):
        with self.assertRaises(RuntimeError):
            sip.audio_focus_workaround(b'unknown SDK class')
        with self.assertRaises(RuntimeError):
            sip.s7_decoder_workaround('jni/armeabi-v7a/libmediastreamer2.so', b'unknown SDK library')


if __name__ == '__main__':
    unittest.main()
