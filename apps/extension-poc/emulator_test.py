#!/usr/bin/env python3
"""Exercise the diagnostic UI on the emulator only. Physical devices are refused."""
from pathlib import Path
import subprocess,time,json,re,xml.etree.ElementTree as ET
ROOT=Path(__file__).resolve().parents[2]
PACKAGE='org.example.s7extension'
ADB=['adb','-s','emulator-5580']
def adb(*args):return subprocess.run(ADB+list(args),capture_output=True,check=True,timeout=30).stdout
def tap(description):
 assert b'dumped' in adb('shell','uiautomator','dump','/sdcard/extension-test.xml')
 tree=ET.fromstring(adb('exec-out','cat','/sdcard/extension-test.xml'))
 for node in tree.iter('node'):
  if node.get('content-desc')==description:
   bounds=list(map(int,re.findall(r'\d+',node.get('bounds',''))))
   assert node.get('enabled')=='true' and len(bounds)==4
   adb('shell','input','tap',str((bounds[0]+bounds[2])//2),str((bounds[1]+bounds[3])//2));return
 raise RuntimeError('Missing UI control '+description)
def main():
 assert adb('shell','getprop','ro.kernel.qemu').strip()==b'1','Emulator required'
 out=ROOT/'.local/extension-poc/avd';out.mkdir(parents=True,exist_ok=True)
 adb('install','-r',str(ROOT/'.local/extension-poc/build/extension-poc.apk'))
 adb('shell','am','force-stop',PACKAGE)
 adb('shell','am','start','-W','-n',PACKAGE+'/org.example.dahoam.ExtensionActivity','--ez','simulation','true')
 time.sleep(1)
 for index in range(1,5):
  tap('simulate_short_'+str(index));tap('simulate_long_'+str(index))
 tap('simulate_cw');tap('simulate_ccw');tap('led_demo');time.sleep(8)
 raw=adb('exec-out','run-as',PACKAGE,'cat','files/extension-report.json');(out/'report.json').write_bytes(raw);report=json.loads(raw)
 assert report['simulation'] and report['physical_transmission'] is False and report['knx_ha_commands']==0
 assert all(b['short']==1 and b['long']==1 and not b['down'] for b in report['buttons'])
 assert report['clockwise']==1 and report['counterclockwise']==1
 assert report['led_frames']==30 and report['acks']==30 and report['bad_frames']==0 and report['rejected']==0
 assert report['requested_rgb']==0x030303
 assert b'dumped' in adb('shell','uiautomator','dump','/sdcard/extension-test.xml')
 (out/'ui.xml').write_bytes(adb('exec-out','cat','/sdcard/extension-test.xml'));(out/'screen.png').write_bytes(adb('exec-out','screencap','-p'))
 crash=adb('logcat','-d','-b','crash');(out/'crash.txt').write_bytes(crash);assert b'Process: '+PACKAGE.encode() not in crash
 (out/'result.json').write_text(json.dumps({'four_short_and_long':True,'both_rotary_directions':True,'led_frames':30,'physical_transmission':False,'crashed':False},indent=2))
 print('AVD passed: all four short/long buttons, both rotary directions, 30 bounded LED frames; no hardware transmission.')
if __name__=='__main__':main()
