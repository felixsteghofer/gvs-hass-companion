"""Fetch verified app-local playback dependencies; no system components are installed."""
from pathlib import Path
import hashlib
import json
import subprocess
import zipfile
import xml.etree.ElementTree as ET


def prepare(root):
    here = Path(__file__).resolve().parent
    cache = root / '.local/dahoam/media-runtime'
    cache.mkdir(parents=True, exist_ok=True)
    jars, resources, packages = [], [], []
    lock = json.loads((here / 'media-lock.json').read_text())
    for coordinate, entry in lock.items():
        group, name, version = coordinate.split(':')
        folder = cache / (group + '-' + name + '-' + version)
        folder.mkdir(exist_ok=True)
        artifact = folder / ('artifact.' + entry['packaging'])
        if not artifact.exists():
            partial = artifact.with_suffix('.part')
            subprocess.run(['curl', '-fLsS', '--retry', '2', '--max-time', '30',
                            entry['url'], '-o', str(partial)], check=True)
            if hashlib.sha256(partial.read_bytes()).hexdigest() != entry['sha256']:
                raise RuntimeError('Playback dependency checksum mismatch: ' + coordinate)
            partial.replace(artifact)
        if hashlib.sha256(artifact.read_bytes()).hexdigest() != entry['sha256']:
            raise RuntimeError('Restore cached playback dependency: ' + coordinate)
        jar = folder / 'classes.jar'
        if entry['packaging'] == 'aar':
            with zipfile.ZipFile(artifact) as archive:
                jar.write_bytes(archive.read('classes.jar'))
                manifest = ET.fromstring(archive.read('AndroidManifest.xml'))
                package = manifest.attrib.get('package')
                if package:
                    packages.append(package)
                for member in archive.infolist():
                    if member.filename.startswith('res/') and not member.is_dir():
                        target = folder / member.filename
                        target.parent.mkdir(parents=True, exist_ok=True)
                        target.write_bytes(archive.read(member))
            if (folder / 'res').exists():
                resources.append(folder / 'res')
        else:
            jar.write_bytes(artifact.read_bytes())
        if hashlib.sha256(jar.read_bytes()).hexdigest() != entry['jar_sha256']:
            raise RuntimeError('Playback classes checksum mismatch: ' + coordinate)
        jars.append(jar)
    return jars, resources, packages
