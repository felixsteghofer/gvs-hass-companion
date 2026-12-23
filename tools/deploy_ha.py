#!/usr/bin/env python3
"""Deploy a retained GVS Hass Companion release to the owner's Home Assistant OS.

    python3 tools/deploy_ha.py 0.1.46 --check-only   # read-only: show what would happen
    python3 tools/deploy_ha.py 0.1.46

Deploys the archive from .local/releases/<version>/. Whatever version is installed
is backed up first, both locally and on HA. The swap only goes ahead if HA still
has that same installed version. Refused unless explicitly allowed:
  - the same version is already installed (--reinstall)
  - the target is older than the installed version (--downgrade)
  - the installed integration has no readable version (never allowed)

--verify-only reruns the checks after the restart for the latest deployment of
that version, without changing anything.

Steps: verify the archive, back up the source and companion configuration, swap
the folder atomically, check the configuration, restart HA, then verify files,
served modules, Configure flows, profiles, panel reconnection and repairs. The
panel APK is never installed. Evidence goes to
.local/releases/<version>/deployments/<timestamp>/.

Reaches HA over SSH (alias from GVS_HA_SSH, default "hassos") and the Supervisor
Core API socket inside the homeassistant container. No token is read or stored.
"""
from pathlib import Path
import sys
sys.dont_write_bytecode = True
import argparse
import datetime
import hashlib
import io
import json
import os
import re
import shlex
import subprocess
import tarfile
import time
import zipfile

ROOT = Path(__file__).resolve().parents[1]
RELEASES = ROOT / '.local/releases'
PREFIX = 'custom_components/dahoam/'
MODULES = ['panel.js', 'ha-ui.js', 'mapping-workspace.js', 'bell-workspace.js', 'deployment-workspace.js']
VERSION = re.compile(r'(\d+)\.(\d+)\.(\d+)')
SSH = os.environ.get('GVS_HA_SSH', 'hassos')


class Refused(SystemExit):
    pass


def parse(version):
    match = VERSION.fullmatch(version or '')
    return tuple(map(int, match.groups())) if match else None


def decide(installed, target, reinstall=False, downgrade=False):
    """Why this deployment must not proceed, or None. Pure; covered by tests."""
    if parse(target) is None:
        return f'Target version {target!r} is not X.Y.Z'
    if installed is None or parse(installed) is None:
        return (f'The installed integration has no readable version ({installed!r}). '
                'Inspect /config/custom_components/dahoam on HA by hand first.')
    if parse(target) == parse(installed) and not reinstall:
        return f'{target} is already installed; pass --reinstall to replace it with the release archive'
    if parse(target) < parse(installed) and not downgrade:
        return f'{target} is older than the installed {installed}; pass --downgrade to roll back'
    return None


# --- remote access -----------------------------------------------------------

def ssh(command, data=None, timeout=120):
    result = subprocess.run(['ssh', '-T', '-o', 'BatchMode=yes', '-o', 'ConnectTimeout=10', SSH, command],
                            input=data, capture_output=True, timeout=timeout)
    if result.returncode:
        raise RuntimeError(result.stderr.decode(errors='replace')[-1500:] or f'ssh exited {result.returncode}')
    return result.stdout


def python(source, data=None, timeout=120):
    """Run Python in the homeassistant container; it prints one JSON value."""
    return json.loads(ssh('docker exec -i homeassistant python3 -c ' + shlex.quote(source), data, timeout))


CORE = '''import asyncio,json,os,aiohttp
async def main():
 async with aiohttp.ClientSession(connector=aiohttp.UnixConnector(path=os.environ['SUPERVISOR_CORE_API_SOCKET'])) as s:
BODY
asyncio.run(main())
'''


def api(method, path, data=None):
    spec = json.dumps({'method': method, 'path': path, 'data': data})
    return python(CORE.replace('BODY', f'''  spec=json.loads({spec!r})
  async with s.request(spec['method'],'http://localhost'+spec['path'],json=spec['data']) as r:
   raw=await r.text();print(raw if raw else '{{}}')'''), timeout=60)


def ws(queries):
    return python(CORE.replace('BODY', f'''  async with s.ws_connect('http://localhost/api/websocket') as w:
   hello=await w.receive_json(timeout=10)
   if hello['type']=='auth_required':
    await w.send_json({{'type':'auth'}});hello=await w.receive_json(timeout=10)
   assert hello['type']=='auth_ok'
   out=[]
   for i,q in enumerate({queries!r},1):
    await w.send_json(dict(q,id=i))
    while True:
     r=await w.receive_json(timeout=30)
     if r.get('id')==i and r.get('type')=='result':out.append(r);break
   print(json.dumps(out))'''), timeout=90)


def fetch(paths):
    """Status and SHA-256 of files served by HA."""
    return python(CORE.replace('BODY', f'''  import hashlib;out={{}}
  for p in {paths!r}:
   async with s.get('http://localhost'+p) as r:
    out[p]={{'status':r.status,'sha256':hashlib.sha256(await r.read()).hexdigest()}}
  print(json.dumps(out))'''), timeout=60)


INSTALLED = '''import json,hashlib
from pathlib import Path
root=Path('/config/custom_components/dahoam')
try:version=json.loads((root/'manifest.json').read_text())['version']
except Exception:version=None
files={p.relative_to(root).as_posix():hashlib.sha256(p.read_bytes()).hexdigest() for p in root.rglob('*') if p.is_file() and '__pycache__' not in p.parts} if root.is_dir() else {}
print(json.dumps({'exists':root.is_dir(),'version':version,'hashes':files}))'''

PROFILES = '''import json
from pathlib import Path
entries=json.loads(Path('/config/.storage/core.config_entries').read_text())['data']['entries']
print(json.dumps([{k:e.get(k) for k in ('entry_id','title','data','options','version','minor_version','disabled_by','pref_disable_new_entities','pref_disable_polling')} for e in entries if e['domain']=='dahoam']))'''

CONFIG_BACKUP = '''import io,sys,tarfile
from pathlib import Path
out=io.BytesIO()
with tarfile.open(fileobj=out,mode='w:gz') as t:
 for p in Path('/config/.storage').glob('dahoam*'):t.add(p,arcname='storage/'+p.name)
sys.stdout.buffer.write(out.getvalue())'''

SWAP = '''import hashlib,io,json,os,sys,zipfile
from pathlib import Path
remote=Path(REMOTE);remote.mkdir(parents=True,exist_ok=False)
raw=sys.stdin.buffer.read();(remote/'candidate.zip').write_bytes(raw)
with zipfile.ZipFile(io.BytesIO(raw)) as a:
 for n in a.namelist():
  assert n.startswith('custom_components/dahoam/') and '..' not in Path(n).parts
  if n.endswith('.py'):compile(a.read(n),n,'exec')
 a.extractall(remote/'staged')
candidate=remote/'staged/custom_components/dahoam'
assert json.loads((candidate/'manifest.json').read_text())['version']==TARGET
current=Path('/config/custom_components/dahoam')
# The swap replaces exactly what was backed up a moment ago, nothing else.
assert json.loads((current/'manifest.json').read_text())['version']==INSTALLED,'installed version changed since backup'
os.rename(current,remote/'original-source')
try:os.rename(candidate,current)
except BaseException:
 os.rename(remote/'original-source',current);raise
print(json.dumps({p.relative_to(current).as_posix():hashlib.sha256(p.read_bytes()).hexdigest() for p in current.rglob('*') if p.is_file()}))'''


# --- deployment ----------------------------------------------------------------

def load_release(version):
    folder = RELEASES / version
    archive = folder / f'gvs-hass-companion-{version}.zip'
    if not archive.is_file():
        raise Refused(f'No retained release archive at {archive.relative_to(ROOT)}; cut it with tools/release.py')
    sums = dict(reversed(line.split('  ', 1)) for line in (folder / 'SHA256SUMS').read_text().splitlines() if line)
    raw = archive.read_bytes()
    if sums.get(archive.name) != hashlib.sha256(raw).hexdigest():
        raise Refused('Release archive does not match its SHA256SUMS')
    with zipfile.ZipFile(io.BytesIO(raw)) as zf:
        files = {n: zf.read(n) for n in zf.namelist()}
    if not all(n.startswith(PREFIX) and '..' not in Path(n).parts for n in files):
        raise Refused('Release archive has unexpected paths')
    if json.loads(files[PREFIX + 'manifest.json'])['version'] != version:
        raise Refused('Release archive manifest does not carry its version')
    payload = json.loads(files[PREFIX + 'deployment/payload.json'])
    if not all(hashlib.sha256(files[PREFIX + 'deployment/' + n]).hexdigest() == h for n, h in payload['files'].items()):
        raise Refused('Panel payload in the archive is damaged')
    hashes = {n[len(PREFIX):]: hashlib.sha256(d).hexdigest() for n, d in files.items()}
    return raw, hashes, payload


def page_views(profiles):
    responses = ws([{'type': 'dahoam/page/get', 'profile_id': p['entry_id']} for p in profiles])
    if not all(r.get('success') for r in responses):
        raise RuntimeError('Panel pages could not be read')
    return {r['result']['profile_id']: r['result'] for r in responses}


def not_recovered(before, pages):
    """What has not come back yet: KNX mapping, panel connection or a receiver that was on. Pure."""
    missing = []
    for pid, old in before.items():
        page = pages.get(pid)
        if page is None:
            missing.append(f'{old["title"]}: profile missing')
            continue
        if page['mapping']['status'] != 'ready':
            missing.append(f'{old["title"]}: KNX mapping {page["mapping"]["status"]}')
        if old['connected'] and not page['connected']:
            missing.append(f'{old["title"]}: panel offline')
        elif old['connected']:
            missing += [f'{old["title"]}: {name} receiver' for name, on in old['receivers'].items()
                        if on and not page['receivers'].get(name)]
    return missing


def wait_ready(version, profiles, before, deadline=300):
    """Wait until HA runs the version and every panel, receiver and mapping is back."""
    end, missing = time.monotonic() + deadline, ['HA not running the new version yet']
    while time.monotonic() < end:
        try:
            config = api('GET', '/api/config')
            panels = ws([{'type': 'get_panels'}])[0]['result']
            if config.get('state') == 'RUNNING' and panels.get('dahoam', {}).get('config', {}).get('version') == version:
                pages = page_views(profiles)
                missing = not_recovered(before, pages)
                if not missing:
                    return config, pages
        except Exception:
            pass
        time.sleep(5)
    raise RuntimeError('Not recovered after the restart: ' + '; '.join(missing))


def main():
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument('version')
    parser.add_argument('--reinstall', action='store_true', help='Replace the same installed version')
    parser.add_argument('--downgrade', action='store_true', help='Allow deploying an older release')
    parser.add_argument('--check-only', action='store_true', help='Read-only: verify the archive and report the decision')
    parser.add_argument('--verify-only', action='store_true',
                        help='Read-only: rerun the post-restart verification of the latest deployment of this version')
    args = parser.parse_args()
    version = args.version.removeprefix('v')

    raw, hashes, payload = load_release(version)
    current = python(INSTALLED)
    installed = current['version'] if current['exists'] else None
    if args.verify_only:
        runs = sorted((RELEASES / version / 'deployments').glob('*/pages-before.json'))
        if not runs:
            raise Refused(f'No recorded deployment of {version} to verify')
        out = runs[-1].parent
        if installed != version:
            raise Refused(f'HA runs {installed}, not {version}')
        profiles = json.loads((out / 'profiles-before.json').read_text())
        before = json.loads((out / 'pages-before.json').read_text())
        config, after = wait_ready(version, profiles, before, deadline=120)
        verify(version, out, hashes, profiles, before, config, after,
               json.loads((out / 'deployment.json').read_text())['replaced'])
        return
    reason = decide(installed, version, args.reinstall, args.downgrade)
    print(f'Installed on HA: {installed or "nothing readable"} · release: {version} '
          f'(panel app {payload.get("app_version", "unversioned")}, {len(hashes)} files)')
    if reason:
        raise Refused('Refused: ' + reason)
    if args.check_only:
        print('Check only: deployment would proceed. Nothing was changed.')
        return

    stamp = datetime.datetime.now().strftime('%Y%m%d-%H%M%S')
    out = RELEASES / version / 'deployments' / stamp
    out.mkdir(parents=True)
    remote = f'/config/.local/gvs-hass-companion-{version}-{stamp}'
    record = {'version': version, 'replaced': installed, 'started': stamp, 'remote_recovery': remote,
              'flags': {'reinstall': args.reinstall, 'downgrade': args.downgrade}}
    (out / 'deployment.json').write_text(json.dumps(record, indent=2))

    # Back up exactly what is installed now; the swap re-checks this version.
    (out / 'replaced-hashes.json').write_text(json.dumps(current, indent=2))
    (out / 'original-source.tar.gz').write_bytes(ssh('docker exec homeassistant tar czf - -C /config custom_components/dahoam'))
    (out / 'original-config.tar.gz').write_bytes(ssh('docker exec -i homeassistant python3 -c ' + shlex.quote(CONFIG_BACKUP)))
    profiles = python(PROFILES)
    (out / 'profiles-before.json').write_text(json.dumps(profiles, indent=2))
    before = page_views(profiles)
    (out / 'pages-before.json').write_text(json.dumps(before, indent=2))
    print(f'Backed up {installed} source and companion configuration; {len(profiles)} profiles recorded.')

    swap = SWAP.replace('REMOTE', repr(remote)).replace('TARGET', repr(version)).replace('INSTALLED', repr(installed))
    deployed = python(swap, raw, timeout=300)
    if deployed != hashes:
        raise RuntimeError(f'Installed files differ from the archive; recovery: {remote}/original-source')
    print(f'Swapped in {version}: all {len(hashes)} files match. Recovery copy on HA: {remote}/original-source')

    check = api('POST', '/api/services/homeassistant/check_config', {})
    (out / 'configuration-check.json').write_text(json.dumps(check, indent=2))
    if check != []:
        raise RuntimeError(f'HA configuration check failed; HA was not restarted. Recovery: {remote}/original-source')
    print('Configuration check passed. Restarting HA …', flush=True)
    try:
        api('POST', '/api/services/homeassistant/restart', {})
    except Exception:
        pass  # The connection usually drops during the restart.
    config, after = wait_ready(version, profiles, before)
    print(f'HA {config["version"]} running with {version}; panels, receivers and KNX mappings are back.')
    verify(version, out, hashes, profiles, before, config, after, installed)


def verify(version, out, hashes, profiles, before, config, after, installed):
    """Post-restart checks: files, served modules and brand, flows, profiles, panels, repairs, logs."""
    source = python(INSTALLED)
    assert source['version'] == version and source['hashes'] == hashes, 'Installed source differs from the archive'
    modules = MODULES + (['sip-workspace.js'] if 'frontend/sip-workspace.js' in hashes else [])
    served = fetch([f'/dahoam/{m}?v={version}' for m in modules])
    assert all(r['status'] == 200 and r['sha256'] == hashes['frontend/' + m.split('?')[0]]
               for m, r in zip(modules, served.values())), 'Served frontend modules differ'
    brand = [n for n in ('icon.png', 'icon@2x.png') if 'brand/' + n in hashes]
    if brand:
        icons = fetch([f'/api/brands/integration/dahoam/{n}' for n in brand])
        assert all(r['status'] == 200 and r['sha256'] == hashes['brand/' + n] for n, r in zip(brand, icons.values())), \
            'Served brand icon differs'
    for p in profiles:
        flow = api('POST', '/api/config/config_entries/options/flow', {'handler': p['entry_id']})
        assert flow.get('type') == 'abort' and flow.get('reason') == 'settings_on_panel_page', 'Unexpected Configure flow'
    assert python(PROFILES) == profiles, 'Panel profile configuration changed'
    results = ws([{'type': 'get_panels'}, {'type': 'repairs/list_issues'}])
    page = results[0]['result']['dahoam']
    assert page['require_admin'] and page['config']['_panel_custom']['module_url'] == f'/dahoam/panel.js?v={version}'
    issues = [i for i in results[1]['result']['issues'] if i['domain'] == 'dahoam']
    for pid, p in after.items():
        old = before[pid]
        assert p['deployment'].get('app_sha256') == old['deployment'].get('app_sha256'), 'Panel app changed unexpectedly'
    missing = not_recovered(before, after)
    assert not missing, 'Not recovered: ' + '; '.join(missing)
    # Logs since this deployment started (also right for a later --verify-only).
    since = datetime.datetime.strptime(out.name, '%Y%m%d-%H%M%S').astimezone().isoformat(timespec='seconds')
    logs = subprocess.run(['ssh', '-T', '-o', 'BatchMode=yes', SSH, f'docker logs --since {since} homeassistant'],
                          capture_output=True, timeout=60)
    lines = [l for l in (logs.stdout + logs.stderr).decode(errors='replace').splitlines()
             if 'dahoam' in l.lower() and '[homeassistant.loader]' not in l]
    (out / 'dahoam-log-lines.log').write_text('\n'.join(lines) + '\n')
    summary = {'deployed': version, 'replaced': installed, 'ha_core': config['version'], 'files': len(hashes),
               'served_modules': len(modules), 'brand_icons': len(brand), 'profiles_preserved': len(profiles), 'dahoam_repairs': len(issues),
               'dahoam_log_lines': len(lines),
               'panels': [{'title': p['title'], 'connected': p['connected'], 'mode': p['deployment'].get('mode'),
                           'receivers': p['receivers'], 'approved': p['mapping'].get('approved'),
                           'setup': f'{p["checklist"]["done"]}/{p["checklist"]["total"]}',
                           'installed_app': p['deployment'].get('installed_app_version'),
                           'app_current': p['deployment'].get('app_current')} for p in after.values()]}
    (out / 'pages-after.json').write_text(json.dumps(after, indent=2))
    (out / 'summary.json').write_text(json.dumps(summary, indent=2))
    print(json.dumps(summary, indent=2))
    if issues or lines:
        print(f'Review {len(issues)} companion repairs and {len(lines)} log lines in {out.relative_to(ROOT)}')


if __name__ == '__main__':
    main()
