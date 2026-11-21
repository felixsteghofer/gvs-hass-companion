#!/usr/bin/env python3
"""Bounded physical extension trial; isolate GVS, collect only PoC data, restore it.

Requires explicit hardware-test authorization. No KNX/HA control or firmware writes.
"""
import argparse,json,os,re,shlex,signal,subprocess,time
from pathlib import Path
ROOT=Path(__file__).resolve().parents[2]
PACKAGE='org.example.s7extension'
VENDOR='com.gvs.touchpanel'

def main():
 p=argparse.ArgumentParser(description=__doc__)
 p.add_argument('--serial',default=os.environ.get('GVS_ADB_SERIAL'))
 p.add_argument('--adb-port',default='5037')
 p.add_argument('--seconds',type=int,default=90)
 p.add_argument('--exclusive',action='store_true',required=True)
 p.add_argument('--led-writes',action='store_true')
 p.add_argument('--led-demo',action='store_true')
 p.add_argument('--install',action='store_true')
 a=p.parse_args()
 if not a.serial or not 15<=a.seconds<=180:p.error('Supply serial and a 15–180 second bound')
 if a.led_demo and not a.led_writes:p.error('--led-demo requires --led-writes')
 output=ROOT/'.local/extension-poc'/time.strftime('trial-%Y%m%d-%H%M%S');output.mkdir(parents=True,exist_ok=False)
 adb=['adb','-P',a.adb_port,'-s',a.serial]
 def call(*args,check=True,timeout=20):
  try:r=subprocess.run(adb+list(args),capture_output=True,timeout=timeout)
  except subprocess.TimeoutExpired:
   if not check:return b''
   raise
  if check and r.returncode:raise RuntimeError('ADB operation failed; inspect private trial artifacts')
  return r.stdout
 def interrupt(signum,frame):raise KeyboardInterrupt
 signal.signal(signal.SIGINT,interrupt);signal.signal(signal.SIGTERM,interrupt)
 if call('shell','getprop','ro.product.model').strip()!=b'rk3326_32bit_GE2218':raise RuntimeError('Refusing a device other than the observed S7 model')
 original_uid=call('shell','id','-u').strip();restore=None;watchdog=None;marker=None;restored=False
 if a.install:call('install','-r',str(ROOT/'.local/extension-poc/build/extension-poc.apk'))
 call('shell','am','force-stop',PACKAGE)
 try:
  if original_uid!=b'0':call('root');call('wait-for-device')
  if call('shell','id','-u').strip()!=b'0':raise RuntimeError('Temporary root ADB required for reliable vendor isolation')
  package=call('shell','dumpsys','package',VENDOR).decode();(output/'vendor-before.txt').write_text(package)
  m=re.search(r'User 0:.*?enabled=(\d+)',package)
  if not m or m.group(1) not in ['0','1']:raise RuntimeError('GVS is not normally enabled; its state will not be changed')
  restore='default-state' if m.group(1)=='0' else 'enable'
  (output/'uart-before.txt').write_bytes(call('shell','stat','-c','%a:%u:%g','/dev/ttyS5'))
  remote='/data/local/tmp/extension-recovery-'+str(time.time_ns())+'.sh'
  marker=remote+'.done'
  script='sleep '+str(a.seconds+12)+'\n[ -e '+shlex.quote(marker)+' ] && exit 0\nam force-stop '+PACKAGE+'\nrm -f /data/user/0/'+PACKAGE+'/files/extension-lease.json\npm '+restore+' --user 0 '+VENDOR+'\nmonkey -p '+VENDOR+' -c android.intent.category.LAUNCHER 1 >/dev/null 2>&1\n'
  if original_uid!=b'0':script+='sleep 2\nsetprop service.adb.root 0\n'
  local=output/'recovery.sh';local.write_text(script)
  call('push',str(local),remote)
  watchdog=call('shell','nohup sh '+shlex.quote(remote)+' >/dev/null 2>&1 </dev/null & echo $!').decode().strip()
  if not watchdog.isdigit():raise RuntimeError('Recovery watchdog could not be armed')
  call('shell','kill','-0',watchdog)
  call('shell','pm','disable-user','--user','0',VENDOR)
  call('shell','am','force-stop',VENDOR)
  if call('shell','pidof',VENDOR,check=False).strip():raise RuntimeError('Vendor isolation failed')
  # Refuse other known independent diagnostics. UART ownership is never shared intentionally.
  if call('shell','pidof','org.example.knxpoc',check=False).strip():raise RuntimeError('Another hardware probe is running')
  call('shell','run-as',PACKAGE,'mkdir','-p','files')
  ownership=subprocess.run(adb+['shell','toybox','lsof','-t','/dev/ttyS5'],capture_output=True,timeout=10)
  if ownership.returncode not in [0,1] or ownership.stderr.strip():raise RuntimeError('UART ownership could not be checked')
  owners=ownership.stdout.strip()
  (output/'uart-owners-before.txt').write_bytes(owners)
  if owners:raise RuntimeError('Extension UART is still owned by another process')
  uptime=float(call('shell','cat','/proc/uptime').decode().split()[0]);lease=json.dumps({'expires_elapsed':int(uptime*1000)+a.seconds*1000,'exclusive':True,'led_writes':a.led_writes}).encode()
  r=subprocess.run(adb+['shell','run-as',PACKAGE,'sh','-c',"'cat > files/extension-lease.json'"],input=lease,capture_output=True,timeout=15)
  if r.returncode:raise RuntimeError('Could not provision bounded extension lease')
  call('shell','am','start','-W','-n',PACKAGE+'/org.example.dahoam.ExtensionActivity','--ez','extension_hardware','true','--ez','led_demo','true' if a.led_demo else 'false')
  print('Extension trial active for at most '+str(a.seconds)+' seconds. Building controls absent; LED writes '+('enabled (20% cap)' if a.led_writes else 'disabled')+'.',flush=True)
  print('Release all buttons before the trial ends. Device recovery watchdog is armed.',flush=True)
  last_report=None
  for tick in range(a.seconds):
   time.sleep(1)
   if tick%2==0:
    raw=call('exec-out','run-as',PACKAGE,'cat','files/extension-report.json',check=False)
    try:
     report=json.loads(raw);last_report=report;(output/'report.json').write_bytes(raw)
     if tick%10==0:print(json.dumps({k:report.get(k) for k in ['status','initialized','rx','tx','acks','bad_frames','rejected','clockwise','counterclockwise','led_frames']}),flush=True)
     if not report.get('running'):break
    except (ValueError,UnicodeDecodeError):pass
  raw=call('exec-out','run-as',PACKAGE,'cat','files/extension-report.json',check=False)
  if raw:(output/'report.json').write_bytes(raw)
  (output/'crash.txt').write_bytes(call('shell','logcat','-d','-t','100','AndroidRuntime:E','*:S',check=False))
 finally:
  call('shell','am','force-stop',PACKAGE,check=False)
  call('shell','run-as',PACKAGE,'rm','-f','files/extension-lease.json',check=False)
  revoked=call('shell','run-as',PACKAGE,'sh','-c',"'if [ -e files/extension-lease.json ]; then echo present; else echo absent; fi'",check=False).strip()==b'absent'
  if restore:
   call('shell','pm',restore,'--user','0',VENDOR,check=False)
   call('shell','monkey','-p',VENDOR,'-c','android.intent.category.LAUNCHER','1',check=False)
   for _ in range(12):
    if call('shell','pidof',VENDOR,check=False).strip():
     package=call('shell','dumpsys','package',VENDOR,check=False).decode();m=re.search(r'User 0:.*?enabled=(\d+)',package)
     if m and m.group(1)==('0' if restore=='default-state' else '1'):restored=True;break
    time.sleep(.5)
  if original_uid!=b'0':call('unroot',check=False);call('wait-for-device')
  final_uid=call('shell','id','-u',check=False).strip()
  disarmed=False
  if restored and revoked and final_uid==original_uid and marker:
   try:call('shell','touch',marker);disarmed=True
   except Exception:pass
  result={'lease_revoked':revoked,'vendor_restored':restored,'shell_uid':final_uid.decode(),'watchdog_disarmed':disarmed,'uart_permissions':call('shell','stat','-c','%a:%u:%g','/dev/ttyS5',check=False).decode().strip()}
  (output/'recovery.json').write_text(json.dumps(result,indent=2));(output/'activity-after.txt').write_bytes(call('shell','dumpsys','activity','activities',check=False));print('Recovery:',json.dumps(result),flush=True)
  if not disarmed:print('Device watchdog remains armed; recovery needs checking before another trial.',flush=True)
 print('Private trial artifacts:',output.relative_to(ROOT),flush=True)
if __name__=='__main__':main()
