#!/usr/bin/env python3
"""AVD-only knob mappings and numeric actions; restores layout and synthetic fixture files."""
import json
import time
from ui_smoke import adb, snapshot, tap, text, config, PKG, OUT
from light_smoke import write

GENERAL, FOCUS, LOCAL = 'light.rotary_general', 'light.rotary_focus', 'light.rotary_local'


def launch(entity=None):
    adb('shell','am','force-stop',PKG)
    args=['shell','am','start','-W','-n',PKG+'/.MainActivity','--ez','interaction_test','true','--ez','mock_knx','true','--ez','mock_ha','true']
    if entity:args+=['--es','detail_entity',entity]
    adb(*args)


def detail(entity):
    adb('shell','am','start','-W','-n',PKG+'/.MainActivity','--es','detail_entity',entity,
        '--ez','interaction_test','true','--ez','mock_knx','true','--ez','mock_ha','true')


def report(name='mock-ha-actions.json'):
    return json.loads(adb('exec-out','run-as',PKG,'cat','files/'+name))


def rotate(clockwise=True):
    adb('shell','input','keyevent','24' if clockwise else '25')


def choose(root, description, prefix, name):
    tap(text(root, description));root=snapshot(name)
    tap(next(n for n in root.iter('node') if n.get('text','').startswith(prefix)))
    return snapshot(name+'-selected')


def configure(root, focus=None, label='rotary-device-settings'):
    if focus:
        time.sleep(2.3)  # Let the transient command banner finish before measuring the toolbar.
        root=snapshot(label+'-ready')
        tap(text(root,'Geräteeinstellungen öffnen'));root=snapshot(label+'-inventory');tap(text(root,'Gerät einrichten: '+focus));root=snapshot(label+'-editor')
        for i in range(5):
            if any(n.get('text')=='Tasten & Drehrad' for n in root.iter('node')):break
            adb('shell','input','swipe','720','580','720','300','900');root=snapshot(label+'-scroll-'+str(i))
        tap(text(root,'Tasten & Drehrad'));root=snapshot(label+'-hardware')
    else:
        tap(text(root,'⚙  Einstellungen'));root=snapshot(label+'-settings');tap(text(root,'Einstellungen: Tasten & Drehrad'));root=snapshot(label+'-hardware')
    tap(text(root,'Drehrad-Belegung wählen'));return snapshot(label+'-dialog')


def main():
    assert adb('shell','getprop','ro.kernel.qemu').strip()==b'1'
    OUT.mkdir(parents=True,exist_ok=True)
    names=['config.json','displays.json','mock-ha.json','mock-knx.json']
    previous={name:adb('exec-out','run-as',PKG,'cat','files/'+name) for name in names}
    for name,data in previous.items():(OUT/('rotary-backup-'+name)).write_bytes(data)
    cfg={'version':1,'floors':[],'rooms':[{'id':'demo','name':'Drehradstudio'}],
         'bindings':{'9.1':{'name':'Wandlicht','room':'demo','control_enabled':False}},
         'ha_entities':{GENERAL:{'name':'Deckenlicht','room':'demo','source':'ha'},
                        FOCUS:{'name':'Leselicht','room':'demo','source':'ha'},
                        LOCAL:{'name':'Wandlicht','room':'demo','source':'knx','knx_uid':'9.1'}}}
    def lamp(brightness):return {'state':'on','attributes':{'supported_color_modes':['color_temp'],'brightness':brightness,'color_temp_kelvin':3000,'min_color_temp_kelvin':2200,'max_color_temp_kelvin':6500}}
    ha={'states':{GENERAL:lamp(153),FOCUS:lamp(102),LOCAL:lamp(230)},'services':{'light':{'turn_on':{},'turn_off':{}}}}
    knx={'objects':{'9.1':{'uid':'9.1','ofun':'4','title':'Wandlicht'}},'states':{'9.1':{'a01':'1','a02':'50'}}}
    try:
        adb('shell','am','force-stop',PKG)
        for name,value in [('config.json',cfg),('displays.json',{'views':[],'cards':[{'entity_id':id,'room':'demo'} for id in [GENERAL,FOCUS,LOCAL]]}),('mock-ha.json',ha),('mock-knx.json',knx)]:write(name,json.dumps(value).encode())
        launch();root=snapshot('rotary-01-home');root=configure(root)
        root=snapshot('rotary-02-general')
        root=choose(root,'Drehrad-Gerät','Deckenlicht','rotary-03-target')
        root=choose(root,'Drehrad-Funktion','Helligkeit ·','rotary-04-action')
        tap(text(root,'SPEICHERN'));root=snapshot('rotary-05-assigned')
        assert config()['rotary']['general']=={'target':'ha:'+GENERAL,'action':'brightness'}
        tap(text(root,'⌂  Zuhause'));root=snapshot('rotary-05-home')
        rotate();root=snapshot('rotary-06-general-turn');action=report()
        assert action['physical_transmission'] is False and action['request']['target']=={'entity_id':GENERAL}
        assert action['request']['service_data']=={'brightness_pct':65}
        previous_id=action['request']['id']
        adb('shell','input','keyevent','24','24','24','24');root=snapshot('rotary-06-burst')
        assert report()['request']['service_data']=={'brightness_pct':85} and 1<=report()['request']['id']-previous_id<=2
        adb('shell','input','keyevent','25','25','25','25');root=snapshot('rotary-06-burst-reversed')
        assert report()['request']['service_data']=={'brightness_pct':65}
        before=report();adb('shell','input','keyevent','24','25','24','25');root=snapshot('rotary-06-cancelled-burst');assert report()['request']['service_data']=={'brightness_pct':65} and report()['request']['id']-before['request']['id']<=2
        detail(FOCUS);root=snapshot('rotary-07-focused');rotate();root=snapshot('rotary-08-default-focus')
        assert report()['request']['target']=={'entity_id':FOCUS} and report()['request']['service_data']=={'brightness_pct':45}
        root=configure(root,FOCUS,'rotary-09-focused-config')
        root=choose(root,'Drehrad-Funktion','Weißton ·','rotary-10-white')
        tap(text(root,'SPEICHERN'));root=snapshot('rotary-11-focused-assigned');detail(FOCUS);root=snapshot('rotary-11-return');rotate();root=snapshot('rotary-12-white-turn')
        assert report()['request']['target']=={'entity_id':FOCUS} and report()['request']['service_data']=={'color_temp_kelvin':3100}
        assert config()['rotary']['devices']['ha:'+FOCUS]=='white'
        assert any(n.get('text')=='3100 K' for n in root.iter('node'))
        # Configuration dialogs swallow knob input rather than operating the underlying device.
        before=report();root=configure(root,FOCUS,'rotary-13-dialog');rotate()
        root=snapshot('rotary-14-dialog-turn');assert report()==before;tap(text(root,'ABBRECHEN'))
        root=snapshot('rotary-15-dialog-closed');tap(text(root,'☷  Geräte'))
        root=snapshot('rotary-16-dashboard');rotate();root=snapshot('rotary-17-dashboard-turn')
        assert report()['request']['target']=={'entity_id':GENERAL} and report()['request']['service_data']=={'brightness_pct':70}
        # Restart resets fixture state, retaining only the selected binding.
        launch(FOCUS);root=snapshot('rotary-18-restart');rotate(False);root=snapshot('rotary-19-reverse')
        assert report()['request']['service_data']=={'color_temp_kelvin':2900}
        # Explicit KNX preference routes rotary actions exclusively to the local object.
        before=report();detail(LOCAL);root=snapshot('rotary-20-local');rotate();root=snapshot('rotary-21-local-turn')
        local=report('mock-actions.json');assert local['uid']=='9.1' and local['key']=='c03' and local['value']=='55' and local['physical_transmission'] is False
        assert report()==before and 'control_enabled' not in config()['bindings']['9.1']
        tap(text(root,'⚙  Einstellungen'));root=snapshot('rotary-22-settings');tap(text(root,'KNX & Sicherung'))
        root=snapshot('rotary-23-system');tap(text(root,'Offline simulieren'));root=snapshot('rotary-24-offline')
        detail(LOCAL);root=snapshot('rotary-25-offline-focused');before_local=report('mock-actions.json');rotate();root=snapshot('rotary-26-offline-turn')
        assert report('mock-actions.json')==before_local and report()==before
        # An unavailable focused HA device must not fall back to the general device.
        ha['states'][FOCUS]['state']='unavailable';adb('shell','am','force-stop',PKG);write('mock-ha.json',json.dumps(ha).encode());launch(FOCUS)
        root=snapshot('rotary-27-unavailable');before=report();rotate();root=snapshot('rotary-28-unavailable-turn');assert report()==before
        # The first knob input wakes a blanked screen and is consumed.
        ha['states'][FOCUS]['state']='on';adb('shell','am','force-stop',PKG);write('mock-ha.json',json.dumps(ha).encode());launch(FOCUS)
        root=snapshot('rotary-29-ready');tap(text(root,'⚙  Einstellungen'));root=snapshot('rotary-30-settings');tap(text(root,'Display & Aufwecken'))
        root=snapshot('rotary-31-display');tap(text(root,'Jetzt abdunkeln'));root=snapshot('rotary-32-blank');before=report();rotate()
        root=snapshot('rotary-33-woken');assert report()==before and any(n.get('text')=='Jetzt abdunkeln' for n in root.iter('node'))
        tap(text(root,'Einstellungen: Tasten & Drehrad'));root=snapshot('rotary-34-settings')
        assert any(n.get('text')=='Drehrad-Belegung wählen' for n in root.iter('node'))
        for attempt in range(8):
            if any(n.get('content-desc')=='Impulse pro Schritt' for n in root.iter('node')):break
            adb('shell','input','swipe','280','650','280','240','2000');root=snapshot('rotary-35-tuning-'+str(attempt))
        root=choose(root,'Impulse pro Schritt','2','rotary-36-counts')
        adb('shell','input','swipe','280','620','280','390','1800');root=snapshot('rotary-36-tuning-lower')
        root=choose(root,'Drehrad-Schrittweite','Doppelt','rotary-37-multiplier')
        tap(text(root,'Drehrichtung umkehren'));tap(text(root,'Drehgefühl speichern'));root=snapshot('rotary-38-calibrated')
        prefs=config()['rotary'];assert prefs['counts_per_step']==2 and prefs['step_multiplier']==2 and prefs['reverse'] is True
        rotate();root=snapshot('rotary-39-calibrated-turn')
        assert report()['request']['target']=={'entity_id':GENERAL} and report()['request']['service_data']=={'brightness_pct':50}
        print('Passed AVD knob mappings, burst coalescing/cancellation, action choice, persistence, direction/calibration, modal suppression, HA/KNX routing, offline/unavailable suppression and consumed wake. No physical access.')
    finally:
        adb('shell','am','force-stop',PKG)
        for name,data in previous.items():write(name,data)
        launch()


if __name__=='__main__':main()
