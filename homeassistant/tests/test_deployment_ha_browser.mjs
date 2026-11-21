/* Real disposable HA UI; only loopback ADB refusal, never an owner's device. */
import {spawn} from 'node:child_process';
import {once} from 'node:events';
import {mkdir,readFile} from 'node:fs/promises';
import assert from 'node:assert/strict';
import path from 'node:path';
const {chromium}=await import(path.resolve(process.env.PLAYWRIGHT_MODULE));
const output='.local/companion/panel-installer';
await mkdir(output,{recursive:true});
const server=spawn('.local/companion/venv/bin/python',['-B','homeassistant/tests/workspace_ha_browser_server.py'],{stdio:['ignore','pipe','inherit']});
let browser,page;
try {
  const [ready]=await once(server.stdout,'data');
  const session=JSON.parse(await readFile(ready.toString().trim(),'utf8'));
  browser=await chromium.launch({executablePath:'/Applications/Google Chrome.app/Contents/MacOS/Google Chrome',headless:true});
  page=await browser.newPage({viewport:{width:1440,height:1050}}); page.setDefaultTimeout(20000);
  const errors=[];page.on('pageerror',error=>errors.push(error.message));
  await page.addInitScript(tokens=>localStorage.setItem('hassTokens',JSON.stringify(tokens)),session.tokens);
  await page.goto(session.url+'/config/integrations/integration/dahoam');
  await page.locator('ha-config-integration-page').waitFor();
  await page.getByRole('button',{name:'Confirm',exact:true}).click();
  await page.getByRole('button',{name:'Configure',exact:true}).click();
  const dialog=page.locator('dialog-data-entry-flow');
  await dialog.locator(`a[href="/dahoam/${session.entry_id}"]`).click();
  const settings=page.locator('dahoam-panel');
  await settings.getByRole('tab',{name:'Maintenance',exact:true}).click();
  const panel=settings.locator('dahoam-deployment-workspace');
  await panel.getByRole('status').filter({hasText:'No panel checked yet'}).waitFor();
  assert(await panel.getByRole('button',{name:'Install / update',exact:true}).isDisabled());
  await panel.getByLabel('Panel IP address or hostname').fill('host; reboot');
  await panel.getByRole('button',{name:'Check connection',exact:true}).click();
  await panel.getByRole('alert').filter({hasText:'without a URL or port'}).waitFor();
  await panel.getByLabel('Panel IP address or hostname').fill('127.0.0.1');
  await panel.getByLabel('ADB port').fill('1');
  await panel.getByRole('button',{name:'Check connection',exact:true}).click();
  await panel.getByRole('status').filter({hasText:'Connection check failed'}).waitFor();
  await panel.getByRole('alert').filter({hasText:'ADB connection failed'}).waitFor();
  // Polling keeps address edits intact, rather than replacing the form tree.
  await panel.getByLabel('Panel IP address or hostname').fill('draft.example.invalid');
  await panel.evaluate(element=>element.refresh());
  assert.equal(await panel.getByLabel('Panel IP address or hostname').inputValue(),'draft.example.invalid');
  // Progress view: running install, finished install in test mode, failed run.
  const t0=1700000000;
  await panel.evaluate((element,t0)=>{clearInterval(element.timer);element.addressDirty=false;element.receive({root_adb:true,payload_available:true,host:'panel.example.invalid',port:5555,
    action:'install',running:true,status:'handover',started:t0,now:t0+75,durations:{install:150},app_sha256:'a'.repeat(64),bundled_app:'b'.repeat(64),
    phases:[['connecting',t0],['transferring',t0+2],['preparing',t0+40],['handover',t0+55]]});},t0);
  await panel.getByText('Installing panel app',{exact:true}).waitFor();
  assert.equal(await panel.getByRole('progressbar').getAttribute('aria-valuenow'),'50');
  await panel.getByText('Step 4 of 7 · Handing over hardware',{exact:true}).waitFor();
  assert(/Elapsed 1:1\d · about 1:1\d left/.test(await panel.locator('#run-time').textContent()));
  assert.equal(await panel.locator('ul.phases li').count(),7);
  assert.equal(await panel.locator('ul.phases li.done').count(),3);
  await panel.locator('#build').getByText('Update available',{exact:true}).waitFor();
  await page.screenshot({path:output+'/ha-installation-progress.png'});
  await panel.evaluate((element,t0)=>element.receive({root_adb:true,payload_available:true,host:'panel.example.invalid',port:5555,
    action:'install',running:false,status:'installed_test_mode',mode:'test',started:t0,now:t0+160,durations:{install:160},app_sha256:'b'.repeat(64),bundled_app:'b'.repeat(64),
    phases:[['connecting',t0],['transferring',t0+2],['preparing',t0+40],['handover',t0+55],['installing',t0+70],['validating',t0+120],['installed_test_mode',t0+160]]}),t0);
  await panel.getByText('Installing panel app · done',{exact:true}).waitFor();
  await panel.locator('#build').getByText('Up to date',{exact:true}).waitFor();
  await panel.getByText(/Next: sign in on the panel and preview it in test mode/).waitFor();
  assert(await panel.locator('ha-button[data-action=activate]').evaluate(b=>b.appearance==='accent'));
  assert.equal(await panel.locator('#run-time').textContent(),'Took 2:40');
  await page.screenshot({path:output+'/ha-installation-test-mode.png'});
  await panel.evaluate((element,t0)=>element.receive({root_adb:true,payload_available:true,job:'a'.repeat(32),action:'install',running:false,status:'recovered',
    started:t0,now:t0+90,phases:[['connecting',t0],['transferring',t0+2],['installing',t0+50],['recovering',t0+60],['recovered',t0+90]]}),t0);
  await panel.getByText('Installing panel app · stopped',{exact:true}).waitFor();
  assert.equal(await panel.locator('ul.phases li.bad').count(),2);
  // Live case: polling missed the short "preparing" phase; it still appears in order, as passed.
  await panel.evaluate((element,t0)=>element.receive({root_adb:true,payload_available:true,action:'activate',running:true,status:'validating',
    started:t0,now:t0+40,phases:[['connecting',t0],['handover',t0+13],['validating',t0+32]]}),t0);
  assert.deepEqual(await panel.locator('ul.phases li').allTextContents().then(t=>t.map(x=>x.replace(/[✓○✕]|\d+:\d+/g,'').trim())),
    ['Connecting to the panel','Saving recovery information','Handing over hardware','Validating with commands suppressed','Panel app selected']);
  assert.equal(await panel.locator('ul.phases li.done').count(),3);
  await panel.getByText('Step 4 of 5 · Validating with commands suppressed',{exact:true}).waitFor();
  // Review/cancel each destructive action without sending a deployment request.
  await panel.evaluate(element=>{element.localError='';element.state={host:'checked.example.invalid',port:5556,root_adb:true,payload_available:true,status:'checked'};element.update();element.testCalls=[];const original=element.hass.callWS.bind(element.hass);element.hass={...element.hass,callWS:msg=>{element.testCalls.push(msg);return original(msg);}};clearInterval(element.timer);});
  await panel.getByLabel('Panel IP address or hostname').fill('unchecked.example.invalid');
  assert(await panel.getByRole('button',{name:'Install / update',exact:true}).isDisabled());
  await settings.getByRole('tab',{name:'Overview',exact:true}).click();
  await settings.locator('ha-dialog').getByRole('button',{name:'Discard',exact:true}).click();
  await settings.getByRole('heading',{name:'Setup',exact:true}).waitFor();
  await settings.getByRole('tab',{name:'Maintenance',exact:true}).click();
  assert.equal(await panel.getByLabel('Panel IP address or hostname').inputValue(),'checked.example.invalid');
  const prompts=[];
  const cancelPrompt=async()=>{const confirmation=panel.locator('ha-dialog');await confirmation.getByRole('button',{name:'Cancel',exact:true}).waitFor();prompts.push(await confirmation.locator('p').textContent());await confirmation.getByRole('button',{name:'Cancel',exact:true}).click();await confirmation.waitFor({state:'detached'});};
  for(const name of ['Install / update','Use gvs-hass-companion-app','Use gvs native app']){await panel.getByRole('button',{name,exact:true}).click();await cancelPrompt();}
  assert(prompts[0].startsWith('Install GVS Hass Companion'));
  // With the app installed, the same button runs an update that keeps the panel's mode.
  await panel.evaluate(element=>{element.state={...element.state,app_installed:true};element.update();});
  await panel.getByRole('button',{name:'Install / update',exact:true}).click();
  await cancelPrompt();
  assert(prompts.at(-1).startsWith('Update the panel app?') && prompts.at(-1).includes('becomes active again'));
  assert(prompts.every(prompt=>prompt.includes('checked.example.invalid, ADB port 5556')));
  assert.equal(await panel.evaluate(element=>element.testCalls.filter(msg=>msg.type==='dahoam/deployment/start').length),0);
  await page.screenshot({path:output+'/ha-installation-desktop.png'});
  await page.setViewportSize({width:390,height:844});
  assert((await panel.getByRole('button',{name:'Check connection',exact:true}).boundingBox()).y<844);
  await page.screenshot({path:output+'/ha-installation-mobile.png'});
  assert.equal(await page.evaluate(()=>document.documentElement.scrollWidth<=innerWidth),true);
  await settings.getByRole('tab',{name:'Overview',exact:true}).click();
  await settings.getByRole('heading',{name:'Setup',exact:true}).waitFor();
  assert.deepEqual(errors,[]);
  console.log('Real HA installation page passed: entry scope, address validation, refused ADB, stable draft, confirmation cancellation, desktop/mobile and return navigation.');
} catch(error) {
  if(page)await page.screenshot({path:output+'/ha-installation-failure.png'});
  throw error;
} finally { if(browser)await browser.close();server.kill(); }
