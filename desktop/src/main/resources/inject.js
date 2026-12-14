/* TV Stream — injecté au démarrage de chaque frame (main + iframes). */
(function () {
  if (window.__tvInjected) return;
  window.__tvInjected = true;

  // 1) Pas de popups / nouveaux onglets
  try {
    var noop = function () { return null; };
    Object.defineProperty(window, 'open', { value: noop, writable: false, configurable: false });
  } catch (e) { try { window.open = function () { return null; }; } catch (e2) {} }
  try { window.alert = function () {}; window.confirm = function () { return false; }; window.prompt = function () { return null; }; } catch (e) {}

  // 2) CSS anti-bannières (sélecteurs prudents pour ne pas casser les lecteurs)
  var css = [
    '[id^="ad-"],[id^="ads-"],[id*="_ad_"],[class^="ad-"],[class*=" ad-"],[class*="adsbygoogle"],',
    '[class*="popunder"],[id*="popunder"],[class*="pop-up"],[id*="pop-up"],',
    '[class*="banner-ad"],[class*="ad-banner"],[id*="banner-ad"],.ads,.adsbox,.ad-container,',
    'iframe[src*="ads"],iframe[src*="doubleclick"],ins.adsbygoogle,',
    'a[href*="/aff/"],a[target="_blank"][rel*="sponsored"]',
    '{display:none!important;visibility:hidden!important;pointer-events:none!important}',
    'video{object-fit:contain!important;background:#000}'
  ].join('');
  function addCss() {
    try {
      if (document.getElementById('__tvcss')) return;
      var s = document.createElement('style'); s.id = '__tvcss'; s.textContent = css;
      (document.head || document.documentElement).appendChild(s);
    } catch (e) {}
  }

  // 3) Suppression des overlays plein écran (faux boutons play, calques cliquables)
  function cleanOverlays() {
    try {
      var vw = window.innerWidth, vh = window.innerHeight, area = vw * vh;
      var all = document.querySelectorAll('body *');
      for (var i = 0; i < all.length; i++) {
        var el = all[i];
        if (el.tagName === 'VIDEO' || el.tagName === 'IFRAME' || el.id === '__tvcss') continue;
        var st = getComputedStyle(el);
        if (st.position !== 'fixed' && st.position !== 'absolute') continue;
        var z = parseInt(st.zIndex, 10);
        if (isNaN(z) || z < 1000) continue;
        var r = el.getBoundingClientRect();
        if (r.width * r.height < area * 0.3) continue;
        if (el.querySelector('video, iframe')) continue;
        // calque transparent ou pub couvrante
        el.parentNode && el.parentNode.removeChild(el);
      }
      var links = document.querySelectorAll('a[target="_blank"]');
      for (var j = 0; j < links.length; j++) links[j].removeAttribute('target');
    } catch (e) {}
  }

  // 3b) Faux captchas / "Click Allow" (pubs push) : suppression du calque qui les contient
  var FAKE = /not a robot|i'?m not a robot|confirm you are not|click (the )?["']?allow|press ["']?allow|appuyez sur .?autoriser|cliquez sur .?autoriser|verify you are (a )?human|are you a robot|pour continuer.{0,20}autoriser/i;
  var REAL_CAPTCHA = /challenges\.cloudflare\.com|google\.com\/recaptcha|recaptcha\.net|hcaptcha\.com/;
  function positioned(el) { var p = getComputedStyle(el).position; return p === 'fixed' || p === 'absolute' || p === 'sticky'; }
  function killFakeCaptchas() {
    if (REAL_CAPTCHA.test(location.href)) return;
    try {
      var walker = document.createTreeWalker(document.body || document.documentElement, NodeFilter.SHOW_TEXT, null);
      var hits = [], node;
      while ((node = walker.nextNode())) { if (node.nodeValue && node.nodeValue.length < 200 && FAKE.test(node.nodeValue)) hits.push(node.parentElement); }
      if (!hits.length) return;
      if (window.top !== window) {
        // frame pub entière : demander au parent de la supprimer
        try { window.parent.postMessage({ __tvkillframe: true }, '*'); } catch (e) {}
        document.documentElement.style.display = 'none';
        return;
      }
      hits.forEach(function (el) {
        var cand = null, cur = el;
        while (cur && cur !== document.body && cur !== document.documentElement) {
          if (cur.querySelector && cur.querySelector('video')) break;
          if (positioned(cur)) cand = cur;
          cur = cur.parentElement;
        }
        cand = cand || el.closest('div') || el;
        if (cand && cand.parentNode) cand.parentNode.removeChild(cand);
      });
      // flou appliqué au reste de la page par la pub
      [document.documentElement, document.body].forEach(function (e) { if (e) { e.style.filter = 'none'; e.style.overflow = ''; } });
    } catch (e) {}
  }
  window.addEventListener('message', function (ev) {
    if (!ev.data || ev.data.__tvkillframe !== true) return;
    var frames = document.getElementsByTagName('iframe');
    for (var i = 0; i < frames.length; i++) {
      if (frames[i].contentWindow === ev.source) {
        var f = frames[i], cand = f, cur = f.parentElement;
        while (cur && cur !== document.body) { if (cur.querySelector('video')) break; if (positioned(cur) && cur.getElementsByTagName('iframe').length === 1) cand = cur; cur = cur.parentElement; }
        cand.parentNode && cand.parentNode.removeChild(cand);
        break;
      }
    }
  }, false);
  try { if (navigator.serviceWorker) { navigator.serviceWorker.register = function () { return Promise.reject(new Error('blocked')); }; } } catch (e) {}
  try { if (window.Notification) { Notification.requestPermission = function () { return Promise.resolve('denied'); }; } } catch (e) {}

  // 4) Contrôle vidéo
  function videos() { return Array.prototype.slice.call(document.querySelectorAll('video')); }
  function mainVideo() {
    var v = videos(), best = null, bestA = 0;
    for (var i = 0; i < v.length; i++) {
      var r = v[i].getBoundingClientRect(), a = r.width * r.height;
      if (a >= bestA) { best = v[i]; bestA = a; }
    }
    return best;
  }
  function act(cmd, val) {
    if (cmd === 'report') { reported = false; reportVideo(); checkDead(); return; }
    if (cmd === 'theater') { tvTheater = !!val; return; }
    var v = mainVideo(); if (!v) return;
    try {
      if (cmd === 'toggle') { if (v.paused) v.play(); else v.pause(); }
      else if (cmd === 'play') v.play();
      else if (cmd === 'pause') v.pause();
      else if (cmd === 'seek') v.currentTime = Math.max(0, (v.currentTime || 0) + val);
      else if (cmd === 'seekTo') {
        var go = function () { try { v.currentTime = val; if (v.paused) v.play(); } catch (e) {} };
        if (v.readyState >= 1 && v.duration > 0) go(); else v.addEventListener('loadedmetadata', go, { once: true });
      }
      else if (cmd === 'fullscreen' && v.requestFullscreen) v.requestFullscreen();
    } catch (e) {}
  }
  function broadcast(msg) {
    act(msg.__tvcmd, msg.v);
    for (var i = 0; i < window.frames.length; i++) {
      try { window.frames[i].postMessage(msg, '*'); } catch (e) {}
    }
  }
  window.__tvBroadcast = function (cmd, val) { broadcast({ __tvcmd: cmd, v: val || 0 }); };
  window.addEventListener('message', function (ev) {
    var d = ev.data;
    if (d && typeof d === 'object' && d.__tvcmd) broadcast(d);
  }, false);

  // Pont vers l'app : direct si TvBridge est injecté dans cette frame, sinon relais par la page principale
  // Les méthodes Java exigent le nombre exact d'arguments
  function callBridge(name, a, b) {
    if (name === 'onProgress') window.TvBridge.onProgress(a, b);
    else if (name === 'onVideo') window.TvBridge.onVideo(!!a);
    else if (name === 'onDead') window.TvBridge.onDead();
    else if (name === 'onVideoHost') window.TvBridge.onVideoHost(String(a), Number(b) || 0);
    else if (name === 'onFullscreenExit') window.TvBridge.onFullscreenExit();
    else if (name === 'onEnded') window.TvBridge.onEnded();
  }
  function bridge(name, a, b) {
    try { if (window.TvBridge && window.TvBridge[name]) { callBridge(name, a, b); return; } } catch (e) {}
    try { if (window.top !== window) window.top.postMessage({ __tvbridge: name, a: a, b: b }, '*'); } catch (e) {}
  }
  if (window.top === window) {
    window.addEventListener('message', function (ev) {
      var d = ev.data;
      if (d && d.__tvbridge && window.TvBridge) { try { callBridge(d.__tvbridge, d.a, d.b); } catch (e) {} }
    }, false);
  }
  setInterval(function () {
    var v = mainVideo();
    if (v && v.duration > 0 && isFinite(v.duration) && v.currentTime > 0) bridge('onProgress', v.currentTime, v.duration);
  }, 3000);
  document.addEventListener('pause', function (e) {
    var v = e.target; if (v && v.tagName === 'VIDEO' && v.duration > 0) bridge('onProgress', v.currentTime, v.duration);
  }, true);
  // fin de la vidéo → épisode suivant (côté app)
  document.addEventListener('ended', function (e) {
    var v = e.target; if (v && v.tagName === 'VIDEO' && v.duration > 60) bridge('onEnded');
  }, true);

  // 6) Image : meilleure qualité disponible + rendu un peu plus net (réglage « Image plus nette »)
  if (window.__tvEnhance) {
    css += 'video{filter:contrast(1.07) saturate(1.12) brightness(1.02)!important}';
    // instances hls.js créées par les lecteurs (window.Hls posé par leur script)
    try {
      var patchHls = function (H) {
        if (!H || !H.prototype || H.__tvp) return; H.__tvp = 1;
        var a = H.prototype.attachMedia;
        if (a) H.prototype.attachMedia = function () { (window.__tvHls = window.__tvHls || []).push(this); return a.apply(this, arguments); };
      };
      var _H = window.Hls; if (_H) patchHls(_H);
      Object.defineProperty(window, 'Hls', { configurable: true, get: function () { return _H; }, set: function (v) { _H = v; try { patchHls(v); } catch (e) {} } });
    } catch (e) {}
  }
  var qDone = false, stalls = 0, forced = [];
  function bestQuality() {
    if (!window.__tvEnhance || qDone) return;
    try {
      (window.__tvHls || []).forEach(function (h) {
        var lv = h.levels || []; if (lv.length < 2) return;
        var bi = 0; for (var i = 1; i < lv.length; i++) if ((lv[i].height || 0) * 1e7 + (lv[i].bitrate || 0) > (lv[bi].height || 0) * 1e7 + (lv[bi].bitrate || 0)) bi = i;
        if (h.currentLevel !== bi) h.currentLevel = bi;
        forced.push(function () { h.currentLevel = -1; }); qDone = true;
      });
    } catch (e) {}
    try {
      if (window.jwplayer) {
        var p = window.jwplayer();
        var ql = p && p.getQualityLevels ? p.getQualityLevels() || [] : [];
        if (ql.length > 1) {
          var bi2 = -1, bh = -1, auto = -1;
          ql.forEach(function (q, i) {
            var lab = String(q.label || '');
            if (/auto/i.test(lab)) { auto = i; return; }
            var h = q.height || parseInt(lab, 10) || (q.bitrate ? q.bitrate / 1e4 : 0);
            if (h > bh) { bh = h; bi2 = i; }
          });
          if (bi2 >= 0) {
            if (p.getCurrentQuality() !== bi2) p.setCurrentQuality(bi2);
            if (auto >= 0) forced.push(function () { p.setCurrentQuality(auto); });
            qDone = true;
          }
        }
      }
    } catch (e) {}
    try {
      if (window.videojs && window.videojs.getPlayers) {
        var ps = window.videojs.getPlayers();
        Object.keys(ps).forEach(function (k) {
          var pl = ps[k]; if (!pl || !pl.qualityLevels) return;
          var lv = pl.qualityLevels(); if (lv.length < 2) return;
          var mx = 0; for (var i = 0; i < lv.length; i++) mx = Math.max(mx, lv[i].height || 0);
          if (!mx) return;
          for (var j = 0; j < lv.length; j++) lv[j].enabled = (lv[j].height || 0) === mx;
          forced.push(function () { for (var j = 0; j < lv.length; j++) lv[j].enabled = true; });
          qDone = true;
        });
      }
    } catch (e) {}
  }
  // connexion trop lente pour la meilleure qualité (la vidéo bloque) → on rend la main à l'automatique
  document.addEventListener('waiting', function (e) {
    if (!forced.length || !e.target || e.target.tagName !== 'VIDEO' || !(e.target.currentTime > 5)) return;
    if (++stalls >= 3) { forced.forEach(function (f) { try { f(); } catch (x) {} }); forced = []; }
  }, true);

  // Lien mort côté hébergeur (dans l'iframe du lecteur)
  var NOSTREAM = /no streams found|couldn'?t find any working sources/i;
  function checkDead() {
    try {
      // lecteurs qui affichent leur propre message d'échec par-dessus une balise vidéo vide (Vidora)
      if (window.top !== window && document.body && NOSTREAM.test(document.body.innerText.slice(0, 2000))) { bridge('onDead'); return; }
      if (window.top === window || mainVideo()) return;
      // seulement la grande frame du lecteur (pas une petite iframe pub / cachée)
      if (window.innerWidth < 500 || window.innerHeight < 250) return;
      var t = (document.title + ' ' + (document.body ? document.body.innerText.slice(0, 300) : ''));
      if (/404|not found|file (was )?(deleted|removed)|n'existe plus|no longer available|expired or has been deleted|video unavailable|fichier supprim/i.test(t)) bridge('onDead');
    } catch (e) {}
  }
  setTimeout(checkDead, 2500);

  var reported = false;
  function reportVideo() {
    if (reported) return;
    var v = mainVideo();
    if (v) {
      reported = true;
      bridge('onVideo', true);
      try { bridge('onVideoHost', location.host, v.duration || 0); } catch (e) {}
      try { v.setAttribute('playsinline', ''); if (v.paused && window.__tvAutoplay !== false) v.play(); } catch (e) {}
    }
  }

  // 5) Bouton plein écran des lecteurs : dans l'app la vidéo est déjà en plein écran (mode « théâtre »),
  //    le bouton ne changeait rien et on restait coincé dans le film → il sert à quitter la vidéo.
  var tvTheater = false;
  (function () {
    function wrap(orig) {
      return function () {
        var gesture = !navigator.userActivation || navigator.userActivation.isActive;
        if (tvTheater && gesture) { bridge('onFullscreenExit'); return Promise.resolve(); }
        return orig ? orig.apply(this, arguments) : Promise.resolve();
      };
    }
    try {
      var EP = Element.prototype;
      ['requestFullscreen', 'webkitRequestFullscreen', 'webkitRequestFullScreen'].forEach(function (k) {
        if (EP[k] || k === 'requestFullscreen') EP[k] = wrap(EP[k]);
      });
      if (window.HTMLVideoElement) {
        var VP = HTMLVideoElement.prototype;
        ['webkitEnterFullscreen', 'webkitEnterFullScreen'].forEach(function (k) { if (VP[k]) VP[k] = wrap(VP[k]); });
      }
      var DP = Document.prototype;
      ['exitFullscreen', 'webkitExitFullscreen', 'webkitCancelFullScreen'].forEach(function (k) {
        var o = DP[k] || document[k]; if (o) DP[k] = wrap(o);
      });
      // plein écran annoncé disponible : sinon certains lecteurs désactivent le bouton
      ['fullscreenEnabled', 'webkitFullscreenEnabled'].forEach(function (k) {
        try { Object.defineProperty(DP, k, { get: function () { return true; }, configurable: true }); } catch (e) {}
      });
    } catch (e) {}
  })();

  var ticks = 0;
  function tick() { addCss(); cleanOverlays(); killFakeCaptchas(); reportVideo(); bestQuality(); if (++ticks <= 60 && ticks % 4 === 0) checkDead(); }
  document.addEventListener('DOMContentLoaded', tick);
  window.addEventListener('load', tick);
  var n = 0, iv = setInterval(function () { tick(); if (++n > 600) clearInterval(iv); }, 1000);
  try {
    var pend = false;
    new MutationObserver(function () { if (pend) return; pend = true; setTimeout(function () { pend = false; addCss(); reportVideo(); killFakeCaptchas(); }, 250); }).observe(document.documentElement, { childList: true, subtree: true });
  } catch (e) {}
})();
