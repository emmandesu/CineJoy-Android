/* Initial UI readiness, not network-idle: streams/analytics must never hold the cover. */
(function () {
  if (!document.body || document.readyState === 'loading') return false;
  const visible = el => {
    if (!el || !el.getClientRects().length) return false;
    const s = getComputedStyle(el);
    return s.visibility !== 'hidden' && s.display !== 'none' && s.opacity !== '0';
  };
  // Wait for the actual application styles, not third-party fonts or ad resources.
  for (const link of document.querySelectorAll('link[rel="stylesheet"]')) {
    const u = new URL(link.href, location.href);
    if (u.origin === location.origin && /\/(?:_app|assets)\//.test(u.pathname) && !link.disabled && !link.sheet) return false;
  }
  const main = document.querySelector('main,[role="main"]') || document.body;
  const content = el => visible(el) && !el.closest('header,footer,nav,[role="navigation"],script,style,.skeleton,[aria-busy="true"]');
  // Headers, footer links and placeholders alone are not a usable page.
  const cards = [...main.querySelectorAll('a[href]')].filter(el => content(el) && /\/(?:movie|tv|series|watch|anime|detail)(?:\/|\?)/.test(el.getAttribute('href')));
  const headings = [...main.querySelectorAll('h1,h2,h3')].filter(el => content(el) && el.textContent.trim().length > 1);
  const controls = [...main.querySelectorAll('button,input,select,video')].filter(content);
  const error = [...main.querySelectorAll('[role="alert"]')].some(el => content(el) && el.textContent.trim().length > 10);
  const video = [...main.querySelectorAll('video,iframe[allow*="fullscreen"]')].some(content);
  const skeletons = [...main.querySelectorAll('.skeleton,[aria-busy="true"]')].filter(visible);
  const catalogue = /^\/(?:movies\/?|series\/?)?$/.test(location.pathname);
  if (catalogue && !cards.length && !video && !error) return false;
  if (!cards.length && !video && !error && !(headings.length && controls.length)) return false;
  if (skeletons.length && !cards.length && !video && !error) return false;
  // A populated row below the fold must not expose an unfinished hero above it.
  if (!video && !error && skeletons.some(el => {
    const r = el.getBoundingClientRect();
    return r.width > 40 && r.height > 16 && r.top < innerHeight && r.bottom > 0;
  })) return false;
  // Above-the-fold artwork must settle (loaded OR failed); offscreen lazy images don't matter.
  const artwork = [...main.querySelectorAll('img')].filter(el => {
    if (!content(el)) return false;
    const r = el.getBoundingClientRect();
    return r.width >= 140 && r.height >= 100 && r.top < innerHeight && r.bottom > 0 && r.left < innerWidth && r.right > 0 && (el.currentSrc || el.getAttribute('src'));
  });
  if (artwork.some(el => !el.complete)) return false;
  return true;
})();
