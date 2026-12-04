/* Keep CineJoy's player and cues. Only external subtitle tracks use the native text loader. */
(function () {
  'use strict';
  if (window.top !== window || window.__cinejoySubtitles || !window.CineJoySubtitles) return;
  window.__cinejoySubtitles = true;
  const hosts = new Set(['subs.wing.st', 'nebula.bright67.online', 'vidapi.cloud']);
  const states = new Map(), pending = new Map(), cache = new Map(), failures = new Map();
  const src = Object.getOwnPropertyDescriptor(HTMLTrackElement.prototype, 'src');
  const set = Element.prototype.setAttribute, remove = Element.prototype.removeAttribute;
  let sequence = 0, disposed = false;
  function external(value) {
    if (!/^\/watch\/(movie|tv)\//.test(location.pathname)) return null;
    try { const u = new URL(value, location.href); return u.protocol === 'https:' && hosts.has(u.hostname) && !u.username && !u.password && (!u.port || u.port === '443') && !u.hash && u.href.length <= 8192 ? u.href : null; } catch (_) { return null; }
  }
  function release(track) { const old = states.get(track); if (old && old.blob) URL.revokeObjectURL(old.blob); states.delete(track); }
  function assign(track, value) {
    const url = external(value);
    if (!url) { release(track); return false; }
    const old = states.get(track);
    if (old && old.url === url) return true;
    release(track); states.set(track, {url, blob:null, seen:track.isConnected, created:Date.now()});
    // Do not let Chromium start a cross-origin <track> request without a CORS-enabled video.
    // Changing video.crossOrigin would reload some streams; a document-owned blob avoids that.
    remove.call(track, 'src');
    queueMicrotask(scan); return true;
  }
  if (src && src.configurable) Object.defineProperty(HTMLTrackElement.prototype, 'src', {
    configurable:true, enumerable:src.enumerable,
    get() { return states.get(this)?.url || src.get.call(this); },
    set(value) { if (!assign(this, String(value))) src.set.call(this, value); }
  });
  Element.prototype.setAttribute = function (name, value) {
    if (this instanceof HTMLTrackElement && String(name).toLowerCase() === 'src' && assign(this, String(value))) return;
    return set.call(this, name, value);
  };
  Element.prototype.removeAttribute = function (name) {
    if (this instanceof HTMLTrackElement && String(name).toLowerCase() === 'src') release(this);
    return remove.call(this, name);
  };
  function attach(track, state, text) {
    if (!track.isConnected || states.get(track) !== state || state.blob) return;
    state.blob = URL.createObjectURL(new Blob([text], {type:'text/vtt;charset=utf-8'}));
    src.set.call(track, state.blob);
  }
  function failed(url) {
    failures.set(url, Date.now()+60000);
    // Preserve the site's own subtitle error/fallback handlers instead of leaving them waiting.
    for (const [track, state] of states) if (state.url === url && track.isConnected && !state.blob) track.dispatchEvent(new Event('error'));
  }
  function scan() {
    if (disposed || !window.document) return;
    for (const track of document.querySelectorAll('video track, audio track')) {
      const attr = track.getAttribute('src');
      if (external(attr)) assign(track, attr);
    }
    for (const [track, state] of states) {
      if (!track.isConnected) { if (state.seen || Date.now()-state.created > 30000) release(track); continue; }
      state.seen = true;
      if (state.blob || (track.track.mode === 'disabled' && !track.default)) continue;
      if (cache.has(state.url)) { attach(track, state, cache.get(state.url)); continue; }
      if (pending.size >= 2 || [...pending.values()].some(p => p.url === state.url) || (failures.get(state.url) || 0) > Date.now()) continue;
      const id = 'subtitle-' + (++sequence);
      const timer = setTimeout(() => { pending.delete(id); failed(state.url); scan(); }, 25000);
      pending.set(id, {url:state.url, timer});
      try { window.CineJoySubtitles.postMessage(JSON.stringify({id, url:state.url})); }
      catch (_) { clearTimeout(timer); pending.delete(id); failed(state.url); }
    }
    while (failures.size > 64) failures.delete(failures.keys().next().value);
  }
  window.CineJoySubtitles.onmessage = event => {
    let message; try { message = JSON.parse(event.data); } catch (_) { return; }
    const request = pending.get(message.id); if (!request) return;
    clearTimeout(request.timer); pending.delete(message.id);
    if (typeof message.vtt === 'string' && message.vtt.startsWith('WEBVTT')) {
      cache.set(request.url, message.vtt);
      for (const [track, state] of states) if (state.url === request.url) attach(track, state, message.vtt);
      while (cache.size > 4) cache.delete(cache.keys().next().value);
    } else failed(request.url);
    scan();
  };
  const observer = new MutationObserver(scan);
  observer.observe(document, {subtree:true, childList:true, attributes:true, attributeFilter:['src','default']});
  const timer = setInterval(scan, 500); // TextTrack.mode changes have no DOM mutation event.
  addEventListener('pagehide', event => { if (event.persisted) return; disposed = true; clearInterval(timer); observer.disconnect(); for (const p of pending.values()) clearTimeout(p.timer); pending.clear(); for (const track of states.keys()) release(track); cache.clear(); });
  scan();
})();
