"""Isolated mapping workspace browser fixture; no real HA or Android connections."""
import json
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from pathlib import Path
import sys
sys.path.insert(0,str(Path(__file__).resolve().parent))
sys.path.insert(0,str(Path(__file__).resolve().parents[1]))
from test_mapping_workspace import fixture
from custom_components.dahoam.mapping_workspace import WorkspaceError,apply_draft,view

hass,panel,context,proposal=fixture()
changed=False
bell_desired=None
bell_status='unmanaged'
bell_revision='initial'
bell_saves=[]
bell_blocker=None

source=Path(__file__).resolve().parents[1]/'custom_components/dahoam/frontend/mapping-workspace.js'

def current():
    ctx=context()
    if changed:ctx['report']['candidates'][0]['fingerprint']='changed-evidence'
    return ctx

class Handler(BaseHTTPRequestHandler):
    def log_message(self,*args):pass
    def respond(self,value,kind='application/json'):
        raw=value.encode() if isinstance(value,str) else json.dumps(value).encode()
        self.send_response(200);self.send_header('Content-Type',kind);self.send_header('Content-Length',str(len(raw)));self.end_headers();self.wfile.write(raw)
    def do_GET(self):
        if self.path.startswith('/native_component_stubs.js'):
            self.respond(Path(__file__).with_name('native_component_stubs.js').read_text(),'text/javascript');return
        if self.path.startswith('/ha-ui.js'):
            self.respond(source.with_name('ha-ui.js').read_text(),'text/javascript');return
        if self.path.startswith('/deployment-workspace.js'):
            self.respond(source.with_name('deployment-workspace.js').read_text(),'text/javascript');return
        if self.path.startswith('/workspace-selector.js'):
            self.respond(Path(__file__).with_name('workspace-selector.js').read_text(),'text/javascript');return
        if self.path.startswith('/bell-workspace.js'):
            self.respond(source.with_name('bell-workspace.js').read_text(),'text/javascript');return
        if self.path.startswith('/mapping-workspace.js'):
            self.respond(source.read_text(),'text/javascript');return
        self.respond('''<!doctype html><html><head><meta name="viewport" content="width=device-width, initial-scale=1"><style>html,body{height:100%;margin:0;font-family:Arial}body{--primary-color:#009ac7;--primary-background-color:#f5f6f8;--card-background-color:#fff;--primary-text-color:#202124;--secondary-text-color:#62676f;--divider-color:#e1e4e8;background:#eee}dialog{padding:0;border:0;border-radius:16px;width:580px;max-width:100%;max-height:calc(100% - 48px)}header{padding:24px;font-size:20px}#content{padding:0 24px}footer{position:sticky;bottom:0;background:white;padding:16px 24px;display:flex;gap:16px;justify-content:flex-end}button{padding:12px;cursor:pointer}@media(max-width:600px){dialog{margin:0;width:100%;max-height:100%;height:100%;border-radius:0}header,#content{padding:16px}}</style></head><body><button id="mapping">Configure mappings</button><button id="bell">Configure Doorbell</button><dialog><header>Browser test panel</header><div id="content"></div><footer><button id="done">Back to panel settings</button></footer></dialog><script type="module">
import '/native_component_stubs.js';
import '/workspace-selector.js';
const hass={callWS:async (msg)=>{const r=await fetch('/api',{method:'POST',body:JSON.stringify(msg)});const d=await r.json();if(d.error)throw d.error;return d;},fetchWithAuth:async(path,options)=>fetch(path,options),connection:{subscribeEvents:async()=>()=>{}}};
const dialog=document.querySelector('dialog');
const open=(view)=>{dialog.style.width=view==='mapping'?'1024px':'580px';const field=document.createElement('ha-selector-dahoam_workspace');field.hass=hass;field.selector={dahoam_workspace:{profile_id:'p',view}};document.querySelector('#content').replaceChildren(field);dialog.showModal();};
document.querySelector('#mapping').onclick=()=>open('mapping');document.querySelector('#bell').onclick=()=>open('bell');
document.querySelector('#done').onclick=()=>{if(document.querySelector('ha-selector-dahoam_workspace').reportValidity()){dialog.close();document.querySelector('#content').replaceChildren();}};
window.testOpen=open;open(new URLSearchParams(location.search).get('view') || 'mapping');
</script></body></html>''','text/html')
    def do_DELETE(self):
        self.respond({})
    def do_POST(self):
        global changed,bell_desired,bell_status,bell_revision,bell_blocker
        raw=self.rfile.read(int(self.headers['Content-Length']))
        if self.path=='/api/file_upload':self.respond({'file_id':'test-upload'});return
        msg=json.loads(raw)
        if msg['type']=='dahoam/bell/get':
            routes=[] if bell_blocker else [{'uid':'1.7','name':'Front door <img src=x>','address':513,'fingerprint':'f'*64}]
            self.respond({'revision':bell_revision,'evidence':'ets','desired':bell_desired,'reported':None,'online':False,'status':bell_status,'routes':routes,'trigger_blocker':bell_blocker});return
        if msg['type']=='dahoam/bell/save':
            if msg['revision']!=bell_revision:self.respond({'error':{'message':'Doorbell settings changed. Refresh before saving.'}});return
            bell_desired=dict(msg['settings'],name='Front door',asset={'name':'selected.mp3','sha256':'a'*64,'size':123})
            bell_status='pending';bell_revision='saved';bell_saves.append(msg);self.respond({});return
        if msg['type']=='test/bell-saved':bell_status='saved';self.respond({});return
        if msg['type']=='test/bell-conflict':bell_revision='changed';self.respond({});return
        if msg['type']=='test/bell-blocker':bell_blocker=msg['blocker'];self.respond({});return
        if msg['type']=='test/bell-requests':self.respond(bell_saves);return
        if msg['type']=='media_source/browse_media':
            self.respond({'children':[{'title':'Chime <script>bad</script>','media_content_id':'media-source://media_source/local/chime.mp3','media_content_type':'audio/mpeg','can_play':True,'can_expand':False}]});return
        if msg['type']=='test/evidence':changed=True;self.respond({});return
        if msg['type']=='test/entry':self.respond(panel.entry.options);return
        if msg['type']=='dahoam/profiles':self.respond([{'profile_id':'p','name':'Browser test panel'}]);return
        try:
            ctx=current()
            if msg['type']=='dahoam/mapping/get':result=view(ctx,msg.get('revocations',[]))
            else:
                if msg['revision']!=ctx['revision']:raise WorkspaceError('The profile changed. Refresh before submitting.')
                result=apply_draft(hass,ctx,msg['proposals'],msg.get('revocations',[]))
            self.respond(result)
        except WorkspaceError as error:self.respond({'error':{'message':str(error)}})

if __name__=='__main__':
    server=ThreadingHTTPServer(('127.0.0.1',0),Handler);print(server.server_port,flush=True);server.serve_forever()
