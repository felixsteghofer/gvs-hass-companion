import assert from 'node:assert/strict';
import {spawn} from 'node:child_process';
import {once} from 'node:events';
import {mkdir,mkdtemp,readFile,writeFile} from 'node:fs/promises';
import path from 'node:path';

const version=process.argv[2];
assert.match(version||'',/^\d+\.\d+\.\d+$/,'Pass a retained release version as X.Y.Z');
assert(process.env.PLAYWRIGHT_MODULE,'Set PLAYWRIGHT_MODULE to the retained Playwright module');
const base=path.resolve('.local/companion/first-run');
await mkdir(base,{recursive:true});
const output=await mkdtemp(path.join(base,`v${version}-`));
const config=path.join(output,'ha');
const playwright=path.resolve(process.env.PLAYWRIGHT_MODULE);
const {chromium}=await import(playwright);
const browser=await chromium.launch({executablePath:'/Applications/Google Chrome.app/Contents/MacOS/Google Chrome',headless:true});
let server,page,client,serverMode;
const errors=[], steps=[];
const delay=ms=>new Promise(resolve=>setTimeout(resolve,ms));

async function waitUntil(check,description) {
  for(let attempt=0;attempt<150;attempt++) {
    if(await check()) return;
    await delay(100);
  }
  throw Error('Timed out waiting for '+description);
}
async function start(mode) {
  serverMode=mode;
  server=spawn('.local/companion/venv/bin/python',['-B','homeassistant/tests/first_run_ha_server.py',config,mode,version],{stdio:['ignore','pipe','inherit']});
  let timeout;
  await Promise.race([
    new Promise(resolve=>{
      let startup='';
      server.stdout.on('data',data=>{startup+=data.toString();if(startup.includes('FIRST_RUN_READY'))resolve();});
    }),
    once(server,'exit').then(([code])=>{throw Error('Disposable HA exited before startup ('+code+')');}),
    new Promise((_,reject)=>{timeout=setTimeout(()=>reject(Error('Disposable HA startup timed out')),45000);}),
  ]).finally(()=>clearTimeout(timeout));
  const session=JSON.parse(await readFile(path.join(config,'session.json'),'utf8'));
  assert.equal(new URL(session.url).hostname,'127.0.0.1');
  await waitUntil(async()=>{
    try { return (await fetch(session.url+'/')).ok; } catch { return false; }
  },'the disposable HA HTTP listener');
  page=await browser.newPage({viewport:{width:1180,height:900}});
  page.setDefaultTimeout(15000);
  page.on('pageerror',error=>errors.push(error.message));
  await page.addInitScript(tokens=>localStorage.setItem('hassTokens',JSON.stringify(tokens)),session.tokens);
  return session;
}
async function stop(signal) {
  const process=server;
  server=null;
  if(process && process.exitCode===null && process.signalCode===null) {
    const exited=once(process,'exit');
    process.kill(signal);
    await exited;
  }
}
const callAdmin=request=>page.evaluate(request=>document.querySelector('home-assistant').hass.callWS(request),request);

class PanelSession {
  constructor(url) {
    this.socket=new WebSocket(url.replace('http:','ws:')+'/api/websocket');
    this.queue=[];
    this.socket.onmessage=event=>this.queue.push(JSON.parse(event.data));
    this.id=0;
  }
  send(message) { this.socket.send(JSON.stringify(message)); }
  async receive(match) {
    let index;
    await waitUntil(()=>{index=this.queue.findIndex(match);return index>=0;},'a panel WebSocket response');
    return this.queue.splice(index,1)[0];
  }
  async request(payload) {
    const id=++this.id;
    this.send({...payload,id});
    return await this.receive(msg=>msg.type==='result'&&msg.id===id);
  }
  async subscribe(profileId,inventory) {
    const result=await this.request({type:'dahoam/subscribe',profile_id:profileId,inventory});
    assert.equal(result.success,true);
    const update=await this.receive(msg=>msg.id===result.id&&msg.event?.kind==='snapshot');
    return {id:result.id,state:update.event.snapshot};
  }
  async close() { this.socket.close(); }
}

try {
  let session=await start('interrupt');
  const panel=()=>page.locator('dahoam-panel');
  const maintenance=()=>panel().locator('dahoam-deployment-workspace');
  const bell=()=>panel().locator('dahoam-bell-workspace');
  await page.goto(session.url+'/config/integrations/dashboard');
  await page.getByRole('button',{name:'Confirm',exact:true}).click();
  const card=page.locator('ha-integration-card,ha-config-flow-card').filter({hasText:'GVS device (192.0.2.50)'});
  await card.getByRole('button',{name:/Add|Configure/}).first().click();
  const form=page.locator('dialog-data-entry-flow');
  await form.getByText('GVS device found').waitFor();
  await form.getByRole('textbox',{name:/Panel name/}).fill('Fresh fixture S7');
  const optIn=form.locator('ha-selector-boolean');
  if(await optIn.count()) {
    await optIn.locator('ha-switch').click();
    await form.getByRole('button',{name:/^(Submit|Add)$/i}).click();
    await optIn.waitFor({state:'detached'});
  }
  await form.locator('ha-selector-select').last().waitFor();
  const account=form.locator('ha-selector-select').last();
  const dropdown=account.locator('ha-select');
  if(await dropdown.count()) await dropdown.click(); else await account.click();
  await page.getByText('Dedicated panel account',{exact:true}).click();
  await form.getByRole('button',{name:/^(Submit|Add)$/i}).click();
  const setupLink=form.getByRole('link',{name:'Panels page'});
  await setupLink.click();
  await panel().getByRole('heading',{name:'Panels'}).waitFor();
  await panel().getByRole('link',{name:/Fresh fixture S7/}).click();
  await panel().getByRole('heading',{name:'Install & update'}).waitFor();
  const profile=page.url().split('/')[4];
  assert(profile&&profile!=='undefined');
  let state=await callAdmin({type:'dahoam/page/get',profile_id:profile});
  assert.equal(state.account.user_id,session.owner_id);
  const ownerId=session.owner_id;
  assert.equal(state.inventory.count,0);
  assert.equal(state.inventory.pending,null);
  assert.equal(state.entities,0);
  steps.push('Created a fresh profile from the DHCP discovery dialog with a dedicated non-admin account.');
  await maintenance().getByRole('button',{name:'Check connection',exact:true}).click();
  await waitUntil(async()=>{
    const files=await Promise.all([
      readFile(path.join(config,'.storage','core.config_entries'),'utf8').catch(()=>null),
      readFile(path.join(config,'.storage','dahoam.deployment'),'utf8').catch(()=>null),
      readFile(path.join(config,'check-reached-adb'),'utf8').catch(()=>null),
    ]);
    return files[0]?.includes(profile)&&files[2]!==null&&JSON.parse(files[1]||'{}').data?.panels?.[profile]?.running===true;
  },'the saved profile and an in-flight connection check at the simulated ADB boundary');
  await page.screenshot({path:path.join(output,'check-in-flight.png')});
  await page.close(); page=null;
  await stop('SIGKILL');
  steps.push('Stopped HA while Check connection was running and restarted against the same HA storage.');

  session=await start('retry');
  assert.equal(session.owner_id,ownerId);
  await page.goto(session.url+'/dahoam/'+profile+'/maintenance');
  await maintenance().getByRole('alert').filter({hasText:'Run Check connection again.'}).waitFor();
  assert(await maintenance().getByRole('button',{name:'Reconnect to installation'}).isDisabled());
  assert.equal(await maintenance().getByLabel('Panel IP address or hostname').inputValue(),'192.0.2.50');
  await page.screenshot({path:path.join(output,'retry-after-restart.png')});
  await maintenance().getByRole('button',{name:'Check connection',exact:true}).click();
  await maintenance().getByRole('status').filter({hasText:'Compatible panel.'}).waitFor();
  assert.equal((await callAdmin({type:'dahoam/deployment/get',profile_id:profile})).job,null);
  await maintenance().getByRole('button',{name:'Install / update',exact:true}).click();
  await maintenance().locator('ha-dialog').getByRole('button',{name:'Continue',exact:true}).click();
  await maintenance().getByRole('status').filter({hasText:'Installed in test mode.'}).waitFor();
  steps.push('Retried the interrupted check from Maintenance and completed simulated installation in test mode.');

  await panel().getByRole('tab',{name:'Doorbell',exact:true}).click();
  await bell().getByText(/Connect the panel and select this profile/).waitFor();
  assert(await bell().getByRole('button',{name:'Upload audio file'}).isDisabled());
  await page.screenshot({path:path.join(output,'doorbell-inventory-missing.png')});
  client=new PanelSession(session.url);
  await client.receive(msg=>msg.type==='auth_required');
  client.send({type:'auth',access_token:session.panel_token});
  await client.receive(msg=>msg.type==='auth_ok');
  const available=await client.request({type:'dahoam/profiles'});
  assert.deepEqual(available.result.map(p=>p.profile_id),[profile]);
  const inventory={'1.1':{title:'Test',ofun:'2'}};
  let subscription=await client.subscribe(profile,inventory);
  assert.equal(subscription.state.mapping_status,'s7_channels_missing');
  assert.deepEqual(subscription.state.knx_channels,[]);
  state=await callAdmin({type:'dahoam/page/get',profile_id:profile});
  assert.equal(state.inventory.count,0);
  assert(state.inventory.pending?.revision);
  const denied=await client.request({type:'dahoam/page/inventory_approve',profile_id:profile,revision:state.inventory.pending.revision});
  assert.equal(denied.error.code,'unauthorized');
  await bell().getByText(/approve the panel’s reported KNX inventory/).waitFor();
  await bell().getByRole('status').filter({hasText:'Doorbell receiver offline.'}).waitFor();
  await panel().locator('#conn').getByText('Connected',{exact:true}).waitFor();
  await page.screenshot({path:path.join(output,'doorbell-inventory-pending.png')});
  // Pause periodic polls so only the approval callback can unlock the picker.
  await bell().evaluate(editor=>clearTimeout(editor.timer));
  await bell().getByRole('button',{name:'Open KNX settings'}).click();
  await panel().getByRole('heading',{name:'Reported KNX inventory'}).waitFor();
  await panel().getByText('Review reported objects',{exact:true}).click();
  await panel().locator('#inventory li').getByText(/1\.1 · Test/).waitFor();
  await panel().getByRole('button',{name:'Approve KNX inventory'}).click();
  await panel().getByRole('status').filter({hasText:'KNX inventory approved'}).waitFor();
  await waitUntil(()=>bell().locator('#route').evaluate(picker=>!picker.disabled),
    'inventory approval to refresh the Doorbell picker with periodic polls paused');
  await bell().evaluate(editor=>clearTimeout(editor.timer));
  await client.receive(msg=>msg.id===subscription.id&&msg.event?.kind==='invalidate');
  await client.request({type:'unsubscribe_events',subscription:subscription.id});
  subscription=await client.subscribe(profile,inventory);
  assert.equal(subscription.state.mapping_status,'ready');
  assert.deepEqual(subscription.state.knx_channels.map(c=>[c.uid,c.receive_addresses]),[['1.1',[2]]]);
  steps.push('Verified non-admin inventory submission, rejected self-approval, and confirmed administrator approval enabled the KNX route.');

  const mapping=panel().locator('dahoam-mapping-workspace');
  await mapping.locator('[data-uid="1.1"].object ha-checkbox').click();
  await mapping.getByRole('button',{name:'Submit mappings (1)',exact:true}).click();
  await mapping.getByRole('status').filter({hasText:'1 mapping approved'}).waitFor();
  await client.receive(msg=>msg.id===subscription.id&&msg.event?.kind==='invalidate');
  await client.request({type:'unsubscribe_events',subscription:subscription.id});
  subscription=await client.subscribe(profile,inventory);
  assert.deepEqual(subscription.state.entities.map(e=>e.entity_id),['light.fixture_light']);
  assert.deepEqual(subscription.state.mappings.map(m=>[m.entity_id,m.uid]),[['light.fixture_light','1.1']]);
  steps.push('Approved the exact mapping and verified the non-admin panel received the automatically added HA entity and its mapping.');

  await panel().getByRole('tab',{name:'Doorbell',exact:true}).click();
  const bellState=await callAdmin({type:'dahoam/bell/get',profile_id:profile});
  assert.equal(bellState.trigger_blocker,null);
  assert.deepEqual(bellState.routes.map(r=>[r.uid,r.address]),[['1.1',2]]);
  assert.equal(bellState.status,'unmanaged');
  await waitUntil(()=>bell().evaluate((editor,evidence)=>
    editor.data?.evidence===evidence&&!editor.shadowRoot.getElementById('route').disabled,bellState.evidence),
    'returning to Doorbell to load fresh mapping evidence with periodic polls paused');
  await bell().locator('#route').click();
  await bell().getByText(/Test · 0\/0\/2 · 1\.1/).click();
  await bell().locator('#file').setInputFiles(path.join(config,'media','Fixture chime.wav'));
  await bell().locator('#enabled').click();
  await bell().getByRole('button',{name:'Save to panel',exact:true}).click();
  await bell().getByRole('status').filter({hasText:'waiting for the panel to save'}).waitFor();
  const saved=await callAdmin({type:'dahoam/bell/get',profile_id:profile});
  assert.equal(saved.status,'pending');
  assert.equal(saved.desired.uid,'1.1');
  assert.equal(saved.desired.asset.name,'Fixture chime.wav');
  assert.equal(saved.desired.enabled,true);
  await page.screenshot({path:path.join(output,'doorbell-pending.png')});
  steps.push('Selected the eligible Doorbell trigger and saved a synthetic sound in HA. It is pending delivery to the panel.');

  // Favorites badges: typing an alias must enable Save while the field still has focus, and the alias reaches the panel.
  await callAdmin({type:'dahoam/page/badges',profile_id:profile,badges:['light.fixture_light']});
  await page.goto(session.url+'/dahoam/'+profile+'/display');
  const alias=panel().locator('[data-alias="0"]');
  await alias.waitFor();
  await alias.locator('input').fill('Licht');
  const saveBadges=panel().locator('#save-badges');
  await waitUntil(()=>saveBadges.evaluate(button=>!button.disabled),'Save enabled while the alias field keeps focus');
  await saveBadges.click();
  await waitUntil(async()=>(await callAdmin({type:'dahoam/page/get',profile_id:profile})).badges?.[0]?.name==='Licht','the alias saved');
  await client.request({type:'unsubscribe_events',subscription:subscription.id});
  subscription=await client.subscribe(profile,inventory);
  assert.deepEqual(subscription.state.badges,[{entity_id:'light.fixture_light',name:'Licht'}]);
  await page.screenshot({path:path.join(output,'badges.png')});
  steps.push('Typed a badge alias, saved it without leaving the field, and verified the panel profile carries it.');
  assert.deepEqual(errors,[]);
  await writeFile(path.join(output,'summary.json'),JSON.stringify({
    version,result:'passed',steps,scope:'Disposable HA, synthetic ETS/KNX and ADB, simulated non-admin panel WebSocket. No panel sound playback or physical operation.'
  },null,2)+'\n');
  console.log(JSON.stringify({output,steps},null,2));
} catch(error) {
  if(page) await page.screenshot({path:path.join(output,'failure.png')}).catch(()=>{});
  console.log('Artifacts:',output,'Completed checks:',JSON.stringify(steps));
  throw error;
} finally {
  if(client)await client.close();
  await browser.close();
  await stop(serverMode==='interrupt'?'SIGKILL':'SIGTERM');
}
