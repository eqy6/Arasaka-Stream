/* Lecture des pages des deux sites. Même logique que SiteParser.kt et AnimeSama.kt (Android), en plus court. */
var ArasakaParse = (function () {
  function clean(s) { return (s || '').replace(/\s+/g, ' ').trim(); }
  function abs(u, base) { try { return u ? new URL(u, base).href : null; } catch (e) { return null; } }
  function text(root, sel) { var e = root.querySelector(sel); return e ? clean(e.textContent) : ''; }
  function toDoc(html) { return new DOMParser().parseFromString(html, 'text/html'); }
  function uniq(list, key) {
    var seen = {};
    return list.filter(function (x) { var k = key(x); if (seen[k]) return false; seen[k] = 1; return true; });
  }

  // ------------------------------------------------------------ films et séries

  function filmCard(card, url) {
    var a = card.querySelector('a.mov-t[href]') || card.querySelector('a[href*=".html"]');
    if (!a) return null;
    var img = card.querySelector('img');
    var title = clean(a.textContent) || clean(img && img.alt);
    if (!title) return null;
    var info = clean(text(card, '.block-sai') + ' ' + text(card, '.block-ep'));
    var badges = [];
    if (/vostfr/i.test(info)) badges.push('VOSTFR');
    if (/french|\bvf\b/i.test(info)) badges.push('VF');
    return {
      url: abs(a.getAttribute('href'), url), title: title, badges: badges, subtitle: info || null, anime: false,
      poster: img ? abs(img.getAttribute('data-src') || img.getAttribute('src'), url) : null
    };
  }

  /** Résultats de recherche seulement : ni les suggestions, ni le carrousel. */
  function filmSearch(doc, url) {
    var form = doc.querySelector('form#fullsearch');
    var zone = (form && form.parentElement) || doc.getElementById('dle-content');
    if (!zone) return [];
    var cards = [].filter.call(zone.querySelectorAll('.mov'), function (c) { return !c.closest('form, .owl-carousel, .related'); });
    return uniq(cards.map(function (c) { return filmCard(c, url); }).filter(Boolean), function (x) { return x.url; });
  }

  /** Page d'une catégorie : cartes de la page, puis adresse de la page suivante. */
  function filmList(html, url) {
    var doc = toDoc(html), zone = doc.getElementById('dle-content') || doc;
    var cards = [].filter.call(zone.querySelectorAll('.mov'), function (c) { return !c.closest('.owl-carousel, .related'); });
    var items = uniq(cards.map(function (c) { return filmCard(c, url); }).filter(Boolean), function (x) { return x.url; });
    var m = /^(.*?)(?:page\/(\d+)\/)?$/.exec(url.split(/[?#]/)[0].replace(/\/*$/, '/'));
    return { items: items, next: items.length >= 10 ? m[1] + 'page/' + ((+m[2] || 1) + 1) + '/' : null };
  }

  function filmHome(html, url) {
    var doc = toDoc(html);
    var hero = [].map.call(doc.querySelectorAll('.owl-carousel .item'), function (el) {
      var a = el.querySelector('a[href]'), img = el.querySelector('img'), title = clean(img && img.alt).replace(/\s*flemmix$/i, '') || text(el, '.title1');
      return a && title && img ? { url: abs(a.getAttribute('href'), url), title: title, badges: [], subtitle: null, anime: false,
        poster: abs(img.getAttribute('data-src') || img.getAttribute('src'), url) } : null;
    }).filter(Boolean);
    var sections = [].map.call(doc.querySelectorAll('.block-main'), function (b) {
      var a = b.querySelector('.block-title a[href]');
      return { title: text(b, '.block-title .left-ma') || text(b, '.block-title a'), more: a ? abs(a.getAttribute('href'), url) : null,
        items: uniq([].map.call(b.querySelectorAll('.mov'), function (c) { return filmCard(c, url); }).filter(Boolean), function (x) { return x.url; }) };
    }).filter(function (s) { return s.title && s.items.length >= 3; });
    var genres = [].map.call(doc.querySelectorAll('nav.side-c a[href*="/film-en-streaming/"]'), function (a) {
      return { title: clean(a.textContent), url: abs(a.getAttribute('href'), url) };
    }).filter(function (g) { return g.title; });
    return { hero: uniq(hero, function (x) { return x.url; }).slice(0, 8), sections: sections, genres: uniq(genres, function (g) { return g.url; }) };
  }

  function hostLabel(el) {
    var n = el.querySelector('[data-n]') || el;
    try { var s = atob(n.getAttribute('data-n') || ''); return /^[\w .-]{2,30}$/.test(s) ? s : null; } catch (e) { return null; }
  }

  /** Lecteurs d'un bloc. On garde seulement l'emplacement du bouton : l'adresse chiffrée n'est jamais touchée. */
  function buttons(doc, box, url, episode) {
    var sel = box + ' a[data-v]';
    return [].map.call(doc.querySelectorAll(sel), function (a, i) {
      var h = hostLabel(a);
      return { name: 'Lecteur ' + (i + 1) + (h ? ' · ' + h : ''), page: url, episode: episode, sel: sel, index: i, list: null };
    });
  }

  function filmInfo(doc) {
    var info = {};
    [].forEach.call(doc.querySelectorAll('.mov-list li'), function (li) {
      var k = text(li, '.mov-label').replace(/\s*:$/, '').toLowerCase(), v = text(li, '.mov-desc');
      if (k && v) info[k] = v;
    });
    return info;
  }

  /** Animé japonais ? Les séries du site n'ont pas de genre : là, l'origine suffit. */
  function filmIsAnime(html, url) {
    var info = filmInfo(toDoc(html)), from = info.origine || '', genre = info.genre || '';
    var cartoon = /animation/i.test(genre);
    return /jap[oa]n/i.test(from) ? cartoon || /s[ée]rie|vostfr/i.test(genre) : cartoon && !from;
  }

  function filmDetail(html, url) {
    var doc = toDoc(html), info = filmInfo(doc);
    var groups = {};
    [].forEach.call(doc.querySelectorAll('li.clicbtn[rel]'), function (li) {
      var rel = li.getAttribute('rel');
      if (!/^[A-Za-z][\w-]*$/.test(rel)) return;
      var players = buttons(doc, '.' + rel, url, 'li.clicbtn[rel="' + rel + '"]');
      if (!players.length) return;
      var lang = /vs$/.test(rel) ? 'VOSTFR' : /vf$/.test(rel) ? 'VF' : 'Épisodes';
      (groups[lang] = groups[lang] || []).push({ name: clean(li.textContent), players: players });
    });
    var langs = ['VF', 'VOSTFR', 'Épisodes'].filter(function (l) { return groups[l]; })
      .map(function (l) { return { lang: l, episodes: groups[l] }; });
    if (!langs.length) {
      var film = buttons(doc, '.linkstab', url, null);
      if (film.length) langs = [{ lang: info.version || 'Film', episodes: [{ name: 'Film', players: film }] }];
    }
    var poster = doc.getElementById('posterimg'), year = /(19|20)\d{2}/.exec(info['date de sortie'] || '');
    return {
      url: url, title: text(doc, 'h1') || 'Sans titre', poster: poster ? abs(poster.getAttribute('src'), url) : null,
      facts: [year && year[0], info['durée']].filter(Boolean), year: year && year[0],
      tags: [info['qualité'], info.version].filter(Boolean),
      infos: Object.keys(info).filter(function (k) { return !/^(genre|synopsis|dur|qualit|version)/.test(k); }).slice(0, 4)
        .map(function (k) { return { label: k.charAt(0).toUpperCase() + k.slice(1), value: info[k] }; }),
      genres: [].map.call(doc.querySelectorAll('[itemprop=genre] a'), function (a) { return clean(a.textContent); })
        .filter(function (g) { return !/^(films?|s[ée]ries?|exclue|vf|vostfr)$/i.test(g); }).slice(0, 4),
      synopsis: text(doc, '[itemprop=description]') || null, langs: langs, seasons: []
    };
  }

  // ------------------------------------------------------------ animés

  var WORK = /^(https?:\/\/[^\/]+)\/catalogue\/([^\/?#]+)(?:\/([^\/?#]+))?/;

  function animeSearch(html, url) { return animeCards(toDoc(html), url); }

  /** Une carte par saison : le site en met une par langue, elles ouvrent la même fiche. */
  function animeCards(root, url) {
    var out = [].map.call(root.querySelectorAll('div.as-carte'), function (el) {
      var a = el.querySelector('a.as-carte-lien[href]');
      if (!a || !el.querySelector('.as-badge-anime')) return null;      // mangas : rien à regarder
      var img = el.querySelector('.as-carte-image img');
      var title = clean(el.getAttribute('data-nom')) || text(el, '.as-carte-titre');
      return title && {
        url: abs(a.getAttribute('href'), url).replace(/\/*$/, '/'), title: title, subtitle: null, anime: true,
        poster: img ? abs(img.getAttribute('src'), url) : null,
        badges: [].map.call(el.querySelectorAll('.as-drapeau img[alt]'), function (i) { return i.alt; }).filter(Boolean).sort()
      };
    }).filter(Boolean);
    return uniq(out, function (x) { var m = WORK.exec(x.url); return m ? m[2] + '/' + (m[3] || '') : x.url; });
  }

  function animeHome(html, url) {
    var doc = toDoc(html), day = ['Dimanche', 'Lundi', 'Mardi', 'Mercredi', 'Jeudi', 'Vendredi', 'Samedi'][new Date().getDay()];
    var rows = [['AjoutsAnimes', 'Derniers épisodes d\'animés'], [day, 'Animés du ' + day.toLowerCase()], ['Classiques', 'Les classiques'], ['Pepites', 'Des pépites à découvrir']];
    return { hero: [], genres: [], sections: rows.map(function (r) {
      var box = doc.getElementById('container' + r[0]);
      return { title: r[1], more: null, items: box ? animeCards(box, url).slice(0, 30) : [] };
    }).filter(function (s) { return s.items.length >= 3; }) };
  }

  function animeList(html, url) {
    var doc = toDoc(html), n = +(/[?&]page=(\d+)/.exec(url) || [0, 1])[1] + 1;
    var more = [].some.call(doc.querySelectorAll('a[href*="page="]'), function (a) { return new RegExp('[?&]page=' + n + '(?!\\d)').test(a.getAttribute('href')); });
    var next = null;
    if (more) { next = new URL(url); next.searchParams.set('page', n); next = next.href; }
    return { items: animeCards(doc, url), next: next };
  }

  /** Page de l'œuvre : titre, résumé, et saisons (« saison1/vostfr »). Les exemples en commentaire sont ignorés. */
  function animeWork(html, url) {
    var doc = toDoc(html), root = url.replace(/\/*$/, '/'), seasons = [], m;
    var rx = /panneauAnime\(\s*"((?:[^"\\]|\\.)*)"\s*,\s*"([^"]+)"\s*\)/g;
    var js = html.replace(/\/\*[\s\S]*?\*\/|<!--[\s\S]*?-->/g, '');
    while ((m = rx.exec(js))) seasons.push({ title: clean(m[1].replace(/\\(["'])/g, '$1')), url: root + m[2].replace(/^\/+|\/+$/g, '') + '/' });
    var og = doc.querySelector('meta[property="og:image"]');
    return {
      url: root, title: text(doc, '#titreOeuvre') || WORK.exec(url)[2].replace(/-/g, ' '),
      poster: og ? og.getAttribute('content') : null,
      facts: text(doc, '.oe-meta').split('·').map(clean).filter(Boolean).slice(0, 3), year: null, tags: [], infos: [],
      genres: [].map.call(doc.querySelectorAll('.oe-genres a'), function (a) { return clean(a.textContent); }).slice(0, 4),
      synopsis: text(doc, '#synopsisText') || null, langs: [], seasons: uniq(seasons, function (s) { return s.url; })
    };
  }

  function json(html, name) {
    var m = new RegExp('\\b' + name + '\\s*=\\s*(\\{[\\s\\S]*?\\})\\s*;').exec(html);
    try { return m ? JSON.parse(m[1]) : {}; } catch (e) { return {}; }
  }

  function episodeNames(html, count) {
    var js = html.replace(/\/\*[\s\S]*?\*\//g, '').replace(/(^|\s)\/\/.*$/gm, '$1'), names = [], m;
    js = js.slice(Math.max(0, js.lastIndexOf('resetListe()')));
    var rx = /(creerListe|newSPF|newSP|finirListe\w*)\(\s*(?:(\d+)\s*(?:,\s*(\d+)\s*)?|"((?:[^"\\]|\\.)*)"|'((?:[^'\\]|\\.)*)')\)/g;
    while ((m = rx.exec(js))) {
      var a = m[2] || '', b = m[3] || '', s = ((m[4] || '') + (m[5] || '')).replace(/\\(["'])/g, '$1') || a, i;
      if (m[1] === 'creerListe') { if (a && b) for (i = +a; i <= Math.min(+b, +a + count); i++) names.push('Episode ' + i); }
      else if (m[1] === 'newSPF') names.push(s);
      else if (m[1] === 'newSP') names.push('Episode ' + s);
      else if (a) for (i = +a; names.length < count; i++) names.push('Episode ' + i);
    }
    if (!names.length) for (var k = 1; k <= count; k++) names.push('Episode ' + k);
    return names.slice(0, count);
  }

  /** Une saison dans une langue. Les lecteurs que le site signale morts sont retirés. */
  function animeSeason(html, url) {
    var lists = [], m, rx = /\bvar\s+eps(\d+)\s*=\s*\[([\s\S]*?)\]\s*;/g;
    while ((m = rx.exec(html))) lists.push({ n: +m[1], links: (m[2].match(/"[^"]*"|'[^']*'/g) || []).map(function (s) { return s.slice(1, -1); }) });
    lists.sort(function (x, y) { return x.n - y.n; });
    var count = lists.reduce(function (c, l) { return Math.max(c, l.links.length); }, 0);
    var meta = json(html, 'epsMeta'), hosts = json(html, 'lecteursInfos');
    function info(h) {
      var p = h.replace(/^www\./, '').split('.');
      for (var i = 0; i < p.length - 1; i++) { var k = p.slice(i).join('.'); if (hosts[k]) return hosts[k]; }
      return null;
    }
    var episodes = episodeNames(html, count).map(function (name, e) {
      return { name: name, players: lists.map(function (l) {
        var link = l.links[e]; if (!link) return null;
        var x = link.indexOf('lien:') === 0 ? meta[link.slice(5)] : null, h = x ? x[0] : '';
        if (!h) try { h = new URL(link).hostname; } catch (err) { h = ''; }
        var i = info(h);
        if ((x && x[1] > 0) || (i && i.mort)) return null;
        var label = (i && i.nom) || h.split('.').slice(-2)[0];
        return { name: 'Lecteur ' + l.n + (label ? ' · ' + label : ''), page: url, episode: null, sel: null, index: 0, list: { episode: e, player: l.n - 1 } };
      }).filter(Boolean) };
    }).filter(function (ep) { return ep.players.length; });
    var d = /languesDispo\s*=\s*\[(.*?)\]/.exec(html);
    return { episodes: episodes, languages: d ? (d[1].match(/[a-z0-9]+/g) || []) : [] };
  }

  return { filmHome: filmHome, filmList: filmList, animeHome: animeHome, animeList: animeList, filmSearch: filmSearch, filmDetail: filmDetail, filmIsAnime: filmIsAnime, animeSearch: animeSearch, animeWork: animeWork, animeSeason: animeSeason };
})();
