#!/usr/bin/env python3
"""AVD-only entity sync and transport checks. Never calls the real HA server or UART."""
import json
import re
from ui_smoke import adb, snapshot, tap, text, config, PKG, OUT


def report(name):
    return json.loads(adb('exec-out','run-as',PKG,'cat','files/'+name))


def card(root, entity):
    return text(root, 'Entität: '+entity)


def main():
    assert adb('shell','getprop','ro.kernel.qemu').strip() == b'1'
    adb('shell','am','force-stop',PKG)
    adb('shell','am','start','-W','-n',PKG+'/.MainActivity','--ez','mock_knx','true','--ez','mock_ha','true','--ez','interaction_test','true')
    r=snapshot('sync-01-home');tap(text(r,'⚙  Einstellungen'))
    r=snapshot('sync-02-settings');tap(text(r,'Räume & Geräte synchronisieren'))
    r=snapshot('sync-03-imported');c=config();assert len(c['rooms'])>0 and len(c['ha_entities'])>0
    count=len(c['ha_entities']);tap(text(r,'Räume & Geräte synchronisieren'))
    r=snapshot('sync-04-idempotent');assert len(config()['ha_entities'])==count
    # Select an entity from the first visible room containing a light.
    c=config();choices=[]
    for room in c['rooms']:
        for entity,m in c['ha_entities'].items():
            if entity.startswith('light.') and m.get('room')==room['id'] and not m.get('disabled') and not m.get('registry_hidden') and not m.get('knx_uid'):
                choices.append((room,entity))
        if choices:break
    room,entity=choices[0]
    tap(text(r,'⌂  Zuhause'));r=snapshot('sync-05-home');tap(text(r,room['name']))
    r=snapshot('sync-06-room');entity_card=card(r,entity);power=next(n for n in entity_card.iter('node') if n.get('content-desc') in ('Licht einschalten','Licht ausschalten'));expected='turn_on' if power.get('content-desc')=='Licht einschalten' else 'turn_off';tap(power)
    r=snapshot('sync-07-ha-action');action=report('mock-ha-actions.json');assert action['physical_transmission'] is False and action['request']['target']=={'entity_id':entity} and action['request']['service']==expected
    tap(text(r,'⚙  Einstellungen'));r=snapshot('sync-08-settings');tap(text(r,'Einstellungen: Geräte'));r=snapshot('sync-08-devices');tap(text(r,'Geräte suchen'));adb('shell','input','text',entity);adb('shell','input','keyevent','4');r=snapshot('sync-08-filtered');tap(text(r,'Gerät einrichten: '+entity));r=snapshot('sync-08-source-dialog')
    if any(n.get('package','').startswith('com.android.inputmethod') for n in r.iter('node')):
        adb('shell','input','keyevent','4');r=snapshot('sync-08-keyboard-hidden')
    tap(text(r,'Steuerungsquelle'));r=snapshot('sync-09-sources');tap(text(r,'KNX lokal (bevorzugt)'))
    r=snapshot('sync-10-source-selected');tap(text(r,'Lokales KNX-Objekt'))
    r=snapshot('sync-11-knx-objects');known=report('mock-knx.json')['states'];candidate=next(n for n in r.iter('node') if re.search(r' · [0-9]+\.[0-9]+$',n.get('text','')) and known.get(n.get('text').rsplit(' · ',1)[1],{}).get('a01') in ('0','1'))
    uid=candidate.get('text').rsplit(' · ',1)[1];tap(candidate)
    r=snapshot('sync-12-knx-ready');tap(text(r,'SPEICHERN'))
    r=snapshot('sync-13-knx-card');c=config();assert c['ha_entities'][entity]['knx_uid']==uid and c['ha_entities'][entity]['source']=='knx';assert c['bindings'][uid]['room']==room['id'];assert 'control_enabled' not in c['bindings'][uid]
    tap(text(r,'⌂  Zuhause'));r=snapshot('sync-13-home');tap(text(r,room['name']));r=snapshot('sync-13-mapped-room')
    before=report('mock-ha-actions.json');tap(next(n for n in text(r,'KNX-Gerät: '+uid).iter('node') if n.get('content-desc') in ('Licht einschalten','Licht ausschalten')));r=snapshot('sync-14-knx-action');local=report('mock-actions.json');assert local['physical_transmission'] is False and local['key']=='c01';assert report('mock-ha-actions.json')==before
    # Re-sync must preserve the selected source, room and mapping.
    tap(text(r,'⚙  Einstellungen'));r=snapshot('sync-15-settings');tap(text(r,'Einstellungen: Räume & Etagen'));r=snapshot('sync-15-rooms');tap(text(r,'Räume & Geräte synchronisieren'))
    r=snapshot('sync-16-remapped-sync');assert config()['ha_entities'][entity]['knx_uid']==uid
    tap(text(r,'KNX & Sicherung'));r=snapshot('sync-17-system');tap(text(r,'Offline simulieren'))
    r=snapshot('sync-18-knx-offline');tap(text(r,'⌂  Zuhause'));r=snapshot('sync-19-home');tap(text(r,room['name']))
    r=snapshot('sync-20-no-fallback');assert next(n for n in text(r,'KNX-Gerät: '+uid).iter('node') if n.get('content-desc') in ('Licht einschalten','Licht ausschalten')).get('enabled')=='false';assert report('mock-ha-actions.json')==before
    # Restart and re-open room confirms persisted mapping; mock loads online again.
    adb('shell','am','force-stop',PKG);adb('shell','am','start','-W','-n',PKG+'/.MainActivity','--ez','mock_knx','true','--ez','mock_ha','true','--ez','interaction_test','true')
    r=snapshot('sync-21-restart');assert config()['ha_entities'][entity]['knx_uid']==uid;tap(text(r,room['name']));r=snapshot('sync-22-persisted')
    assert any(n.get('content-desc')=='KNX-Gerät: '+uid for n in r.iter('node'))
    assert not any('HA-Fallback' in n.get('text','') or 'HA-Zuordnung' in n.get('text','') for n in r.iter('node'))
    pid=adb('shell','pidof',PKG).decode().strip();log=adb('shell','logcat','-d','-t','1000','--pid='+pid,'AndroidRuntime:E','*:S').decode();assert 'FATAL EXCEPTION' not in log
    result={'registry_and_dashboard_sync':True,'idempotent_sync':True,'ha_action_exact_target':True,'knx_preferred_once_mapped':True,'no_ha_fallback_when_knx_offline':True,'mapping_survives_sync_restart':True,'physical_transmission':False,'physical_device_accessed':False}
    (OUT/'entity-sync-result.json').write_text(json.dumps(result,indent=2));print(json.dumps(result))


if __name__=='__main__':main()
