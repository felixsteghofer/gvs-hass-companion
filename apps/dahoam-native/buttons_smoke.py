#!/usr/bin/env python3
"""AVD-only four-button configuration, navigation and commands; restore all fixture files."""
import json
import re
from ui_smoke import adb, snapshot, tap, text, config, PKG, OUT
from light_smoke import write
from rotary_smoke import launch, detail, report, GENERAL, FOCUS, LOCAL


def bounds(node):return list(map(int,re.findall(r'\d+',node.get('bounds'))))


def find(root,value):
    return next((n for n in root.iter('node') if n.get('text')==value or n.get('content-desc')==value),None)


def scroll_to(root,value,name):
    for attempt in range(9):
        node=find(root,value)
        if node is not None and bounds(node)[3]-bounds(node)[1]>=25:return root
        adb('shell','input','swipe','280','650','280','340','1800');root=snapshot(name+'-'+str(attempt))
    raise AssertionError('Missing control '+value)


def choose(root,description,prefix,name):
    tap(text(root,description));root=snapshot(name)
    for attempt in range(6):
        option=next((n for n in root.iter('node') if n.get('text','').startswith(prefix)),None)
        if option is not None:tap(option);return snapshot(name+'-selected')
        listing=next(n for n in root.iter('node') if n.get('class','').endswith('ListView'))
        x1,y1,x2,y2=bounds(listing);adb('shell','input','swipe',str((x1+x2)//2),str(y2-15),str((x1+x2)//2),str(y1+15),'900');root=snapshot(name+'-scroll-'+str(attempt))
    raise AssertionError('Missing choice '+prefix)


def press(number,hold=False):
    if hold:
        # ADB --longpress sets a flag without a real 500 ms hold on this API 27 image.
        adb('shell','am','start','-W','-n',PKG+'/.MainActivity','--ei','simulate_button',str(number),'--ez','simulate_button_long','true','--ez','interaction_test','true','--ez','mock_knx','true','--ez','mock_ha','true')
    else:adb('shell','input','keyevent',str(130+number))


def hardware_page(root,name):
    tap(text(root,'⚙  Einstellungen'));root=snapshot(name+'-settings')
    tap(text(root,'Einstellungen: Tasten & Drehrad'));return snapshot(name+'-controls')


def main():
    assert adb('shell','getprop','ro.kernel.qemu').strip()==b'1'
    OUT.mkdir(parents=True,exist_ok=True)
    names=['config.json','displays.json','mock-ha.json','mock-knx.json']
    previous={name:adb('exec-out','run-as',PKG,'cat','files/'+name) for name in names}
    for name,data in previous.items():(OUT/('buttons-backup-'+name)).write_bytes(data)
    scene='scene.button_demo'
    cfg={'version':1,'floors':[],'rooms':[{'id':'demo','name':'Tastenstudio'}],
         'bindings':{'9.1':{'name':'Wandlicht','room':'demo','control_enabled':False}},
         'ha_entities':{GENERAL:{'name':'Deckenlicht','room':'demo','source':'ha'},FOCUS:{'name':'Leselicht','room':'demo','source':'ha'},LOCAL:{'name':'Wandlicht','room':'demo','source':'knx','knx_uid':'9.1'},scene:{'name':'Abendlicht','room':'demo','source':'ha'}},
         'buttons':{'general':{'1_long':{'type':'open_room','target':'demo'},'2_short':{'type':'command','target':'ha:'+GENERAL,'action':'toggle'},'2_long':{'type':'command','target':'ha:'+GENERAL,'action':'on'},'3_short':{'type':'home'},'3_long':{'type':'back'},'4_short':{'type':'command','target':'ha:'+LOCAL,'action':'brightness_up'},'4_long':{'type':'command','target':'ha:'+scene,'action':'activate'}}}}
    def lamp(n):return {'state':'on','attributes':{'supported_color_modes':['brightness'],'brightness':n}}
    ha={'states':{GENERAL:lamp(153),FOCUS:lamp(102),LOCAL:lamp(230),scene:{'state':'unknown','attributes':{}}},'services':{'light':{'turn_on':{},'turn_off':{}},'scene':{'turn_on':{}}}}
    knx={'objects':{'9.1':{'uid':'9.1','ofun':'4','title':'Wandlicht'}},'states':{'9.1':{'a01':'1','a02':'50'}}}
    try:
        adb('shell','am','force-stop',PKG)
        for name,value in [('config.json',cfg),('displays.json',{'views':[],'cards':[{'entity_id':id,'room':'demo'} for id in [GENERAL,FOCUS,LOCAL]]}),('mock-ha.json',ha),('mock-knx.json',knx)]:write(name,json.dumps(value).encode())
        launch();root=snapshot('buttons-01-home');root=hardware_page(root,'buttons-02')
        assert bounds(text(root,'Einstellungen: Display & Aufwecken'))[0] < bounds(text(root,'Einstellungen: Tasten & Drehrad'))[0]
        root=scroll_to(root,'Taste oben kurz konfigurieren','buttons-03-scroll');tap(text(root,'Taste oben kurz konfigurieren'));root=snapshot('buttons-03-dialog')
        root=choose(root,'Tastenaktion','Gerät öffnen','buttons-04-type')
        root=choose(root,'Tastenziel','Leselicht','buttons-05-target');tap(text(root,'SPEICHERN'));root=snapshot('buttons-06-saved')
        assert config()['buttons']['general']['1_short']=={'type':'open_entity','target':'ha:'+FOCUS}
        press(1);root=snapshot('buttons-07-opened');assert find(root,'Gerät im Detail') is not None and find(root,'Leselicht') is not None
        press(2);root=snapshot('buttons-08-inherited-toggle');assert report()['request']['target']=={'entity_id':GENERAL} and report()['request']['service']=='turn_off' and report()['physical_transmission'] is False
        root=hardware_page(root,'buttons-09');root=choose(root,'Tasten-Kontext','Leselicht','buttons-10-context')
        root=scroll_to(root,'Taste rechts kurz konfigurieren','buttons-11-scroll');tap(text(root,'Taste rechts kurz konfigurieren'));root=snapshot('buttons-11-dialog')
        root=choose(root,'Tastenaktion','Gerät direkt steuern','buttons-12-command')
        root=choose(root,'Tastenfunktion','Helligkeit +','buttons-13-function');tap(text(root,'SPEICHERN'));root=snapshot('buttons-14-saved')
        root=scroll_to(root,'Taste rechts lang konfigurieren','buttons-15-scroll');tap(text(root,'Taste rechts lang konfigurieren'));root=snapshot('buttons-15-dialog')
        root=choose(root,'Tastenaktion','Nicht belegt','buttons-16-disabled');tap(text(root,'SPEICHERN'));root=snapshot('buttons-17-override')
        stored=config()['buttons']['devices']['ha:'+FOCUS];assert stored['2_short']=={'type':'command','target':'ha:'+FOCUS,'action':'brightness_up'} and stored['2_long']=={'type':'none'}
        launch(FOCUS);root=snapshot('buttons-18-restart');press(2);root=snapshot('buttons-19-focused-step')
        assert report()['request']['target']=={'entity_id':FOCUS} and report()['request']['service_data']=={'brightness_pct':45}
        before=report();press(2,True);root=snapshot('buttons-20-disabled-long');assert report()==before
        press(3);root=snapshot('buttons-21-home');assert find(root,'Zuhause') is not None
        press(2);root=snapshot('buttons-22-global-toggle');assert report()['request']['target']=={'entity_id':GENERAL} and report()['request']['service']=='turn_off'
        before=report();press(2,True);root=snapshot('buttons-23-long-on');assert report()['request']['service']=='turn_on' and report()['request']['id']==before['request']['id']+1
        # A release after long must not also toggle the same light off.
        root=snapshot('buttons-24-no-double');assert report()['request']['service']=='turn_on'
        press(1,True);root=snapshot('buttons-25-room');assert find(root,'Tastenstudio') is not None
        press(3,True);root=snapshot('buttons-26-back');assert find(root,'Dein Zuhause im Blick') is not None
        before=report();press(4);root=snapshot('buttons-27-local');local=report('mock-actions.json')
        assert local['uid']=='9.1' and local['key']=='c03' and local['value']=='55' and local['physical_transmission'] is False and report()==before
        assert 'control_enabled' not in config()['bindings']['9.1']
        # Scene-like actions retain an explicit confirmation.
        press(4,True);root=snapshot('buttons-28-confirm');assert report()==before and find(root,'Aktion ausführen?') is not None
        tap(text(root,'AUSFÜHREN'));root=snapshot('buttons-29-scene');assert report()['request']['target']=={'entity_id':scene} and report()['physical_transmission'] is False
        root=hardware_page(root,'buttons-30');root=scroll_to(root,'Taste oben kurz konfigurieren','buttons-31-scroll');tap(text(root,'Taste oben kurz konfigurieren'));root=snapshot('buttons-31-modal')
        before=report();press(2);root=snapshot('buttons-32-modal-input');assert report()==before;tap(text(root,'ABBRECHEN'));root=snapshot('buttons-33-modal-closed')
        # Disabled/offline local transport never falls back to HA.
        adb('shell','input','swipe','280','170','280','650','700');root=snapshot('buttons-34-top');tap(text(root,'KNX & Sicherung'));root=snapshot('buttons-35-system');tap(text(root,'Offline simulieren'));root=snapshot('buttons-36-offline')
        before_local=report('mock-actions.json');before=report();press(4);root=snapshot('buttons-37-offline-input');assert report('mock-actions.json')==before_local and report()==before
        tap(text(root,'Display & Aufwecken'));root=snapshot('buttons-38-display');tap(text(root,'Jetzt abdunkeln'));root=snapshot('buttons-39-blank')
        press(2);root=snapshot('buttons-40-wake');after=report()
        assert after['request']['id']==before['request']['id']+1 and after['request']['target']=={'entity_id':GENERAL}
        assert after['request']['service']=='turn_off' and after['physical_transmission'] is False and find(root,'Jetzt abdunkeln') is not None
        print('Passed AVD button configuration, tab order, all four short/long mappings, navigation, overrides/inheritance, persistence, no long/short double action, HA/KNX controls, confirmation, modal/offline suppression and wake with action. No physical access.')
    finally:
        adb('shell','am','force-stop',PKG)
        for name,data in previous.items():write(name,data)
        launch()


if __name__=='__main__':main()
