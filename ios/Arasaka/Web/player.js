/* Posé dans la page du site et dans le lecteur (iframe). Version iPhone, plus courte, de inject.js (Android). */
(function () {
  if (window.__arasaka) return;
  window.__arasaka = true;
  var TOP = window.top === window;
  function send(type, value) {
    try { window.webkit.messageHandlers.arasaka.postMessage({ type: type, value: value === undefined ? '' : String(value) }); } catch (e) {}
  }

  // 1) ni pop-up, ni alerte, ni notification
  try { Object.defineProperty(window, 'open', { value: function () { send('popup'); return null; }, writable: false, configurable: false }); } catch (e) {}
  window.alert = function () {}; window.confirm = function () { return false; }; window.prompt = function () { return null; };
  try { if (window.Notification) Notification.requestPermission = function () { return Promise.resolve('denied'); }; } catch (e) {}

  // 2) bannières et calques invisibles posés par-dessus la page
  var CSS = '[class*="adsbygoogle"],[class*="popunder"],[id*="popunder"],[class*="banner-ad"],[class*="ad-banner"],' +
    'iframe[src*="doubleclick"],a[target="_blank"][rel*="sponsored"]{display:none!important}' +
    '.__arasaka{outline:3px solid #ff2d3f!important;outline-offset:4px!important;border-radius:6px!important;' +
    'display:inline-block!important;margin:12px!important;padding:14px 12px!important;font-size:18px!important;line-height:1.2!important;height:auto!important;' +
    'animation:__arasaka 1.1s ease-in-out infinite!important}@keyframes __arasaka{50%{outline-offset:9px;outline-color:#ff8a94}}';
  function addCss() {
    if (document.getElementById('__arasakaCss')) return;
    var s = document.createElement('style'); s.id = '__arasakaCss'; s.textContent = CSS;
    (document.head || document.documentElement).appendChild(s);
  }
  var CAPTCHA = /challenges\.cloudflare\.com|google\.com\/recaptcha|recaptcha\.net|hcaptcha\.com/;
  var FAKE = /not a robot|click (the )?["']?allow|press ["']?allow|(appuyez|cliquez) sur\s*.?\s*autoriser|vérifie[rz]? que vous êtes humain|pour accéder au captcha|plus de 18 ans, puis/i;
  function cleanOverlays() {
    if (CAPTCHA.test(location.href) || !document.body) return;
    // calques accrochés à côté de la page (hors <body>) : toujours de la pub
    if (TOP) [].slice.call(document.documentElement.children).forEach(function (e) { if (e.tagName === 'DIV') e.remove(); });
    var area = innerWidth * innerHeight;
    [].forEach.call(document.querySelectorAll('body *'), function (el) {
      if (/^(VIDEO|IFRAME|STYLE|SCRIPT)$/.test(el.tagName)) return;
      var st = getComputedStyle(el);
      if ((st.position !== 'fixed' && st.position !== 'absolute') || !(parseInt(st.zIndex, 10) >= 1000)) return;
      var r = el.getBoundingClientRect();
      if (r.width * r.height < area * 0.3 || el.querySelector('video,iframe')) return;
      el.remove();
    });
    // faux captchas et « cliquez sur Autoriser » : on retire tout le calque qui porte ce texte
    var walk = document.createTreeWalker(document.body, NodeFilter.SHOW_TEXT), hits = [], node;
    while ((node = walk.nextNode())) if (node.nodeValue.length < 200 && FAKE.test(node.nodeValue)) hits.push(node.parentElement);
    hits.forEach(function (el) {
      var box = null;
      for (var p = el; p && p !== document.body; p = p.parentElement) {
        if (p.querySelector('video')) break;
        if (/^(fixed|absolute|sticky)$/.test(getComputedStyle(p).position)) box = p;
      }
      if (box) box.remove();
    });
    [].forEach.call(document.querySelectorAll('a[target="_blank"]'), function (a) { a.removeAttribute('target'); });
  }

  // 3) dans le lecteur : prévenir l'app que la vidéo est là, et la lancer
  var theater = false, seen = false, started = false, tries = 0;
  function video() {
    return [].slice.call(document.querySelectorAll('video')).sort(function (a, b) {
      return b.clientWidth * b.clientHeight - a.clientWidth * a.clientHeight;
    })[0];
  }
  document.addEventListener('timeupdate', function (e) {
    if (!started && e.target.tagName === 'VIDEO' && e.target.currentTime > 0.5) { started = true; send('playing', location.hostname); }
  }, true);
  function watch() {
    var v = video();
    if (v && !seen) { seen = true; v.setAttribute('playsinline', ''); send('video', location.hostname); }
    if (v && theater && !started && v.paused && tries < 15) { tries++; var p = v.play(); if (p && p.catch) p.catch(function () {}); }
    if (!v && !TOP && innerWidth >= 300 && document.body &&
        /404|not found|file (was )?(deleted|removed)|no longer available|video unavailable|n'existe plus/i.test(document.title + ' ' + document.body.innerText.slice(0, 300))) send('dead', location.href);
  }
  window.addEventListener('message', function (ev) {
    if (ev.source === window.parent && ev.data && ev.data.__arasakaTheater) { theater = true; relay(); }
  });
  function relay() {
    for (var i = 0; i < window.frames.length; i++) { try { window.frames[i].postMessage({ __arasakaTheater: true }, '*'); } catch (e) {} }
  }

  function tick() {
    addCss(); watch(); if (theater) relay();
    if (!started) cleanOverlays();          // film lancé : ne plus parcourir la page
  }
  document.addEventListener('DOMContentLoaded', tick);
  setInterval(tick, 1000);
  if (!TOP) return;

  // 4) page du site : guider jusqu'au lecteur, puis le mettre en grand
  function frame() {
    var best = null, area = -1;
    [].forEach.call(document.querySelectorAll('iframe'), function (f) {
      if (!/^(https?:)?\/\//.test(f.getAttribute('src') || '')) return;
      var hint = (f.id + ' ' + f.name + ' ' + f.className + ' ' + (f.parentElement ? f.parentElement.className : '')).toLowerCase();
      if (!f.hasAttribute('allowfullscreen') && !/player|video|embed|host|frame/.test(hint)) return;
      var r = f.getBoundingClientRect(), a = r.width * r.height + (/player/.test(hint) ? 1e7 : 0);
      if (a > area) { area = a; best = f; }
    });
    return best;
  }
  function src() { var f = frame(); return f ? f.src : null; }

  function enlarge() {
    var f = frame(); if (!f) return;
    // les autres lecteurs continueraient à jouer derrière
    [].forEach.call(document.querySelectorAll('iframe'), function (o) { if (o !== f) o.remove(); });
    f.setAttribute('data-arasaka', '1'); f.setAttribute('allowfullscreen', '');
    var s = document.createElement('style');
    s.textContent = 'html,body{overflow:hidden!important;background:#000!important;margin:0!important}body *{visibility:hidden!important}' +
      'iframe[data-arasaka]{visibility:visible!important;position:fixed!important;left:0!important;top:0!important;width:100vw!important;' +
      'height:100vh!important;max-width:none!important;max-height:none!important;z-index:2147483647!important;border:0!important;margin:0!important;background:#000!important}';
    document.head.appendChild(s);
    for (var p = f.parentElement; p && p !== document.documentElement; p = p.parentElement)
      ['transform', 'filter', 'contain', 'perspective'].forEach(function (k) { p.style.setProperty(k, 'none', 'important'); });
    window.scrollTo(0, 0);
    theater = true; relay(); send('theater');
  }

  /** Attend que l'adresse du lecteur soit stable, et différente de `before` si on en demande une nouvelle. */
  function settle(before, limit, done) {
    var last = null, same = 0, n = 0, iv = setInterval(function () {
      var s = src(); n++;
      if (s && s === last) same++; else { same = 0; last = s; }
      if (s && s !== before && same >= 3) { clearInterval(iv); done(s); }
      else if (n > limit) { clearInterval(iv); done(null); }
    }, 300);
  }

  /** Entoure un bouton et attend que la personne le touche. Le site refuse les clics simulés : c'est elle qui choisit. */
  function ask(sel, index, label, done) {
    var n = 0, target = null;
    function touched(e) {
      if (!target || !e.isTrusted || !target.contains(e.target)) return;
      document.removeEventListener('click', touched, true);
      target.classList.remove('__arasaka'); clearInterval(iv); done();
    }
    document.addEventListener('click', touched, true);
    var iv = setInterval(function () {
      var e = document.querySelectorAll(sel)[index];
      if (e && e !== target && e.getBoundingClientRect().width > 0) {
        if (target) target.classList.remove('__arasaka');
        target = e; e.classList.add('__arasaka'); e.scrollIntoView({ block: 'center', behavior: 'smooth' }); send('touch', label);
      } else if (!target && ++n > 60) { clearInterval(iv); send('lost'); }
    }, 300);
  }

  function choosePlayer(o) {
    ask(o.sel, o.index, o.name, function () {
      var before = src();        // au moment de l'appui, avant que la page réagisse
      send('wait');
      settle(before, 50, function (s) {
        if (s) return enlarge();
        // bouton du lecteur déjà ouvert : l'adresse ne change pas
        if (src()) enlarge(); else send('lost');
      });
    });
  }

  function chooseInLists(o) {        // Anime-Sama : deux listes, la page va chercher la vidéo elle-même
    var n = 0, asked = 0, before = null, last = null, same = 0, iv = setInterval(function () {
      var E = document.getElementById('selectEpisodes'), L = document.getElementById('selectLecteurs'), s = src(); n++;
      if (n > 95) { clearInterval(iv); send('lost'); return; }
      if (!E || !L || E.options.length <= o.list.episode || L.options.length <= o.list.player) return;
      if (s === last) same++; else { same = 0; last = s; }
      var there = E.selectedIndex === o.list.episode && L.selectedIndex === o.list.player;
      if (!asked) {
        if (!((s && same >= 2) || n > 20)) return;      // laisser d'abord la page charger sa vidéo par défaut
        if (there && s) { clearInterval(iv); enlarge(); return; }
      } else if (there) {
        if (s && s !== before && same >= 3) { clearInterval(iv); enlarge(); }
        return;
      } else if (asked > 4) return;
      asked++; before = s; same = 0;
      E.selectedIndex = o.list.episode; L.selectedIndex = o.list.player;
      L.dispatchEvent(new Event('change', { bubbles: true }));
    }, 300);
  }

  window.__arasakaOpen = function (o) {
    if (window.__arasakaOpened) return; window.__arasakaOpened = true;
    addCss();
    if (o.list) return chooseInLists(o);
    if (o.episode) return ask(o.episode, 0, o.episodeName, function () {
      if (o.index > 0) return choosePlayer(o);
      // l'épisode ouvre tout seul son premier lecteur
      send('wait'); settle(src(), 20, function (s) { if (s) enlarge(); else choosePlayer(o); });
    });
    // film : la page ouvre souvent le premier lecteur toute seule
    if (o.index === 0) return settle(null, 12, function (s) { if (s) enlarge(); else choosePlayer(o); });
    choosePlayer(o);
  };
})();
