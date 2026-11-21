#!/usr/bin/env python3
"""AVD-only media UI and favorites-limited playback; restores original layout and fixtures."""
import json
import base64,struct,zlib
import re
from ui_smoke import adb,snapshot,tap,text,config,PKG,OUT
from light_smoke import write

PLAYER='media_player.touch_sonos'
FOLDERS=['object.container.album.musicAlbum','object.container.playlistContainer','object.item.audioItem.audioBroadcast']


def bounds(node):return list(map(int,re.findall(r'\d+',node.get('bounds'))))


def scan(root,value,label):
    for i in range(8):
        nodes=[n for n in root.iter('node') if n.get('text')==value or n.get('content-desc')==value]
        if nodes and bounds(nodes[0])[3]-bounds(nodes[0])[1]>=35:return root
        adb('shell','input','swipe','280','650','280','350','1000');root=snapshot(label+'-'+str(i))
    raise AssertionError('Missing media control '+value)


def report():
    data=json.loads(adb('exec-out','run-as',PKG,'cat','files/mock-ha-actions.json'))
    assert data['physical_transmission'] is False and data['request']['target']=={'entity_id':PLAYER}
    return data['request']


def launch(detail=True):
    adb('shell','am','force-stop',PKG)
    args=['shell','am','start','-W','-n',PKG+'/.MainActivity','--ez','interaction_test','true','--ez','mock_knx','true','--ez','mock_ha','true']
    if detail:args+=['--es','detail_entity',PLAYER]
    adb(*args)


def main():
    assert adb('shell','getprop','ro.kernel.qemu').strip()==b'1'
    OUT.mkdir(parents=True,exist_ok=True)
    names=['config.json','displays.json','mock-ha.json','mock-ha-reads.json']
    backup={name:adb('exec-out','run-as',PKG,'cat','files/'+name) for name in names}
    for name,data in backup.items():(OUT/('media-backup-'+name)).write_bytes(data)
    model={'name':'Wohnzimmer Sonos','source':'ha','platform':'sonos','room':'demo'}
    cfg={'version':1,'floors':[],'rooms':[{'id':'demo','name':'Musikzimmer'}],'bindings':{},'ha_entities':{PLAYER:model}}
    state={'state':'playing','attributes':{'friendly_name':'Wohnzimmer Sonos','media_title':'Ein guter Tag','media_artist':'Lieblingsmusik','media_album_name':'Zuhause','volume_level':.05,'is_volume_muted':False,'supported_features':sum([1,4,8,16,32,512,16384])}}
    mock={'states':{PLAYER:state},'services':{'media_player':{service:{} for service in ['volume_set','volume_mute','media_play','media_pause','media_previous_track','media_next_track','play_media']}}}
    favorites={folder:{'media_content_type':'favorites','children':[{'title':name,'media_content_id':'FV:2/'+str(i+1),'media_content_type':'favorite_item_id','can_play':True},{'title':'Not a favorite','media_content_id':'https://example.invalid/music','media_content_type':'music','can_play':True}]} for i,(folder,name) in enumerate(zip(FOLDERS,['Lieblingsalbum','Abendplaylist','Lieblingsradio']))}
    def cover(color):
        def chunk(kind,data):return struct.pack('>I',len(data))+kind+data+struct.pack('>I',zlib.crc32(kind+data)&0xffffffff)
        raw=b''.join(b'\0'+bytes(color)*64 for _ in range(64))
        return base64.b64encode(b'\x89PNG\r\n\x1a\n'+chunk(b'IHDR',struct.pack('>IIBBBBB',64,64,8,2,0,0,0))+chunk(b'IDAT',zlib.compress(raw))+chunk(b'IEND',b'')).decode()
    images={}
    for i,folder in enumerate(list(favorites.values())[:2]):
        path='/local/media-smoke-cover-'+str(i)+'.png';folder['children'][0]['thumbnail']=path;images[path]=cover((32,155,185) if i==0 else (195,110,62))
    reads={'media_player/browse_media':favorites,'images':images}
    try:
        adb('shell','am','force-stop',PKG)
        for name,data in [('config.json',cfg),('displays.json',{'views':[],'cards':[{'entity_id':PLAYER,'room':'demo'}]}),('mock-ha.json',mock),('mock-ha-reads.json',reads)]:write(name,json.dumps(data).encode())
        launch();root=snapshot('media-01-detail');tap(text(root,'Wiedergabe pausieren'));root=snapshot('media-02-paused');assert report()['service']=='media_pause'
        tap(text(root,'Wiedergabe starten'));root=snapshot('media-03-playing');assert report()['service']=='media_play'
        tap(text(root,'Nächster Titel'));root=snapshot('media-04-next');assert report()['service']=='media_next_track'
        tap(text(root,'Vorheriger Titel'));root=snapshot('media-05-previous');assert report()['service']=='media_previous_track'
        assert not any(n.get('text') in ('2 %','Mehr als 20 % …','Stumm') for n in root.iter('node'))
        def drag_volume(root,start,end,label):
            root=scan(root,'Lautstärke · 0 bis 100 Prozent',label+'-scroll');node=text(root,'Lautstärke · 0 bis 100 Prozent');x1,y1,x2,y2=bounds(node)
            adb('shell','input','swipe',str(round(x1+16+(x2-x1-32)*start)),str((y1+y2)//2),str(round(x1+16+(x2-x1-32)*end)),str((y1+y2)//2),'500')
            return snapshot(label)
        root=drag_volume(root,.1875,.5625,'media-06-volume-15');assert report()['service_data']=={'volume_level':.15}
        root=drag_volume(root,.5625,.375,'media-07-volume-10');assert report()['service_data']=={'volume_level':.1}
        root=drag_volume(root,.375,.875,'media-08-volume-60');assert .58<=report()['service_data']['volume_level']<=.62
        root=drag_volume(root,.875,.075,'media-09-volume-2');assert report()['service_data']=={'volume_level':.02}
        root=scan(root,'Sonos-Favoriten auswählen','media-favorites');before=report();tap(text(root,'Sonos-Favoriten auswählen'));root=snapshot('media-favorites-list');assert report()==before
        for label in ['Lieblingsalbum','Abendplaylist','Lieblingsradio']:assert text(root,label) is not None
        assert text(root,'Sonos-Favoriten als Kacheln') is not None
        tiles=[bounds(text(root,label)) for label in ['Lieblingsalbum','Abendplaylist','Lieblingsradio']]
        assert len({b[1] for b in tiles})==1 and tiles[0][0]<tiles[1][0]<tiles[2][0], 'Favorites share a tile row'
        cache_before=adb('shell','run-as',PKG,'ls','-l','cache/sonos-artwork').decode();assert cache_before.count('.png')>=2
        tap(text(root,'ABBRECHEN'));root=snapshot('media-favorites-cancelled');assert report()==before
        tap(text(root,'Sonos-Favoriten auswählen'));root=snapshot('media-favorites-reopened');tap(text(root,'Abendplaylist'));root=snapshot('media-favorite-selected');action=report()
        assert action['service']=='play_media' and action['service_data']=={'media_content_type':'favorite_item_id','media_content_id':'FV:2/2'}
        # Retained disk art survives restart with image fixtures removed.
        reads['images']={};adb('shell','am','force-stop',PKG);write('mock-ha-reads.json',json.dumps(reads).encode());launch();root=snapshot('media-cache-restart');tap(text(root,'Sonos-Favoriten auswählen'));root=snapshot('media-cached-tiles')
        assert adb('shell','run-as',PKG,'ls','-l','cache/sonos-artwork').decode()==cache_before
        tap(text(root,'ABBRECHEN'))
        # A longer flat catalog scrolls and keeps tile selection bound to its ID.
        for i in range(12):favorites[FOLDERS[0]]['children'].append({'title':'Weiterer Favorit '+str(i+1),'media_content_type':'favorite_item_id','media_content_id':'FV:2/'+str(10+i),'can_play':True})
        adb('shell','am','force-stop',PKG);write('mock-ha-reads.json',json.dumps(reads).encode());launch();root=snapshot('media-large-catalog');tap(text(root,'Sonos-Favoriten auswählen'));root=snapshot('media-many-tiles')
        for i in range(5):
            node=next((n for n in root.iter('node') if n.get('text')=='Weiterer Favorit 12'),None)
            if node is not None and bounds(node)[3]-bounds(node)[1]>=40:break
            grid=bounds(text(root,'Sonos-Favoriten als Kacheln'));x=(grid[0]+grid[2])//2
            adb('shell','input','swipe',str(x),str(grid[3]-30),str(x),str(grid[1]+30),'500');root=snapshot('media-tile-scroll-'+str(i))
        assert node is not None;tap(node);root=snapshot('media-scrolled-selection');assert report()['service_data']['media_content_id']=='FV:2/21'
        # No favorites => no arbitrary-library fallback or command.
        for folder in favorites.values():folder['children']=[]
        adb('shell','am','force-stop',PKG);write('mock-ha-reads.json',json.dumps(reads).encode());launch();root=snapshot('media-14-empty');root=scan(root,'Sonos-Favoriten auswählen','media-empty-scroll');before=report();tap(text(root,'Sonos-Favoriten auswählen'));root=snapshot('media-15-empty-result');assert report()==before
        # Small room card retains the same large transport buttons and fine range.
        launch(False);root=snapshot('media-16-home');tap(text(root,'Musikzimmer'));root=snapshot('media-17-room');assert text(root,'Wiedergabe pausieren') is not None
        # Higher actual volume is displayed as reported, not mislabelled 20 percent.
        state['attributes']['volume_level']=.35;adb('shell','am','force-stop',PKG);write('mock-ha.json',json.dumps(mock).encode());launch();root=snapshot('media-18-high-volume');assert any(n.get('text')=='35 %' for n in root.iter('node'))
        # Unavailable player exposes no enabled transport commands.
        state['state']='unavailable';adb('shell','am','force-stop',PKG);write('mock-ha.json',json.dumps(mock).encode());launch();root=snapshot('media-19-unavailable');assert not any(n.get('content-desc')=='Wiedergabe starten' and n.get('enabled')=='true' for n in root.iter('node'))
        pid=adb('shell','pidof',PKG).decode().strip();log=adb('shell','logcat','-d','-t','500','--pid='+pid,'AndroidRuntime:E','*:S').decode();assert 'FATAL EXCEPTION' not in log
        print('Passed media transport, single fine-volume slider with 2/10/15/60% requests and full range, favorite tiles/artwork cache across restart/scrolling/selection/cancellation/empty handling, compact room card and unavailable/high-volume states. AVD only; no real playback.')
    finally:
        adb('shell','am','force-stop',PKG)
        for name,data in backup.items():write(name,data)
        adb('shell','am','start','-W','-n',PKG+'/.MainActivity','--ez','interaction_test','false','--ez','mock_knx','true','--ez','mock_ha','false')


if __name__=='__main__':main()
