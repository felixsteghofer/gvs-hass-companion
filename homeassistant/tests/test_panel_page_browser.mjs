/* Real HA frontend: the Dahoam panel page with synthetic data on a loopback HA only. */
import {spawn} from 'node:child_process';
import {once} from 'node:events';
import {mkdir,readFile} from 'node:fs/promises';
import assert from 'node:assert/strict';
import path from 'node:path';

const {chromium}=await import(path.resolve(process.env.PLAYWRIGHT_MODULE));
const output='.local/companion/panel-page';
await mkdir(output,{recursive:true});
const server=spawn('.local/companion/venv/bin/python',['-B','homeassistant/tests/workspace_ha_browser_server.py'],{stdio:['ignore','pipe','inherit'],env:{...process.env,DAHOAM_TEST_DISCOVERY:'1'}});
let browser,page;const errors=[];
try {
  const [ready]=await Promise.race([once(server.stdout,'data'),once(server,'exit').then(([code])=>{throw new Error(`Isolated HA exited before startup (${code})`);})]);
  const session=JSON.parse(await readFile(ready.toString().trim(),'utf8'));
  browser=await chromium.launch({executablePath:'/Applications/Google Chrome.app/Contents/MacOS/Google Chrome',headless:true});
  page=await browser.newPage({viewport:{width:1440,height:1000}}); page.setDefaultTimeout(20000);
  page.on('pageerror',error=>errors.push(error.message));page.on('console',m=>{if(m.type()==='error')errors.push('console: '+m.text());});
  await page.addInitScript(tokens=>localStorage.setItem('hassTokens',JSON.stringify(tokens)),session.tokens);
  // The device page links to the panel page.
  await page.goto(session.url+'/config/integrations/integration/dahoam');
  await page.locator('ha-config-integration-page').waitFor();
  await page.getByRole('button',{name:'Confirm',exact:true}).click();
  // Configure exposes only a link to this panel, without duplicate editors.
  await page.getByRole('button',{name:'Configure',exact:true}).click();
  const dialog=page.locator('dialog-data-entry-flow');
  const settingsLink=dialog.locator(`a[href="/dahoam/${session.entry_id}"]`);
  await settingsLink.waitFor();
  await page.screenshot({path:output+'/configure-link.png'});
  assert.equal(await dialog.locator('ha-selector, ha-formfield').count(),0);
  await dialog.getByRole('button',{name:'Close',exact:true}).last().click();
  await dialog.waitFor({state:'hidden'});
  await page.getByRole('button',{name:'Configure',exact:true}).click();
  await settingsLink.click();
  await page.waitForURL(`**/dahoam/${session.entry_id}`);
  await page.locator('dahoam-panel').getByRole('heading',{name:'Setup'}).waitFor();
  const deviceId=await page.evaluate(()=>Object.values(document.querySelector('home-assistant').hass.devices).find(d=>d.identifiers.some(i=>i[0]==='dahoam')).id);
  await page.goto(session.url+'/config/devices/device/'+deviceId);
  const link=page.locator(`a[href="/dahoam/${session.entry_id}"]`).first();
  await link.waitFor();
  await link.click();
  await page.waitForURL(`**/dahoam/${session.entry_id}`);
  const root=page.locator('dahoam-panel');
  await root.getByRole('heading',{name:'Setup'}).waitFor();
  assert.equal(await root.locator('h1').textContent(),'Hall panel');
  const items=await root.locator('ol.checklist li strong').allTextContents();
  assert(items.some(t=>t.startsWith('Choose what the panel shows')) && items.some(t=>t.startsWith('Review KNX mappings')));
  await root.getByRole('progressbar',{name:'Setup progress'}).waitFor();
  // The native ha-card host must preserve separate label, value and detail rows.
  // Generic card/grid rules once overrode the stat flex layout and ran the text together.
  const originalOverview=await root.evaluate(e=>structuredClone(e.state));
  await root.evaluate(e=>{
    e.state={...e.state,connected:true,entities:126,command_mode:"test",receivers:{audio:true,leds:true,camera:true,bell:true},
      receiver_readiness:{audio:true,leds:false,camera:false,bell:true},
      deployment:{...e.state.deployment,mode:'active',app_sha256:'d'.repeat(64),bundled_app:'d'.repeat(64)},
      mapping:{...e.state.mapping,status:'ready',approved:14,ready:0,attention:6}};
    e.render();
  });
  await root.getByText('Panel app selected as Home',{exact:true}).first().waitFor();
  await root.getByText('Test mode · commands suppressed',{exact:true}).waitFor();
  await root.locator('.receivers li').filter({hasText:'Camera'}).getByText('Connected · unavailable',{exact:true}).waitFor();
  for(const width of [1440,960,640,390]) {
    await page.setViewportSize({width,height:1000});
    const layout=await root.locator('ha-card.stat').evaluateAll(cards=>cards.map(card=>{
      const [label,value,detail]=[card.querySelector('.label'),card.querySelector('strong'),card.querySelector('small')].map(e=>e.getBoundingClientRect());
      const bounds=card.getBoundingClientRect();
      return {stacked:value.top>=label.bottom+3 && detail.top>=value.bottom+3,
        aligned:Math.abs(label.left-value.left)<1 && Math.abs(value.left-detail.left)<1,
        contained:label.left>=bounds.left && detail.right<=bounds.right && card.scrollWidth<=card.clientWidth+1};
    }));
    assert.equal(layout.length,4);
    assert(layout.every(card=>card.stacked && card.aligned && card.contained),`Overview text layout at ${width}px: ${JSON.stringify(layout)}`);
    await page.screenshot({path:output+`/overview-stacked-${width}.png`});
  }
  await page.setViewportSize({width:1440,height:1000});
  await root.evaluate((e,state)=>{e.state=state;e.render();},originalOverview);
  await page.screenshot({path:output+'/overview-desktop.png'});
  // Show on panel: HA's own target picker and card editor load inside the page.
  await root.getByRole('tab',{name:'Show on panel'}).click();
  await page.waitForURL(`**/dahoam/${session.entry_id}/display`);
  await root.locator('ha-selector').first().waitFor();
  await root.getByText('Living lights',{exact:true}).waitFor();
  await root.getByRole('button',{name:'Edit',exact:true}).first().click();
  await root.locator('#form > ha-form').waitFor();
  await root.getByText('Advanced: KNX relative dimming').waitFor();
  await page.screenshot({path:output+'/display-desktop.png'});
  const form=root.locator('#form > ha-form');
  await form.evaluate(e=>e.dispatchEvent(new CustomEvent('value-changed',{
    detail:{value:{...e.data,name:'Living lights updated'}},bubbles:true,composed:true})));
  await root.getByRole('button',{name:'Save card',exact:true}).click();
  await root.getByRole('status').filter({hasText:'Custom card saved.'}).waitFor();
  await root.getByText('Living lights updated',{exact:true}).waitFor();
  // Calendars have their own tab; add/edit opens a dialog, so nothing needs scrolling.
  await root.getByRole('tab',{name:'Calendar'}).click();
  await page.waitForURL(`**/dahoam/${session.entry_id}/calendar`);
  await root.getByText('No calendars yet').waitFor();
  const holidays=root.locator('#holidays');
  assert.equal(await holidays.locator('ha-switch').count(),4);
  assert.ok(await holidays.locator('ha-switch').evaluateAll(nodes=>nodes.every(el=>el.disabled)));
  assert.ok(await holidays.locator('[data-holiday-preview]').evaluateAll(nodes=>nodes.length===4&&nodes.every(el=>el.disabled)));
  const calendarDialog=root.locator('ha-dialog');
  const setCalendar=value=>calendarDialog.locator('ha-form').evaluate((e,value)=>e.dispatchEvent(new CustomEvent('value-changed',{
    detail:{value:{...e.data,...value}},bubbles:true,composed:true})),value);
  await root.getByRole('button',{name:'Add calendar',exact:true}).click();
  await calendarDialog.locator('ha-form').waitFor();
  await page.screenshot({path:output+'/calendar-dialog.png'});
  await setCalendar({entity_id:'calendar.holidays',default:true});
  await calendarDialog.getByRole('button',{name:'Add',exact:true}).click();
  await calendarDialog.getByText('can’t take new events',{exact:false}).waitFor();
  await setCalendar({default:false});
  await calendarDialog.getByRole('button',{name:'Add',exact:true}).click();
  await root.getByRole('status').filter({hasText:'Calendar added.'}).waitFor();
  await calendarDialog.waitFor({state:'detached'});
  await root.locator('#calendar-default').getByText('None of these calendars accepts new events',{exact:false}).waitFor();
  await root.getByRole('button',{name:'Add calendar',exact:true}).click();
  await calendarDialog.locator('ha-form').waitFor();
  assert.equal(await calendarDialog.locator('ha-form').evaluate(e=>e.data.default),true);
  await setCalendar({entity_id:'calendar.family',color:'rose'});
  await calendarDialog.getByRole('button',{name:'Add',exact:true}).click();
  await calendarDialog.waitFor({state:'detached'});
  await root.getByText('Default for new events',{exact:true}).waitFor();
  await root.getByText('Holidays',{exact:true}).waitFor();
  await root.locator('#calendars').getByText('read-only',{exact:false}).waitFor();
  await root.locator('#add-birthday').click();
  await calendarDialog.locator('ha-form').waitFor();
  await setCalendar({name:'Lea',theme:'teddy'});
  await calendarDialog.getByRole('button',{name:'Add',exact:true}).click();
  await calendarDialog.waitFor({state:'detached'});
  const birthdays=root.locator('#birthdays');
  await birthdays.getByText('Teddy and balloons').waitFor();
  await birthdays.getByText('Edit').click();
  await setCalendar({theme:'fireworks'});
  await calendarDialog.getByRole('button',{name:'Save',exact:true}).click();
  await calendarDialog.waitFor({state:'detached'});
  await birthdays.getByText('Fireworks').waitFor();
  await birthdays.getByRole('button',{name:'Preview',exact:true}).click();
  await root.getByText('Panel offline. Open the panel app and try again.',{exact:false}).waitFor();
  await birthdays.getByText('Fireworks').waitFor();
  // The default picker offers only calendars that accept events and can clear the default.
  const picker=root.locator('#default-select');
  assert.deepEqual(await picker.evaluate(e=>e.options.map(o=>o.label)),['None · the panel only shows events','Family']);
  await page.screenshot({path:output+'/calendars-desktop.png'});
  await picker.evaluate(e=>e.dispatchEvent(new CustomEvent('selected',{detail:{value:''},bubbles:true,composed:true})));
  await root.getByRole('status').filter({hasText:'no longer creates events'}).waitFor();
  assert.equal(await root.getByText('Default for new events',{exact:true}).count(),0);
  // Shopping list: one HA to-do list; lists that can't be edited are refused.
  await root.getByRole('tab',{name:'Shopping list'}).click();
  await page.waitForURL(`**/dahoam/${session.entry_id}/shopping`);
  await root.getByText('No list chosen',{exact:false}).waitFor();
  const listPicker=root.locator('#shopping-picker > ha-selector');
  await listPicker.waitFor();
  const pick=value=>listPicker.evaluate((e,value)=>e.dispatchEvent(new CustomEvent('value-changed',{detail:{value},bubbles:true,composed:true})),value);
  await pick('todo.readonly');
  await root.locator('#shopping-save').click();
  await root.locator('#shopping-error').getByText('adding items and checking them off',{exact:false}).waitFor();
  await pick('todo.groceries');
  await root.locator('#shopping-save').click();
  await root.getByRole('status').filter({hasText:'Shopping list saved.'}).waitFor();
  await root.locator('#shopping-status').getByText('Groceries',{exact:true}).waitFor();
  await root.locator('#shopping-status').getByText('3 open',{exact:false}).waitFor();
  await page.screenshot({path:output+'/shopping-desktop.png'});
  await root.getByRole('tab',{name:'Show on panel'}).click();
  await page.waitForURL(`**/dahoam/${session.entry_id}/display`);
  // Entity target edits use the same page and survive reloading.
  const target=root.locator('#targets > ha-selector');
  await root.evaluate(e=>{
    const hass=e.hass;
    let fail=true;
    e._hass={...hass,callWS:request=>{
      if (fail && request.type==='dahoam/page/targets') { fail=false; return Promise.reject(Error('Simulated target save failure')); }
      return hass.callWS(request);
    }};
  });
  await target.evaluate(e=>{
    e.value={entity_id:['light.test']};
    e.dispatchEvent(new CustomEvent('value-changed',{detail:{value:e.value},bubbles:true,composed:true}));
  });
  await root.locator('#save-targets').click();
  await root.locator('#target-error').getByText('Simulated target save failure').waitFor();
  assert.deepEqual(await target.evaluate(e=>e.value),{entity_id:['light.test']});
  await root.locator('#save-targets').click();
  await root.getByRole('status').filter({hasText:'Panel content saved.'}).waitFor();
  await page.reload();
  await root.getByText('Living lights updated',{exact:true}).waitFor();
  await root.locator('#targets > ha-selector').waitFor();
  assert.deepEqual(await root.locator('#targets > ha-selector').evaluate(e=>e.value),{entity_id:['light.test']});
  // KNX: project and S7 status plus the embedded mapping editor.
  await root.getByRole('tab',{name:'KNX'}).click();
  await root.getByRole('heading',{name:'ETS project'}).waitFor();
  await root.locator('dahoam-mapping-workspace').getByRole('button',{name:'All 5',exact:true}).waitFor();
  await page.screenshot({path:output+'/knx-desktop.png'});
  // Doorbell and maintenance reuse the existing editors.
  await root.getByRole('tab',{name:'Doorbell'}).click();
  const bell=root.locator('dahoam-bell-workspace');
  await bell.getByText(/No eligible receive object was found/).waitFor();
  assert(await bell.getByRole('button',{name:'Upload audio file'}).isDisabled());
  assert(await bell.locator('#media-picker').evaluate(picker=>picker.disabled));
  assert(await bell.getByRole('button',{name:'Save to panel'}).isDisabled());
  await page.screenshot({path:output+'/doorbell-trigger-blocked.png'});
  await bell.getByRole('button',{name:'Open KNX settings'}).click();
  await page.waitForURL('**/knx');
  await root.getByRole('tab',{name:'Doorbell'}).click();
  await root.getByRole('tab',{name:'Maintenance'}).click();
  await root.locator('dahoam-deployment-workspace').getByRole('button',{name:'Check connection',exact:true}).waitFor();
  await root.getByRole('heading',{name:'Panel access'}).waitFor();
  await root.getByText('Administrators and Synthetic panel account',{exact:true}).waitFor();
  assert(await root.locator('#account').isHidden());
  await root.getByText('Allow a non-admin panel login',{exact:true}).click();
  await root.locator('#account').waitFor({state:'visible'});
  assert(await root.getByRole('button',{name:'Save access',exact:true}).isDisabled());
  await root.getByText('Allow a non-admin panel login',{exact:true}).click();
  await root.getByRole('heading',{name:'Panel settings'}).waitFor();
  await root.getByText('Unavailable while the panel is offline.',{exact:true}).waitFor();
  assert((await root.locator('#device-link').getAttribute('href')).startsWith('/config/devices/device/'));
  // Back/forward follow the tab route.
  await page.goBack(); await root.locator('dahoam-bell-workspace').waitFor({state:'visible'});
  await page.setViewportSize({width:390,height:844});
  await root.getByRole('tab',{name:'Overview'}).click();
  await root.getByRole('heading',{name:'Setup'}).waitFor();
  await page.screenshot({path:output+'/overview-mobile.png',fullPage:true});
  // Narrow screens get HA's own menu button, which opens the sidebar.
  const menu=root.locator('ha-menu-button');
  await menu.waitFor();
  await menu.click();
  await page.locator('ha-sidebar').getByText('Settings').first().waitFor({state:'visible'});
  await page.keyboard.press('Escape');
  assert.equal(await page.evaluate(()=>document.documentElement.scrollWidth<=innerWidth),true);
  // Not in the sidebar; admin-only.
  assert.equal(await page.evaluate(()=>document.querySelector('home-assistant').hass.panels['dahoam'].title),null);
  assert.equal(await page.evaluate(()=>document.querySelector('home-assistant').hass.panels['dahoam'].require_admin),true);
  // /dahoam lists every panel with its setup progress.
  await page.setViewportSize({width:1440,height:1000});
  await page.goto(session.url+'/dahoam');
  await root.getByRole('heading',{name:'Panels'}).waitFor();
  await root.getByRole('progressbar',{name:'Setup of Hall panel'}).waitFor();
  await root.getByText(/Next: /).first().waitFor();
  await page.screenshot({path:output+'/list-desktop.png'});
  // DHCP discovery: a GVS-block MAC appears as a discovered panel with its address.
  await page.goto(session.url+'/config/integrations/dashboard');
  const found=page.getByText('GVS device (192.0.2.50)').first();
  await found.waitFor();
  await page.screenshot({path:output+'/discovered.png'});
  await page.locator('ha-integration-card, ha-config-flow-card').filter({hasText:'GVS device (192.0.2.50)'}).getByRole('button',{name:/Add|Configure/}).first().click();
  const confirm=page.locator('dialog-data-entry-flow');
  await confirm.getByText('GVS device found').waitFor();
  await confirm.getByText('192.0.2.50').waitFor();
  await page.screenshot({path:output+'/discovery-confirm.png'});
  await confirm.getByRole('textbox',{name:/Panel name/}).fill('Opt-in fixture');
  await confirm.locator('ha-selector-boolean ha-switch').click();
  await confirm.getByRole('button',{name:/^(Submit|Add)$/i}).click();
  await confirm.locator('ha-selector-boolean').waitFor({state:'detached'});
  await confirm.locator('ha-selector-select ha-select').click();
  await page.getByText('Synthetic panel account',{exact:true}).click();
  await confirm.getByRole('button',{name:/^(Submit|Add)$/i}).click();
  await confirm.getByRole('link',{name:'Panels page'}).click();
  await root.getByRole('link',{name:/Opt-in fixture/}).waitFor();
  assert(await page.evaluate(async()=>{
    const hass=document.querySelector('home-assistant').hass;
    const panels=await hass.callWS({type:'dahoam/page/list'});
    const {profile_id}=panels.find(panel=>panel.title==='Opt-in fixture');
    const panel=await hass.callWS({type:'dahoam/page/get',profile_id});
    return panel.account.non_admin&&panel.account.name==='Synthetic panel account';
  }));

  // A designated non-admin can report inventory on the existing app protocol,
  // but only an administrator can approve the exact report.
  const reportTitle='Reported <img src=x>';
  const report=await page.evaluate(({id,token,title})=>new Promise((resolve,reject)=>{
    const socket=new WebSocket('ws://'+location.host+'/api/websocket');
    const timeout=setTimeout(()=>{socket.close();reject(Error('Panel subscription timed out'));},5000);
    socket.onerror=()=>{clearTimeout(timeout);reject(Error('Panel socket failed'));};
    socket.onmessage=event=>{
      const data=JSON.parse(event.data);
      if(data.type==='auth_required') socket.send(JSON.stringify({type:'auth',access_token:token}));
      if(data.type==='auth_ok') socket.send(JSON.stringify({type:'dahoam/subscribe',id:1,profile_id:id,inventory:{'1.1':{title,ofun:'2'}}}));
      if(data.type==='event'&&data.event.kind==='snapshot') socket.send(JSON.stringify({
        type:'dahoam/page/inventory_approve',id:2,profile_id:id,revision:'not-an-admin'}));
      if(data.type==='result'&&data.id===2) {clearTimeout(timeout);socket.close();resolve(data);}
    };
  }),{id:session.entry_id,token:session.panel_token,title:reportTitle});
  assert.equal(report.success,false);
  assert.equal(report.error.code,'unauthorized');
  await page.goto(session.url+'/dahoam/'+session.entry_id+'/knx');
  await root.getByRole('heading',{name:'Reported KNX inventory'}).waitFor();
  await root.getByText('Review reported objects').click();
  await root.getByText(reportTitle,{exact:false}).waitFor();
  assert.equal(await root.locator('#inventory img').count(),0);
  assert.equal(await root.evaluate(e=>e.state.inventory.count),5);
  await page.screenshot({path:output+'/inventory-commissioning.png'});
  await root.getByRole('button',{name:'Approve KNX inventory'}).click();
  await root.getByRole('status').filter({hasText:'KNX inventory approved.'}).waitFor();
  await root.getByRole('heading',{name:'Reported KNX inventory'}).waitFor({state:'hidden'});
  await page.reload();
  await root.getByRole('heading',{name:'ETS project'}).waitFor();
  assert.deepEqual(await root.evaluate(e=>e.state.inventory),{count:1,pending:null});
  await root.getByRole('tab',{name:'Calendar'}).click();
  await birthdays.getByText('Fireworks').waitFor();
  // A connected panel confirms the saved rule over its existing profile stream.
  await page.evaluate(({profile_id,token})=>new Promise((resolve,reject)=>{
    const socket=new WebSocket('ws://'+location.host+'/api/websocket');
    const send=message=>socket.send(JSON.stringify(message));
    let previewId=8;
    window.previewedHolidays=[];
    const values={'display.screensaver':false,holiday_preview:true,birthday_preview:true,sip_editor:true,
      'display.holiday_christmas':true,'display.holiday_new_year_eve':true,
      'display.holiday_new_year':false,'display.holiday_easter':true};
    const timeout=setTimeout(()=>{socket.close();reject(Error('Preview setup timed out'));},5000);
    socket.onmessage=event=>{
      const data=JSON.parse(event.data);
      if(data.type==='auth_required') send({type:'auth',access_token:token});
      if(data.type==='auth_ok') send({type:'dahoam/subscribe',id:1,profile_id});
      if(data.event?.kind==='snapshot') send({type:'dahoam/settings/sync',id:2,profile_id,subscription:1,
        values});
      if(data.event?.kind==='settings') send({type:'dahoam/settings/sync',id:7,profile_id,subscription:1,values});
      if(data.type==='result'&&data.id===7) {
        window.holidayChange=data.result.desired;
        Object.assign(values,data.result.desired);
        send({type:'dahoam/settings/sync',id:8,profile_id,subscription:1,values});
      }
      if(data.type==='result'&&data.id===2&&data.success) send({type:'dahoam/shopping/watch',id:3,profile_id,subscription:1});
      if(data.type==='result'&&data.id===3&&data.success) {clearTimeout(timeout);resolve();}
      if(data.event?.kind==='birthday_preview') {
        const {request,name,theme}=data.event;
        send({type:'dahoam/birthday/result',id:4,profile_id,subscription:1,request,
          shown:name==='Lea'&&theme==='fireworks'&&data.id===1});
      }
      if(data.event?.kind==='holiday_preview') {
        const {holiday,request}=data.event;
        window.previewedHolidays.push(holiday);
        send({type:'dahoam/birthday/result',id:++previewId,profile_id,subscription:1,request,shown:true});
      }
      if(data.event?.kind==='sip') {
        const {request,config}=data.event;
        const account={enabled:false,register:true,name:'',domain:'',username:'',auth_user:'',realm:'',proxy:'',
          port:5060,transport:'UDP',expires:600,has_password:false};
        const result={revision:'first',enabled:false,local_port:5060,local_tls_port:5061,stun:'',ice:false,accounts:[account,account]};
        if(config) {
          if(config.accounts[0].domain!=='sip.example.invalid'||config.accounts[0].password!=='synthetic') throw Error('Wrong SIP draft');
          result.accounts[0]={...account,domain:config.accounts[0].domain,has_password:true};
        }
        send({type:'dahoam/sip/result',id:config?14:13,profile_id,subscription:1,request,result});
      }
      if(data.type==='result'&&data.id===14) socket.close();
    };
  }),{profile_id:session.entry_id,token:session.panel_token});
  await birthdays.getByRole('button',{name:'Preview',exact:true}).click();
  await root.getByRole('status').filter({hasText:'Birthday preview started on the panel.'}).waitFor();
  await page.screenshot({path:output+'/birthday-preview.png'});
  const switches=holidays.locator('ha-switch');
  assert.deepEqual(await switches.evaluateAll(nodes=>nodes.map(el=>el.checked)),[true,true,false,true]);
  await holidays.locator('[data-holiday="new_year_eve"]').click();
  await page.waitForFunction(()=>window.holidayChange);
  assert.deepEqual(await page.evaluate(()=>window.holidayChange),{'display.holiday_new_year_eve':false});
  await root.evaluate(el=>el.refresh());
  assert.deepEqual(await switches.evaluateAll(nodes=>nodes.map(el=>el.checked)),[true,false,false,true]);
  const expected=['christmas','new_year_eve','new_year','easter'];
  for (const id of expected) {
    const button=holidays.locator(`[data-holiday-preview="${id}"]`);
    const name=(await button.getAttribute('aria-label')).slice('Preview '.length);
    await button.click();
    await root.getByRole('status').filter({hasText:name+' preview started on the panel.'}).waitFor();
  }
  assert.deepEqual(await page.evaluate(()=>window.previewedHolidays),expected);
  assert.deepEqual(await switches.evaluateAll(nodes=>nodes.map(el=>el.checked)),[true,false,false,true]);
  await holidays.screenshot({path:output+'/holiday-settings.png'});
  await page.setViewportSize({width:390,height:844});
  await holidays.screenshot({path:output+'/holiday-mobile.png'});
  assert.ok(await holidays.evaluate(el=>el.scrollWidth<=el.clientWidth));
  await page.setViewportSize({width:1440,height:1000});
  await root.getByRole('tab',{name:'SIP',exact:true}).click();
  const sip=root.locator('dahoam-sip-workspace');
  await sip.locator('ha-input[aria-label="Domain or registrar"] input').first().fill('sip.example.invalid');
  await sip.locator('ha-input[aria-label="Password"] input').first().fill('synthetic');
  await sip.getByRole('button',{name:'Save SIP settings'}).click();
  await sip.getByText(/SIP settings saved on the panel/).waitFor();
  assert.equal(await sip.locator('ha-input[aria-label="New password"] input').inputValue(),'');
  assert.deepEqual(errors,[]);
  console.log('Real HA panel page passed: Configure and device-page links, overview checklist, native target/card saving and reload, KNX, doorbell, maintenance, tab history, mobile with HA menu button, admin-only, panels list, DHCP discovery, and permission-checked KNX inventory approval.');
} catch(error) {
  if(page)await page.screenshot({path:output+'/failure.png'});
  console.error('Page errors:', JSON.stringify(errors));
  throw error;
} finally { if(browser)await browser.close();server.kill(); }
