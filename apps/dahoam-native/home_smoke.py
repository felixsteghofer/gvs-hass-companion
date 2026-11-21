#!/usr/bin/env python3
"""AVD-only Zuhause composition with synthetic data, no actuator actions, full fixture recovery."""
import json
from ui_smoke import adb, snapshot, tap, text, config, PKG, OUT
from light_smoke import write, launch


def found(root,value):
    return any(n.get('text')==value or n.get('content-desc')==value for n in root.iter('node'))


def scan(root,value,label):
    for i in range(12):
        if found(root,value):return root
        adb('shell','input','swipe','280','650','280','320','1000');root=snapshot(label+'-'+str(i))
    raise AssertionError('Missing native content: '+value)


def main():
    assert adb('shell','getprop','ro.kernel.qemu').strip()==b'1'
    OUT.mkdir(parents=True,exist_ok=True)
    names=['config.json','displays.json','mock-ha.json','mock-knx.json','mock-ha-reads.json']
    previous={name:adb('exec-out','run-as',PKG,'cat','files/'+name) for name in names}
    for name,raw in previous.items():(OUT/('home-backup-'+name)).write_bytes(raw)
    lamp,local,weather,calendar,camera,robot='light.home_demo','light.home_local','weather.home_demo','calendar.home_demo','camera.home_demo','vacuum.home_demo'
    cfg={'version':1,'floors':[{'id':'f','name':'Testetage'}],'rooms':[{'id':'r','name':'Wohnbereich','floor':'f'}],
         'bindings':{'9.1':{'name':'Lokales Licht','room':'r','control_enabled':False}},'ha_entities':{}}
    for entity,name in [(lamp,'Deckenlicht'),(local,'Lokales Licht'),(camera,'Eingangskamera'),(robot,'Saugroboter'),('sensor.home_hidden','Versteckter Messwert')]:
        cfg['ha_entities'][entity]={'name':name,'room':'r','source':'ha'}
    cfg['ha_entities'][local].update(source='knx',knx_uid='9.1')
    cfg['ha_entities']['sensor.home_hidden']['hidden']=True
    for entity,name in [(weather,'Wetterstation'),(calendar,'Familienkalender'),('sensor.home_power','Hausleistung')]:cfg['ha_entities'][entity]={'name':name,'source':'ha','room':''}
    def entity(id,view='main/room',**extra):return dict(entity_id=id,view=view,room='r',section='Status',**extra)
    def widget(kind,id,view,room,spec):return dict(native_type=kind,entity_id=id,view=view,room=room,layout_room=True,card_config=spec,section='Status')
    cards=[entity(lamp),entity(lamp,'main/active'),entity(local),entity(camera),entity(robot),entity('sensor.home_hidden'),entity(weather),entity(calendar),
           widget('area','','main/home','',{'area':'r'}),
           widget('custom:auto-entities','','main/active','',{'title':'Aktive Lichter','filter':{'include':[{'domain':'light','state':'on'}]}}),
           widget('picture-glance',camera,'main/room','r',{'title':'Kamera-Vorschau','camera_image':camera}),
           widget('custom:dahoam-vacuum-card',robot,'main/room','r',{'title':'Roboterkarte','entity':robot}),
           widget('history-graph','sensor.home_power','main/room','r',{'title':'Raumverlauf','entities':['sensor.home_power']}),
           widget('calendar',calendar,'main/calendar','',{'title':'Familientermine','entities':[calendar]}),
           widget('energy-date-selection','','main/energy','',{}),
           widget('custom:power-flow-card-plus','','power/0','',{'title':'Leistungsübersicht','entities':{'home':{'entity':'sensor.home_power'}}})]
    displays={'views':[{'id':'main/home'},{'id':'main/room','room':'r'},{'id':'main/calendar'},{'id':'main/energy'},{'id':'power/0'}],'cards':cards}
    def state(value,**attrs):return {'state':value,'attributes':attrs}
    ha={'services':{'light':{'turn_on':{},'turn_off':{}},'vacuum':{}},'states':{
        lamp:state('on',friendly_name='Deckenlicht',supported_color_modes=['brightness'],brightness=153),
        local:state('on',friendly_name='Lokales Licht',supported_color_modes=['brightness'],brightness=230),
        weather:state('sunny',friendly_name='Wetterstation',temperature=19,temperature_unit='°C'),
        calendar:state('off',friendly_name='Familienkalender'),camera:state('idle',friendly_name='Eingangskamera'),
        robot:state('docked',friendly_name='Saugroboter'),'sensor.home_power':state('1250',friendly_name='Hausleistung',unit_of_measurement='W'),
        'sensor.home_hidden':state('999',friendly_name='Versteckter Messwert')}}
    knx={'objects':{'9.1':{'uid':'9.1','ofun':'4','title':'Lokales Licht'}},'states':{'9.1':{'a01':'0','a02':'50'}}}
    reads={'calendar':[],'history':[],'energy/get_prefs':{'energy_sources':[]}}
    try:
        adb('shell','am','force-stop',PKG)
        for name,value in [('config.json',cfg),('displays.json',displays),('mock-ha.json',ha),('mock-knx.json',knx),('mock-ha-reads.json',reads)]:write(name,json.dumps(value).encode())
        launch();root=snapshot('home-01-overview')
        assert not found(root,'Dashboard') and not found(root,'◉  HA Anzeigen')
        for topic in ['Energie','Termine','Wetter','Jetzt aktiv']:root=scan(root,'Zuhause: '+topic,'home-topic-'+topic)
        tap(text(root,'Zuhause: Jetzt aktiv'));root=snapshot('home-02-active')
        assert any(n.get('text','').startswith('Deckenlicht ·') for n in root.iter('node'))
        assert not any(n.get('text','').startswith('Lokales Licht ·') for n in root.iter('node'))  # local off overrides HA on
        tap(text(root,'‹ Zuhause'));root=snapshot('home-03-overview');tap(text(root,'Wohnbereich'));root=snapshot('home-04-room')
        assert sum(n.get('content-desc')=='Entität: '+lamp for n in root.iter('node'))==1
        assert not found(root,'Versteckter Messwert')
        for title in ['Roboterkarte','Kamera-Vorschau','Raumverlauf']:root=scan(root,title,'home-05-room-specialist')
        # Room -> rich camera detail and back; no stream or actuator controls are activated.
        adb('shell','am','start','-W','-n',PKG+'/.MainActivity','--es','detail_entity',camera,'--ez','interaction_test','true','--ez','mock_knx','true','--ez','mock_ha','true')
        root=snapshot('home-06-camera-detail');assert found(root,'Kamera-Vorschau') and found(root,'Gerät im Detail')
        tap(text(root,'‹ Zurück'));root=snapshot('home-07-room-return');assert found(root,'Wohnbereich')
        tap(text(root,'⌂  Zuhause'));root=snapshot('home-08-overview');root=scan(root,'Zuhause: Wetter','home-weather-link');tap(text(root,'Zuhause: Wetter'));root=snapshot('home-09-weather');assert found(root,'Wetterstation') and any('19' in n.get('text','') for n in root.iter('node'))
        tap(text(root,'‹ Zuhause'));root=snapshot('home-10-overview');tap(text(root,'Zuhause: Energie'));root=snapshot('home-11-energy')
        root=scan(root,'Leistungsübersicht','home-12-power-flow');root=scan(root,'Hausleistung  ·  1250 W','home-12-power-reading')
        assert any(n.get('content-desc','').startswith('Leistungsfluss') for n in root.iter('node'))
        tap(text(root,'⌂  Zuhause'));root=snapshot('home-13-overview');root=scan(root,'Zuhause: Termine','home-calendar-link');tap(text(root,'Zuhause: Termine'));root=snapshot('home-14-calendar');assert found(root,'Familientermine')
        launch();root=snapshot('home-15-restart');root=scan(root,'Zuhause: Energie','home-energy-link');assert found(root,'Zuhause: Energie') and config()==cfg
        pid=adb('shell','pidof',PKG).decode().strip();log=adb('shell','logcat','-d','-t','500','--pid='+pid,'AndroidRuntime:E','*:S').decode();assert 'FATAL EXCEPTION' not in log
        print('Passed Zuhause room deduplication, hidden filtering, rich robot/camera/history cards, camera details/back, local KNX active-state preference, weather/power/calendar routes and restart. AVD only; no actuator/stream actions.')
    finally:
        adb('shell','am','force-stop',PKG)
        for name,raw in previous.items():write(name,raw)
        launch()


if __name__=='__main__':main()
