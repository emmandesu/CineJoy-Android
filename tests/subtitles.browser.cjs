// Local fixture only. No website account, API or streaming provider is contacted.
const {chromium}=require(process.env.PLAYWRIGHT_MODULE || 'playwright-core');
const fs=require('node:fs'),path=require('node:path'),assert=require('node:assert/strict');
const script=fs.readFileSync(path.join(__dirname,'../app/src/main/assets/android-subtitles.js'),'utf8');
const video=fs.readFileSync(path.join(__dirname,'fixtures/subtitle-test.webm'));
const vtt='WEBVTT\n\n00:00.000 --> 00:08.000\nSubtitle regression fixture\n';
(async()=>{
 const browser=await chromium.launch({headless:true,executablePath:process.env.CHROME_BIN,args:['--no-sandbox']});
 try {
  for(const patched of [false,true]) {
   const page=await browser.newPage();const errors=[];page.on('pageerror',e=>errors.push(e.message));let nativeRequests=0;
   await page.route('**/*',route=>{
    const u=route.request().url();
    if(u.endsWith('fixture.webm'))return route.fulfill({status:200,contentType:'video/webm',body:video});
    if(u.includes('subs.wing.st'))return route.fulfill({status:200,contentType:'text/vtt',headers:{'Access-Control-Allow-Origin':'*'},body:vtt});
    return route.fulfill({status:200,contentType:'text/html',body:'<!doctype html><video id="v" muted autoplay playsinline src="/fixture.webm"></video>'});
   });
   if(patched) {
    await page.exposeFunction('nativeSubtitle',()=>{nativeRequests++;return vtt;});
    await page.addInitScript(()=>{window.CineJoySubtitles={postMessage:raw=>{const q=JSON.parse(raw);window.nativeSubtitle().then(text=>window.CineJoySubtitles.onmessage({data:JSON.stringify({id:q.id,vtt:text})}));}};});
    await page.addInitScript(script);
   }
   await page.goto('https://cinejoy.pk/watch/movie/42');
   await page.waitForFunction(()=>document.querySelector('video').readyState>=2);
   await page.evaluate(()=>{window.originalVideo=document.querySelector('video');window.start=originalVideo.currentTime;window.reloads=0;originalVideo.addEventListener('loadstart',()=>window.reloads++);const t=document.createElement('track');t.id='captions';t.kind='subtitles';t.srclang='en';t.src='https://subs.wing.st/fixture.vtt';originalVideo.append(t);t.track.mode='showing';});
   await page.waitForFunction(()=>[2,3].includes(document.querySelector('track').readyState));
   const result=await page.evaluate(()=>({ready:document.querySelector('track').readyState,cues:document.querySelector('track').track.cues?.length||0,origin:document.querySelector('track').getAttribute('src'),same:window.originalVideo===document.querySelector('video'),reloads:window.reloads,cross:originalVideo.crossOrigin}));
   if(!patched){assert.equal(result.ready,3);console.log('PASS: unpatched cross-origin subtitle failure reproduced in Chromium');}
   else {assert.equal(result.ready,2);assert.equal(result.cues,1);assert.equal(result.same,true);assert.equal(result.reloads,0);assert.equal(result.cross,null);assert.match(result.origin,/^blob:https:\/\/cinejoy.pk\//);assert.equal(nativeRequests,1);await page.waitForFunction(()=>originalVideo.currentTime>window.start+.2);assert.deepEqual(errors,[]);console.log('PASS: patched subtitle cues loaded; same video continues without reload or crossOrigin changes');}
   await page.close();
  }
 }finally{await browser.close();}
})().catch(e=>{console.error(e);process.exit(1);});
