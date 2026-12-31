/* Posé dans la page du site et dans le lecteur (iframe). Version iPhone, plus courte, de inject.js (Android). */
(function () {
  if (window.__arasaka) return;
  window.__arasaka = true;
  var TOP = window.top === window;
  function send(type, value) {
    try { window.webkit.messageHandlers.arasaka.postMessage({ type: type, value: value === undefined ? '' : String(value) }); } catch (e) {}
  }

  // 0) Pub refusée : iOS annonce une erreur, que les lecteurs prennent pour un bloqueur (« disable adblock »).
  // On leur dit qu'elle est chargée, comme le fait la version Android en renvoyant un fichier vide.
  var ADS = /*PUBS*/[], USEFUL = /*UTILES*/[];
  function hostOf(u) { try { return new URL(u, location.href).hostname; } catch (e) { return ''; } }
  function root(h) { return h.split('.').slice(-2).join('.'); }
  function within(h, list) { return list.some(function (x) { return h === x || h.slice(-x.length - 1) === '.' + x; }); }
  window.addEventListener('error', function (e) {
    var s = e.target;
    if (!s || s.tagName !== 'SCRIPT' || !s.src) return;
    var h = hostOf(s.src);
    if (!h || root(h) === root(location.hostname) || within(h, USEFUL)) return;
    e.stopImmediatePropagation();
    send('blocked', h);
    s.dispatchEvent(new Event('load'));
  }, true);
  var realFetch = window.fetch;
  if (realFetch) window.fetch = function (r) {
    if (within(hostOf(typeof r === 'string' ? r : (r && (r.url || r.href)) || ''), ADS)) return Promise.resolve(new Response('', { status: 200 }));
    return realFetch.apply(this, arguments);
  };

  // 1) ni pop-up, ni alerte, ni notification
  try { Object.defineProperty(window, 'open', { value: function () { send('popup'); return null; }, writable: false, configurable: false }); } catch (e) {}
  window.alert = function () {}; window.confirm = function () { return false; }; window.prompt = function () { return null; };
  try { if (window.Notification) Notification.requestPermission = function () { return Promise.resolve('denied'); }; } catch (e) {}

  // 2) bannières et calques invisibles posés par-dessus la page
  // page du site seulement : un lecteur pose exprès de fausses pubs et vérifie qu'elles ne sont pas cachées
  var CSS = !TOP ? '' : '[class*="adsbygoogle"],[class*="popunder"],[id*="popunder"],[class*="banner-ad"],[class*="ad-banner"],' +
    'iframe[src*="doubleclick"],a[target="_blank"][rel*="sponsored"]{display:none!important}' +
    '.__arasakaPage .__arasaka{outline:3px solid #ff2d3f!important;outline-offset:4px!important;border-radius:6px!important;' +
    'display:inline-block!important;margin:12px!important;padding:14px 12px!important;font-size:18px!important;line-height:1.2!important;height:auto!important;' +
    'animation:__arasaka 1.1s ease-in-out infinite!important}@keyframes __arasaka{50%{outline-offset:9px;outline-color:#ff8a94}}' +
    // écran de l'app par-dessus la page : le vrai bouton occupe toute la place, l'appui de la personne tombe dessus
    '.__arasakaCover,.__arasakaCover body{overflow:hidden!important;background:#000!important}.__arasakaCover body *{visibility:hidden!important}' +
    '.__arasakaCover .__arasakaUp{transform:none!important;filter:none!important;backdrop-filter:none!important;contain:none!important;perspective:none!important;will-change:auto!important;clip-path:none!important;pointer-events:auto!important}' +
    '.__arasakaCover .__arasaka,.__arasakaCover .__arasaka *{visibility:visible!important}' +
    '.__arasakaCover .__arasaka{position:fixed!important;left:0!important;top:0!important;width:100vw!important;height:100vh!important;max-width:none!important;' +
    'max-height:none!important;margin:0!important;display:block!important;z-index:2147483647!important;transform:none!important;cursor:pointer!important;pointer-events:auto!important}';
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
      if (/^(VIDEO|IFRAME|STYLE|SCRIPT)$/.test(el.tagName) || el.closest('.__arasaka')) return;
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
  var theater = false, seen = false, started = false, tries = 0, start = 0, sought = false, told = 0, refused = false;
  function video() {
    return [].slice.call(document.querySelectorAll('video')).sort(function (a, b) {
      return b.clientWidth * b.clientHeight - a.clientWidth * a.clientHeight;
    })[0];
  }
  document.addEventListener('timeupdate', function (e) {
    var v = e.target;
    if (v.tagName !== 'VIDEO') return;
    if (!started && v.currentTime > 0.5) { started = true; send('playing', location.hostname); }
    if (!theater || !(v.duration > 60) || !isFinite(v.duration)) return;
    // reprise : une seule fois, et seulement si la vidéo est bien aussi longue
    if (!sought) { sought = true; if (start > 20 && v.currentTime < 15 && v.duration > start + 30) { v.currentTime = start; return; } }
    if (Date.now() - told > 5000) { told = Date.now(); send('progress', Math.round(v.currentTime) + '/' + Math.round(v.duration)); }
  }, true);
  document.addEventListener('ended', function (e) { if (theater && e.target.tagName === 'VIDEO' && e.target.duration > 60) send('ended'); }, true);
  function watch() {
    var v = video();
    if (v && !seen) { seen = true; v.setAttribute('playsinline', ''); if (!TOP) send('video', location.hostname); }
    // lecteur gêné par le bloqueur (« Network error » de Dood, « désactivez votre bloqueur ») : l'app propose autre chose
    if (!TOP && theater && !started && !refused && innerWidth >= 300 && document.body &&
        /network error!?\s*please reload|(disable|turn off|désactive[rz]?).{0,30}(ad ?-?block|bloqueur)/i.test(document.body.innerText.slice(0, 600))) { refused = true; send('refused', location.hostname); }
    if (v && theater && !started && v.paused && tries < 15) { tries++; var p = v.play(); if (p && p.catch) p.catch(function () {}); }
    if (!v && !TOP && innerWidth >= 300 && document.body &&
        /404|not found|file (was )?(deleted|removed)|no longer available|video unavailable|n'existe plus|(domain|may be|is) for sale/i.test(document.title + ' ' + document.body.innerText.slice(0, 300))) send('dead', location.href);
  }
  window.addEventListener('message', function (ev) {
    if (ev.source === window.parent && ev.data && ev.data.__arasakaTheater) { theater = true; start = Number(ev.data.start) || 0; relay(); }
  });
  function relay() {
    for (var i = 0; i < window.frames.length; i++) { try { window.frames[i].postMessage({ __arasakaTheater: true, start: start }, '*'); } catch (e) {} }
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
    document.documentElement.classList.remove('__arasakaCover');
    theater = true; relay(); send('theater', f.src);
  }
  /** Même lecteur, rechargé. */
  window.__arasakaRetry = function () {
    var f = document.querySelector('iframe[data-arasaka]'); if (!f) return;
    var s = f.src; f.src = 'about:blank'; setTimeout(function () { f.src = s; }, 200);
  };

  function lost() {          // la personne finit elle-même, dans la page
    var h = document.documentElement; h.classList.remove('__arasakaCover'); h.classList.add('__arasakaPage'); send('lost');
  }
  function cover(e) {
    [].forEach.call(document.querySelectorAll('.__arasakaUp'), function (o) { o.classList.remove('__arasakaUp'); });
    for (var p = e.parentElement; p && p !== document.documentElement; p = p.parentElement) p.classList.add('__arasakaUp');
    document.documentElement.classList.add('__arasakaCover');
  }
  function reachable(e) {
    return [[0.5, 0.35], [0.5, 0.6], [0.2, 0.8], [0.8, 0.8]].every(function (k) {
      var x = document.elementFromPoint(innerWidth * k[0], innerHeight * k[1]); return x && e.contains(x);
    });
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

  /** Attend que la personne touche le bouton : le site refuse les clics simulés. Il est agrandi sous l'écran de l'app ; à défaut, entouré dans la page. */
  function ask(sel, index, label, done) {
    var n = 0, target = null, bad = 0;
    function touched(e) {
      if (!target || !e.isTrusted || !target.contains(e.target)) return;
      document.removeEventListener('click', touched, true);
      target.classList.remove('__arasaka'); clearInterval(iv); send('wait'); done();      // la page reste cachée jusqu'au lecteur
    }
    document.addEventListener('click', touched, true);
    var iv = setInterval(function () {
      var e = document.querySelectorAll(sel)[index];
      if (e && e !== target && e.getBoundingClientRect().width > 0) {
        if (target) target.classList.remove('__arasaka');
        target = e; bad = 0; e.classList.add('__arasaka'); cover(e);
      } else if (target && bad >= 0) {
        if (reachable(target)) { bad = -1; send('touch', label); }
        else if (++bad > 6) { bad = -1; lost(); target.scrollIntoView({ block: 'center' }); send('point', label); }
      } else if (!target && ++n > 60) { clearInterval(iv); lost(); }
    }, 300);
  }

  function choosePlayer(o) {
    ask(o.sel, o.index, o.name, function () {
      var before = src();        // au moment de l'appui, avant que la page réagisse
      send('wait');
      settle(before, 50, function (s) {
        if (s) return enlarge();
        // bouton du lecteur déjà ouvert : l'adresse ne change pas
        if (src()) enlarge(); else lost();
      });
    });
  }

  function chooseInLists(o) {        // Anime-Sama : deux listes, la page va chercher la vidéo elle-même
    var n = 0, asked = 0, before = null, last = null, same = 0, iv = setInterval(function () {
      var E = document.getElementById('selectEpisodes'), L = document.getElementById('selectLecteurs'), s = src(); n++;
      if (n > 95) { clearInterval(iv); lost(); return; }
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
    addCss(); start = Number(o.start) || 0;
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
