// CHROMIUM_EXECUTABLE=/path/to/chromium node menu.browser.cjs (requires Playwright)
const {chromium}=require('playwright'),fs=require('node:fs'),path=require('node:path'),assert=require('node:assert/strict');
(async()=>{
 const browser=await chromium.launch({headless:true,executablePath:process.env.CHROMIUM_EXECUTABLE,args:['--no-sandbox']});
 try{
  const page=await browser.newPage({viewport:{width:393,height:852},isMobile:true});
  const root=path.resolve(__dirname,'../app/src/main/assets/site');
  await page.route('**/*',async route=>{const u=new URL(route.request().url()),file=path.resolve(root,'.'+(u.pathname==='/'?'/index.html':u.pathname));if(u.hostname==='cinejoy.pk'&&file.startsWith(root+path.sep)&&fs.existsSync(file)&&fs.statSync(file).isFile())await route.fulfill({path:file,contentType:({'.html':'text/html','.js':'text/javascript','.css':'text/css','.svg':'image/svg+xml','.png':'image/png'})[path.extname(file)]||'application/octet-stream'});else await route.abort();});
  await page.addInitScript({content:'window.appToolsMessages=[];window.CineJoyNative={postMessage:value=>window.appToolsMessages.push(JSON.parse(value))};\n'+fs.readFileSync(path.resolve(__dirname,'../app/src/main/assets/android-site.js'),'utf8')});
  await page.goto('https://cinejoy.pk/',{waitUntil:'domcontentloaded'});
  const toggle=page.locator('button:has(svg.lucide-settings):not(.mobile-profile-menu button):not(.profile-portal-menu button)').last();await toggle.waitFor();await toggle.click();
  const menu=page.locator('.mobile-profile-menu');await menu.waitFor({state:'visible'});
  const entry=menu.locator('[data-emflo-menu-tools]');await entry.waitFor({state:'visible'});assert.equal(await entry.count(),1);
  const style=await entry.evaluate(e=>({bg:getComputedStyle(e).backgroundColor,selected:e.getAttribute('aria-current'),order:e.previousElementSibling.textContent.trim(),size:e.getBoundingClientRect(),menu:e.parentElement.getBoundingClientRect()}));
  assert.equal(style.bg,'rgba(0, 0, 0, 0)');assert.equal(style.selected,null);assert.equal(style.order,'Settings');assert.ok(style.size.bottom<=style.menu.bottom);assert.ok(style.size.height>=44);
  await entry.click();assert.equal(await page.evaluate(()=>appToolsMessages.filter(m=>m.type==='tools').length),1);
  await page.evaluate(()=>window.dispatchEvent(new Event('cinejoy-tools-closed')));assert.equal(await entry.evaluate(e=>e===document.activeElement),true);
  const downloads=menu.locator('[data-emflo-menu-downloads]');
  await downloads.waitFor({state:'visible'});
  assert.equal(await downloads.evaluate(e=>e.previousElementSibling.textContent.trim()),'App tools');
  assert.equal(await downloads.evaluate(e=>e.nextElementSibling.textContent.trim()),'Watch History');
  await downloads.click();
  assert.equal(await page.evaluate(()=>appToolsMessages.filter(m=>m.type==='downloads').length),1);
  assert.equal(await page.evaluate(()=>appToolsMessages.filter(m=>m.type==='download-intent').length),0);
  await page.evaluate(()=>window.dispatchEvent(new Event('cinejoy-downloads-closed')));
  assert.equal(await downloads.evaluate(e=>e===document.activeElement),true);
  await toggle.click();await toggle.click();await menu.waitFor({state:'visible'});await entry.waitFor({state:'visible'});assert.equal(await entry.count(),1);assert.equal(await downloads.count(),1);
  console.log('PASS: real bundled CineJoy menu, neutral entry styling, bounds, native action, focus return and portal recreation');
 }finally{await browser.close();}
})().catch(e=>{console.error(e);process.exit(1)});
