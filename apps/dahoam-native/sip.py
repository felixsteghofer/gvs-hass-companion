"""Pinned app-local SIP engine, including both the S7 and AVD native ABIs."""
from pathlib import Path
import hashlib
import io
import json
import subprocess
import zipfile


def audio_focus_workaround(data):
    """Make pinned AudioHelper honor disabled focus with app-owned ringing.

    requestRingingAudioFocus otherwise bypasses isAudioFocusDisabled() when
    native ringing is off. Remove only that four-byte bypass (iload_1; ifeq),
    retaining the config check, all branch targets and stack-map offsets.
    """
    expected = 'ae23f4aab1faccf2071e3670e39fd09fd8b84573a6be88ead15bf9c5213a9ffc'
    needle = bytes.fromhex('1b9900172ab600f6990010')
    offset = 0x2df4
    if hashlib.sha256(data).hexdigest() != expected or data.count(needle) != 1 or data[offset:offset + len(needle)] != needle:
        raise RuntimeError('Review app-owned ringing focus workaround for this SDK')
    return data[:offset] + b'\0' * 4 + data[offset + 4:]


def app_owned_audio_jar(data):
    """Patch focus and replace SIP camera probing with our receive-only adapter."""
    result = io.BytesIO()
    with zipfile.ZipFile(io.BytesIO(data)) as source, zipfile.ZipFile(result, 'w') as target:
        for member in source.infolist():
            if member.filename.startswith('org/linphone/mediastream/video/capture/hwconf/AndroidCameraConfiguration') and (member.filename.endswith('/AndroidCameraConfiguration.class') or '/AndroidCameraConfiguration$' in member.filename):
                continue
            content = source.read(member)
            if member.filename == 'org/linphone/core/tools/audio/AudioHelper.class':
                content = audio_focus_workaround(content)
            target.writestr(member, content)
    return result.getvalue()


def s7_decoder_workaround(name, data):
    """Enable the SDK's SPS-size restart on the S7's RK3326 (ARMv7 only).

    MediaCodecH264Decoder::_tvDevices uses manufacturer/platform matching.
    The pinned SDK knows rk3368 but not rk3326. Reuse that same-length device
    table literal in our fixed-panel build; no instructions or ELF layout move.
    This trades the unused RK3368 entry for RK3326. Other ABIs stay upstream.
    Replace this local compatibility patch with an upstream RK3326 entry when
    upgrading the SDK. Never apply it to an unreviewed SDK binary.
    """
    if name != 'jni/armeabi-v7a/libmediastreamer2.so':
        return data
    expected = 'd725a79e7d1b5be9af8254b056648971be8d12bead7816869d2c41790340851a'
    if hashlib.sha256(data).hexdigest() != expected:
        raise RuntimeError('Review S7 decoder workaround for this SDK before packaging')
    offset = 0x1105b3
    if data.count(b'rk3368\0') != 1 or data[offset:offset + 7] != b'rk3368\0':
        raise RuntimeError('S7 decoder device-table guard failed')
    return data[:offset] + b'rk3326\0' + data[offset + 7:]


def prepare(root):
    lock = json.loads((Path(__file__).parent / 'sip-lock.json').read_text())
    cache = root / '.local/dahoam/sip-runtime'
    cache.mkdir(parents=True, exist_ok=True)
    artifact = cache / 'sdk.aar'
    if not artifact.exists():
        partial = cache / 'sdk.part'
        subprocess.run(['curl', '-fLsS', '--retry', '2', '--max-time', '240', lock['url'], '-o', str(partial)], check=True)
        if hashlib.sha256(partial.read_bytes()).hexdigest() != lock['sha256']:
            raise RuntimeError('SIP SDK checksum mismatch')
        partial.replace(artifact)
    if hashlib.sha256(artifact.read_bytes()).hexdigest() != lock['sha256']:
        raise RuntimeError('Restore pinned SIP SDK')
    with zipfile.ZipFile(artifact) as archive:
        jar = cache / 'classes.jar'
        upstream_jar = archive.read('classes.jar')
        if hashlib.sha256(upstream_jar).hexdigest() != lock['jar_sha256']:
            raise RuntimeError('SIP classes checksum mismatch')
        jar.write_bytes(app_owned_audio_jar(upstream_jar))
        for member in archive.infolist():
            if member.filename.startswith('res/') and not member.is_dir():
                target = cache / member.filename
                target.parent.mkdir(parents=True, exist_ok=True)
                target.write_bytes(archive.read(member))
    return jar, cache / 'res', artifact


def package(apk, artifact):
    with zipfile.ZipFile(artifact) as source, zipfile.ZipFile(apk, 'a', zipfile.ZIP_DEFLATED) as target:
        for member in source.infolist():
            name = member.filename
            if member.is_dir():
                continue
            if name.startswith('assets/'):
                target.writestr(name, source.read(member))
            elif name.startswith(('jni/armeabi-v7a/', 'jni/arm64-v8a/', 'jni/x86/', 'jni/x86_64/')):
                target.writestr('lib/' + name[4:], s7_decoder_workaround(name, source.read(member)))
