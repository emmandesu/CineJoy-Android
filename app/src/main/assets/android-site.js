/* App downloads and tools. The website owns normal fullscreen playback. */
(() => {
  'use strict';
  if (window !== window.top || !/^https:\/\/(?:www\.)?cinejoy\.pk$/.test(location.origin) || !window.CineJoyNative) return false;
  if (window.__cinejoySiteInstalled) return true;
  window.__cinejoySiteInstalled = true;
  const send = value => window.CineJoyNative.postMessage(JSON.stringify(value));
  let footerObserver, refreshQueued=false, lastMenuTrigger;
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
  const movieId=path=>/^\/(?:watch\/)?movies?\/([0-9]+)(?:-[^/]+)?\/?$/.exec(path)?.[1];
  const titleRoute=path=>/^\/(?:watch\/)?(?:movies?|tv|series)\/[^/]+/.test(path);
  const clean=(value,max)=>typeof value==='string'?value.replace(/\s+/g,' ').trim().slice(0,max):'';
  const posterPath=value=>/^\/[a-zA-Z0-9_-]+\.(?:jpe?g|png|webp)$/i.test(value||'')?value:'';
  let movie;
  // CineJoy renders the detail page from this public response. Keep the four fields
  // we need before the app leaves for a provider, including the portrait poster.
  const originalFetch=window.fetch;
  if(originalFetch)window.fetch=function(input,...args){
    const pending=originalFetch.call(this,input,...args);
    const path=location.pathname,id=movieId(path);
    if(!id)return pending;
    try{
      const url=new URL(input?.url||input,location.href);
      if(url.origin==='https://api.themoviedb.org'&&url.pathname==='/3/movie/'+id){
        pending.then(async response=>{
          if(!response.ok||location.pathname!==path)return;
          const data=await response.clone().json();
          if(String(data.id)!==id||location.pathname!==path)return;
          const title=clean(data.title,180);
          if(title)movie={path,title,summary:clean(data.overview,2500),
            durationMinutes:Number.isInteger(data.runtime)&&data.runtime>0?data.runtime:0,
            poster:posterPath(data.poster_path)};
        }).catch(()=>{});
      }
    }catch(_){}
    return pending;
  };
  function downloadSheetTitle(target){
    const selector='h1,h2,h3,h4,h5,h6,[role="heading"],p,span,div';
    const title=element=>{
      if(element.closest('[hidden],[aria-hidden="true"]'))return '';
      const style=getComputedStyle(element);
      if(style.display==='none'||style.visibility==='hidden'||
          document.documentElement.getClientRects().length&&!element.getClientRects().length)return '';
      return /^Downloads for (.+)$/i.exec(clean(element.textContent,194))?.[1]||'';
    };
    const dialog=target?.closest('dialog,[role="dialog"],[aria-modal="true"]');
    const scope=dialog||document;
    const matches=new Set();
    for(const element of scope.querySelectorAll(selector)){
      if(element.matches('div,span')&&element.childElementCount)continue;
      const value=title(element);
      if(value)matches.add(value);
    }
    return matches.size===1?[...matches][0]:'';
  }
  function movieMetadata(target){
    const path=location.pathname,id=movieId(path);
    const selected=downloadSheetTitle(target);
    if(!titleRoute(path)&&!selected)return undefined;
    if(id&&movie&&movieId(movie.path)===id&&(!selected||selected===movie.title))return {...movie,path};
    const canonical=document.querySelector('link[rel="canonical"]');
    const canonicalPath=canonical?new URL(canonical.href).pathname:'';
    const samePage=canonicalPath===path||!!id&&movieId(canonicalPath)===id;
    const displayed=(samePage&&document.querySelector('meta[property="og:title"]')?.content)||document.title;
    const pageTitle=clean(displayed.replace(/\s*[|–—-]\s*(?:Watch Free(?: on)?\s*(?:\|\s*)?)?Cinejoy\s*$/i,'')
      .replace(/\s*\(\d{4}\)\s*$/,''),180);
    const title=selected||((samePage||titleRoute(path))&&!/^cinejoy$/i.test(pageTitle)?pageTitle:'');
    if(!title)return undefined;
    const matchesPage=titleRoute(path)&&(!selected||selected.toLowerCase()===pageTitle.toLowerCase());
    if(!matchesPage)return {path,title,summary:'',durationMinutes:0,poster:''};
    const overview=document.querySelector('p.leading-relaxed.line-clamp-3, p.leading-relaxed.text-white\\/70');
    const runtime=[...document.querySelectorAll('span,dt')].find(e=>e.textContent.trim()==='Runtime');
    const time=/^(?:(\d+)\s*h\s*)?(?:(\d+)\s*m)?/.exec(runtime?.nextElementSibling?.textContent?.trim()||'');
    return {path,title,summary:clean(overview?.textContent,2500),
      durationMinutes:Number(time?.[1]||0)*60+Number(time?.[2]||0),poster:''};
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
    const b=document.createElement('button');b.textContent='App tools';b.style.cssText='border:1px solid #353535;background:#191919;color:#a5ff56;border-radius:24px;padding:12px 22px;margin-bottom:16px';b.onclick=()=>send({type:'tools'});
    const p=document.createElement('p');p.textContent='© EMFLO. All rights reserved for this app’s original code and design. Media and third-party assets belong to their respective owners. This app does not host media; availability is provided by CineJoy and external providers.';
    section.append(b,p);host.append(section);
  }
  function menuButton(settings,action,title,drawing){
    const entry=document.createElement('button');entry.type='button';entry.setAttribute('data-emflo-menu-'+action,'');entry.setAttribute('aria-label',title);
    entry.style.cssText='display:flex;align-items:center;gap:12px;width:100%;box-sizing:border-box;border:0;background:transparent;color:inherit;text-align:left;font:inherit;cursor:pointer;min-height:44px;padding:12px 16px;border-radius:8px';
    const appearance=getComputedStyle(settings);
    for(const key of ['padding','fontSize','fontWeight','lineHeight','borderRadius','gap','color'])if(appearance[key])entry.style[key]=appearance[key];
    const icon=document.createElementNS('http://www.w3.org/2000/svg','svg');icon.setAttribute('viewBox','0 0 24 24');icon.setAttribute('width','22');icon.setAttribute('height','22');icon.setAttribute('fill','none');icon.setAttribute('stroke','currentColor');icon.setAttribute('stroke-width','1.8');icon.setAttribute('stroke-linecap','round');icon.setAttribute('aria-hidden','true');icon.style.flexShrink='0';const sourceIcon=settings.querySelector('svg');if(sourceIcon){const size=getComputedStyle(sourceIcon);if(size.width)icon.style.width=size.width;if(size.height)icon.style.height=size.height;}
    const path=document.createElementNS('http://www.w3.org/2000/svg','path');path.setAttribute('d',drawing);icon.append(path);
    const label=document.createElement('span');label.textContent=title;entry.append(icon,label);
    entry.addEventListener('click',event=>{event.preventDefault();event.stopImmediatePropagation();lastMenuTrigger=entry;send({type:action});});
    entry.addEventListener('pointerenter',()=>entry.style.background='rgba(255,255,255,.08)');entry.addEventListener('pointerleave',()=>entry.style.background='transparent');
    entry.addEventListener('focus',()=>entry.style.outline='2px solid currentColor');entry.addEventListener('blur',()=>{entry.style.outline='none';entry.style.background='transparent';});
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
  // Integrate with the actual profile/settings popup, not the bottom navigation.
  function menuEntry(){
    const labels=el=>(el.textContent||'').replace(/\s+/g,' ').trim();
    for(const settings of document.querySelectorAll('a,button,[role="menuitem"]')){
      if(labels(settings)!=='Settings'||settings.closest('[data-emflo]'))continue;
      let host=settings.parentElement;
      for(let depth=0;host&&host!==document.body&&depth<4;depth++,host=host.parentElement){
        const actions=[...host.querySelectorAll('a,button,[role="menuitem"]')];
        if(actions.length>12)break;
        if(!actions.some(e=>labels(e)==='Watch History')||!actions.some(e=>labels(e)==='Shorts'))continue;
        const tools=host.querySelector('[data-emflo-menu-tools]')||insertMenuButton(settings,
          menuButton(settings,'tools','App tools','M4 6h16M4 12h16M4 18h16M8 3v6M16 9v6M10 15v6'));
        if(!host.querySelector('[data-emflo-menu-downloads]'))insertMenuButton(tools,
          menuButton(settings,'downloads','Downloads','M12 3v12m-5-5 5 5 5-5M4 16v4h16v-4'));
        break;
      }
    }
  }
  for(const event of ['cinejoy-tools-closed','cinejoy-downloads-closed'])
    window.addEventListener(event,()=>{if(lastMenuTrigger?.isConnected)lastMenuTrigger.focus({preventScroll:true});});
  function refresh(){refreshQueued=false;hidePip();footer();menuEntry();}
  function queueRefresh(){if(refreshQueued)return;refreshQueued=true;queueMicrotask(refresh);}
  function ready(){send({type:'ready'});refresh();footerObserver=new MutationObserver(queueRefresh);footerObserver.observe(document.body,{childList:true,subtree:true});}
  if(document.readyState==='loading')document.addEventListener('DOMContentLoaded',ready,{once:true});else ready();
  window.addEventListener('pagehide',()=>{if(footerObserver)footerObserver.disconnect();});
  return true;
})();
