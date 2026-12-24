/* App downloads and tools. The website owns normal fullscreen playback. */
(() => {
  'use strict';
  if (window !== window.top || !/^https:\/\/(?:www\.)?cinejoy\.pk$/.test(location.origin) || !window.CineJoyNative) return false;
  if (window.__cinejoySiteInstalled) return true;
  const send = value => window.CineJoyNative.postMessage(JSON.stringify(value));
  let menuObserver, themeObserver, colorSample, lastTheme, refreshQueued=false, lastMenuTrigger;
  function themeColor(value){
    value=value.trim();
    if(/^#[0-9a-f]{6}$/i.test(value))return value.toLowerCase();
    if(/^#[0-9a-f]{3}$/i.test(value))return '#'+Array.from(value.slice(1),c=>c.repeat(2)).join('').toLowerCase();
    if(!value||!window.CSS?.supports('color',value))return undefined;
    if(!colorSample){
      const pixel=document.createElement('canvas');pixel.width=pixel.height=1;
      colorSample=pixel.getContext('2d',{willReadFrequently:true});
    }
    if(!colorSample)return undefined;
    colorSample.clearRect(0,0,1,1);
    colorSample.fillStyle='transparent';colorSample.fillStyle=value;
    colorSample.fillRect(0,0,1,1);
    const [r,g,b,a]=colorSample.getImageData(0,0,1,1).data;
    return a?'#'+[r,g,b].map(c=>c.toString(16).padStart(2,'0')).join(''):undefined;
  }
  function publishTheme(){
    const root=document.documentElement;
    const id=root?.getAttribute('data-theme');
    // A new or failed page may not have loaded Settings yet. Keep the last known palette.
    if(!id)return;
    const themed=id!=='default';
    const style=themed?getComputedStyle(root):null;
    const accent=style&&themeColor(style.getPropertyValue('--theme-global-accentA'));
    if(themed&&!accent)return;
    const background=style&&themeColor(style.getPropertyValue('--theme-root-bg'));
    const palette=JSON.stringify({type:'theme',themed,glass:root.getAttribute('data-theme-glass')!=='off',accent,background});
    if(palette!==lastTheme){lastTheme=palette;window.CineJoyNative.postMessage(palette);}
  }
  function watchTheme(){
    if(!themeObserver)themeObserver=new MutationObserver(publishTheme);
    themeObserver.observe(document.documentElement,{attributes:true,attributeFilter:['data-theme','data-theme-id','data-theme-glass','style','class']});
    publishTheme();
  }
  try { Object.defineProperty(document,'pictureInPictureEnabled',{configurable:true,get:()=>false}); } catch (_) {}
  function hidePip(){
    document.querySelectorAll('video').forEach(v=>{v.disablePictureInPicture=true;});
    document.querySelectorAll('.player-root button, .player-root [role="button"]').forEach(b=>{
      const label=(b.getAttribute('aria-label')||b.title||b.textContent||'').trim();
      if(/^(?:picture[ -]in[ -]picture|pip)$/i.test(label)||b.querySelector('svg.lucide-picture-in-picture,svg.lucide-picture-in-picture-2')){
        b.hidden=true;b.style.setProperty('display','none','important');
      }
    });
  }
  // Use the player's own action row so Cast fades and enters fullscreen with Back.
  const castButtons=new WeakSet();
  let streamMounted=false,castState=0,castRoot;
  const streamSubs=root=>root?.querySelector('button[aria-label="Subtitles"]:not(:disabled),button[title="Subtitles"]:not(:disabled)');
  window.__cinejoyStreamSubtitles=()=>{
    if(!castRoot?.isConnected)return false;
    const button=streamSubs(castRoot);
    if(!button)return false;
    button.click();
    return true;
  };
  // Called by Android only after the user picks a Google Cast receiver.
  // Never infer media from unrelated network requests or send browser cookies.
  let sentVideo, sentSource;
  function castTime(seconds){
    const ms=Math.round(seconds*1000), pad=n=>String(n).padStart(2,'0');
    return pad(Math.floor(ms/3600000))+':'+pad(Math.floor(ms/60000)%60)+':'+
      pad(Math.floor(ms/1000)%60)+'.'+String(ms%1000).padStart(3,'0');
  }
  function castCaptions(track){
    // The streaming player renders its selected text track in a separate overlay.
    const cues=track?.cues;
    if(!cues?.length||cues.length>8000)return '';
    let out='WEBVTT\n\n';
    for(const cue of cues){
      if(!Number.isFinite(cue.startTime)||!Number.isFinite(cue.endTime)||cue.startTime<0||
         cue.endTime<=cue.startTime||typeof cue.text!=='string')continue;
      const text=cue.text.trim().replace(/\r/g,'').replace(/\n+/g,'\n').replace(/-->/g,'→');
      if(!text)continue;
      out+=castTime(cue.startTime)+' --> '+castTime(cue.endTime)+'\n'+text+'\n\n';
      if(out.length>500000)return '';
    }
    return out.length>8?out:'';
  }
  window.__cinejoyCastItem=()=>{
    const video=castRoot?.isConnected&&castRoot.querySelector('video');
    if(!video||video.mediaKeys||video.srcObject)return null;
    const src=video.currentSrc||video.src;
    const manifest=video.hls?.url||video.dataset.src;
    const url=/^blob:/.test(src)?manifest:src;
    if(!url||!/^https:\/\//i.test(url)||url.length>8192)return null;
    const tracks=Array.from(video.textTracks||[]).filter(t=>['subtitles','captions'].includes(t.kind));
    const hidden=tracks.filter(t=>t.mode==='hidden'&&t.cues?.length);
    const selected=tracks.find(t=>t.mode==='showing')||(hidden.length===1?hidden[0]:null);
    const type=Array.from(video.querySelectorAll('source')).find(s=>s.src===url)?.type||'';
    sentVideo=video;
    sentSource=src;
    return {url,type,title:(castRoot.querySelector('button[title="View details"]')?.textContent||
      document.title||'CineJoy').trim().slice(0,160),position:Math.round(video.currentTime*1000),
      selected:!!selected,vtt:castCaptions(selected)};
  };
  window.__cinejoyCastPosition=ms=>{
    if(!sentVideo?.isConnected||(sentVideo.currentSrc||sentVideo.src)!==sentSource)return;
    sentVideo.pause();
    if(ms>=0){
      if(Number.isFinite(sentVideo.duration))sentVideo.currentTime=Math.min(sentVideo.duration,ms/1000);
      sentVideo=null;
    }
  };
  function paintCast(button){
    const label=['Cast video','Connecting to display','Casting video'][castState];
    if(!castButtons.has(button)||button.title===label)return;
    button.title=label;
    button.setAttribute('aria-label',label);
    button.setAttribute('aria-pressed',String(castState!==0));
    button.querySelector('rect')?.setAttribute('opacity',[0,.4,1][castState]);
  }
  window.__cinejoyCastStatus=state=>{
    castState=state===2?2:state===1?1:0;
    document.querySelectorAll('.player-root [data-emflo-cast]').forEach(paintCast);
  };
  function streamPresence(mounted){
    if(mounted===streamMounted)return;
    streamMounted=mounted;
    if(!mounted){castRoot=null;sentVideo=null;sentSource=null;castState=0;}
    send({type:'stream-player',mounted});
  }
  function streamControls(){
    let mounted=false;
    for(const root of document.querySelectorAll('.player-root')){
      if(!root.querySelector('video')){root.querySelector('[data-emflo-cast]')?.remove();continue;}
      mounted=true;
      const back=root.querySelector('button[aria-label="Back"],button[title="Back"],button .lucide-arrow-left')?.closest('button');
      const row=back?.parentElement;
      if(!row||row===root)continue;
      const actions=row.lastElementChild;
      const host=actions?.matches('div.flex.justify-end')?actions:row;
      let button=root.querySelector('[data-emflo-cast]');
      if(button && (!castButtons.has(button)||button.parentElement!==host)){button.remove();button=null;}
      if(!button){
        button=document.createElement('button');
        button.type='button';
        button.dataset.emfloCast='';
        button.className=back.className;
        button.style.cssText='width:48px;height:48px;flex:none;display:flex;align-items:center;justify-content:center;touch-action:manipulation';
        button.innerHTML='<svg aria-hidden="true" width="27" height="27" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round"><path d="M2 8V5a1 1 0 0 1 1-1h18a1 1 0 0 1 1 1v14a1 1 0 0 1-1 1h-7M2 12a8 8 0 0 1 8 8M2 16a4 4 0 0 1 4 4M2 20h.01"/><rect x="13" y="7" width="6" height="10" rx="1" fill="currentColor" stroke="none"/></svg>';
        for(const name of ['pointerdown','pointerup','touchstart','touchend','dblclick'])
          button.addEventListener(name,event=>event.stopPropagation());
        castButtons.add(button);
        host.append(button);
      }
      paintCast(button);
    }
    streamPresence(mounted);
  }
  const titleRoute=path=>/^\/(?:watch\/)?(?:movies?|tv|series)\/[^/]+/.test(path);
  const catalogKey=(type,id)=>(/^(?:movies?)$/.test(type)?'movie':'tv')+'/'+id;
  const movieKey=path=>{
    const match=/^\/(?:watch\/)?(movies?|tv|series)\/([0-9]+)(?:-[^/]+)?\/?$/.exec(path);
    return match?catalogKey(match[1],match[2]):'';
  };
  const clean=(value,max)=>typeof value==='string'?value.replace(/\s+/g,' ').trim().slice(0,max):'';
  const titleText=value=>clean(value,180).replace(/\s*[|–—-]\s*(?:Watch Free(?: on)?\s*(?:\|\s*)?)?Cinejoy\s*$/i,'')
    .replace(/\s*\(\d{4}\)\s*$/,'').trim();
  const posterPath=value=>/^\/[a-zA-Z0-9_-]+\.(?:jpe?g|png|webp)$/i.test(value||'')?value:'';
  const matchesTitle=(left,right)=>!!left&&!!right&&titleText(left).toLowerCase()===titleText(right).toLowerCase();
  const meta=selector=>document.querySelector(selector)?.content;
  const visible=element=>{
    if(element.closest('[hidden],[aria-hidden="true"]'))return false;
    const style=getComputedStyle(element);
    return style.display!=='none'&&style.visibility!=='hidden'&&
      (!document.documentElement.getClientRects().length||element.getClientRects().length>0);
  };
  function thumbnail(value){
    if(!value)return '';
    try{
      const url=new URL(value,location.href);
      if(url.origin!=='https://image.tmdb.org')return '';
      return posterPath(/^\/t\/p\/[a-zA-Z0-9_-]+(\/[a-zA-Z0-9_.-]+)$/.exec(url.pathname)?.[1]);
    }catch(_){return '';}
  }
  let catalogPath='', catalog=new Map();
  // Keep only the public detail responses CineJoy requested while rendering this title page.
  const originalFetch=window.fetch;
  if(originalFetch)window.fetch=function(input,...args){
    const pending=originalFetch.call(this,input,...args),path=location.pathname;
    if(!titleRoute(path))return pending;
    if(catalogPath!==path){catalogPath=path;catalog.clear();}
    try{
      const url=new URL(input?.url||input,location.href);
      const match=/^\/3\/(movie|tv)\/([0-9]+)$/.exec(url.pathname);
      if(url.origin==='https://api.themoviedb.org'&&match){
        pending.then(async response=>{
          if(!response.ok||location.pathname!==path)return;
          const data=await response.clone().json();
          if(String(data.id)!==match[2]||location.pathname!==path)return;
          const title=clean(data.title||data.name,180);
          const key=catalogKey(match[1],match[2]);
          if(!title||catalog.size>=16&&!catalog.has(key))return;
          const genres=Array.isArray(data.genres)?data.genres.map(item=>clean(item?.name,40)).filter(Boolean).slice(0,5):[];
          const year=/^(\d{4})-/.exec(data.release_date||data.first_air_date||'')?.[1];
          catalog.set(key,{title,year,genres,summary:clean(data.overview,2500),
            durationMinutes:Number.isInteger(data.runtime)&&data.runtime>0?data.runtime:0,
            poster:posterPath(data.poster_path),backdrop:posterPath(data.backdrop_path)});
        }).catch(()=>{});
      }
    }catch(_){}
    return pending;
  };
  function downloadSheetTitle(target){
    const selector='h1,h2,h3,h4,h5,h6,[role="heading"],p,span,div';
    const dialog=target?.closest('dialog,[role="dialog"],[aria-modal="true"]');
    const matches=scope=>{
      const headings=[];
      for(const element of scope.querySelectorAll(selector)){
        const value=clean(element.textContent,195);
        if(value.length>194||!/^Downloads for /i.test(value)||!visible(element))continue;
        headings.push([element,value.slice(14)]);
      }
      const titles=new Set(headings.filter(([element])=>!headings.some(([other])=>other!==element&&element.contains(other)))
        .map(([,title])=>title));
      return titles.size===1?[...titles][0]:'';
    };
    return (dialog&&matches(dialog))||matches(document);
  }
  function movieMetadata(target){
    const path=location.pathname,key=movieKey(path);
    const selected=downloadSheetTitle(target);
    if(!titleRoute(path)&&!selected)return undefined;

    const canonical=document.querySelector('link[rel="canonical"]');
    const canonicalPath=canonical?new URL(canonical.href).pathname:'';
    const pageTitle=titleText(meta('meta[property="og:title"]')||document.title);
    const detailTitle=pageTitle&&!/^cinejoy$/i.test(pageTitle)?pageTitle:'';
    const canonicalKey=movieKey(canonicalPath);
    const canonicalMatches=!key||!canonicalKey||key===canonicalKey;
    const catalogId=key||canonicalKey;
    const candidates=catalogPath===path?[...catalog.values()]:[];
    const catalogRecord=((catalogPath===path||key&&key===movieKey(catalogPath))&&catalogId&&catalog.get(catalogId))||
      candidates.find(item=>matchesTitle(item.title,selected||detailTitle));
    const record=catalogRecord&&(!selected||matchesTitle(catalogRecord.title,selected))?catalogRecord:null;
    const title=selected||record?.title||(canonicalMatches?detailTitle:'');
    if(!title)return undefined;

    const titleImages=[...document.querySelectorAll('img[alt][src]')]
      .filter(img=>matchesTitle(img.alt,title)&&visible(img)&&thumbnail(img.currentSrc||img.src));
    const visibleTitleImage=titleImages[0];
    const matchesPage=titleRoute(path)&&canonicalMatches&&
      (!!record||!selected||matchesTitle(selected,detailTitle)||!!visibleTitleImage);
    const portrait=titleImages.find(img=>img.naturalHeight>img.naturalWidth);
    const wide=titleImages.find(img=>img.naturalWidth>img.naturalHeight);
    const backdrop=record?.backdrop||(matchesPage&&thumbnail(wide?.currentSrc||wide?.src));
    const artwork=backdrop?{backdrop}:{};
    const year=record?.year||(matchesPage&&/\(((?:18|19|20|21)\d{2})\)/.exec(meta('meta[property="og:title"]')||document.title)?.[1]);
    if(year)artwork.year=year;
    if(record?.genres?.length)artwork.genres=record.genres;
    if(matchesPage&&catalogId.startsWith('tv/')){
      const query=new URLSearchParams(location.search);
      const season=query.get('season')||query.get('s'),episode=query.get('episode')||query.get('e');
      const label=target?.closest('[role="dialog"],dialog,[aria-modal="true"]')?.textContent||'';
      const numbers=[...label.matchAll(/\bS(?:eason)?\s*(\d{1,3})[ ._-]*E(?:p(?:isode)?)?\s*(\d{1,4})\b/gi)];
      if(numbers.length===1)artwork.episode='S'+numbers[0][1]+'E'+numbers[0][2];
      else if(/^\d{1,3}$/.test(season)&&/^\d{1,4}$/.test(episode))artwork.episode='S'+season+'E'+episode;
    }
    if(!matchesPage)return {path,title,summary:record?.summary||'',durationMinutes:record?.durationMinutes||0,poster:record?.poster||'',...artwork};
    const overview=[...document.querySelectorAll('[itemprop="description"], p.line-clamp-3, p.leading-relaxed.text-white\\/70')]
      .find(element=>visible(element)&&clean(element.textContent,2500).length>20);
    const runtime=[...document.querySelectorAll('span,dt')].find(e=>e.textContent.trim()==='Runtime'&&visible(e));
    const time=/^(?:(\d+)\s*h\s*)?(?:(\d+)\s*m)?/.exec(runtime?.nextElementSibling?.textContent?.trim()||'');
    return {path,title,summary:record?.summary||clean(overview?.textContent||meta('meta[property="og:description"]')||meta('meta[name="description"]'),2500),
      durationMinutes:record?.durationMinutes||Number(time?.[1]||0)*60+Number(time?.[2]||0),
      poster:record?.poster||thumbnail(portrait?.currentSrc||portrait?.src)||thumbnail(meta('meta[property="og:image"]'))||
        thumbnail(meta('meta[name="twitter:image"]'))||thumbnail(visibleTitleImage?.currentSrc||visibleTitleImage?.src),...artwork};
  }
  // Android can receive an attachment directly after asynchronous provider selection,
  // without a window.open call attached to the original Download button click.
  window.__cinejoyDownloadMovie=movieMetadata;
  let downloadUntil=0, downloadMovie;
  const downloadLabel=e=>/\bdownload\b/i.test((e.getAttribute('aria-label')||'')+' '+(e.title||'')+' '+(e.textContent||'').trim());
  const https=u=>{try{if(u==null||String(u).trim()==='')return null;const x=new URL(u,location.href);return x.protocol==='https:'&&!x.username&&!x.password&&(!x.port||x.port==='443')?x.href:null;}catch(_){return null;}};
  window.addEventListener('click',event=>{
    if(!event.isTrusted||!event.target?.closest)return;
    // Do not let a later Play/settings tap inherit a previous Download gesture.
    if(downloadUntil){downloadUntil=0;downloadMovie=undefined;send({type:'download-intent',active:false});}
    const button=event.target.closest('button,[role="button"]');
    if(castButtons.has(button)){
      event.preventDefault();
      event.stopImmediatePropagation();
      castRoot=button.closest('.player-root');
      if(castRoot?.querySelector('video'))send({type:'stream-cast',subtitles:!!streamSubs(castRoot)});
      return;
    }
    // Recheck after the site's tap handler even if it reuses a cached sheet.
    if(button?.matches('[aria-label="You"],[aria-label="Settings"]'))queueMicrotask(watchMenus);
    const a=event.target.closest('a[href]');
    const explicit=!!(a&&(a.hasAttribute('download')||downloadLabel(a)));
    if(!button?.hasAttribute('data-emflo-menu-downloads')&&
        ((button&&(downloadLabel(button)||button.querySelector('svg.lucide-download')))||explicit)){
      downloadUntil=Date.now()+2500;
      downloadMovie=movieMetadata(button||a);
      send({type:'download-intent',movie:downloadMovie});
    }
    if(explicit){const url=https(a.href);if(url){event.preventDefault();event.stopImmediatePropagation();
      send({type:'download',url,name:a.getAttribute('download')||'',movie:downloadMovie});downloadUntil=0;downloadMovie=undefined;
    }}
    else if(a){const url=https(a.href);if(url&&!/^(?:www\.)?cinejoy\.pk$/.test(new URL(url).hostname)){
      // Capture the actual link clicked, rather than treating every window.open during
      // a user gesture as intentional (ads can piggyback on a Play tap).
      event.preventDefault();event.stopImmediatePropagation();send({type:'external-link',url});
    }}
  },true);
  const originalOpen=window.open;
  window.open=function(url,...args){
    send({type:'popup-attempt',url:url==null?'':String(url).slice(0,8192)});
    const target=https(url);
    if(target&&Date.now()<downloadUntil){
      send({type:'download',url:target,name:'',movie:downloadMovie?.path===location.pathname?downloadMovie:undefined});
      downloadUntil=0;downloadMovie=undefined;return null;
    }
    return originalOpen.call(this,url,...args);
  };
  // A local app-tools entry follows the site's own footer, never the movie controls.
  function footer(){
    if(!window.document)return;
    const host=document.querySelector('footer');if(!host||host.querySelector('[data-emflo]'))return;
    const section=document.createElement('div');section.setAttribute('data-emflo','');section.style.cssText='text-align:center;padding:20px 18px;color:#999;font:12px/1.6 system-ui';
    const b=document.createElement('button');b.textContent='App tools';b.style.cssText='border:1px solid #353535;background:#191919;color:var(--theme-global-accentA,#a5ff56);border-radius:24px;padding:12px 22px;margin-bottom:16px';b.onclick=()=>{publishTheme();send({type:'tools'});};
    const p=document.createElement('p');p.textContent='© EMFLO. All rights reserved for this app’s original code and design. Media and third-party assets belong to their respective owners. This app does not host media; availability is provided by CineJoy and external providers.';
    section.append(b,p);host.append(section);
  }
  // A cloned Svelte subtree retains our markers but not Android click handlers.
  const boundShortcuts=new WeakSet();
  function menuButton(settings,action,title,drawing,compact){
    const entry=document.createElement('button');
    boundShortcuts.add(entry);
    entry.type='button';
    entry.setAttribute('data-emflo-menu-'+action,'');
    entry.setAttribute('aria-label',title);
    const icon=document.createElementNS('http://www.w3.org/2000/svg','svg');
    const source=settings.querySelector('svg');
    const size=source&&getComputedStyle(source);
    for(const [key,value] of Object.entries({viewBox:'0 0 24 24',width:'20',height:'20',fill:'none',
      stroke:'currentColor','stroke-width':source?.getAttribute('stroke-width')||'2',
      'stroke-linecap':'round','stroke-linejoin':'round','aria-hidden':'true'}))icon.setAttribute(key,value);
    if(size?.width)icon.style.width=size.width;
    if(size?.height)icon.style.height=size.height;
    icon.style.flexShrink='0';
    const path=document.createElementNS('http://www.w3.org/2000/svg','path');
    path.setAttribute('d',drawing);icon.append(path);
    const label=document.createElement('span');label.textContent=title;
    if(compact){
      // Reuse the live component's scoped CSS, never its selected or disabled state.
      const scope=el=>[...(el?.classList||[])].filter(name=>name.startsWith('svelte-'));
      entry.classList.add(...scope(settings));
      label.classList.add(...scope(settings.querySelector('span')));
      entry.append(icon,label);
    }else if(settings.matches('.menu-item')&&settings.querySelector('.menu-item-main')){
      entry.className='menu-item';
      label.className='menu-item-main';
      label.prepend(icon);entry.append(label);
    }else{
      entry.style.cssText='display:flex;align-items:center;gap:12px;width:100%;box-sizing:border-box;border:0;background:transparent;color:inherit;text-align:left;font:inherit;cursor:pointer;min-height:44px;padding:12px 16px;border-radius:8px';
      const appearance=getComputedStyle(settings);
      for(const key of ['padding','fontSize','fontWeight','lineHeight','borderRadius','gap','color'])if(appearance[key])entry.style[key]=appearance[key];
      entry.append(icon,label);
      entry.addEventListener('pointerenter',()=>entry.style.background='rgba(255,255,255,.08)');
      entry.addEventListener('pointerleave',()=>entry.style.background='transparent');
      entry.addEventListener('focus',()=>entry.style.outline='2px solid currentColor');
      entry.addEventListener('blur',()=>{entry.style.outline='none';entry.style.background='transparent';});
    }
    entry.addEventListener('click',event=>{
      event.preventDefault();event.stopImmediatePropagation();lastMenuTrigger=entry;publishTheme();
      send({type:action,movie:action==='downloads'?movieMetadata():undefined});
    });
    return entry;
  }
  function insertMenuButton(before,entry){
    if(before.parentElement.tagName==='LI'){
      const li=document.createElement('li');
      li.append(entry);
      before.parentElement.insertAdjacentElement('afterend',li);
    }else before.insertAdjacentElement('afterend',entry);
    return entry;
  }
  const shortcutDefinitions=[
    ['tools','App tools','M4 6h4m4 0h8M4 12h10m4 0h2M4 18h6m4 0h6M8 4h4v4H8zM14 10h4v4h-4zM10 16h4v4h-4z'],
    ['downloads','Downloads','M12 3v12m-5-5 5 5 5-5M3 15v4a2 2 0 0 0 2 2h14a2 2 0 0 0 2-2v-4']
  ];
  function addShortcuts(host,settings,compact){
    let previous=settings;
    for(const [action,title,drawing] of shortcutDefinitions){
      previous=host.querySelector('[data-emflo-menu-'+action+']')||
        insertMenuButton(previous,menuButton(settings,action,title,drawing,compact));
    }
  }
  const labels=el=>(el.textContent||'').replace(/\s+/g,' ').trim();
  const youSheet='[role="dialog"][aria-label="You"]';
  const actionSelector='button,a[href],[role="button"],[role="menuitem"]';
  const actionName=el=>labels(el)||el.getAttribute('aria-label')||el.title||'';
  let lastMenuState='';
  function reportMenu(state){
    if(state!==lastMenuState){lastMenuState=state;send({type:'menu-state',state});}
  }
  function mobileMenus(){
    const bars=new Set(document.querySelectorAll(youSheet+' .bar'));
    // The account toolbar can be rendered outside the labeled You dialog.
    let accountControl=false;
    for(const item of document.querySelectorAll(actionSelector)){
      const name=actionName(item);
      if(name.endsWith('Manage account')&&visible(item))accountControl=true;
      if(name!=='Settings'||item.closest(youSheet+' .bar'))continue;
      let group=item.parentElement;
      for(let level=0;group&&level<3;level++,group=group.parentElement){
        if(group===document.body)break;
        const names=Array.from(group.querySelectorAll(actionSelector),actionName);
        if(names.length>8)break;
        if(['History','Calendar','Shorts'].every(name=>names.includes(name))){
          bars.add(group);break;
        }
      }
    }
    let found=false;
    for(const bar of bars){
      const buttons=[...bar.querySelectorAll(actionSelector)];
      const settings=buttons.find(b=>actionName(b)==='Settings');
      if(!settings||!buttons.some(b=>actionName(b)==='History'))continue;
      found=true;
      if(!bar.hasAttribute('data-emflo-shortcuts'))bar.setAttribute('data-emflo-shortcuts','');
      if(bar.style.display!=='grid')bar.style.display='grid';
      if(bar.style.gridTemplateColumns!=='repeat(3, minmax(0px, 1fr))')
        bar.style.gridTemplateColumns='repeat(3, minmax(0px, 1fr))';
      if(bar.style.borderRadius!=='24px')bar.style.borderRadius='24px';
      let cell=settings;
      while(cell.parentElement!==bar)cell=cell.parentElement;
      const extras=buttons.filter(b=>b.matches('[data-emflo-menu-tools],[data-emflo-menu-downloads]'));
      if(extras.length===2&&extras.every(b=>boundShortcuts.has(b))&&
          cell.nextElementSibling===extras[0]&&extras[0].nextElementSibling===extras[1]&&
          extras[0].hasAttribute('data-emflo-menu-tools')&&extras[1].hasAttribute('data-emflo-menu-downloads'))continue;
      for(const button of extras)button.remove();
      // Put each shortcut in its own grid cell even if Settings has a wrapper.
      let anchor=cell;
      for(const [action,title,drawing] of shortcutDefinitions){
        const entry=menuButton(settings,action,title,drawing,true);
        anchor.after(entry);anchor=entry;
      }
      reportMenu('restored');
    }
    if(found && !lastMenuState)reportMenu('present');
    if(!found){
      if(accountControl||document.querySelector(youSheet))reportMenu('unmatched');
      else lastMenuState='';
    }
    return found;

  }
  function menuEntry(){
    mobileMenus();
    // Desktop and earlier mobile bundles use a vertical profile menu.
    for(const settings of document.querySelectorAll('a,button,[role="menuitem"]')){
      if(labels(settings)!=='Settings'||settings.closest('[data-emflo],[data-emflo-shortcuts]'))continue;
      let host=settings.parentElement;
      for(let depth=0;host&&host!==document.body&&depth<4;depth++,host=host.parentElement){
        const actions=[...host.querySelectorAll('a,button,[role="menuitem"]')];
        if(actions.length>12)break;
        if(!actions.some(e=>labels(e)==='Watch History')||!actions.some(e=>labels(e)==='Shorts'))continue;
        addShortcuts(host,settings,false);
        break;
      }
    }
  }
  for(const event of ['cinejoy-tools-closed','cinejoy-downloads-closed'])
    window.addEventListener(event,()=>{
      mobileMenus();
      const trigger=lastMenuTrigger;
      lastMenuTrigger=undefined;
      if(trigger?.isConnected)trigger.focus({preventScroll:true});
    });
  function refresh(){refreshQueued=false;menuEntry();hidePip();streamControls();footer();}
  function queueRefresh(){if(refreshQueued)return;refreshQueued=true;queueMicrotask(refresh);}
  function watchMenus(){
    // The site can replace body, reuse a hidden sheet or label it after mounting.
    if(!menuObserver)menuObserver=new MutationObserver(records=>{
      if(records.some(r=>r.type==='childList'))return queueRefresh();
      if(records.some(r=>{
        const node=r.type==='characterData'?r.target.parentElement:r.target;
        if(r.attributeName==='class'&&!node.matches('.bar'))return false;
        return node?.closest(youSheet);
      }))mobileMenus();
    });
    menuObserver.observe(document,{childList:true,subtree:true,characterData:true,
      attributes:true,attributeFilter:['role','aria-label','aria-hidden','hidden','class']});
    refresh();
  }
  window.__cinejoyCheckMenu=mobileMenus;
  window.__cinejoySiteInstalled=true;
  function ready(){watchMenus();send({type:'ready'});watchTheme();}
  if(document.readyState==='loading')document.addEventListener('DOMContentLoaded',ready,{once:true});else ready();
  window.addEventListener('load',publishTheme,{once:true});
  window.addEventListener('pageshow',()=>{lastTheme=undefined;watchTheme();watchMenus();});
  window.addEventListener('pagehide',()=>{
    lastMenuTrigger=undefined;
    streamPresence(false);
    menuObserver?.disconnect();themeObserver?.disconnect();
  });
  return true;
})();
