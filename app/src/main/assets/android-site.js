/* App downloads and tools. The website owns normal fullscreen playback. */
(() => {
  'use strict';
  if (window !== window.top || !/^https:\/\/(?:www\.)?cinejoy\.pk$/.test(location.origin) || !window.CineJoyNative) return false;
  if (window.__cinejoySiteInstalled) return true;
  window.__cinejoySiteInstalled = true;
  const send = value => window.CineJoyNative.postMessage(JSON.stringify(value));
  let footerObserver, refreshQueued=false, lastToolsTrigger;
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
  let downloadUntil=0;
  const downloadLabel=e=>/\bdownload\b/i.test((e.getAttribute('aria-label')||'')+' '+(e.title||'')+' '+(e.textContent||'').trim());
  const https=u=>{try{if(u==null||String(u).trim()==='')return null;const x=new URL(u,location.href);return x.protocol==='https:'&&!x.username&&!x.password&&(!x.port||x.port==='443')?x.href:null;}catch(_){return null;}};
  window.addEventListener('click',event=>{
    if(!event.isTrusted||!event.target?.closest)return;
    // Do not let a later Play/settings tap inherit a previous Download gesture.
    if(downloadUntil){downloadUntil=0;send({type:'download-intent',active:false});}
    const button=event.target.closest('button,[role="button"]');
    const a=event.target.closest('a[href]');
    const explicit=!!(a&&(a.hasAttribute('download')||downloadLabel(a)));
    if((button&&(downloadLabel(button)||button.querySelector('svg.lucide-download')))||explicit){downloadUntil=Date.now()+2500;send({type:'download-intent'});}
    if(explicit){const url=https(a.href);if(url){event.preventDefault();event.stopImmediatePropagation();send({type:'download',url,name:a.getAttribute('download')||''});}}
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
    if(target&&Date.now()<downloadUntil){downloadUntil=0;send({type:'download',url:target,name:''});return null;}
    return originalOpen.call(this,url,...args);
  };
  // A local app-tools entry follows the site's own footer, never the movie controls.
  function footer(){
    if(!window.document)return;
    const host=document.querySelector('footer');if(!host||host.querySelector('[data-emflo]'))return;
    const section=document.createElement('div');section.setAttribute('data-emflo','');section.style.cssText='text-align:center;padding:20px 18px;color:#999;font:12px/1.6 system-ui';
    const b=document.createElement('button');b.textContent='App tools · Downloads';b.style.cssText='border:1px solid #353535;background:#191919;color:#a5ff56;border-radius:24px;padding:12px 22px;margin-bottom:16px';b.onclick=()=>send({type:'tools'});
    const p=document.createElement('p');p.textContent='© EMFLO. All rights reserved for this app’s original code and design. Media and third-party assets belong to their respective owners. This app does not host media; availability is provided by CineJoy and external providers.';
    section.append(b,p);host.append(section);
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
        if(host.querySelector('[data-emflo-menu-tools]'))break;
        const entry=document.createElement('button');entry.type='button';entry.dataset.emfloMenuTools='';entry.setAttribute('aria-label','App tools');
        entry.style.cssText='display:flex;align-items:center;gap:12px;width:100%;box-sizing:border-box;border:0;background:transparent;color:inherit;text-align:left;font:inherit;cursor:pointer;min-height:44px;padding:12px 16px;border-radius:8px';
        const appearance=getComputedStyle(settings);
        for(const key of ['padding','fontSize','fontWeight','lineHeight','borderRadius','gap','color'])if(appearance[key])entry.style[key]=appearance[key];
        const icon=document.createElementNS('http://www.w3.org/2000/svg','svg');icon.setAttribute('viewBox','0 0 24 24');icon.setAttribute('width','22');icon.setAttribute('height','22');icon.setAttribute('fill','none');icon.setAttribute('stroke','currentColor');icon.setAttribute('stroke-width','1.8');icon.setAttribute('stroke-linecap','round');icon.setAttribute('aria-hidden','true');icon.style.flexShrink='0';const sourceIcon=settings.querySelector('svg');if(sourceIcon){const size=getComputedStyle(sourceIcon);if(size.width)icon.style.width=size.width;if(size.height)icon.style.height=size.height;}
        const path=document.createElementNS('http://www.w3.org/2000/svg','path');path.setAttribute('d','M4 6h16M4 12h16M4 18h16M8 3v6M16 9v6M10 15v6');icon.append(path);
        const label=document.createElement('span');label.textContent='App tools';entry.append(icon,label);
        entry.addEventListener('click',event=>{event.preventDefault();event.stopImmediatePropagation();lastToolsTrigger=entry;send({type:'tools'});});
        entry.addEventListener('pointerenter',()=>entry.style.background='rgba(255,255,255,.08)');entry.addEventListener('pointerleave',()=>entry.style.background='transparent');
        entry.addEventListener('focus',()=>entry.style.outline='2px solid currentColor');entry.addEventListener('blur',()=>{entry.style.outline='none';entry.style.background='transparent';});
        if(settings.parentElement.tagName==='LI'){const li=document.createElement('li');li.append(entry);settings.parentElement.insertAdjacentElement('afterend',li);}else settings.insertAdjacentElement('afterend',entry);
        break;
      }
    }
  }
  window.addEventListener('cinejoy-tools-closed',()=>{if(lastToolsTrigger?.isConnected)lastToolsTrigger.focus({preventScroll:true});});
  function refresh(){refreshQueued=false;hidePip();footer();menuEntry();}
  function queueRefresh(){if(refreshQueued)return;refreshQueued=true;queueMicrotask(refresh);}
  function ready(){send({type:'ready'});refresh();footerObserver=new MutationObserver(queueRefresh);footerObserver.observe(document.body,{childList:true,subtree:true});}
  if(document.readyState==='loading')document.addEventListener('DOMContentLoaded',ready,{once:true});else ready();
  window.addEventListener('pagehide',()=>{if(footerObserver)footerObserver.disconnect();});
  return true;
})();
