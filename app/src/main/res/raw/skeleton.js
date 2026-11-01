// Skeleton loaders for rs.lunovadigital.net, one per page type.
//
// Injected at document start into every page. The moment a navigation starts
// (link tap, form submit, or the app's back button), a skeleton of the *target*
// page is laid over the current page's content area — between the real header
// and bottom tab bar — sliding in like a native screen. When the real page
// arrives, page_transitions.js cross-fades it in place of the skeleton.
//
// Also used by the app's cold-start shell (shell.html), which has no site
// header / tab bar of its own, so skeleton versions of those are drawn too.
//
// API (called from the app):  __rhSkeleton.show(url, motion)  motion: forward | back | tab | none
//                             __rhSkeleton.hide()
(function () {
  if (window.__rhSkeleton) return;

  var HEADER = 'header.sticky';
  var TABBAR = 'nav[aria-label="Quick navigation"]';
  var CATEGORIES = ['property', 'plot', 'flat', 'resort', 'five-star-hotel'];
  var FLAG = 'rh-skeleton';
  var EASE = 'cubic-bezier(0.2, 0, 0, 1)';

  var CSS = `
    :root {
      --sk-page: var(--color-page, #f7f4ee);
      --sk-surface: var(--color-surface, #fff);
      --sk-line: var(--color-line, #e6dfd2);
      --sk-bone: color-mix(in srgb, var(--color-fill, #efeae0), var(--color-fg, #1f2a26) 4%);
      --sk-hi: color-mix(in srgb, var(--sk-bone), #fff 55%);
      --sk-fab: var(--color-fab, #e11d2a);
    }
    :root[data-mode=dark] { --sk-hi: color-mix(in srgb, var(--sk-bone), #fff 7%); }

    .sk-root {
      position: fixed; left: 0; right: 0; z-index: 39; overflow: hidden;
      background: var(--sk-page); padding: 20px 16px; box-sizing: border-box;
      touch-action: none; pointer-events: auto; overscroll-behavior: contain;
    }
    .sk-root * { box-sizing: border-box; }
    .sk-b {
      display: block; flex: none; border-radius: 8px;
      background: var(--sk-bone) linear-gradient(100deg, transparent 20%, var(--sk-hi) 50%, transparent 80%) no-repeat fixed;
      background-size: 70vw 100vh;
      animation: sk-shimmer 1.4s ease-in-out infinite;
    }
    .sk-pill { border-radius: 999px; }
    .sk-row { display: flex; gap: 8px; align-items: center; }
    .sk-col { display: flex; flex-direction: column; gap: 10px; }
    .sk-card { background: var(--sk-surface); border: 1px solid var(--sk-line); border-radius: 20px; overflow: hidden; }
    .sk-pad { padding: 20px; }
    .sk-grow { flex: 1 1 0; min-width: 0; }
    .sk-noscroll { overflow: hidden; flex-wrap: nowrap; margin-right: -16px; }
    .sk-grid2 { display: grid; grid-template-columns: 1fr 1fr; gap: 12px; }
    .sk-grid3 { display: grid; grid-template-columns: repeat(3, 1fr); gap: 12px; }
    .sk-hero { border-radius: 24px; background: var(--sk-bone); padding: 28px 20px; }
    .sk-hero .sk-b { --sk-bone: color-mix(in srgb, var(--color-fill, #efeae0), var(--color-fg, #1f2a26) 9%); }

    /* App-shell chrome, only drawn when the page has no header / tab bar (cold start). */
    .sk-header {
      position: fixed; top: 0; left: 0; right: 0; height: 64px; z-index: 40;
      display: flex; align-items: center; gap: 10px; padding: 0 16px;
      background: var(--sk-surface); border-bottom: 1px solid var(--sk-line);
    }
    .sk-tabbar {
      position: fixed; bottom: 0; left: 0; right: 0; height: 64px; z-index: 40;
      display: flex; align-items: center; justify-content: space-around; padding: 0 8px;
      background: var(--sk-surface); border-top: 1px solid var(--sk-line); border-radius: 24px 24px 0 0;
    }
    .sk-tab { display: flex; flex-direction: column; align-items: center; gap: 6px; width: 56px; }
    .sk-fab { width: 56px; height: 56px; border-radius: 50%; background: var(--sk-fab); margin-top: -28px;
      box-shadow: 0 0 0 6px color-mix(in srgb, var(--sk-fab) 18%, transparent); }

    .sk-in-forward { animation: sk-in-forward 260ms ${EASE} both; }
    .sk-in-back    { animation: sk-in-back 260ms ${EASE} both; }
    .sk-in-tab     { animation: sk-in-tab 220ms ${EASE} both; }
    .sk-out        { animation: sk-out 160ms linear both; }

    @keyframes sk-shimmer { from { background-position-x: -70vw; } to { background-position-x: 100vw; } }
    @keyframes sk-in-forward { from { opacity: 0; transform: translateX(30px); } to { opacity: 1; transform: none; } }
    @keyframes sk-in-back    { from { opacity: 0; transform: translateX(-30px); } to { opacity: 1; transform: none; } }
    @keyframes sk-in-tab     { from { opacity: 0; transform: scale(0.96); } to { opacity: 1; transform: none; } }
    @keyframes sk-out        { to { opacity: 0; } }

    @media (prefers-reduced-motion: reduce) {
      .sk-b, .sk-in-forward, .sk-in-back, .sk-in-tab { animation: none; }
    }
  `;

  // ---- building blocks -------------------------------------------------------

  function bone(w, h, cls, style) {
    return '<i class="sk-b ' + (cls || '') + '" style="width:' + w + ';height:' + h + 'px;' + (style || '') + '"></i>';
  }
  function gap(px) { return '<div style="height:' + px + 'px"></div>'; }
  function lines(n, h, last) {
    var out = '';
    for (var i = 0; i < n; i++) out += bone(i === n - 1 ? (last || '70%') : '100%', h || 14);
    return '<div class="sk-col" style="gap:10px">' + out + '</div>';
  }
  function crumb(w) { return bone(w || '42%', 14) + gap(16); }
  function title(lineCount, h) {
    var out = '';
    for (var i = 0; i < lineCount; i++) out += bone(i === lineCount - 1 && lineCount > 1 ? '55%' : '80%', h || 30);
    return '<div class="sk-col" style="gap:10px">' + out + '</div>';
  }
  function chips(widths, h) {
    return '<div class="sk-row sk-noscroll">' + widths.map(function (w) {
      return bone(w + 'px', h || 40, 'sk-pill');
    }).join('') + '</div>';
  }
  function listingCard() {
    return '<div class="sk-card">' + bone('100%', 210, '', 'border-radius:0') +
      '<div class="sk-pad sk-col">' + bone('38%', 12) + bone('78%', 18) + gap(2) + bone('52%', 24) + bone('62%', 12) +
      '</div></div>';
  }

  // ---- one template per page type -------------------------------------------

  var templates = {
    home: function () {
      return '<div class="sk-hero">' +
        bone('38%', 12) + gap(22) + title(2, 34) + gap(18) + lines(3, 14, '60%') + gap(28) +
        bone('100%', 46, 'sk-pill') + gap(12) + bone('100%', 46, 'sk-pill') + gap(28) +
        bone('100%', 96, '', 'border-radius:20px') + gap(28) +
        '<div class="sk-grid3">' + [0, 1, 2].map(function () {
          return '<div class="sk-col" style="gap:8px">' + bone('70%', 24) + bone('90%', 12) + '</div>';
        }).join('') + '</div>' +
        '</div>' + gap(36) + title(1, 30) + gap(12) + bone('60%', 14) + gap(24) +
        '<div class="sk-grid3">' + [0, 1, 2].map(function () {
          return '<div class="sk-col" style="align-items:center">' + bone('100%', 104, '', 'border-radius:16px') + bone('70%', 14) + '</div>';
        }).join('') + '</div>';
    },

    listing: function () {
      return crumb('36%') + bone('58%', 32) + gap(24) +
        '<div class="sk-row">' + bone('auto', 44, 'sk-pill sk-grow') + bone('100px', 44, 'sk-pill') + '</div>' + gap(12) +
        chips([84, 110, 100, 110, 80]) + gap(24) + bone('30%', 14) + gap(16) +
        listingCard() + gap(16) + listingCard();
    },

    detail: function () {
      return crumb('85%') + bone('100%', 264, '', 'border-radius:20px') + gap(28) +
        bone('48%', 14) + gap(14) + title(2, 32) + gap(22) +
        '<div class="sk-card sk-pad sk-col">' + bone('22%', 12) + bone('85%', 28) + bone('60%', 28) + gap(4) + lines(2, 12, '75%') + '</div>' +
        gap(20) + '<div class="sk-grid2">' + [0, 1, 2, 3].map(function () {
          return '<div class="sk-col" style="gap:8px">' + bone('50%', 12) + bone('80%', 18) + '</div>';
        }).join('') + '</div>';
    },

    mapIndex: function () {
      return crumb('40%') + bone('36%', 12) + gap(14) + title(2, 32) + gap(16) + lines(3, 14, '65%') + gap(24) +
        chips([90, 120]) + gap(10) + chips([110, 90]) + gap(24) +
        '<div class="sk-card">' + bone('100%', 200, '', 'border-radius:0') +
        '<div class="sk-pad sk-col">' + bone('55%', 20) + bone('85%', 12) + '</div></div>';
    },

    mapDetail: function () {
      return bone('50%', 22) + gap(14) + chips([104, 92, 84], 32) + gap(16) +
        bone('calc(100% + 32px)', 2000, '', 'margin:0 -16px;border-radius:0');
    },

    gallery: function () {
      return crumb('34%') + bone('42%', 34) + gap(14) + lines(2, 14, '62%') + gap(24) +
        chips([100, 90, 60, 60, 80]) + gap(24) +
        '<div class="sk-grid2">' + [0, 1, 2, 3, 4, 5].map(function () {
          return bone('100%', 212, '', 'border-radius:16px');
        }).join('') + '</div>';
    },

    form: function () {
      return crumb('40%') + title(1, 32) + gap(16) + lines(3, 14, '55%') + gap(28) +
        '<div class="sk-card sk-pad sk-col" style="gap:14px">' + bone('65%', 24) + bone('90%', 12) + gap(6) +
        [0, 1, 2, 3].map(function () {
          return '<div class="sk-col" style="gap:8px">' + bone('32%', 12) + bone('100%', 46, '', 'border-radius:12px') + '</div>';
        }).join('') + gap(4) + bone('100%', 48, 'sk-pill') + '</div>';
    },

    service: function () {
      return crumb('45%') + '<div class="sk-hero">' + gap(60) + bone('40%', 12) + gap(14) + bone('45%', 34) + gap(16) +
        lines(2, 14, '70%') + gap(28) + bone('100%', 46, 'sk-pill') + gap(12) + bone('100%', 46, 'sk-pill') + '</div>' +
        gap(36) + title(2, 28) + gap(16) + lines(4, 14);
    },

    page: function () {
      return crumb('32%') + title(2, 34) + gap(18) + lines(4, 14, '60%') + gap(28) +
        '<div class="sk-card sk-pad"><div class="sk-grid2" style="row-gap:24px">' + [0, 1, 2, 3].map(function () {
          return '<div class="sk-col" style="align-items:center;gap:8px">' + bone('55%', 26) + bone('80%', 12) + '</div>';
        }).join('') + '</div></div>' + gap(36) + title(1, 28) + gap(16) + lines(5, 14);
    },
  };

  function templateFor(url) {
    var path;
    try { path = new URL(url, location.href).pathname.replace(/\/+$/, '') || '/'; } catch (_) { path = '/'; }
    var seg = path.split('/').filter(Boolean);
    if (path === '/') return 'home';
    if (path === '/projects' || (seg.length === 1 && CATEGORIES.indexOf(seg[0]) >= 0)) return 'listing';
    if (seg.length === 2 && CATEGORIES.indexOf(seg[0]) >= 0) return 'detail';
    if (path === '/map') return 'mapIndex';
    if (seg[0] === 'map') return 'mapDetail';
    if (path === '/gallery') return 'gallery';
    if (seg[0] === 'services') return 'service';
    if (/^(contact|consultation|login|register|forgot-password|reset-password|account)$/.test(seg[0])) return 'form';
    return 'page';
  }

  // ---- overlay ---------------------------------------------------------------

  var root = null, chrome = [], safety = 0;

  function installStyles() {
    if (installStyles.done) return;
    installStyles.done = true;
    var sheet = new CSSStyleSheet();
    sheet.replaceSync(CSS);
    document.adoptedStyleSheets = document.adoptedStyleSheets.concat(sheet);
  }

  function shellChrome() {
    var header = document.createElement('div');
    header.className = 'sk-header';
    header.innerHTML = bone('32px', 32, '', 'border-radius:10px') + bone('116px', 16) +
      '<div class="sk-grow"></div>' + bone('24px', 24, 'sk-pill') + bone('76px', 32, 'sk-pill');
    var tabbar = document.createElement('div');
    tabbar.className = 'sk-tabbar';
    var tab = '<div class="sk-tab">' + bone('22px', 22, '', 'border-radius:6px') + bone('40px', 10) + '</div>';
    tabbar.innerHTML = tab + tab + '<div class="sk-tab"><div class="sk-fab"></div></div>' + tab + tab;
    return [header, tabbar];
  }

  function visibleBottom(el) {
    if (!el) return 0;
    var r = el.getBoundingClientRect();
    return r.height && getComputedStyle(el).display !== 'none' ? Math.max(0, innerHeight - r.top) : 0;
  }

  function show(url, motion) {
    if (!document.body) return;
    installStyles();
    hide(true);

    var header = document.querySelector(HEADER);
    var tabbar = document.querySelector(TABBAR);
    if (!header && !tabbar) {
      chrome = shellChrome();
      chrome.forEach(function (el) { document.body.appendChild(el); });
      header = chrome[0];
      tabbar = chrome[1];
    }

    root = document.createElement('div');
    root.className = 'sk-root' + (motion && motion !== 'none' ? ' sk-in-' + motion : '');
    root.setAttribute('aria-busy', 'true');
    root.setAttribute('aria-label', 'Loading');
    root.style.top = (header ? Math.max(0, header.getBoundingClientRect().bottom) : 0) + 'px';
    root.style.bottom = visibleBottom(tabbar) + 'px';
    root.innerHTML = templates[templateFor(url)]();
    // Keep the page underneath from scrolling. (Not overflow:hidden on <html>/<body>:
    // that breaks the site's sticky header.)
    root.addEventListener('touchmove', function (e) { e.preventDefault(); }, { passive: false });
    root.addEventListener('wheel', function (e) { e.preventDefault(); }, { passive: false });
    document.body.appendChild(root);
    try { sessionStorage.setItem(FLAG, '1'); } catch (_) {}

    // Navigation cancelled without the app noticing (e.g. a 204): don't stay stuck.
    safety = setTimeout(function () { hide(); }, 30000);
  }

  function hide(immediate) {
    clearTimeout(safety);
    try { sessionStorage.removeItem(FLAG); } catch (_) {}
    var nodes = (root ? [root] : []).concat(chrome);
    root = null;
    chrome = [];
    nodes.forEach(function (el) {
      if (immediate) return el.remove();
      el.classList.add('sk-out');
      setTimeout(function () { el.remove(); }, 200);
    });
  }

  window.__rhSkeleton = {
    show: show,
    hide: hide,
    isShowing: function () { return !!root; },
    templateFor: templateFor,
  };

  // ---- triggers --------------------------------------------------------------

  var tabTap = false;
  addEventListener('click', function (e) {
    tabTap = !!(e.target.closest && e.target.closest(TABBAR + ' a[href]'));
  }, true);

  // Link taps, form submits and scripted navigations to another page on this site.
  // (Back/forward are driven by the app, which knows the destination.)
  if (window.navigation) {
    navigation.addEventListener('navigate', function (e) {
      var dest = e.destination && e.destination.url;
      if (!dest || e.hashChange || e.downloadRequest !== null || e.navigationType === 'reload' ||
          e.navigationType === 'traverse') return;
      var u = new URL(dest);
      if (u.origin !== location.origin) return;
      var motion = tabTap ? 'tab' : 'forward';
      tabTap = false;
      // Let the page's own handlers decide first (e.g. it may intercept the navigation).
      queueMicrotask(function () { if (!e.defaultPrevented) show(dest, motion); });
    });
  }

  // Coming back from the back/forward cache: the skeleton must not linger.
  addEventListener('pageshow', function (e) { if (e.persisted) hide(true); });
})();
