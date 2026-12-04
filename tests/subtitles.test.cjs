const {test}=require('node:test');
const assert=require('node:assert/strict');
const fs=require('node:fs');
const {JSDOM}=require('jsdom');
const script=fs.readFileSync(require('node:path').join(__dirname,'../app/src/main/assets/android-subtitles.js'),'utf8');
function setup(path='/watch/movie/42') {
 const dom=new JSDOM('<video id="player" src="https://media.example/movie.mp4"></video>',{url:'https://cinejoy.pk'+path,runScripts:'outside-only'});
 const w=dom.window,messages=[],created=[],revoked=[];let seq=0;
 const modes=new WeakMap();Object.defineProperty(w.HTMLTrackElement.prototype,'track',{get(){if(!modes.has(this))modes.set(this,{mode:'disabled'});return modes.get(this);}});
 w.URL.createObjectURL=blob=>{const url='blob:https://cinejoy.pk/'+(++seq);created.push({url,blob});return url;};w.URL.revokeObjectURL=url=>revoked.push(url);
 w.CineJoySubtitles={postMessage:raw=>messages.push(JSON.parse(raw))};w.eval(script);
 const add=(url,mode='showing')=>{const t=w.document.createElement('track');t.track.mode=mode;t.src=url;w.document.querySelector('video').append(t);return t;};
 const reply=(index,text='WEBVTT\n\n00:00.000 --> 00:03.000\nHello\n')=>w.CineJoySubtitles.onmessage({data:JSON.stringify({id:messages[index].id,vtt:text})});
 return {w,messages,created,revoked,add,reply,close:()=>{w.dispatchEvent(new w.Event('pagehide'));w.close();}};
}
const turn=()=>new Promise(resolve=>setImmediate(resolve));
test('selected external captions become same-origin blobs without touching video or player',async()=>{
 const h=setup();try {const video=h.w.document.querySelector('video'),src=video.src;const t=h.add('https://subs.wing.st/test.vtt');await turn();assert.equal(t.getAttribute('src'),null);assert.equal(h.messages.length,1);h.reply(0);assert.match(t.getAttribute('src'),/^blob:https:\/\/cinejoy.pk\//);assert.equal(t.src,'https://subs.wing.st/test.vtt');assert.equal(t.track.mode,'showing');assert.equal(video.src,src);assert.equal(video.crossOrigin,null);}finally{h.close();}
});
test('dormant subtitles do not download; selecting them starts one request',async()=>{
 const h=setup();try {const t=h.add('https://vidapi.cloud/sub.vtt','disabled');await turn();assert.equal(h.messages.length,0);t.track.mode='hidden';await new Promise(r=>setTimeout(r,550));assert.equal(h.messages.length,1);}finally{h.close();}
});
test('attribute path, late-created tracks and simultaneous selections share a request',async()=>{
 const h=setup();try {const a=h.add('https://subs.wing.st/shared.vtt');const b=h.add('https://subs.wing.st/shared.vtt');b.setAttribute('SRC','https://subs.wing.st/shared.vtt');await turn();assert.equal(h.messages.length,1);h.reply(0);assert.match(a.getAttribute('src'),/^blob:/);assert.match(b.getAttribute('src'),/^blob:/);assert.notEqual(a.getAttribute('src'),b.getAttribute('src'));}finally{h.close();}
});
test('source switch drops stale response and releases replaced blobs',async()=>{
 const h=setup();try {const t=h.add('https://subs.wing.st/old.vtt');await turn();t.src='https://subs.wing.st/new.vtt';await turn();h.reply(0);assert.equal(t.getAttribute('src'),null);h.reply(1);const blob=t.getAttribute('src');t.src='https://cinejoy.pk/local.vtt';assert.deepEqual(h.revoked,[blob]);assert.equal(t.src,'https://cinejoy.pk/local.vtt');}finally{h.close();}
});
test('failures are bounded, retry loop is suppressed, and next queued track progresses',async()=>{
 const h=setup();try {for(let i=0;i<4;i++)h.add('https://subs.wing.st/'+i+'.vtt');await turn();assert.equal(h.messages.length,2);h.w.CineJoySubtitles.onmessage({data:JSON.stringify({id:h.messages[0].id,error:'Provider HTTP 503'})});await turn();assert.equal(h.messages.length,3);await new Promise(r=>setTimeout(r,550));assert.equal(h.messages.length,3);assert.equal(h.created.length,0);}finally{h.close();}
});
test('external origins, credentials, ports, non-player pages and blob tracks are untouched',async()=>{
 for(const path of ['/watch/movie/42','/settings']) {const h=setup(path);try {for(const url of ['http://subs.wing.st/s.vtt','https://subs.wing.st.evil.example/s.vtt','https://user:pass@subs.wing.st/s.vtt','https://subs.wing.st:8443/s.vtt','blob:https://cinejoy.pk/existing']){const t=h.add(url);assert.equal(t.getAttribute('src'),url);}if(path==='/settings')h.add('https://subs.wing.st/s.vtt');await turn();assert.equal(h.messages.length,0);}finally{h.close();}}
});
test('removed track cannot be populated by a stale reply; installed only once',async()=>{
 const h=setup();try {const first=h.w.Element.prototype.setAttribute;h.w.eval(script);assert.equal(first,h.w.Element.prototype.setAttribute);const t=h.add('https://subs.wing.st/sub.vtt');await turn();t.remove();await turn();h.reply(0);assert.equal(h.created.length,0);}finally{h.close();}
});
test('track assigned before asynchronous insertion keeps its pending URL',async()=>{
 const h=setup();try {const t=h.w.document.createElement('track');t.track.mode='showing';t.src='https://subs.wing.st/late.vtt';await turn();h.w.document.querySelector('video').append(t);await turn();assert.equal(h.messages.length,1);h.reply(0);assert.match(t.getAttribute('src'),/^blob:/);}finally{h.close();}
});
test('provider failure notifies the existing player handler once',async()=>{
 const h=setup();try {const t=h.add('https://subs.wing.st/fail.vtt');let errors=0;t.addEventListener('error',()=>errors++);await turn();h.w.CineJoySubtitles.onmessage({data:JSON.stringify({id:h.messages[0].id,error:'Provider HTTP 502'})});assert.equal(errors,1);await new Promise(r=>setTimeout(r,550));assert.equal(errors,1);assert.equal(h.messages.length,1);}finally{h.close();}
});
