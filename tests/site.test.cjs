const {test}=require('node:test');
const assert=require('node:assert/strict');
const fs=require('node:fs');
const {JSDOM}=require('jsdom');
const script=fs.readFileSync(__dirname+'/../app/src/main/assets/android-site.js','utf8');
function fixture(url='https://cinejoy.pk/watch/movie/1465063',bridge=true,fetch){
 const dom=new JSDOM('<!doctype html><html><head></head><body><div class="player-root"><video src="https://media.example/test.mp4"></video><div id="subtitles">Subtitles</div><div id="controls"><button aria-label="Picture in Picture"><svg><path></path></svg></button><button aria-label="Pause"></button></div></div><footer></footer></body></html>',{url,runScripts:'outside-only'});
 const w=dom.window,listeners={},messages=[],opened=[];const original=w.addEventListener.bind(w);
 w.open=(...args)=>{opened.push(args);return {closed:false};};
 w.addEventListener=(type,fn,opts)=>{(listeners[type]??=[]).push(fn);original(type,fn,opts);};
 if(fetch)w.fetch=fetch;
 if(bridge)w.CineJoyNative={postMessage:v=>messages.push(JSON.parse(v))};
 const v=w.document.querySelector('video');Object.defineProperties(v,{readyState:{value:4,configurable:true},videoWidth:{value:1920},videoHeight:{value:804}});v.currentTime=154;
 let paused=0,played=0,loaded=0;v.pause=()=>paused++;v.play=()=>{played++;return Promise.resolve();};v.load=()=>loaded++;
 w.eval(script);w.document.dispatchEvent(new w.Event("DOMContentLoaded"));
 function click(target=w.document.querySelector('path'),trusted=true){const e={target,isTrusted:trusted,prevented:false,stopped:false,preventDefault(){this.prevented=true},stopImmediatePropagation(){this.stopped=true}};(listeners.click||[]).forEach(f=>f(e));return e;}
 return {dom,w,v,messages,opened,listeners,click,counts:()=>({paused,played,loaded}),close:()=>{w.dispatchEvent(new w.Event('pagehide'));w.close();}};
}
test('PiP is hidden while normal playback and other controls remain unchanged',()=>{
 const f=fixture();try{assert.equal(f.w.document.pictureInPictureEnabled,false);assert.equal(f.v.disablePictureInPicture,true);assert.equal(f.w.document.querySelector('[aria-label="Picture in Picture"]').hidden,true);assert.equal(f.w.document.querySelector('[aria-label="Pause"]').hidden,false);assert.equal(f.v.currentTime,154);assert.deepEqual(f.counts(),{paused:0,played:0,loaded:0});assert.equal(f.messages.some(x=>x.type==='enter'),false);}finally{f.close();}
});
test('new player controls also hide only PiP',async()=>{
 const f=fixture();try{const b=f.w.document.createElement('button');b.textContent='PiP';f.v.parentElement.append(b);await new Promise(r=>setTimeout(r,0));assert.equal(b.hidden,true);assert.equal(f.w.document.querySelector('#subtitles').hidden,false);}finally{f.close();}
});
test('wrong origin and missing bridge are unchanged',()=>{
 for(const [url,bridge] of [['https://evil.example/watch/movie/1',true],['https://cinejoy.pk.evil.example/watch/movie/1',true],['http://cinejoy.pk/watch/movie/1',true],['https://cinejoy.pk/watch/movie/1',false]]){
 const f=fixture(url,bridge);try{assert.equal(f.w.document.querySelector('[aria-label="Picture in Picture"]').hidden,false);assert.equal(f.messages.length,0);}finally{f.close();}}
});
test('footer tools opens the native menu and keeps author credit',()=>{
 const f=fixture();try{f.w.document.querySelector('footer button').click();assert.equal(f.messages.some(x=>x.type==='tools'),true);assert.match(f.w.document.querySelector('footer').textContent,/EMFLO/);}finally{f.close();}
});
test('native menus get the effective Settings palette, including custom edits and Default',async()=>{
 const f=fixture('https://cinejoy.pk/settings');
 try{
  const root=f.w.document.documentElement;
  root.setAttribute('data-theme','blue');
  root.style.setProperty('--theme-root-bg','#18223a');
  root.style.setProperty('--theme-global-accentA','#68a');
  f.w.document.querySelector('footer button').click();
  assert.deepEqual(f.messages.slice(-2),[
   {type:'theme',themed:true,glass:true,accent:'#6688aa',background:'#18223a'},
   {type:'tools'}
  ]);
  root.setAttribute('data-theme','custom');
  root.setAttribute('data-theme-glass','off');
  root.style.setProperty('--theme-global-accentA','#f178b6');
  await new Promise(r=>setTimeout(r,0));
  assert.deepEqual(f.messages.at(-1),{type:'theme',themed:true,glass:false,accent:'#f178b6',background:'#18223a'});
  root.style.setProperty('--theme-global-accentA','#79cda6');
  await new Promise(r=>setTimeout(r,0));
  assert.equal(f.messages.at(-1).accent,'#79cda6');
  root.setAttribute('data-theme','default');
  root.removeAttribute('data-theme-glass');
  await new Promise(r=>setTimeout(r,0));
  assert.deepEqual(f.messages.at(-1),{type:'theme',themed:false,glass:true,accent:null,background:null});
 }finally{f.close();}
});
test('one installation; full HTTPS download URL survives while credentials/unsafe schemes stay out of native',()=>{
 const f=fixture();try{f.w.eval(script);assert.equal(f.listeners.click.length,1);
 const a=f.w.document.createElement('a');a.setAttribute('download','Movie.mkv');a.href='https://files.example/movie.mkv?signature=sample&part=1';f.w.document.body.append(a);assert.equal(f.click(a).stopped,true);assert.deepEqual(f.messages.find(x=>x.type==='download'),{type:'download',url:a.href,name:'Movie.mkv'});
 const before=f.messages.filter(x=>x.type==='download').length;for(const u of ['javascript:alert(1)','file:///sdcard/a','https://user:password@files.example/file.mp4','http://files.example/file.mp4']){a.href=u;f.click(a);}assert.equal(f.messages.filter(x=>x.type==='download').length,before);
 }finally{f.close();}
});
test('download button window.open is handed to Android; unrelated window.open is unchanged',()=>{
 const f=fixture();try{const b=f.w.document.createElement('button');b.setAttribute('aria-label','Download');f.w.document.body.append(b);f.click(b);assert.equal(f.w.open('https://files.example/film.mp4'),null);assert.equal(f.messages.find(x=>x.type==='download').url,'https://files.example/film.mp4');}finally{f.close();}
});
test('explicit HTTPS external anchors use native confirmation; site navigation and modal taps remain website-owned',()=>{
 const f=fixture();try{
 const a=f.w.document.createElement('a');a.href='https://example.com/page?token=private';a.innerHTML='<span>Visit</span>';f.w.document.body.append(a);
 const click=f.click(a.firstChild);assert.equal(click.prevented,true);assert.equal(click.stopped,true);
 assert.deepEqual(f.messages.find(x=>x.type==='external-link'),{type:'external-link',url:a.href});
 a.href='https://cinejoy.pk/movie/123';assert.equal(f.click(a).prevented,false);
 assert.equal(f.click(f.w.document.querySelector('[aria-label="Pause"]')).prevented,false);
 const before=f.messages.length;f.click(a,false);assert.equal(f.messages.length,before);
 assert.deepEqual(f.counts(),{paused:0,played:0,loaded:0});
 }finally{f.close();}
});
test('Play tap cancels old download intent and does not misroute a following popup as a download',()=>{
 const f=fixture();try{
 const b=f.w.document.createElement('button');b.textContent='Download';f.w.document.body.append(b);f.click(b);
 f.click(f.w.document.querySelector('[aria-label="Pause"]'));
 assert.ok(f.messages.some(x=>x.type==='download-intent'&&x.active===false));
 f.w.open('https://ads.example/pop');assert.equal(f.messages.some(x=>x.type==='download'),false);
 assert.equal(f.opened.length,1);assert.equal(f.messages.find(x=>x.type==='popup-attempt').url,'https://ads.example/pop');
 }finally{f.close();}
});
test('empty popup placeholders are observed but never converted to fake download URLs',()=>{
 const f=fixture();try{
 const b=f.w.document.createElement('button');b.textContent='Download';f.w.document.body.append(b);f.click(b);
 for(const url of [undefined,'','about:blank#placeholder','blob:https://cinejoy.pk/id'])f.w.open(url);
 assert.equal(f.messages.some(x=>x.type==='download'),false);assert.equal(f.opened.length,4);
 }finally{f.close();}
});
test('unsafe external links do not enter the explicit-link bridge',()=>{
 const f=fixture();try{
 const a=f.w.document.createElement('a');f.w.document.body.append(a);
 for(const url of ['intent://app/#Intent;end','http://example.com','https://user:password@example.com','https://example.com:8443/']){a.href=url;f.click(a);}
 assert.equal(f.messages.some(x=>x.type==='external-link'),false);
 }finally{f.close();}
});

test('App tools integrates beside Settings exactly once without selected styling',async()=>{
 const f=fixture('https://cinejoy.pk/');try{
 const menu=f.w.document.createElement('div');menu.innerHTML='<div><span>Guest</span></div><a class="active selected bg-white" href="/settings" aria-current="page">Settings</a><a href="/continue-watching">Watch History</a><a href="/shorts">Shorts</a>';f.w.document.body.append(menu);await new Promise(r=>setTimeout(r,0));
 let entry=menu.querySelector('[data-emflo-menu-tools]');assert.ok(entry);assert.equal(entry.textContent,'App tools');assert.equal(entry.previousElementSibling.textContent,'Settings');assert.equal(entry.className,'');assert.equal(entry.getAttribute('aria-current'),null);assert.equal(entry.style.background,'transparent');assert.equal(entry.type,'button');
 entry.click();assert.equal(f.messages.filter(m=>m.type==='tools').length,1);f.w.dispatchEvent(new f.w.Event('cinejoy-tools-closed'));assert.equal(f.w.document.activeElement,entry);
 menu.append(f.w.document.createElement('span'));await new Promise(r=>setTimeout(r,0));assert.equal(menu.querySelectorAll('[data-emflo-menu-tools]').length,1);
 }finally{f.close();}
});
test('SPA menu replacement reinserts App tools but unrelated Settings content stays untouched',async()=>{
 const f=fixture('https://cinejoy.pk/');try{
 const article=f.w.document.createElement('article');article.innerHTML='<h1>Settings</h1><button>Settings</button><p>Watch History and Shorts are available in the menu.</p>';f.w.document.body.append(article);
 const menu=f.w.document.createElement('ul');const rows='<li><a href="/settings">Settings</a></li><li><a>Watch History</a></li><li><a>Shorts</a></li>';menu.innerHTML=rows;f.w.document.body.append(menu);await new Promise(r=>setTimeout(r,0));assert.equal(article.querySelectorAll('[data-emflo-menu-tools]').length,0);assert.equal(menu.querySelectorAll('[data-emflo-menu-tools]').length,1);assert.equal(menu.children[1].tagName,'LI');
 menu.innerHTML=rows;await new Promise(r=>setTimeout(r,0));assert.equal(menu.querySelectorAll('[data-emflo-menu-tools]').length,1);
 }finally{f.close();}
});

test('movie downloads carry the page title, runtime, full summary and portrait cover through provider handoff', async()=>{
 const payload={id:694,title:'The Shining',runtime:144,release_date:'1980-05-23',genres:[{name:'Horror'},{name:'Thriller'}],overview:'A family stays at the Overlook Hotel during winter.',poster_path:'/shining-cover.jpg'};
 const response={ok:true,clone:()=>({json:async()=>payload})};
 const f=fixture('https://cinejoy.pk/movie/694-the-shining',true,async()=>response);
 try{
   assert.equal(await f.w.fetch('https://api.themoviedb.org/3/movie/694?append_to_response=images'),response);
   await new Promise(resolve=>setTimeout(resolve,0));
   const button=f.w.document.createElement('button');
   button.setAttribute('aria-label','Download');
   f.w.document.body.append(button);
   f.click(button);
   assert.equal(f.w.open('https://provider.example/start'),null);
   const metadata={path:'/movie/694-the-shining',title:'The Shining',year:'1980',genres:['Horror','Thriller'],durationMinutes:144,
     summary:payload.overview,poster:'/shining-cover.jpg'};
   assert.deepEqual(f.messages.find(x=>x.type==='download-intent').movie,metadata);
   assert.deepEqual(f.messages.find(x=>x.type==='download').movie,metadata);
   f.w.history.pushState({},'','/movie/999');
   f.click(button);
   f.w.open('https://provider.example/other');
   assert.equal(f.messages.filter(x=>x.type==='download').at(-1).movie,undefined);
 }finally{f.close();}
});

test('saved files prefer the portrait for grid art and keep the wide hero for list art',()=>{
 const f=fixture('https://cinejoy.pk/movie/694');
 try{
   const doc=f.w.document;
   doc.head.innerHTML='<meta property="og:image" content="https://image.tmdb.org/t/p/original/hero.jpg">';
   doc.title='The Shining | Cinejoy';
   for(const [file,width,height] of [['hero',780,439],['poster',500,750]]){
     const img=doc.createElement('img');
     img.alt='The Shining';
     img.src='https://image.tmdb.org/t/p/original/'+file+'.jpg';
     Object.defineProperties(img,{naturalWidth:{value:width},naturalHeight:{value:height}});
     doc.body.append(img);
   }
   const details=f.w.__cinejoyDownloadMovie();
   assert.equal(details.poster,'/poster.jpg');
   assert.equal(details.backdrop,'/hero.jpg');
 } finally { f.close(); }
});

test('movie DOM fallback reads the synopsis, runtime and thumbnail from CineJoy',()=>{
 const f=fixture('https://cinejoy.pk/movie/694-the-shining');
 try{
   const doc=f.w.document;
   doc.head.innerHTML='<link rel="canonical" href="https://cinejoy.pk/movie/694"><meta property="og:image" content="https://image.tmdb.org/t/p/original/shining.jpg">';
   doc.title='The Shining (1980) - Watch Free | Cinejoy';
   doc.body.insertAdjacentHTML('beforeend','<p class="leading-relaxed line-clamp-3">At the Overlook Hotel.</p><span>Runtime</span><span>2h 24m • Ends 10:59 PM</span><button aria-label="Download">Download</button>');
   f.click(doc.querySelector('[aria-label="Download"]'));
   assert.deepEqual(f.messages.find(x=>x.type==='download-intent').movie,{
     path:'/movie/694-the-shining',title:'The Shining',year:'1980',summary:'At the Overlook Hotel.',durationMinutes:144,poster:'/shining.jpg'});
 }finally{f.close();}
});

test('native attachments can recover movie details after the gesture window has closed', async()=>{
 const payload={id:694,title:'The Shining',runtime:144,overview:'At the Overlook Hotel.',poster_path:'/shining.jpg'};
 const f=fixture('https://cinejoy.pk/movie/694',true,async()=>({ok:true,clone:()=>({json:async()=>payload})}));
 try{
   await f.w.fetch('https://api.themoviedb.org/3/movie/694');
   await new Promise(resolve=>setTimeout(resolve,0));
   f.w.history.pushState({},'','/watch/movie/694');
   assert.equal(f.w.__cinejoyDownloadMovie().title,'The Shining');
   assert.equal(f.w.__cinejoyDownloadMovie().path,'/watch/movie/694');
   f.w.history.pushState({},'','/movie/999');
   assert.equal(f.w.__cinejoyDownloadMovie(),undefined);
 }finally{f.close();}
});

test('the download panel supplies the selected title even without a numeric movie route or page metadata',()=>{
 const f=fixture('https://cinejoy.pk/movie/the-shining');
 try{
   const doc=f.w.document;
   doc.title='Cinejoy';
   doc.body.insertAdjacentHTML('beforeend','<section role="dialog"><div>Downloads for <span>The Shining</span></div><button aria-label="Download 1080p Remastered">Download</button></section>');
   f.click(doc.querySelector('[aria-label="Download 1080p Remastered"]'));
   f.w.open('https://provider.example/r/123');
   const result=f.messages.find(x=>x.type==='download');
   assert.equal(result.url,'https://provider.example/r/123');
   assert.deepEqual(result.movie,{path:'/movie/the-shining',title:'The Shining',summary:'',durationMinutes:0,poster:''});
 }finally{f.close();}
});

test('a selected movie cannot borrow details from the preceding CineJoy route',()=>{
 const f=fixture('https://cinejoy.pk/movie/694');
 try{
   const doc=f.w.document;
   doc.head.innerHTML='<link rel="canonical" href="https://cinejoy.pk/movie/694"><meta property="og:image" content="https://image.tmdb.org/t/p/original/shining.jpg">';
   doc.title='The Shining (1980) - Watch Free | Cinejoy';
   doc.body.insertAdjacentHTML('beforeend','<p class="line-clamp-3">A family stays at the Overlook Hotel during winter.</p>');
   f.w.history.pushState({},'','/movie/42');
   assert.equal(f.w.__cinejoyDownloadMovie(),undefined);
   doc.body.insertAdjacentHTML('beforeend','<h2>Downloads for The Other Movie</h2>');
   assert.deepEqual(JSON.parse(JSON.stringify(f.w.__cinejoyDownloadMovie())),{
     path:'/movie/42',title:'The Other Movie',summary:'',durationMinutes:0,poster:''});
 }finally{f.close();}
});

test('a hidden download panel does not replace the active panel title',()=>{
 const f=fixture('https://cinejoy.pk/');
 try{
   f.w.document.body.insertAdjacentHTML('beforeend','<section hidden><h2>Downloads for An Older Movie</h2></section><div><div>Downloads for The Shining</div><button aria-label="Download file">Download</button></div>');
   f.click(f.w.document.querySelector('[aria-label="Download file"]'));
   f.w.open('https://provider.example/file');
   assert.equal(f.messages.find(x=>x.type==='download').movie.title,'The Shining');
 }finally{f.close();}
});

test('restored mobile profile keeps the native actions scoped to You',async()=>{
 const f=fixture('https://cinejoy.pk/');
 try{
  const w=f.w,doc=w.document;
  w.dispatchEvent(new w.Event('pagehide'));
  w.dispatchEvent(new w.PageTransitionEvent('pageshow',{persisted:true}));
  const bar='<div class="bar"><button>History</button><button class="svelte-example is-on"><span class="svelte-example">Settings</span></button></div>';
  doc.body.insertAdjacentHTML('beforeend','<div role="dialog" aria-label="Other">'+bar+'</div><div role="dialog" aria-label="You">'+bar+'</div>');
  await new Promise(resolve=>setTimeout(resolve,0));
  assert.equal(doc.querySelectorAll('[data-emflo-menu-tools]').length,1);
  assert.equal(doc.querySelector('[aria-label="Other"] [data-emflo-menu-downloads]'),null);
  const downloads=doc.querySelector('[aria-label="You"] [data-emflo-menu-downloads]');
  assert.equal(downloads.className,'svelte-example');
  assert.equal(downloads.querySelector('span').className,'svelte-example');
  downloads.click();
  assert.equal(f.messages.filter(m=>m.type==='downloads').length,1);
 }finally{f.close();}
});

test('You shortcuts survive late sheet labels, remounts and native returns',async()=>{
 const f=fixture('https://cinejoy.pk/');
 try{
  const w=f.w,doc=w.document,settle=()=>new Promise(r=>setTimeout(r,0));
  const markup='<div class="bar"><button>History</button><button>Calendar</button><button>Shorts</button><button>Settings</button></div>';
  const mount=()=>{
   const sheet=doc.createElement('div');sheet.setAttribute('role','dialog');
   sheet.innerHTML=markup;doc.body.append(sheet);return sheet;
  };
  const check=sheet=>assert.deepEqual([...sheet.querySelectorAll('button')].map(b=>b.textContent),
   ['History','Calendar','Shorts','Settings','App tools','Downloads']);
  let sheet=mount();sheet.setAttribute('aria-label','You');await settle();check(sheet);
  sheet.remove();sheet=mount();await settle();
  sheet.setAttribute('aria-label','You');await settle();check(sheet);
  const bar=sheet.querySelector('.bar');
  bar.replaceChildren(...[...bar.children].slice(0,4));
  bar.removeAttribute('style');await settle();check(sheet);
  assert.equal(bar.style.display,'grid');
  const copy=bar.cloneNode(true);bar.replaceWith(copy);await settle();check(sheet);
  for(const action of ['tools','downloads']){
   copy.querySelector('[data-emflo-menu-'+action+']').click();
   assert.equal(f.messages.filter(m=>m.type===action).length,1);
   w.dispatchEvent(new w.Event('cinejoy-'+action+'-closed'));await settle();check(sheet);
  }
 }finally{f.close();}
});

test('You shortcuts survive a replaced body and a WebView page restore',async()=>{
 const f=fixture('https://cinejoy.pk/');
 try{
  const w=f.w,doc=w.document,settle=()=>new Promise(r=>setTimeout(r,0));
  const open=async()=>{
   doc.body.innerHTML='<div role="dialog" aria-label="You"><div class="bar"><button>History</button><button>Settings</button></div></div>';
   await settle();
   for(const action of ['tools','downloads'])assert.equal(doc.querySelectorAll('[data-emflo-menu-'+action+']').length,1);
  };
  await open();doc.body=doc.createElement('body');await open();
  w.dispatchEvent(new w.Event('pagehide'));w.dispatchEvent(new w.PageTransitionEvent('pageshow'));
  await open();
 }finally{f.close();}
});

test('signed-in account toolbar is repaired without a You label or bar class',async()=>{
 const f=fixture('https://cinejoy.pk/');
 try{
   const w=f.w,doc=w.document;
   doc.body.innerHTML='<section><header>Member · Manage account</header><nav>'+
     ['History','Calendar','Shorts','Settings'].map(name=>'<div><a href="#">'+name+'</a></div>').join('')+
     '</nav><h2>Notifications</h2><p>New episodes</p></section>';
   await new Promise(resolve=>setTimeout(resolve,0));
   for(let cycle=0;cycle<3;cycle++){
     const entries=doc.querySelectorAll('nav > button');
     assert.deepEqual([...entries].map(e=>e.textContent),['App tools','Downloads']);
     for(const entry of entries)entry.click();
     for(const action of ['tools','downloads'])
       assert.equal(f.messages.filter(m=>m.type===action).length,cycle+1);
     if(cycle<2){
       for(const entry of entries)entry.remove();
       await new Promise(resolve=>setTimeout(resolve,0));
     }
   }
   assert.ok(f.messages.some(m=>m.type==='menu-state'&&m.state==='restored'));
 }finally{f.close();}
});

test('TV downloads preserve the selected episode without saving the query string',()=>{
 const f=fixture('https://cinejoy.pk/tv/100-signal?season=2&episode=4');
 try {
   const doc=f.w.document;
   doc.title='Signal | Cinejoy';
   assert.equal(f.w.__cinejoyDownloadMovie().episode,'S2E4');
   assert.equal(f.w.__cinejoyDownloadMovie().path,'/tv/100-signal');
   doc.body.innerHTML='<div role="dialog"><p>Season 3 Episode 5</p> <button>Download</button></div>';
   assert.equal(f.w.__cinejoyDownloadMovie(doc.querySelector('button')).episode,'S3E5');
   f.w.history.pushState({},'','/movie/100?season=1&episode=9');
   assert.equal(f.w.__cinejoyDownloadMovie().episode,undefined);
 } finally { f.close(); }
});
function streamHeader(document){
 const row=document.createElement('div');
 row.className='absolute top-0 flex justify-between';
 row.innerHTML='<button aria-label="Back"></button><button title="View details">Title</button><div class="flex justify-end"></div>';
 document.querySelector('.player-root').append(row);
 return row;
}
const settleStream=()=>new Promise(resolve=>setTimeout(resolve,0));
test('streaming Cast uses the top actions, ignores synthetic taps and preserves playback and subtitles',async()=>{
 const f=fixture();
 try{
  const d=f.w.document,row=streamHeader(d);
  const subs=d.createElement('button');subs.setAttribute('aria-label','Subtitles');
  let opened=0;subs.onclick=()=>opened++;d.querySelector('#controls').append(subs);
  await settleStream();
  const cast=row.lastElementChild.querySelector('[data-emflo-cast]');
  assert.equal(cast.title,'Cast video');
  assert.equal(d.querySelectorAll('[data-emflo-cast]').length,1);
  const actions=()=>f.messages.filter(m=>m.type==='stream-cast');
  cast.click();f.click(cast,false);assert.equal(actions().length,0);
  assert.equal(f.click(cast.querySelector('path')).stopped,true);
  assert.deepEqual(actions(),[{type:'stream-cast',subtitles:true}]);
  f.w.__cinejoyCastStatus(1);assert.equal(cast.title,'Connecting to display');
  f.w.__cinejoyCastStatus(2);assert.equal(cast.getAttribute('aria-pressed'),'true');
  assert.equal(f.w.__cinejoyStreamSubtitles(),true);assert.equal(opened,1);
  subs.remove();assert.equal(f.w.__cinejoyStreamSubtitles(),false);
  f.click(cast);assert.deepEqual(actions()[1],{type:'stream-cast',subtitles:false});
  f.w.__cinejoyCastStatus(0);assert.equal(cast.title,'Cast video');
  assert.equal(f.v.currentTime,154);assert.deepEqual(f.counts(),{paused:0,played:0,loaded:0});
 }finally{f.close();}
});
test('movie and TV controls can hide, remount or be cloned without duplicating Cast or losing its state',async()=>{
 const f=fixture('https://cinejoy.pk/watch/tv/123/1/2');
 try{
  const d=f.w.document,row=streamHeader(d);
  await settleStream();
  f.w.__cinejoyCastStatus(2);
  row.replaceWith(row.cloneNode(true));
  await settleStream();
  const cast=d.querySelector('[data-emflo-cast]');
  assert.equal(cast.title,'Casting video');assert.equal(f.click(cast).stopped,true);
  assert.equal(d.querySelectorAll('[data-emflo-cast]').length,1);
  cast.parentElement.parentElement.remove();await settleStream();
  assert.equal(d.querySelector('[data-emflo-cast]'),null);
  streamHeader(d);await settleStream();
  assert.equal(d.querySelector('[data-emflo-cast]').title,'Casting video');
  f.v.remove();await settleStream();
  assert.equal(d.querySelector('[data-emflo-cast]'),null);
  assert.deepEqual(f.messages.filter(m=>m.type==='stream-player').map(m=>m.mounted),[true,false]);
  assert.equal(f.w.__cinejoyStreamSubtitles(),false);
 }finally{f.close();}
});
test('streaming Cast stays out of untrusted pages and unrelated video controls',async()=>{
 for(const [url,bridge] of [['https://cinejoy.pk.evil.example/',true],['https://cinejoy.pk/watch/movie/1',false],['https://cinejoy.pk/',true]]){
  const f=fixture(url,bridge);
  try{
   const d=f.w.document;
   streamHeader(d);
   if(url==='https://cinejoy.pk/')f.v.parentElement.className='preview';
   await settleStream();
   assert.equal(d.querySelector('[data-emflo-cast]'),null);
   assert.equal(f.messages.some(m=>m.type==='stream-cast'),false);
  }finally{f.close();}
 }
});

test('direct cast transfers a movie URL and WebVTT cues, then hands back position without starting playback',async()=>{
 const f=fixture();
 try{
  const row=streamHeader(f.w.document);
  await settleStream();
  assert.equal(f.w.__cinejoyCastItem(),null);
  f.click(row.querySelector('[data-emflo-cast]'));
  Object.defineProperty(f.v,'textTracks',{value:[{kind:'subtitles',mode:'hidden',cues:[
   {startTime:1.25,endTime:6.77,text:'Hello world'}]}]});
  const item=f.w.__cinejoyCastItem();
  assert.equal(item.url,'https://media.example/test.mp4');
  assert.equal(item.position,154000);
  assert.match(item.vtt,/WEBVTT\n\n00:00:01.250 --> 00:00:06.770\nHello world/);
  assert.equal(f.counts().paused,0);
  f.w.__cinejoyCastPosition(-1);
  assert.equal(f.counts().paused,1);
  f.w.__cinejoyCastPosition(66200);
  assert.deepEqual(f.counts(),{paused:2,played:0,loaded:0});
  assert.equal(f.messages.some(m=>m.url===item.url),false);
 }finally{f.close();}
});
test('direct cast rejects protected video and unresolved blobs and leaves replacement episodes alone',async()=>{
 const f=fixture('https://cinejoy.pk/watch/tv/123/1/2');
 try{
  const row=streamHeader(f.w.document);await settleStream();
  f.click(row.querySelector('[data-emflo-cast]'));
  f.v.src='blob:https://cinejoy.pk/test';
  assert.equal(f.w.__cinejoyCastItem(),null);
  f.v.hls={url:'https://media.example/movie/master.m3u8'};
  assert.equal(f.w.__cinejoyCastItem().url,f.v.hls.url);
  f.v.src='https://media.example/next.mp4';
  f.w.__cinejoyCastPosition(-1);assert.equal(f.counts().paused,0);
  Object.defineProperty(f.v,'mediaKeys',{value:{}});
  assert.equal(f.w.__cinejoyCastItem(),null);
 }finally{f.close();}
});
