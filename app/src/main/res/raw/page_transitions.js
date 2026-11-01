// Native-feeling page transitions for a multi-page site, using cross-document
// View Transitions. Injected at document start into every page, so both the
// outgoing and incoming page opt in.
//
//  - Forward navigation: Material "shared axis X" (old page drifts left and fades,
//    new page drifts in from the right).
//  - Back navigation:    the same, mirrored.
//  - Tab bar switches:   Material "fade through" (no sideways motion), like native tabs.
//  - Skeleton -> page:   a quick in-place cross-fade. When skeleton.js already
//                        played the "new screen" motion, the real page just
//                        replaces the skeleton, like content filling in natively.
//  - Reloads:            no animation.
// The header, announcement ticker and bottom tab bar are captured on their own,
// so they stay put while only the page content moves, as with native app chrome.
(function () {
  if (window.__rhTransitions) return;
  window.__rhTransitions = true;
  if (!('CSSStyleSheet' in window) || !('adoptedStyleSheets' in document)) return;

  var EASE = 'cubic-bezier(0.2, 0, 0, 1)'; // Material 3 "emphasized"
  var css = `
    @view-transition { navigation: auto; }

    header.sticky                         { view-transition-name: rh-header; }
    .ticker-wrap                          { view-transition-name: rh-ticker; }
    nav[aria-label="Quick navigation"]    { view-transition-name: rh-tabbar; }

    ::view-transition-group(*) { animation-duration: 300ms; animation-timing-function: ${EASE}; }

    @media (prefers-reduced-motion: no-preference) {
      ::view-transition-old(root) { animation: 300ms ${EASE} both rh-out-start; }
      ::view-transition-new(root) { animation: 300ms ${EASE} both rh-in-end; }

      html:active-view-transition-type(back)::view-transition-old(root) { animation-name: rh-out-end; }
      html:active-view-transition-type(back)::view-transition-new(root) { animation-name: rh-in-start; }

      html:active-view-transition-type(tab)::view-transition-old(root) { animation: 90ms linear both rh-fade-out; }
      html:active-view-transition-type(tab)::view-transition-new(root) { animation: 210ms ${EASE} 90ms both rh-fade-in-scale; }

      html:active-view-transition-type(fill)::view-transition-old(root) { animation: 180ms linear both rh-fade-out; }
      html:active-view-transition-type(fill)::view-transition-new(root) { animation: 220ms ${EASE} both rh-fade-in; }
    }

    @keyframes rh-out-start { 0% { transform: none; opacity: 1 } 35% { opacity: 0 } 100% { transform: translateX(-30px); opacity: 0 } }
    @keyframes rh-out-end   { 0% { transform: none; opacity: 1 } 35% { opacity: 0 } 100% { transform: translateX(30px);  opacity: 0 } }
    @keyframes rh-in-end    { 0% { transform: translateX(30px);  opacity: 0 } 35% { opacity: 0 } 100% { transform: none; opacity: 1 } }
    @keyframes rh-in-start  { 0% { transform: translateX(-30px); opacity: 0 } 35% { opacity: 0 } 100% { transform: none; opacity: 1 } }
    @keyframes rh-fade-out  { to { opacity: 0 } }
    @keyframes rh-fade-in   { from { opacity: 0 } }
    @keyframes rh-fade-in-scale { from { opacity: 0; transform: scale(0.92) } to { opacity: 1; transform: none } }
  `;
  try {
    var sheet = new CSSStyleSheet();
    sheet.replaceSync(css);
    document.adoptedStyleSheets = document.adoptedStyleSheets.concat(sheet);
  } catch (e) {
    return;
  }

  var TAB_KEY = 'rh-nav-tab';
  var SKELETON_KEY = 'rh-skeleton'; // set by skeleton.js while a skeleton is on screen

  // Remember when a navigation came from the tab bar (read by the next page).
  addEventListener('click', function (e) {
    var a = e.target.closest && e.target.closest('a[href]');
    if (!a) return;
    var inTabs = a.closest('nav[aria-label="Quick navigation"]');
    try { inTabs ? sessionStorage.setItem(TAB_KEY, '1') : sessionStorage.removeItem(TAB_KEY); } catch (_) {}
  }, true);

  function isBack(activation) {
    return activation && activation.navigationType === 'traverse' && activation.from &&
      activation.entry.index < activation.from.index;
  }

  function typeFor(activation, tabFlag) {
    if (!activation) return null;
    if (activation.navigationType === 'reload') return 'skip';
    if (isBack(activation)) return 'back';
    if (activation.navigationType === 'traverse') return 'forward';
    return tabFlag ? 'tab' : 'forward';
  }

  function tabFlag(clear) {
    try {
      var v = sessionStorage.getItem(TAB_KEY) === '1';
      if (clear) sessionStorage.removeItem(TAB_KEY);
      return v;
    } catch (_) { return false; }
  }

  // Outgoing page.
  addEventListener('pageswap', function (e) {
    if (!e.viewTransition) return;
    var t = typeFor(e.activation, tabFlag(false));
    if (t === 'skip') e.viewTransition.skipTransition();
    else if (t) e.viewTransition.types.add(t);
  });

  function skeletonFlag() {
    try {
      var v = sessionStorage.getItem(SKELETON_KEY) === '1';
      sessionStorage.removeItem(SKELETON_KEY);
      return v;
    } catch (_) { return false; }
  }

  // Incoming page.
  addEventListener('pagereveal', function (e) {
    var tab = tabFlag(true), skeleton = skeletonFlag();
    if (!e.viewTransition) return;
    var t = skeleton ? 'fill' : typeFor(window.navigation && navigation.activation, tab);
    if (t === 'skip') e.viewTransition.skipTransition();
    else if (t) e.viewTransition.types.add(t);
  });
})();
