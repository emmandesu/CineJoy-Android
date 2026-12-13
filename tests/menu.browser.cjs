// CHROMIUM_EXECUTABLE=/path/to/chromium node tests/menu.browser.cjs (requires Playwright)
const {chromium}=require('playwright'),fs=require('node:fs'),path=require('node:path'),assert=require('node:assert/strict');
const root=path.resolve(__dirname,'../app/src/main/assets/site');
const adapter=fs.readFileSync(path.resolve(__dirname,'../app/src/main/assets/android-site.js'),'utf8');

async function check(browser,width,height){
 const page=await browser.newPage({viewport:{width,height},isMobile:true,hasTouch:true,serviceWorkers:'block'});
 page.setDefaultTimeout(5000);
 await page.addLocatorHandler(page.locator('button.notice-close'),async close=>close.click());
 await page.route('**/*',async route=>{
   const u=new URL(route.request().url()),file=path.resolve(root,'.'+(u.pathname==='/'?'/index.html':u.pathname));
   if(u.hostname==='cinejoy.pk'&&file.startsWith(root+path.sep)&&fs.existsSync(file)&&fs.statSync(file).isFile())
     await route.fulfill({path:file});
   else await route.abort();
 });
 await page.addInitScript({content:'window.appToolsMessages=[];window.CineJoyNative={postMessage:value=>window.appToolsMessages.push(JSON.parse(value))};\n'+adapter});
 await page.goto('https://cinejoy.pk/',{waitUntil:'domcontentloaded'});
 const toggle=page.locator('button[aria-label="You"]:visible,button[aria-label="Settings"]:visible').last();
 await toggle.click();
 const menu=page.locator('[role="dialog"][aria-label="You"]:visible, .menu-list:visible').last();
 await menu.waitFor();
 const compact=await menu.getAttribute('aria-label')==='You';
 if(width<500)assert.ok(compact);
 if(compact){
   const bar=menu.locator('.bar');
   assert.deepEqual(await bar.locator('button').allTextContents().then(v=>v.map(s=>s.trim())),
     ['History','Calendar','Shorts','Settings','App tools','Downloads']);
   assert.ok(await menu.getByText('Notifications',{exact:true}).count());
   const sizes=await bar.locator('button').evaluateAll(buttons=>buttons.map(b=>{
     const box=b.getBoundingClientRect(),label=b.querySelector('span');
     return [Math.round(box.width),box.height,getComputedStyle(label).fontSize,label.scrollWidth<=label.clientWidth];
   }));
   for(const size of sizes){assert.deepEqual(size,sizes[0]);assert.ok(size[1]>=44&&size[3]);}
 }
 for(const [action,previous] of [['tools','Settings'],['downloads','App tools']]){
   const entry=menu.locator('[data-emflo-menu-'+action+']');
   await entry.waitFor();
   assert.equal(await entry.count(),1);
   assert.equal(await entry.evaluate(e=>e.previousElementSibling.textContent.trim()),previous);
   assert.equal(await entry.getAttribute('aria-current'),null);
   await entry.tap();
   assert.equal(await page.evaluate(action=>appToolsMessages.filter(m=>m.type===action).length,action),1);
   await page.evaluate(action=>window.dispatchEvent(new Event('cinejoy-'+action+'-closed')),action);
   assert.equal(await entry.evaluate(e=>e===document.activeElement),true);
 }
 assert.equal(await page.evaluate(()=>appToolsMessages.filter(m=>m.type==='download-intent').length),0);
 if(compact)await menu.getByRole('button',{name:'Close'}).click();
 else await toggle.click();
 await menu.waitFor({state:'hidden'});
 await toggle.click();await menu.waitFor();
 for(const action of ['tools','downloads'])assert.equal(await menu.locator('[data-emflo-menu-'+action+']').count(),1);
 console.log('PASS',width,height,compact?'You sheet':'desktop profile menu');
 await page.close();
}
(async()=>{
 const browser=await chromium.launch({headless:true,executablePath:process.env.CHROMIUM_EXECUTABLE,args:['--no-sandbox']});
 try{for(const [w,h] of [[320,568],[393,852],[852,393],[1200,840]])await check(browser,w,h);}
 finally{await browser.close();}
})().catch(e=>{console.error(e);process.exit(1)});
