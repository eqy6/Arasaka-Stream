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
    'video{object-fit:contain!important;background:#000}',
    // boutons affichés (télécommande) : affichage classique, sinon l'image peut se retrouver en petit dans un coin
    'html.__tvnav video{filter:brightness(1.01)!important}'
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
    if (cmd === 'navOn') { navStart(); return; }
    if (cmd === 'navOff') { navStop(); return; }
    if (cmd === 'navMove') { navMove(val); return; }
    if (cmd === 'navOk') { navOk(); return; }
    if (cmd === 'navBack') { navBack(); return; }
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
    // pas sur TV : le filtre empêche l'affichage direct par la puce vidéo (mesuré : 35 % d'images perdues contre 5 %)
    if (!window.__tvIsTv) css += 'video{filter:contrast(1.07) saturate(1.12) brightness(1.02)!important}';
  }
  // Moteur hls.js enfermé dans le code du lecteur (JW Player, Vidora, Voe…) : ses réglages sont relevés quand il les
  // copie au démarrage. Plus d'avance chargée, et le film déjà vu n'est plus gardé en entier en mémoire.
  (function () {
    var MIN = { maxBufferLength: 60, maxMaxBufferLength: 180, maxBufferSize: 100 * 1000 * 1000 };
    // la valeur corrigée le reste même si le lecteur la rebaisse ensuite (JW Player plafonne à 25 s)
    var define = Object.defineProperty, FIX = {};
    function lock(o, k, v) {
      var cur = FIX[k](v);
      define(o, k, { enumerable: true, configurable: true, get: function () { return cur; }, set: function (n) { cur = FIX[k](n); } });
      return o;
    }
    Object.keys(MIN).forEach(function (k) { FIX[k] = function (v) { return typeof v === 'number' && v < MIN[k] ? MIN[k] : v; }; });
    FIX.backBufferLength = function (v) { return typeof v === 'number' && v > 30 ? 30 : v; };
    Object.keys(FIX).forEach(function (k) {
      try { define(Object.prototype, k, { configurable: true, enumerable: false, get: function () { return undefined; }, set: function (v) { lock(this, k, v); } }); } catch (e) {}
    });
    // copies de réglages faites par defineProperty (code compilé des lecteurs)
    Object.defineProperty = function (o, k, d) {
      if (typeof k === 'string' && FIX.hasOwnProperty(k) && d && 'value' in d && o !== Object.prototype) return lock(o, k, d.value);
      return define(o, k, d);
    };
  })();
  // réserve de vidéo plus longue (jusqu'à 2 min d'avance) : une baisse passagère de connexion ne coupe plus le film
  function moreBuffer(h) {
    try {
      var c = h.config; if (!c) return;
      c.maxBufferLength = Math.max(c.maxBufferLength || 0, 60);
      c.maxMaxBufferLength = Math.max(Math.min(c.maxMaxBufferLength || 0, 600), 120);
      c.maxBufferSize = Math.max(c.maxBufferSize || 0, 120 * 1000 * 1000);
      c.backBufferLength = 20;
    } catch (e) {}
  }
  // instances hls.js créées par les lecteurs (window.Hls posé par leur script)
  try {
    var patchHls = function (H) {
      if (!H || !H.prototype || H.__tvp) return; H.__tvp = 1;
      var a = H.prototype.attachMedia;
      if (a) H.prototype.attachMedia = function () { moreBuffer(this); (window.__tvHls = window.__tvHls || []).push(this); return a.apply(this, arguments); };
    };
    var _H = window.Hls; if (_H) patchHls(_H);
    Object.defineProperty(window, 'Hls', { configurable: true, get: function () { return _H; }, set: function (v) { _H = v; try { patchHls(v); } catch (e) {} } });
  } catch (e) {}
  var qDone = false, stalls = 0, forced = [];
  // qualité max seulement si la connexion mesurée la tient largement ; sinon le lecteur s'adapte seul
  function tooFast(rate, bw) { return rate > 0 && (!(bw > 0) || rate > bw * 0.6); }
  function bestQuality() {
    if (!window.__tvEnhance || qDone) return;
    try {
      (window.__tvHls || []).forEach(function (h) {
        var lv = h.levels || []; if (lv.length < 2) return;
        var bi = 0; for (var i = 1; i < lv.length; i++) if ((lv[i].height || 0) * 1e7 + (lv[i].bitrate || 0) > (lv[bi].height || 0) * 1e7 + (lv[bi].bitrate || 0)) bi = i;
        if (tooFast(lv[bi].bitrate, h.bandwidthEstimate)) return;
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
          if (bi2 >= 0 && !tooFast(ql[bi2].bitrate, p.getConfig && p.getConfig().bandwidthEstimate)) {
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
  var lastSeek = 0;
  document.addEventListener('seeking', function () { lastSeek = Date.now(); }, true);
  document.addEventListener('waiting', function (e) {
    if (!forced.length || !e.target || e.target.tagName !== 'VIDEO' || !(e.target.currentTime > 5)) return;
    if (Date.now() - lastSeek < 6000) return;      // attente normale après un saut
    if (++stalls >= 1) { forced.forEach(function (f) { try { f(); } catch (x) {} }); forced = []; }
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

  // 7) Télécommande : navigation de bouton en bouton dans les lecteurs (▲▼◀▶, OK, Retour), menus compris.
  //    La page choisit l'élément et l'entoure ; l'app fait le vrai survol / clic aux coordonnées envoyées.
  var nav = null;   // { el, x, ring, stack, timer }
  var NAV_SEL = 'button,a[href],select,input:not([type=hidden]),[role=button],[role=menuitem],[role=menuitemradio],[role=menuitemcheckbox],[role=option],[role=switch],[role=tab],[role=radio],[role=slider],[tabindex]:not([tabindex="-1"]),.jw-icon,.vjs-control,.plyr__control';
  // plein écran (déjà le cas), image dans l'image, diffusion : sans intérêt sur la TV
  var NAV_SKIP = /full-?_?screen|plein.?.?cran|picture.?in.?picture|\bpip\b|airplay|chromecast|\bcast\b|jw-logo/i;
  function navName(el) {
    var c = el.className; c = c && c.baseVal !== undefined ? c.baseVal : c;
    return [el.getAttribute('aria-label'), el.getAttribute('title'), el.id, c, el.getAttribute('data-plyr')].join(' ');
  }
  function center(r) { return { x: r.left + r.width / 2, y: r.top + r.height / 2 }; }
  function deepHit(x, y) {
    var e = document.elementFromPoint(x, y);
    while (e && e.shadowRoot) { var i = e.shadowRoot.elementFromPoint(x, y); if (!i || i === e) break; e = i; }
    return e;
  }
  function up(el) { return el.parentElement || (el.getRootNode && el.getRootNode().host) || null; }
  function inside(el, box) { for (var p = el; p; p = up(p)) if (p === box) return true; return false; }
  function navShown(el) {
    var op = 1;
    for (var p = el; p; p = up(p)) {
      var s = getComputedStyle(p);
      if (p === el && s.visibility !== 'visible') return false;
      if (s.display === 'none') return false;
      op *= parseFloat(s.opacity); if (op < 0.1) return false;
    }
    return true;
  }
  function scroller(el) {
    for (var p = up(el); p && p !== document.body && p !== document.documentElement; p = up(p))
      if (p.scrollHeight > p.clientHeight + 4 && /auto|scroll/.test(getComputedStyle(p).overflowY)) return p;
    return null;
  }
  function navList() {
    var out = [], W = innerWidth, H = innerHeight;
    (function walk(root) {
      var all = root.querySelectorAll('*');
      for (var i = 0; i < all.length; i++) {
        var el = all[i];
        if (el.shadowRoot) walk(el.shadowRoot);
        if (el.tagName === 'VIDEO' || el.tagName === 'IFRAME' || el.__tvring || el.disabled) continue;
        if (el.tagName === 'TEXTAREA' || (el.tagName === 'INPUT' && /^(text|number|search|file|url|email)$/.test(el.type))) continue;   // pas de clavier
        // vrai lien (logo du lecteur, pub) : il ferait quitter le film
        if (el.closest('a[href]')) { var hr = el.closest('a[href]').getAttribute('href') || ''; if (hr && !/^(#|javascript:)/i.test(hr)) continue; }
        var ok = el.matches(NAV_SEL);
        if (!ok) {
          if (getComputedStyle(el).cursor !== 'pointer') continue;
          var pa = up(el); if (pa && getComputedStyle(pa).cursor === 'pointer') continue;
        }
        var r = el.getBoundingClientRect();
        if (r.width < 10 || r.height < 2 || r.width * r.height > W * H * 0.35) continue;
        if (NAV_SKIP.test(navName(el))) continue;
        if (/^\s*-?\d+:\d\d(:\d\d)?\s*$/.test(el.textContent || '')) continue;   // temps écoulé / durée : pas un bouton
        var slider = el.getAttribute('role') === 'slider' || el.type === 'range' || /slider|progress|seek|timeline/i.test(navName(el));
        // barre de progression sans nom : très large et fine, sans texte (un clic dessus ferait sauter le film)
        if (!slider && r.width > W * 0.5 && r.height < H * 0.12 && !/[a-z]{3}/i.test(el.textContent || '')) slider = true;
        if (slider && r.width < W * 0.4) { if (el.getAttribute('role') === 'slider' || el.type === 'range') continue; slider = false; }
        if (!slider && r.height < 10) continue;
        if (!navShown(el)) continue;
        var c = center(r), sc = scroller(el), off = false;
        if (sc) { var b = sc.getBoundingClientRect(); off = c.y < b.top || c.y > b.bottom; }
        if (!off) {
          if (c.x < 0 || c.y < 0 || c.x > W || c.y > H) continue;
          var h = deepHit(c.x, c.y);
          if (!slider && !(h && inside(h, el))) continue;
        }
        out.push({ el: el, r: r, seek: slider, sc: sc, off: off });
      }
    })(document);
    // film pas encore lancé : image « Play » posée au milieu sur un fond cliquable plein écran (Voe)
    var mv = mainVideo();
    if (mv && !mv.currentTime) {
      var mid = deepHit(W / 2, H / 2), mr = mid && mid.getBoundingClientRect();
      var link = mid && mid.closest('a[href]');
      var known = mid && out.filter(function (o) { return !o.seek && inside(mid, o.el); })[0];
      if (known) known.mid = true;
      else if (mid && mid.tagName !== 'VIDEO' && mid.tagName !== 'IFRAME' && !(link && !/^(#|javascript:)/i.test(link.getAttribute('href') || '#')) &&
          getComputedStyle(mid).cursor === 'pointer' && mr.width * mr.height < W * H * 0.35) out.push({ el: mid, r: mr, seek: false, sc: null, off: false, mid: true });
    }
    // un conteneur de plusieurs boutons n'est pas un bouton ; l'icône d'un bouton non plus
    return out.filter(function (a) {
      var kids = 0;
      for (var i = 0; i < out.length; i++) {
        var b = out[i]; if (b === a) continue;
        if (inside(b.el, a.el)) { if (!a.seek) kids++; }
      }
      if (kids >= 2) return false;
      for (var j = 0; j < out.length; j++) {
        var o = out[j]; if (o === a || !inside(a.el, o.el)) continue;
        var n = 0; for (var k = 0; k < out.length; k++) if (out[k] !== o && inside(out[k].el, o.el)) n++;
        if (o.seek || n < 2) return false;
      }
      return true;
    });
  }
  // position dans la page principale (chaque cadre parent ajoute son décalage) → app
  function navSend(type, x, y) {
    if (window.top === window) { try { window.TvBridge.onNav(type, x, y, innerWidth); } catch (e) {} }
    else try { window.parent.postMessage({ __tvnav: type, x: x, y: y }, '*'); } catch (e) {}
  }
  window.addEventListener('message', function (ev) {
    var d = ev.data; if (!d || !d.__tvnav) return;
    var fr = document.getElementsByTagName('iframe');
    for (var i = 0; i < fr.length; i++) if (fr[i].contentWindow === ev.source) {
      var r = fr[i].getBoundingClientRect(); navSend(d.__tvnav, d.x + r.left, d.y + r.top); return;
    }
  }, false);
  function navDraw(quiet) {
    if (!nav || !nav.el) return;
    var r = nav.el.getBoundingClientRect(), c = center(r), p = 5;
    var s = nav.ring.style;
    s.left = (r.left - p) + 'px'; s.top = (r.top - p) + 'px'; s.width = (r.width + 2 * p) + 'px'; s.height = (r.height + 2 * p) + 'px';
    s.display = 'block';
    nav.pos = c;
    if (!quiet) navSend('focus', c.x, c.y);
  }
  function navFocus(it) {
    nav.el = it.el; nav.seek = it.seek;
    if (it.off) it.el.scrollIntoView({ block: 'center' });
    if (!it.seek) nav.x = center(it.el.getBoundingClientRect()).x;
    navDraw();
  }
  function nearest(list, p) {
    var best = null, bd = 1e9;
    list.forEach(function (it) { if (it.off) return; var c = center(it.r), d = Math.hypot(c.x - p.x, c.y - p.y); if (d < bd) { bd = d; best = it; } });
    return best;
  }
  // lecteurs en mode « tactile » : le survol ne montre pas leurs boutons, on retire leur état « inactif »
  var IDLE = { 'jwplayer': 'jw-flag-user-inactive', 'video-js': 'vjs-user-inactive', 'plyr': 'plyr--hide-controls', 'dplayer': 'dplayer-hide-controller' };
  function reveal(show) {
    Object.keys(IDLE).forEach(function (k) {
      [].forEach.call(document.getElementsByClassName(k), function (e) {
        if (show) { if (e.classList.contains(IDLE[k])) e.classList.remove(IDLE[k]); } else e.classList.add(IDLE[k]);
      });
    });
  }
  var revealObs = null;
  function keepRevealed() {
    document.documentElement.classList.add('__tvnav');
    reveal(true);
    if (revealObs) return;
    revealObs = new MutationObserver(function () { reveal(true); });
    Object.keys(IDLE).forEach(function (k) {
      [].forEach.call(document.getElementsByClassName(k), function (e) { revealObs.observe(e, { attributes: true, attributeFilter: ['class'] }); });
    });
  }
  function hideAgain() { setTimeout(function () { if (!nav) document.documentElement.classList.remove('__tvnav'); }, 600); if (revealObs) { revealObs.disconnect(); revealObs = null; var v = mainVideo(); if (v && !v.paused) reveal(false); } }
  function navStart() {
    if (nav || !mainVideo()) return;
    var v = mainVideo().getBoundingClientRect();
    if (v.width < innerWidth * 0.5) return;
    var tries = 0;
    keepRevealed();
    (function scan() {
      var list = navList();
      if (list.length < 2 && ++tries < 5) { setTimeout(scan, 250); return; }
      if (!list.length) { hideAgain(); navSend('none', 0, 0); return; }
      var ring = document.createElement('div'); ring.__tvring = true;
      ring.style.cssText = 'position:fixed;z-index:2147483647;pointer-events:none;border:3px solid #fff;border-radius:10px;box-shadow:0 0 0 2px #e50914,0 0 14px rgba(0,0,0,.8);box-sizing:border-box;display:none';
      document.documentElement.appendChild(ring);
      nav = { el: null, ring: ring, stack: [], x: 0 };
      navSend('on', 0, 0);
      // bouton lecture / pause du bas d'abord ; vidéo pas encore lancée : le gros bouton du milieu
      var started = mainVideo().currentTime > 0;
      var play = list.filter(function (it) { return it.mid; })[0] || list.filter(function (it) { return !it.off && !it.seek && /play|pause|lecture/i.test(navName(it.el)) && !/playlist|playback.?(rate|speed)/i.test(navName(it.el)); })
        .sort(function (a, b) { return started ? b.r.top - a.r.top : b.r.width * b.r.height - a.r.width * a.r.height; })[0];
      navFocus(play || nearest(list, { x: innerWidth * 0.05, y: innerHeight * 0.95 }) || list[0]);
      nav.timer = setInterval(function () {
        if (!nav) return;
        if (nav.el.isConnected && navShown(nav.el) && nav.el.getBoundingClientRect().width > 0) { navDraw(true); return; }
        var n = nearest(navList(), nav.pos); if (n) navFocus(n); else nav.ring.style.display = 'none';
      }, 600);
    })();
  }
  function navStop() { if (!nav) return; clearInterval(nav.timer); nav.ring.remove(); nav = null; hideAgain(); navSend('off', 0, 0); }
  function navMove(dir) {          // 0 ▲  1 ▼  2 ◀  3 ▶
    if (!nav) return;
    if (nav.seek && dir >= 2) { act('seek', dir === 2 ? -10 : 10); return; }
    var c = nav.el.getBoundingClientRect(), cc = center(c), cs = scroller(nav.el);
    if (nav.seek) cc.x = nav.x || cc.x;
    var best = null, bs = 1e9;
    navList().forEach(function (it) {
      if (it.el === nav.el) return;
      if (it.off && it.sc !== cs) return;
      var r = it.r, p = center(r), d, gap, side;
      if (dir < 2) {
        d = dir ? p.y - cc.y : cc.y - p.y; if (d < Math.min(c.height, r.height) * 0.5 + 1) return;
        gap = Math.max(0, r.left - cc.x, cc.x - r.right); side = it.seek ? 0 : Math.abs(p.x - cc.x) * 0.15;
        d += gap * (cs && it.sc === cs ? 0.15 : 1.5) + (cs && it.sc === cs ? side * 0.2 : side);   // liste ouverte : ligne par ligne
      } else {
        d = dir === 3 ? p.x - cc.x : cc.x - p.x; if (d < 3) return;
        gap = Math.max(0, r.top - c.bottom, c.top - r.bottom); if (gap > c.height * 1.5 || it.seek) return;
        d += gap * 4 + Math.abs(p.y - cc.y);
      }
      if (it.sc && it.sc === cs) d *= 0.6;      // rester dans la liste ouverte
      if (d < bs) { bs = d; best = it; }
    });
    if (best) navFocus(best); else navDraw();
  }
  function navOk() {
    if (!nav) return;
    if (nav.seek) { navSend('toggle', 0, 0); return; }
    forced = [];                                 // le choix fait à la main (qualité…) n'est plus modifié par l'app
    var before = navList().map(function (i) { return i.el; }), old = nav.el, pos = nav.pos;
    navSend('click', pos.x, pos.y);
    var n = 0;
    (function after() {
      setTimeout(function () {
        if (!nav) return;
        var list = navList(), fresh = list.filter(function (i) { return before.indexOf(i.el) < 0; });
        if (fresh.length >= 2) {                 // un menu s'est ouvert : on entre dedans
          if (!nav.stack.length) nav.base = before;
          nav.stack.push(old);
          fresh.sort(function (a, b) { return a.r.top - b.r.top || a.r.left - b.r.left; });
          var txt = function (e) { return (e.textContent || '').trim().toLowerCase(); };
          // en-tête de sous-menu (« ‹ Quality », qui reprend le nom du bouton appuyé) : c'est un retour, on commence dessous
          var head = txt(fresh[0].el);
          if (/\bback\b|retour/i.test(navName(fresh[0].el)) || (head.length > 2 && txt(old).indexOf(head) >= 0)) fresh.shift();
          // liste de langues : directement sur le français, où qu'il soit dans la liste
          var frs = fresh.filter(function (i) { var t = txt(i.el); return t.length < 60 && /^(french|fran[cç]ais|fr\b|vostfr|vf\b)/i.test(t); });
          // plusieurs fichiers français (Vidora) : ceux d'OpenSubtitles d'abord, les autres sont souvent mal étiquetés (arabe, coréen…)
          var fr = frs.filter(function (i) { return /opensub/i.test(txt(i.el)); })[0]
            || frs.filter(function (i) { return !/natsuki/i.test(txt(i.el)); })[0] || frs[0];
          var on = fresh.filter(function (i) { return i.el.getAttribute('role') !== 'switch' && (i.el.getAttribute('aria-checked') === 'true' || i.el.getAttribute('aria-selected') === 'true'); })[0];
          navFocus(fr || on || fresh[0]);
          return;
        }
        var still = list.filter(function (i) { return i.el === old; })[0];
        if (still) { if (n++ < 1) after(); else navDraw(); return; }
        // choix fait, menu refermé : retour sur le bouton qui l'avait ouvert
        var op = nav.stack.length && !menuOpen(list) && list.filter(function (i) { return i.el === nav.stack[0]; })[0];
        if (op) { nav.stack = []; navFocus(op); return; }
        var near = nearest(list, pos); if (near) navFocus(near);
        if (n++ < 2) after();
      }, 400);
    })();
  }
  function emptySpot(y) {
    var list = navList();
    for (var f = 0.3; f < 0.75; f += 0.03) {
      var x = innerWidth * f, h = deepHit(x, y);
      if (h && h.tagName !== 'VIDEO' && getComputedStyle(h).cursor !== 'pointer' && !list.some(function (i) { return inside(h, i.el); })) return { x: x, y: y };
    }
    return null;
  }
  function menuOpen(list) { return list.length >= nav.base.length + 2; }
  function navBack() {
    if (!nav) return;
    var list = navList();
    if (nav.stack.length && !menuOpen(list)) nav.stack = [];      // déjà refermé par le choix
    while (nav.stack.length) {                   // menu ouvert : rappuyer sur le bouton qui l'a ouvert le referme
      var o = nav.stack.pop(), it = list.filter(function (i) { return i.el === o; })[0];
      if (it && it.el !== nav.el) {
        nav.stack = []; navFocus(it);
        var step = 0;
        (function shut() {
          var p = step === 0 ? nav.pos : emptySpot(nav.pos.y);      // 1) le bouton, 2) à côté (zone vide de la barre)
          if (p) navSend('click', p.x, p.y);
          setTimeout(function () { if (nav && nav.el === it.el && ++step < 3 && menuOpen(navList())) shut(); }, 700);
        })();
        return;
      }
    }
    navStop();
  }

  var ticks = 0;
  // film lancé : l'anti-pub ne repasse plus que toutes les 15 s (il parcourait toute la page chaque seconde)
  var lastClean = 0;
  function calm() {
    var v = mainVideo(); if (!v || v.paused || !(v.currentTime > 5)) return false;
    if (Date.now() - lastClean > 15000) { lastClean = Date.now(); return false; }
    return true;
  }
  // Vidara : fenêtre « Noticed some buffering » par-dessus le film → « Not now »
  function closeNotice() {
    [].forEach.call(document.getElementsByTagName('button'), function (b) {
      if (/^not now$/i.test((b.textContent || '').trim()) && b.offsetWidth > 0) b.click();
    });
  }
  function tick() { closeNotice(); if (calm()) return; addCss(); cleanOverlays(); killFakeCaptchas(); reportVideo(); bestQuality(); if (++ticks <= 60 && ticks % 4 === 0) checkDead(); }
  document.addEventListener('DOMContentLoaded', tick);
  window.addEventListener('load', tick);
  var n = 0, iv = setInterval(function () { tick(); if (++n > 600) clearInterval(iv); }, 1000);
  try {
    var pend = false;
    new MutationObserver(function () { if (pend) return; pend = true; setTimeout(function () { pend = false; if (calm()) return; addCss(); reportVideo(); killFakeCaptchas(); }, 250); }).observe(document.documentElement, { childList: true, subtree: true });
  } catch (e) {}
})();
