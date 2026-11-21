"""Execute full panel transactions on a disposable host filesystem with Android stubs."""
import json
import os
from pathlib import Path
import signal
import shlex
import subprocess

import pytest


@pytest.mark.parametrize('action,fail_install,expected,early_failure,initial_test',[
    ('install',False,'installed_test_mode',False,False),
    ('activate',False,'activated',False,False),
    ('restore',False,'restored',False,False),
    ('install',True,'recovered',False,False),
    ('install',True,'recovered',False,True),
    ('install',True,'recovered',True,True),
    ('install',True,'recovered',True,False),
])
def test_transaction(action,fail_install,expected,early_failure,initial_test,tmp_path):
    root=tmp_path/'panel';root.mkdir();binary=root/'bin';binary.mkdir()
    commands=root/'commands';pids=root/'watchers'
    app='org.example.dahoam';job='d'*32
    directory=root/f'data/local/dahoam-installer/jobs/{job}';directory.mkdir(parents=True)
    (directory/'adb-uid').write_text('2000')
    files=root/f'data/user/0/{app}/files';files.mkdir(parents=True)
    (files/'config.json').write_text('retained configuration');(files/'auth.enc').write_text('retained encrypted session')
    if initial_test:
        (files/'interaction-test').touch()
    if action=='activate':
        # Normal policy before installation, with the installer's temporary test marker now set.
        (files/'interaction-test').touch()
        (directory.parents[1]/'install-original-test').write_text('false')
    for path in ('sys/class/backlight/backlight','system/etc/init','system/bin','proc/net','data/app/example'):(root/path).mkdir(parents=True,exist_ok=True)
    (root/'proc/net/unix').write_text('')
    (root/'proc/mounts').write_text('/dev/block/example /system ext4 ro,dirsync,relatime 0 0\n')
    (root/'data/app/example/base.apk').write_bytes(b'original apk')
    (root/'system/etc/init/dahoam-hardware.rc').write_text('old rc')
    (root/'system/bin/dahoam-hardware.sh').write_text('old wrapper')
    (root/'home').write_text('com.gvs.touchpanel/.Home')
    for name in ('dahoam.apk','dahoam-hardware.rc','dahoam-hardware.sh'):(directory/name).write_text('new '+name)
    stub='''#!/usr/bin/env python3
import os,sys,json,time
from pathlib import Path
root=Path(os.environ['TEST_ROOT']);name=Path(sys.argv[0]).name;args=sys.argv[1:]
with open(root/'commands','a') as f:f.write(name+' '+' '.join(args)+'\\n')
app='org.example.dahoam';files=root/f'data/user/0/{app}/files'
if name=='id':print(0)
elif name=='getprop':print({'ro.product.model':'rk3326_32bit_GE2218','ro.build.version.sdk':'27','service.adb.root':'1','init.svc.dahoam_hardware':'stopped'}.get(args[0],''))
elif name=='stat':print(10001)
elif name=='cmd':
 if 'resolve-activity' in args: print((root/'home').read_text() if '-p' not in args else 'com.gvs.touchpanel/.Home')
 elif 'set-home-activity' in args:(root/'home').write_text(args[-1])
elif name=='dumpsys': print('User 0: installed=true enabled=0')
elif name=='pm':
 if args[0]=='path': print('package:'+str(root/'data/app/example/base.apk'))
 if args[0]=='install':
  if os.environ.get('FAIL_INSTALL')=='1' and args[-1].endswith('/dahoam.apk'):sys.exit(1)
  (root/'data/app/example/base.apk').write_bytes(Path(args[-1]).read_bytes()); print('Success')
elif name=='am' and args[0]=='start' and app+'/.MainActivity' in args:
 mode=args[args.index('interaction_test')+1]=='true' if 'interaction_test' in args else True
 (files/'runtime-status.json').write_text(json.dumps(dict(hardware_owned=True,knx_live=True,rotary_active=True,backlight_ready=True,interaction_test=mode,knx_mock=False)))
elif name=='blockdev':
 # Verified boot marks the system block device read-only after every boot.
 state=root/'block-ro'
 if args[0]=='--getro':print(state.read_text() if state.exists() else '1')
 elif args[0]=='--setrw':state.write_text('0')
 elif args[0]=='--setro':state.write_text('1')
elif name=='remount-system':
 # A writable remount of a read-only block device fails with EROFS.
 if args[0]=='rw' and (not (root/'block-ro').exists() or (root/'block-ro').read_text()=='1'):sys.exit(30)
elif name=='nohup' and 'watch' in args:
 with open(root/'watchers','a') as f:f.write(str(os.getpid())+'\\n')
 time.sleep(60)
'''
    for name in ('id','getprop','stat','cmd','dumpsys','pm','am','mount','chown','setprop','sleep','restorecon','nohup','blockdev'):
        file=binary/name;file.write_text(stub);file.chmod(0o755)
    (directory/'remount-system').write_text(stub)
    (directory/'remount-system').chmod(0o755)
    source=Path(__file__).resolve().parents[2]/'apps/dahoam-native/deployment/transaction.sh'
    script=source.read_text()
    if early_failure:
        # Recovery is armed, but no original marker state has been captured yet.
        script=script.replace('home > "$D/before-home"', 'false || fail\nhome > "$D/before-home"')
    # Only APK paths need the fixture's /data prefix during the strict path guard.
    script=script.replace('case "$apk" in /data/app/*/base.apk)',f'case "$apk" in {root}/data/app/*/base.apk)')
    for prefix in ('/data/','/sys/','/system/','/proc/'):
        # Avoid replacing the already-expanded case guard above twice.
        script=script.replace(prefix,str(root)+prefix)
    script=script.replace(str(root)+str(root),str(root))
    script=script.replace('export PATH='+str(root)+'/system/bin:'+str(root)+'/system/xbin:/vendor/bin','export PATH='+shlex.quote(str(binary)+':'+os.environ['PATH']))
    (directory/'transaction.sh').write_text(script)
    env=dict(os.environ,TEST_ROOT=str(root),FAIL_INSTALL='1' if fail_install else '0')
    try:
        result=subprocess.run(['sh',str(directory/'transaction.sh'),action,job],env=env,capture_output=True,timeout=15)
        assert (directory/'status').read_text().strip()==expected,result.stderr.decode()
        assert (directory/'status').stat().st_mode & 0o777==0o644, 'status must be readable without root'
        assert result.returncode==(1 if fail_install else 0),result.stderr.decode()
        assert (files/'config.json').read_text()=='retained configuration'
        assert (files/'auth.enc').read_text()=='retained encrypted session'
        assert not (directory.parents[1]/'active').exists()
        assert 'setprop service.adb.root 0' in commands.read_text()
        assert 'setprop ctl.restart adbd' in commands.read_text()
        if action=='install':
            assert 'remount-system rw 2097280' in commands.read_text()
            assert 'remount-system ro 2097280' in commands.read_text()
            assert 'blockdev --setrw /dev/block/example' in commands.read_text()
            assert (root/'block-ro').read_text()=='1', 'block device must be read-only again'
        if expected=='installed_test_mode':assert (files/'interaction-test').exists()
        if expected in ('installed_test_mode','activated'):
            assert 'setprop ctl.start dahoam_hardware' in commands.read_text()
        if expected=='activated':
            assert (root/'home').read_text()==app+'/.MainActivity'
            assert not (files/'interaction-test').exists()
            assert '--ez interaction_test false' in commands.read_text()
        if expected in ('restored','recovered'):
            assert (root/'home').read_text()=='com.gvs.touchpanel/.Home'
            assert (files/'hardware-takeover-disabled').exists()
        if fail_install:
            assert (files/'interaction-test').exists()==initial_test
            assert (root/'data/app/example/base.apk').read_bytes()==b'original apk'
            assert (root/'system/etc/init/dahoam-hardware.rc').read_text()=='old rc'
    finally:
        for pid in pids.read_text().splitlines() if pids.exists() else []:
            try:os.kill(int(pid),signal.SIGKILL)
            except ProcessLookupError:pass
