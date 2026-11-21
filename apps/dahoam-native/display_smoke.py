#!/usr/bin/env python3
"""AVD-only blank/wake UI checks; preserves live HA auth and never controls devices."""
import struct
import zlib
import json
import time
import xml.etree.ElementTree as ET
from ui_smoke import adb, tap, text, config, PKG, OUT


def png_pixel(data,x,y):
    # Read an adb RGB/RGBA PNG without adding image-library dependencies.
    assert data[:8]==b'\x89PNG\r\n\x1a\n'
    offset=8;compressed=b''
    while offset<len(data):
        length=struct.unpack('>I',data[offset:offset+4])[0];kind=data[offset+4:offset+8];body=data[offset+8:offset+8+length];offset+=12+length
        if kind==b'IHDR':width,height,depth,color,_,_,interlace=struct.unpack('>IIBBBBB',body)
        elif kind==b'IDAT':compressed+=body
    assert depth==8 and color in (2,6) and interlace==0 and x<width and y<height
    bpp=3 if color==2 else 4;stride=width*bpp;raw=zlib.decompress(compressed);previous=bytearray(stride)
    for line in range(y+1):
        start=line*(stride+1);mode=raw[start];row=bytearray(raw[start+1:start+1+stride])
        for i in range(stride):
            a=row[i-bpp] if i>=bpp else 0;b=previous[i];c=previous[i-bpp] if i>=bpp else 0
            if mode==1:predict=a
            elif mode==2:predict=b
            elif mode==3:predict=(a+b)//2
            elif mode==4:
                p=a+b-c;pa,pb,pc=abs(p-a),abs(p-b),abs(p-c);predict=a if pa<=pb and pa<=pc else b if pb<=pc else c
            else:assert mode==0;predict=0
            row[i]=(row[i]+predict)&255
        previous=row
    return tuple(previous[x*bpp:x*bpp+3])


def capture(name, screenshot=True):
    result=adb('shell','uiautomator','dump','/data/local/tmp/display-smoke.xml')
    assert b'dumped' in result, 'A fresh UI hierarchy is required'
    data=adb('exec-out','cat','/data/local/tmp/display-smoke.xml')
    (OUT/(name+'.xml')).write_bytes(data)
    if screenshot:(OUT/(name+'.png')).write_bytes(adb('exec-out','screencap','-p'))
    return ET.fromstring(data)


def display_page(root,name):
    if any(n.get('text')=='Abdunkeln & Aufwecken' for n in root.iter('node')):return root
    for attempt in range(4):
        if any(n.get('text')=='Display & Aufwecken' for n in root.iter('node')):
            tap(text(root,'Display & Aufwecken'));return capture(name+'-display')
        adb('shell','input','tap','90','588')
        try:root=capture(name+'-tabs-'+str(attempt))
        except AssertionError:continue
    raise AssertionError('Settings navigation did not settle')


def select(root,description,label,name):
    tap(text(root,description));root=capture(name+'-choices');tap(text(root,label));return capture(name+'-selected')


def main():
    assert adb('shell','getprop','ro.kernel.qemu').strip()==b'1'
    # Caller starts the app with KNX mock / real HA. No auth preferences are read.
    try:root=capture('display-01-start')
    except AssertionError:root=ET.Element('hierarchy')
    root=display_page(root,'display-02-settings')
    root=select(root,'Annäherungs-Empfindlichkeit','Zurückhaltend · 0,8 s','display-04-sensitivity')
    assert config()['display']['sensitivity']=='low'
    root=select(root,'Display-Timeout','15 Sekunden','display-05-timeout')
    assert config()['display']['timeout_seconds']==15
    time.sleep(16)
    root=capture('display-06-idle-blank')
    text(root,'Bildschirm abgedunkelt · Berühren zum Aufwecken')
    # This would navigate home if the wake touch leaked through to the underlying UI.
    adb('shell','input','tap','90','118')
    root=capture('display-07-wake-consumed')
    text(root,'Abdunkeln & Aufwecken')
    root=select(root,'Display-Timeout','Nie / manuell','display-08-disable-idle')
    adb('shell','am','force-stop',PKG)
    adb('shell','am','start','-W','-n',PKG+'/.MainActivity','--ez','interaction_test','true','--ez','mock_knx','true','--ez','mock_ha','false')
    # Navigate after startup without waiting for the continuously updating home to idle.
    adb('shell','input','tap','90','588')
    root=display_page(ET.Element('hierarchy'),'display-10-persisted')
    assert config()['display']=={'timeout_seconds':0,'wake_on_approach':True,'sensitivity':'low'}
    tap(text(root,'Bei Annäherung aufwecken'));root=capture('display-11-approach-disabled')
    assert config()['display']['wake_on_approach'] is False
    assert text(root,'Annäherungs-Empfindlichkeit').get('enabled')=='false'
    tap(text(root,'Bei Annäherung aufwecken'));root=capture('display-12-approach-enabled')
    root=select(root,'Annäherungs-Empfindlichkeit','Normal · 0,35 s','display-13-normal')
    tap(text(root,'Jetzt abdunkeln'));root=capture('display-14-preview')
    text(root,'Bildschirm abgedunkelt · Berühren zum Aufwecken')
    adb('shell','input','tap','90','118');root=capture('display-15-preview-touch-wake');text(root,'Abdunkeln & Aufwecken')
    tap(text(root,'Annäherung simulieren (AVD)'))
    time.sleep(.75)
    blank=adb('exec-out','screencap','-p');(OUT/'display-16-synthetic-near-blank.png').write_bytes(blank)
    pixel=png_pixel(blank,500,400);assert pixel==(0,0,0), 'Expected black overlay before confirmed approach'
    time.sleep(1.4)
    root=capture('display-17-synthetic-near-wake');text(root,'Abdunkeln & Aufwecken')
    assert config()['display']=={'timeout_seconds':0,'wake_on_approach':True,'sensitivity':'normal'}
    pid=adb('shell','pidof',PKG).decode().strip();log=adb('shell','logcat','-d','-t','600','--pid='+pid,'AndroidRuntime:E','*:S').decode();assert 'FATAL EXCEPTION' not in log
    result={'idle_blanking':True,'first_touch_consumed':True,'same_page_restored':True,'preferences_persist':True,'approach_toggle':True,'manual_preview':True,'synthetic_approach_wake':True,'real_proximity_hardware_tested':False,'backlight_power_off_tested':False,'physical_device_accessed':False}
    (OUT/'display-result.json').write_text(json.dumps(result,indent=2));print(json.dumps(result))


if __name__=='__main__':main()
