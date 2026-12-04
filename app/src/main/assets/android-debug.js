(function () {
  'use strict';
  if (window.top !== window) return;
  if (window.__cinejoyDebugHooks) return;
  window.__cinejoyDebugHooks = true;
  window.__cinejoyDebugEnabled = false;
  const send = (level, source, message) => {
    if (!window.__cinejoyDebugEnabled) return;
    try { window.CineJoyDebug.postMessage(JSON.stringify({level, source, message: String(message).slice(0, 4000)})); } catch (_) {}
  };
  window.__cinejoySetDebug = enabled => { window.__cinejoyDebugEnabled = !!enabled; };
  // Request current native state in every new document, including same-origin navigations.
  try { window.CineJoyDebug.postMessage('{"type":"ready"}'); } catch (_) {}
  addEventListener('error', event => {
    const target = event.target;
    if (target && target !== window) {
      const url = target.currentSrc || target.src || target.href || '';
      send('ERROR', 'resource', (target.tagName || 'RESOURCE') + ' failed to load: ' + url);
    } else send('ERROR', 'javascript', (event.message || 'Script error') + ' at ' + (event.filename || '') + ':' + (event.lineno || 0));
  }, true);
  addEventListener('load', event => {
    const target = event.target;
    if (target && /^(SCRIPT|LINK)$/.test(target.tagName)) send('INFO', 'resource', target.tagName + ' loaded: ' + (target.src || target.href || 'inline'));
  }, true);
  addEventListener('unhandledrejection', event => {
    let reason = 'Unhandled promise rejection';
    try { reason += ': ' + (event.reason && event.reason.message || String(event.reason)); } catch (_) {}
    send('ERROR', 'promise', reason);
  });
  addEventListener('online', () => send('INFO', 'network', 'Browser is online'));
  addEventListener('offline', () => send('WARN', 'network', 'Browser is offline'));
  const originalFetch = window.fetch;
  if (originalFetch) window.fetch = function () {
    const args = arguments;
    const url = args[0] && args[0].url || args[0];
    return originalFetch.apply(this, args).then(response => {
      if (!response.ok) send(response.status >= 500 ? 'ERROR' : 'WARN', 'fetch', 'HTTP ' + response.status + ' ' + response.url);
      return response;
    }, error => { send('ERROR', 'fetch', 'Request failed: ' + url + ' · ' + (error && error.name || 'Error')); throw error; });
  };
})();
