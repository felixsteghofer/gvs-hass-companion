/* Real HA panel editors, synthetic data, loopback server only. */
import {spawn} from 'node:child_process';
import {once} from 'node:events';
import {mkdir,readFile} from 'node:fs/promises';
import assert from 'node:assert/strict';
import path from 'node:path';

const {chromium}=await import(path.resolve(process.env.PLAYWRIGHT_MODULE));
const output='.local/companion/integration-ui';
await mkdir(output,{recursive:true});
const server=spawn('.local/companion/venv/bin/python',['-B','homeassistant/tests/workspace_ha_browser_server.py'],{stdio:['ignore','pipe','inherit'],env:{...process.env,DAHOAM_TEST_BELL_ROUTE:'1'}});
let browser,page;
try {
  const [ready]=await Promise.race([
    once(server.stdout,'data'),
    once(server,'exit').then(([code])=>{throw new Error(`Isolated HA exited before startup (${code})`);}),
  ]);
  const session=JSON.parse(await readFile(ready.toString().trim(),'utf8'));
  browser=await chromium.launch({executablePath:'/Applications/Google Chrome.app/Contents/MacOS/Google Chrome',headless:true});
  page=await browser.newPage({viewport:{width:1440,height:1050}});
  page.setDefaultTimeout(15000);
  const errors=[];page.on('pageerror',error=>errors.push(error.message));
  await page.addInitScript(()=>{window.testRejections=[];window.addEventListener('unhandledrejection',event=>window.testRejections.push(event.reason));});
  await page.addInitScript(tokens=>localStorage.setItem('hassTokens',JSON.stringify(tokens)),session.tokens);
  const url=session.url+'/config/integrations/integration/dahoam';
  await page.goto(url);
  await page.locator('ha-config-integration-page').waitFor();
  // Only this disposable instance needs its first loopback HTTP settings confirmed.
  await page.getByRole('button',{name:'Confirm',exact:true}).click();
  assert.equal(await page.evaluate(()=>!!document.querySelector('home-assistant').hass.panels['dahoam-mapping']),false);
  await page.getByRole('button',{name:'Configure',exact:true}).click();
  const dialog=page.locator('dialog-data-entry-flow');
  await dialog.locator(`a[href="/dahoam/${session.entry_id}"]`).click();
  const settings=page.locator('dahoam-panel');
  await settings.getByRole('tab',{name:'KNX',exact:true}).click();
  const mapping=settings.locator('dahoam-mapping-workspace');
  await mapping.getByRole('button',{name:'All 5',exact:true}).waitFor();
  assert.equal(await mapping.evaluate(e=>e.profileId),session.entry_id);
  assert(await mapping.locator('#object-picker').isHidden());
  assert.equal(await mapping.locator('.object').count(),1);
  assert.equal(await mapping.locator('[data-review]').count(),5);
  await mapping.locator('[data-uid="1.1"].object ha-checkbox').click();

  await settings.getByRole('tab',{name:'Doorbell',exact:true}).click();
  await settings.locator('ha-dialog').getByRole('button',{name:'Cancel',exact:true}).click();
  await settings.locator('ha-dialog').waitFor({state:'detached'});
  assert(page.url().endsWith('/knx'));
  assert(await mapping.locator('[data-uid="1.1"].object').getByRole('checkbox').isChecked());
  await settings.getByRole('tab',{name:'Doorbell',exact:true}).click();
  await settings.locator('ha-dialog').getByRole('button',{name:'Discard',exact:true}).click();
  await page.waitForURL('**/doorbell');
  await settings.getByRole('tab',{name:'KNX',exact:true}).click();
  await mapping.getByRole('button',{name:'Submit mappings (0)',exact:true}).waitFor();
  await mapping.locator('[data-uid="1.1"].object ha-checkbox').click();
  await mapping.getByRole('button',{name:'Submit mappings (1)',exact:true}).click();
  await mapping.getByRole('status').filter({hasText:'1 mapping approved'}).waitFor();
  await mapping.getByRole('button',{name:'Approved in HA 2',exact:true}).waitFor();
  await page.screenshot({path:output+'/ha-mapping-desktop.png'});
  await page.setViewportSize({width:390,height:844});
  await page.screenshot({path:output+'/ha-mapping-mobile.png'});
  assert.equal(await page.evaluate(()=>document.documentElement.scrollWidth<=innerWidth),true);
  await settings.getByRole('tab',{name:'Doorbell',exact:true}).click();
  const bell=settings.locator('dahoam-bell-workspace');
  await bell.getByRole('status').filter({hasText:'Not yet managed'}).waitFor();
  // The real native HA picker owns dialog loading, filtering and navigation.
  const picker=bell.locator('ha-selector-media');
  await picker.getByRole('button',{name:'Pick media',exact:true}).click();
  const mediaDialog=page.locator('dialog-media-player-browse');
  await mediaDialog.locator('.title').filter({hasText:'Bells'}).waitFor();
  for(const name of ['Chime.mp3','Bell.wav','Bell.ogg','Bell.m4a','Bell.aac','Bell.flac'])
    await mediaDialog.locator('.title').filter({hasText:name}).waitFor();
  for(const name of ['Video.mp4','Picture.jpg','Unsupported.aiff'])
    assert.equal(await mediaDialog.locator('.title').filter({hasText:name}).count(),0);
  // Status polling must keep the native picker's callback attached.
  await bell.evaluate(e=>e.load());
  assert.equal(await mediaDialog.evaluate(e=>e._params.action),'pick');
  assert.equal(await mediaDialog.evaluate(e=>e._params.navigateIds[0].media_content_id),'media-source://media_source');
  await page.setViewportSize({width:1440,height:1050});
  await page.screenshot({animations:'disabled',path:output+'/ha-bell-picker-desktop.png'});
  await page.setViewportSize({width:390,height:844});
  await page.screenshot({animations:'disabled',path:output+'/ha-bell-picker-mobile.png'});
  await mediaDialog.locator('.title').filter({hasText:'Bells'}).click();
  await mediaDialog.locator('.title').filter({hasText:'Nested.mp3'}).waitFor();
  await mediaDialog.getByRole('button',{name:'Back',exact:true}).click();
  await mediaDialog.locator('.title').filter({hasText:'Chime.mp3'}).click();
  await mediaDialog.waitFor({state:'hidden'});
  await bell.locator('#sound').getByText('Chime.mp3',{exact:true}).waitFor();
  // Reopening and cancelling must preserve the pending selection.
  await picker.getByRole('button',{name:'Chime.mp3',exact:true}).click();
  await mediaDialog.locator('.title').filter({hasText:'Bells'}).waitFor();
  assert.equal(await mediaDialog.getByRole('button',{name:'Back',exact:true}).count(),0);
  await mediaDialog.getByRole('button',{name:'Close',exact:true}).click();
  assert.equal(await bell.locator('#sound').textContent(),'Chime.mp3');
  await page.screenshot({path:output+'/ha-bell-media-mobile.png'});
  await bell.locator('#volume').evaluate(e=>{e.value=25;e.dispatchEvent(new Event('input',{bubbles:true}));});

  await settings.getByRole('tab',{name:'Show on panel',exact:true}).click();
  await settings.locator('ha-dialog').getByRole('button',{name:'Cancel',exact:true}).click();
  await settings.locator('ha-dialog').waitFor({state:'detached'});
  assert(page.url().endsWith('/doorbell'));
  assert.equal(await bell.locator('#volume').evaluate(e=>String(e.value)),'25');
  await page.screenshot({path:output+'/ha-bell-mobile.png'});
  await settings.getByRole('tab',{name:'Show on panel',exact:true}).click();
  await settings.locator('ha-dialog').getByRole('button',{name:'Discard',exact:true}).click();
  await page.waitForURL('**/display');
  await settings.getByRole('tab',{name:'Doorbell',exact:true}).click();
  await bell.locator('#sound').getByText('No sound selected',{exact:true}).waitFor();
  assert.equal(await bell.locator('#volume').evaluate(e=>String(e.value)),'50');
  await settings.getByRole('tab',{name:'Show on panel',exact:true}).click();
  await settings.locator('ha-selector-target').waitFor();
  await page.setViewportSize({width:1440,height:1050});
  assert.equal(await settings.locator('ha-selector-target').count(),1);
  await settings.getByText('Living lights',{exact:true}).waitFor();
  await settings.getByRole('button',{name:'Edit',exact:true}).first().click();
  await settings.getByText('Advanced: KNX relative dimming',{exact:true}).waitFor();
  await page.screenshot({animations:'disabled',path:output+'/ha-card-edit.png'});
  await settings.getByRole('button',{name:'Cancel',exact:true}).click();
  assert.deepEqual(errors,[],JSON.stringify(await page.evaluate(()=>window.testRejections)));
  console.log('Real HA panel editors passed: Configure link, scoped mapping submit, tab draft guards, Doorbell media picker, native target picker, custom-card editor and mobile.');
} catch(error) {
  if(page)await page.screenshot({path:output+'/ha-failure.png'}).catch(()=>{});
  throw error;
} finally {
  await browser?.close();
  if(server.exitCode===null) { const stopped=once(server,'exit');server.kill();await stopped; }
}
