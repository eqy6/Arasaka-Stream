#include "webview.h"
#include "json.h"
#include "store.h"
#include "util.h"
#include <algorithm>
#include <cstdint>
#include <cstdio>
#include <fstream>
#include <sstream>
#include <vector>
#include <sys/stat.h>
#ifdef __PS4__
#include <orbis/SystemService.h>
#include <orbis/UserService.h>
#include <unistd.h>
#include <signal.h>
#else
#include <direct.h>
#endif

namespace web {

#ifdef __PS4__
static const std::string ROOT = "/data/Wisp", PLUGINS = "/data/GoldHEN/plugins.ini";
static void makeDir(const std::string& p) { mkdir(p.c_str(), 0777); }
#else
static const std::string ROOT = "build/pc/Wisp", PLUGINS = "build/pc/plugins.ini";       // essais : on regarde seulement les fichiers
static void makeDir(const std::string& p) { _mkdir(p.c_str()); }
#endif
static const char* TITLE_ID = "WISP00001";

static std::string readFile(const std::string& p) {
    std::ifstream f(p, std::ios::binary);
    std::stringstream ss; ss << f.rdbuf();
    return ss.str();
}
static bool writeFile(const std::string& p, const std::string& s) {
    std::ofstream f(p, std::ios::binary | std::ios::trunc);
    f << s;
    f.close();
    return (bool)f;
}

static std::string oneLine(std::string s) { for (auto& c : s) if (c == '\t' || c == '\n' || c == '\r') c = ' '; return s; }

/**
 * Onglets rouverts au lancement : la vidéo d'abord, puis ceux de l'utilisateur (sans les anciennes vidéos d'Arasaka).
 * Lecteur direct : en dernier, car OrbisWeb revient sur le dernier onglet quand la fenêtre de pub se ferme.
 */
std::string sessionText(const std::string& old, const Job& job) {
    std::string out;
    const std::string ours = oneLine(job.page) + "\t" + oneLine(job.title) + "\n";
    int n = 1;
    for (auto& line : u::split(u::replaceAll(old, "\r", ""), '\n')) {
        std::string url = u::substringBefore(line, '\t'), h = u::host(url);
        if (!u::startsWith(url, "http") || n >= 30) continue;
        if (h == u::host(job.page) || h == "example.com" || h == "fluxora.sbs" || h == "vidora.ac" || h == u::host(store::baseUrl) || h == u::host(store::animeBaseUrl)) continue;
        out += line + "\n";
        n++;
    }
    if (job.mode == Job::Embed) return "active\t" + std::to_string(n - 1) + "\n" + out + ours;
    return "active\t0\n" + ours + out;
}

using Keys = std::vector<std::pair<std::string, std::string>>;

/** Change seulement ces clés de settings.txt (valeur vide = clé retirée) ; tout le reste est gardé. */
static std::string mergeSettings(const std::string& old, Keys want) {
    std::string out;
    auto lines = u::split(u::replaceAll(old, "\r", ""), '\n');
    if (!lines.empty() && lines.back().empty()) lines.pop_back();
    for (auto& l : lines) {
        std::string k = u::contains(l, "=") ? u::trim(u::substringBefore(l, '=')) : "", line = l;
        bool drop = false;
        for (size_t i = 0; i < want.size(); i++) if (!k.empty() && k == want[i].first) {
            drop = want[i].second.empty();
            line = k + "=" + want[i].second;
            want.erase(want.begin() + i);
            break;
        }
        if (!drop) out += line + "\n";
    }
    for (auto& w : want) if (!w.second.empty()) out += w.first + "=" + w.second + "\n";
    return out;
}

/** Réglages d'OrbisWeb pour une vidéo : bloqueur de pubs, reprise des onglets et lecture automatique. */
std::string settingsText(const std::string& old) {
    Keys k = {{"adblock", "1"}, {"restore_tabs", "always"}, {"autoplay", "allow"}};
    if (!u::contains("\n" + old, "\npopups=")) k.push_back({"popups", "block"});       // le choix de l'utilisateur est gardé
    return mergeSettings(old, k);
}

/**
 * Essai le plus simple possible : dessin sans la puce graphique, aucun onglet rouvert, pas de bloqueur.
 * « fallbacks_v33 » : sans cette clé, OrbisWeb annule « rendering=cpu » à son premier lancement.
 */
std::string safeSettingsText(const std::string& old, bool on) {
    if (on) return mergeSettings(old, {{"rendering", "cpu"}, {"fallbacks_v33", "1"}, {"fallback_rendering", ""}, {"adblock", "0"}, {"restore_tabs", "never"}});
    return mergeSettings(old, {{"rendering", ""}, {"adblock", ""}, {"restore_tabs", ""}, {"autoplay", ""}});
}

bool setSafeMode(bool on) {
    // OrbisWeb ne crée pas le dossier parent de son tout premier journal : sans lui, un plantage ne laisse aucune trace
    for (auto& p : {ROOT, ROOT + "/kit-ui", ROOT + "/kit-web", ROOT + "/kit-web-gpu", ROOT + "/kit-net", ROOT + "/logs", ROOT + "/run"}) makeDir(p);
    remove((ROOT + "/extensions/arasaka/manifest.json").c_str());     // remise à la prochaine vidéo
    for (auto f : {"content.js", "guard.js", "player.js", "background.js"}) remove((ROOT + "/extensions/arasaka/" + f).c_str());
    rmdir((ROOT + "/extensions/arasaka").c_str());
    const std::string f = ROOT + "/settings.txt";
    return writeFile(f, safeSettingsText(readFile(f), on));
}

static const std::string OFF = ";arasaka ";      // lignes mises de côté par l'app, pour pouvoir les remettre

/** Parcourt plugins.ini ; « f » reçoit chaque ligne (sans \r) des sections chargées dans OrbisWeb et rend la nouvelle. */
template <class F> static std::string eachPluginLine(const std::string& ini, F f) {
    std::string out, section;
    size_t i = 0;
    while (i < ini.size()) {
        size_t e = ini.find('\n', i);
        std::string line = ini.substr(i, e == std::string::npos ? std::string::npos : e - i), eol = e == std::string::npos ? "" : "\n";
        i = e == std::string::npos ? ini.size() : e + 1;
        if (!line.empty() && line.back() == '\r') { line.pop_back(); eol = "\r" + eol; }
        std::string t = u::trim(line);
        if (!t.empty() && t[0] == '[') section = u::lower(t);
        else if (section == "[default]" || section == "[wisp00001]") line = f(line, t);
        out += line + eol;
    }
    return out;
}

std::vector<std::string> pluginLines(const std::string& ini, bool disabled) {
    std::vector<std::string> out;
    eachPluginLine(ini, [&](const std::string& line, const std::string& t) {
        if (disabled ? u::startsWith(t, OFF) : !t.empty() && t[0] == '/') out.push_back(disabled ? t.substr(OFF.size()) : t);
        return line;
    });
    return out;
}

std::string pluginsText(const std::string& ini, const std::vector<std::string>& off) {
    return eachPluginLine(ini, [&](const std::string& line, const std::string& t) {
        if (off.empty()) return u::startsWith(t, OFF) ? t.substr(OFF.size()) : line;
        return std::find(off.begin(), off.end(), t) != off.end() ? OFF + t : line;
    });
}

std::vector<std::string> orbisPlugins(bool disabled) { return pluginLines(readFile(PLUGINS), disabled); }

bool switchPlugins(const std::vector<std::string>& off, std::string& err) {
    const std::string old = readFile(PLUGINS), now = pluginsText(old, off);
    if (old.empty()) { err = "liste de plugins introuvable"; return false; }
    if (now == old) return true;
    const std::string bak = PLUGINS + ".arasaka-bak";
    if (!off.empty() && (!writeFile(bak, old) || readFile(bak) != old)) { err = "copie de sécurité impossible, rien n'a été changé"; return false; }
    if (writeFile(PLUGINS, now) && readFile(PLUGINS) == now) return true;
    writeFile(PLUGINS, old);
    err = "écriture impossible dans /data/GoldHEN";
    return false;
}

static std::string tail(const std::string& path, int lines) {
    std::ifstream f(path, std::ios::binary);
    if (!f) return "(absent)\n";
    f.seekg(0, std::ios::end);
    const long long size = f.tellg(), from = std::max(0LL, size - 32768);
    f.seekg(from);
    std::stringstream ss; ss << f.rdbuf();
    auto v = u::split(u::replaceAll(ss.str(), "\r", ""), '\n');
    while (!v.empty() && v.back().empty()) v.pop_back();
    if ((int)v.size() > lines) v.erase(v.begin(), v.end() - lines);
    return v.empty() ? "(vide)\n" : u::join(v, "\n") + "\n";
}

std::string report() {
    std::string out = "## Plugins GoldHEN chargés dans OrbisWeb\n";
    auto pl = orbisPlugins();
    out += pl.empty() ? "(aucun)\n" : u::join(pl, "\n") + "\n";
    for (auto& p : std::vector<std::pair<const char*, int>>{{"kit-ui/crash.log", 24}, {"kit-ui/boot-trace.log", 14}, {"logs/ui.log", 14},
                                                           {"kit-web/crash.log", 8}, {"kit-web-gpu/crash.log", 8}, {"logs/web.log", 8}})
        out += std::string("## ") + p.first + "\n" + tail(ROOT + "/" + p.first, p.second);
    return out;
}
static std::string clickJson(const Click& c) {
    if (c.empty()) return "null";
    return "{\"sel\":" + json::quote(c.sel) + ",\"tag\":" + json::quote(c.tag) + ",\"text\":" + json::quote(c.text) + ",\"ord\":" + std::to_string(c.ord) + "}";
}

/**
 * Extension : agit seulement sur la page demandée. Anime-Sama : règle les deux listes de la page, qui charge la vidéo.
 * Films et séries : le site veut un vrai appui, on entoure donc le bouton et c'est l'utilisateur qui appuie dessus.
 * Ensuite, la vidéo passe en plein écran ; « Autre lecteur » rend la page normale.
 */
static const char* SCRIPT = R"JS((function(job){
  if (window.top !== window || location.pathname !== job.path) return;
  var bar = null, ring = null, done = false;
  function norm(t){ return (t||'').replace(/\s+/g,' ').trim(); }
  function css(e, o){ for (var k in o) e.style.setProperty(k, o[k], 'important'); return e; }
  function say(t, button, act){
    if (!bar) { bar = css(document.createElement('div'), {position:'fixed',left:'50%',top:'32px',transform:'translateX(-50%)','z-index':'2147483647',
      background:'#F6EFE6',color:'#191412',font:'600 26px sans-serif',padding:'18px 32px','border-radius':'40px','box-shadow':'0 8px 30px rgba(0,0,0,.6)',visibility:'visible'});
      document.documentElement.appendChild(bar); }
    bar.textContent = t || '';
    css(bar, {display: (t || button) ? 'block' : 'none'});
    if (button) { bar.textContent = button; css(bar, {cursor:'pointer'}); bar.onclick = act; } else bar.onclick = null;
  }
  function find(c){
    if (!c) return null;
    var e = null;
    try { if (c.sel) e = document.querySelector(c.sel); } catch (x) {}
    if (e && e.tagName.toLowerCase() !== c.tag.toLowerCase()) e = null;
    if (!e) { var all = [].filter.call(document.getElementsByTagName(c.tag), function(n){ return norm(n.textContent) === c.text; }); e = all[c.ord] || all[0] || null; }
    return e;
  }
  function frame(){
    var best = null, ba = -1;
    [].forEach.call(document.querySelectorAll('iframe'), function(f){
      if (!/^(https?:)?\/\//.test(f.getAttribute('src') || '')) return;
      var hint = (f.id+' '+f.name+' '+f.className+' '+(f.parentElement ? f.parentElement.className : '')).toLowerCase();
      if (!f.hasAttribute('allowfullscreen') && !/player|video|embed|host|frame/.test(hint)) return;
      var r = f.getBoundingClientRect(), a = r.width*r.height + (/player/.test(hint) ? 1e7 : 0);
      if (a > ba) { ba = a; best = f; }
    });
    return best;
  }
  function src(){ var f = frame(); return f ? f.src : null; }
  function mark(e){
    if (ring) { ring.remove(); ring = null; }
    if (!e) return;
    ring = css(document.createElement('div'), {position:'absolute','z-index':'2147483646',border:'5px solid #F3DFC4','border-radius':'14px','pointer-events':'none','box-shadow':'0 0 0 6px rgba(243,223,196,.35)'});
    document.documentElement.appendChild(ring);
    e.scrollIntoView({block:'center'});
    var place = function(){ if (!ring) return; var r = e.getBoundingClientRect();
      css(ring, {left:(r.left+scrollX-9)+'px', top:(r.top+scrollY-9)+'px', width:(r.width+8)+'px', height:(r.height+8)+'px'}); setTimeout(place, 400); };
    place();
  }
  // vidéo seule à l'écran, sans recharger le lecteur
  function theater(){
    var f = frame();
    if (done || !f) return;
    done = true; mark(null);
    var st = document.createElement('style');
    st.textContent = 'html,body{overflow:hidden!important;background:#000!important}body *{visibility:hidden!important}' +
      'iframe[data-arasaka]{visibility:visible!important;position:fixed!important;left:0!important;top:0!important;width:100vw!important;height:100vh!important;' +
      'max-width:none!important;max-height:none!important;z-index:2147483640!important;border:0!important;margin:0!important;background:#000!important;transform:none!important}';
    document.documentElement.appendChild(st);
    f.setAttribute('data-arasaka', '1');
    var touched = [];
    for (var p = f.parentElement; p && p !== document.documentElement; p = p.parentElement) {
      touched.push([p, p.getAttribute('style')]);
      css(p, {transform:'none', filter:'none', contain:'none', perspective:'none'});
    }
    var layer = null;
    var play = function(){ try { f.contentWindow.postMessage('arasaka-play', '*'); } catch (x) {} };
    var other = function(){
      say('', 'Autre lecteur', function(){
        st.remove(); f.removeAttribute('data-arasaka');
        touched.forEach(function(t){ if (t[1] === null) t[0].removeAttribute('style'); else t[0].setAttribute('style', t[1]); });
        say(''); if (document.fullscreenElement) document.exitFullscreen(); f.scrollIntoView({block:'center'});
      });
      setTimeout(function(){ if (bar && bar.textContent === 'Autre lecteur') say(''); }, 8000);
    };
    [0, 2000, 5000, 9000].forEach(function(ms){ setTimeout(play, ms); });      // le lecteur peut encore être en train de charger
    if (document.fullscreenElement) { other(); return; }
    full();
    setTimeout(function(){
      if (document.fullscreenElement) { other(); return; }
      // le navigateur exige un appui pour cacher sa barre : un seul, n'importe où, sans toucher au lecteur
      say('Appuie sur Croix pour le plein écran');
      layer = css(document.createElement('div'), {position:'fixed',left:'0',top:'0',width:'100vw',height:'100vh','z-index':'2147483641',background:'transparent',cursor:'pointer'});
      var end = function(){ if (layer) { layer.remove(); layer = null; other(); } };
      layer.onclick = function(){ full(); play(); end(); };
      document.documentElement.appendChild(layer);
      setTimeout(end, 20000);
    }, 900);
  }
  function full(){ try { var p = document.documentElement.requestFullscreen(); if (p && p.catch) p.catch(function(){}); } catch (x) {} }
  // attend une vidéo stable (différente de « before » si demandé), puis plein écran
  function settle(before, must, tries){
    var last = null, stable = 0, n = 0;
    var iv = setInterval(function(){
      var s = src(); n++;
      if (s === last) stable++; else { stable = 0; last = s; }
      if (s && stable >= 4 && (!must || s !== before || n > 40)) { clearInterval(iv); say(''); theater(); }
      else if (n > tries) { clearInterval(iv); say('La vidéo ne se charge pas : choisis un autre lecteur sur la page.'); setTimeout(function(){ say(''); }, 9000); }
    }, 300);
  }

  if (job.mode === 'anime') {
    say(job.label + ' : chargement…');
    var ei = parseInt(job.player.text, 10) || 0, li = job.player.ord, t = 0, last = null, stab = 0;
    var iv = setInterval(function(){
      var E = document.getElementById('selectEpisodes'), L = document.getElementById('selectLecteurs'), s = src(); t++;
      if (t > 95) { clearInterval(iv); say('Choisis l’épisode et le lecteur sur la page.'); setTimeout(function(){ say(''); }, 9000); return; }
      if (!E || !L || E.options.length <= ei || L.options.length <= li) return;
      if (s === last) stab++; else { stab = 0; last = s; }
      // la page charge d'abord toute seule le dernier épisode vu : on attend avant de choisir le nôtre
      if (!((s && stab >= 2) || t > 20)) return;
      clearInterval(iv);
      if (E.selectedIndex === ei && L.selectedIndex === li && s) { settle(s, false, 60); return; }
      E.selectedIndex = ei; L.selectedIndex = li;
      L.dispatchEvent(new Event('change', {bubbles:true}));
      settle(s, true, 80);
    }, 300);
    return;
  }

  // films et séries : épisode puis lecteur, chacun avec un vrai appui de l'utilisateur
  function ask(target, text, next, loaded){
    var e = find(target);
    if (!e) { next(false); return; }
    var hit = e.closest('a,button,li') || e, before = src();
    var over = false, on = function(ev){
      if (!ev.isTrusted || !(hit.contains(ev.target) || ev.target.contains(hit))) return;
      if (loaded) full();              // cet appui sert aussi au plein écran
      finish(before);
    };
    var finish = function(b){ if (over) return; over = true; document.removeEventListener('click', on, true); mark(null); say('Chargement…'); next(true, b); };
    document.addEventListener('click', on, true);
    if (!loaded) { mark(hit); say(text); return; }
    // le site charge tout seul un lecteur en arrivant : si c'est déjà le bon, rien à demander
    var n = 0, iv = setInterval(function(){
      if (over) { clearInterval(iv); return; }
      if (loaded(hit)) { clearInterval(iv); finish(null); }
      else if (++n === 1) say('Chargement…');
      else if (n === 12) { mark(hit); say(text); }
    }, 300);
  }
  setTimeout(function(){
    var player = function(){
      setTimeout(function(){
        ask(job.player, 'Appuie sur le bouton entouré pour lancer ' + job.label, function(ok, before){
          if (ok) settle(before, true, 60); else { say('Choisis un lecteur sur la page.'); setTimeout(function(){ say(''); }, 9000); }
        }, function(hit){ return !!src() && (hit.classList.contains('active-host') || !!hit.querySelector('.current,.active')); });
      }, 1200);
    };
    if (job.episode) ask(job.episode, 'Appuie sur l’épisode entouré', player); else player();
  }, 1500);
})(@JOB@);
)JS";

static std::string pathOf(const std::string& url) {
    std::string o = u::origin(url), p = u::substringBefore(u::substringBefore(url.substr(std::min(url.size(), o.size())), '?'), '#');
    return "/" + p;
}

std::string scriptText(const Job& job) {
    if (job.mode != Job::Anime && job.mode != Job::Site) return "";
    std::string j = "{\"mode\":\"" + std::string(job.mode == Job::Anime ? "anime" : "site") + "\",\"path\":" + json::quote(pathOf(job.page)) +
                    ",\"label\":" + json::quote(job.label) + ",\"episode\":" + clickJson(job.episode) + ",\"player\":" + clickJson(job.player) + "}";
    return u::replaceAll(SCRIPT, "@JOB@", j);
}

#ifdef __PS4__
/** Commandes du SDK de GoldHEN (licence MIT, github.com/GoldHEN/GoldHEN_Plugins_SDK) : appel système 500. */
struct GoldhenBackup {
    uint32_t uid, ruid, rgid, groups;
    uint64_t paid, caps[2];
    void *prison, *cdir, *jdir, *rdir;
};
static bool goldhen(uint64_t cmd, GoldhenBackup* b) {
    long ret = 0;                   // rax = 0 (appel indirect) en entrée, résultat en sortie
    unsigned char failed = 0;
    void* data = b;
    __asm__ volatile("syscall\n\tsetc %1" : "+a"(ret), "=q"(failed), "+d"(data) : "D"(500L), "S"(cmd)
                     : "rcx", "r8", "r9", "r10", "r11", "memory", "cc");
    return !failed && ret == 0;
}
#endif

/** « une autre app tourne, il faut la fermer » : la PS4 ferme Arasaka, puis ouvre OrbisWeb. */
static const int CLOSE_FIRST = (int)0x80940010;

bool adsReady(bool repair) {
    bool ok = true;
    for (auto id : {"adblock-easylist", "adblock-easyprivacy"}) {
        const std::string dir = ROOT + "/profile/filters/";
        struct stat st;
        if (stat((dir + "ContentRuleList-" + id).c_str(), &st) == 0 && st.st_size > 0) continue;
        ok = false;
        if (repair) remove((dir + id + ".stamp").c_str());
    }
    return ok;
}

static const char* WAIT_PAGE = "https://example.com/";     // page légère, le temps que le bloqueur se prépare

/**
 * Garde, lancée avant la page. Attente : deux adresses de pub connues sont essayées ; quand elles ne passent plus, le bloqueur
 * est prêt et la vidéo s'ouvre. Sur le site : un clic ne peut plus remplacer la page par une pub (autre site).
 */
static const char* GUARD = R"JS((function(job){
  if (window.top !== window) return;
  function base(h){ return h.split('.').slice(-2).join('.'); }
  if (job.wait && location.hostname === 'example.com') {
    var t0 = Date.now(), seen = {}, over = false;
    var go = function(){ if (!over) { over = true; location.replace(job.page); } };
    var show = function(){
      document.title = 'Arasaka';
      document.body.innerHTML = '<div style="position:fixed;inset:0;background:#191412;color:#F6EFE6;font:400 30px sans-serif;display:flex;flex-direction:column;align-items:center;justify-content:center;gap:28px;text-align:center">' +
        '<div style="font-size:46px;font-weight:700">Préparation du bloqueur de pubs</div><div>Une seule fois, quelques minutes. Laisse OrbisWeb ouvert :<br>ta vidéo démarre toute seule après.</div>' +
        '<div id="t" style="color:#F3DFC4">0:00</div><button id="b" style="font:600 26px sans-serif;padding:18px 34px;border:0;border-radius:40px;background:#3a332e;color:#F6EFE6">Regarder maintenant, avec des pubs</button></div>';
      document.getElementById('b').onclick = go;
      setInterval(function(){ var s = Math.floor((Date.now()-t0)/1000); document.getElementById('t').textContent = Math.floor(s/60)+':'+('0'+s%60).slice(-2); if (s > 600) go(); }, 1000);
    };
    if (document.readyState === 'loading') document.addEventListener('DOMContentLoaded', show); else show();
    // « bloqué » ne compte que si l'adresse passait avant : sinon c'est la connexion, pas le bloqueur
    var probe = function(k, url){ return fetch(url, {mode:'no-cors', cache:'no-store'}).then(function(){ seen[k] = 1; return false; }, function(){ return !!seen[k]; }); };
    var round = function(){
      fetch('/?'+Date.now(), {cache:'no-store'}).then(function(){
        return Promise.all([probe('a', job.probes[0]), probe('b', job.probes[1])]).then(function(r){ if (r[0] && r[1]) go(); });
      }).catch(function(){}).then(function(){ if (!over) setTimeout(round, 5000); });
    };
    round();
    return;
  }
  if (!job.host || base(location.hostname) !== base(job.host)) return;
  var foreign = function(u){ try { u = new URL(u, location.href); } catch (x) { return false; } return /^https?:$/.test(u.protocol) && base(u.hostname) !== base(job.host); };
  if (window.navigation && navigation.addEventListener)
    navigation.addEventListener('navigate', function(e){ if (e.cancelable && foreign(e.destination.url)) e.preventDefault(); });
  window.addEventListener('click', function(e){
    var a = e.target && e.target.closest ? e.target.closest('a[href]') : null;
    if (a && foreign(a.href)) e.preventDefault();
  }, true);
})(@JOB@);
)JS";

/** Page de l'extension : OrbisWeb ferme lui-même l'onglet de pub et revient au lecteur (la page n'en a pas toujours le droit). */
static const char* BACKGROUND = R"JS(chrome.runtime.onMessage.addListener(function(m, from){
  if (m !== 'arasaka-pub' || !from || !from.tab) return;
  var film = from.tab.id, done = false;
  [3500, 6000, 9000].forEach(function(ms){ setTimeout(function(){
    if (!done) chrome.tabs.query({active: true}).then(function(t){
      if (t[0] && t[0].id === film) done = true;
      // les numéros d'onglets augmentent : seul un onglet ouvert après le film peut être la pub
      if (t[0] && t[0].id > film) return chrome.tabs.remove(t[0].id).then(function(){ setTimeout(function(){ chrome.tabs.update(film, {active: true}); }, 300); });
    });
  }, ms); });
});
)JS";

static const char* RELAY = R"JS(if (window.top === window && location.hostname === '@HOST@') window.addEventListener('message', function(e){
  if (e.source === window && e.data === 'arasaka-pub') chrome.runtime.sendMessage('arasaka-pub');
});
)JS";

std::string guardText(const Job& job, bool wait) {    bool site = job.mode == Job::Anime || job.mode == Job::Site;      // un lecteur seul peut changer d'adresse, pas le site
    const std::string relay = job.mode == Job::Embed ? u::replaceAll(RELAY, "@HOST@", u::host(job.page)) : "";
    if (!wait && !site) return relay;
    std::string j = std::string("{\"wait\":") + (wait ? "true" : "false") + ",\"page\":" + json::quote(job.page) + ",\"host\":" + json::quote(site ? u::host(job.page) : "") +
                    ",\"probes\":[\"https://pagead2.googlesyndication.com/pagead/js/adsbygoogle.js\",\"https://www.google-analytics.com/analytics.js\"]}";
    return relay + u::replaceAll(GUARD, "@JOB@", j);
}

/**
 * Lancé avant la page (monde de la page), dans la page et dans ses lecteurs. Fenêtres de pub : le site croit les avoir
 * ouvertes. Page d'un film : seuls ses propres scripts et des bibliothèques connues sont acceptés, les pubs viennent toutes
 * d'ailleurs. Vidéo : démarrée par les fonctions normales du lecteur, une seule fois.
 */
static const char* PLAYER = R"JS((function(job){
  function base(h){ return h.split('.').slice(-2).join('.'); }
  var main = window.top === window, host = location.hostname;
  try { if (!main) { var o = location.ancestorOrigins; host = new URL(o[o.length-1]).hostname; } } catch (x) { return; }
  if (base(host) !== base(job.host)) {
    // fenêtre de pub du lecteur direct : ouverte, mais rien ne s'y charge, et elle se ferme
    if (main && job.mode === 'embed' && window.name === 'arasaka-pub') { window.stop(); setTimeout(function(){ window.close(); }, 700); }
    return;
  }
  var no = function(){}, real = window.open, opened = 0;
  window.open = function(url){
    // lecteur direct : sa propre page doit vraiment s'ouvrir (il le vérifie) ; elle est refermée toute seule
    var own = false;
    try { own = job.mode === 'embed' && !!url && base(new URL(url, location.href).hostname) === base(job.host); } catch (x) {}
    if (own) {
      opened = Date.now();
      var tab = real.call(window, url, 'arasaka-pub');
      if (!tab) return tab;
      window.postMessage('arasaka-pub', location.origin);       // OrbisWeb la fermera lui-même si besoin
      var shut = function(){ try { tab.close(); } catch (x) {} };
      setTimeout(shut, 3000);
      // la page coupe le lien avec sa fenêtre (opener = null), ce qui empêche ensuite de la fermer : on garde le vrai lien
      return {get closed(){ return tab.closed; }, get opener(){ return null; }, set opener(v){}, close:shut, focus:no, blur:no, postMessage:no, get location(){ return tab.location; }};
    }
    var w = {closed:false, opener:null, name:'', location:{href:'', assign:no, replace:no, reload:no}, focus:no, blur:no, postMessage:no, moveTo:no, resizeTo:no,
             addEventListener:no, removeEventListener:no, document:{open:no, write:no, writeln:no, close:no, location:{href:''}}};
    w.close = function(){ w.closed = true; };
    return w;
  };
  window.alert = no; window.confirm = function(){ return false; }; window.prompt = function(){ return null; };
  var ad = function(a){ try { return /^https?:$/.test(a.protocol) && /^_(blank|top|parent)$/i.test(a.target) && base(a.hostname) !== base(host); } catch (x) { return false; } };
  var click = HTMLAnchorElement.prototype.click, send = EventTarget.prototype.dispatchEvent;
  HTMLAnchorElement.prototype.click = function(){ if (!ad(this)) click.call(this); };
  EventTarget.prototype.dispatchEvent = function(e){ if (e && e.type === 'click' && this instanceof HTMLAnchorElement && ad(this)) return true; return send.call(this, e); };
  window.addEventListener('click', function(e){ var a = e.target && e.target.closest ? e.target.closest('a[href]') : null; if (a && ad(a)) e.preventDefault(); }, true);

  if (main && job.mode === 'site') {
    var libs = 'https://static.cloudflareinsights.com https://challenges.cloudflare.com https://cdnjs.cloudflare.com https://cdn.jsdelivr.net https://code.jquery.com https://ajax.googleapis.com';
    var put = function(){
      if (!document.head) return false;
      var m = document.createElement('meta');
      m.httpEquiv = 'Content-Security-Policy';
      m.content = "script-src 'self' 'unsafe-inline' 'unsafe-eval' " + libs + "; connect-src 'self' " + libs + "; worker-src 'self'";
      document.head.insertBefore(m, document.head.firstChild);
      return true;
    };
    if (!put()) { var mo = new MutationObserver(function(){ if (put()) mo.disconnect(); }); mo.observe(document, {childList:true, subtree:true}); }
  }

  var done = false, timer = 0;
  function start(){
    if (done || timer) return;
    var n = 0;
    timer = setInterval(function(){
      var best = null, area = 20000;
      [].forEach.call(document.querySelectorAll('video'), function(v){ var r = v.getBoundingClientRect(), a = r.width * r.height; if (a > area) { area = a; best = v; } });
      if (best && !best.paused && best.currentTime > 0) { done = true; clearInterval(timer); return; }
      if (++n > 40) { clearInterval(timer); timer = 0; return; }
      try {
        var p = typeof window.jwplayer === 'function' ? window.jwplayer() : null;
        if (p && p.play && p.getState) { if (!/playing|buffering|loading/.test(p.getState() || '')) p.play(); return; }
      } catch (x) {}
      if (best && best.paused) { var q = best.play(); if (q && q.catch) q.catch(no); }
    }, 800);
  }
  window.addEventListener('message', function(e){
    if (e.data !== 'arasaka-play' || e.source !== window.parent) return;
    start();
    for (var i = 0; i < window.frames.length; i++) window.frames[i].postMessage('arasaka-play', '*');
  });
  if (job.mode === 'embed') {
    start();
    // plein écran au premier appui qui n'ouvre pas de fenêtre (elle le ferait quitter), dans la page ou dans la vidéo
    window.addEventListener('click', function f(e){
      if (!e.isTrusted) return;
      setTimeout(function(){
        if (Date.now() - opened < 1000 || document.fullscreenElement) return;
        if (window.innerHeight >= screen.height - 2) return;
        try { document.documentElement.requestFullscreen().then(function(){ window.removeEventListener('click', f, true); }, no); } catch (x) {}
      }, 0);
    }, true);
  }
})(@JOB@);
)JS";

std::string playerText(const Job& job) {
    if (job.mode == Job::Page) return "";
    const char* mode = job.mode == Job::Site ? "site" : job.mode == Job::Anime ? "anime" : "embed";
    return u::replaceAll(PLAYER, "@JOB@", std::string("{\"mode\":\"") + mode + "\",\"host\":" + json::quote(u::host(job.page)) + "}");
}

bool systemCall(const std::function<void()>& f) {
#ifdef __PS4__
    // Sans GoldHEN l'appel 500 envoie SIGSYS, qu'on ignore.
    struct sigaction ignore{}, before{};
    ignore.sa_handler = SIG_IGN;
    bool saved = sigaction(SIGSYS, &ignore, &before) == 0;
    GoldhenBackup b{};
    bool lent = goldhen(2, &b);
    f();
    if (lent) goldhen(3, &b);
    if (saved) sigaction(SIGSYS, &before, nullptr);
    return lent;
#else
    f();
    return false;
#endif
}

/** Faux seulement si c'est sûr : Arasaka se voit elle-même dans la liste des apps, mais pas OrbisWeb. */
static bool installed() {
    bool us = false, it = false;
    bool lent = systemCall([&] {
        for (std::string d : {"/user/app/", "/mnt/ext0/user/app/", "/mnt/ext1/user/app/"}) {
            struct stat st;
            us = us || stat((d + "ARSK00001").c_str(), &st) == 0;
            it = it || stat((d + TITLE_ID).c_str(), &st) == 0;
        }
    });
    return !lent || !us || it;
}

static int launch() {
#ifdef __PS4__
    // l'en-tête OpenOrbis déclare cette fonction sans paramètres : on l'appelle avec sa vraie signature
    using Fn = int (*)(const char*, const char**, void*);
    int32_t user = 0;
    sceUserServiceGetForegroundUser(&user);
    LncAppParam param{};
    param.size = sizeof(param);
    param.user_id = user;
    const char* argv[] = {nullptr};
    param.LaunchAppCheck_flag = LaunchApp_SkipSystemUpdate;
    // la PS4 refuse ce lancement à une app normale (0x8094000F) : GoldHEN prête le droit système
    // le temps de l'appel, puis on le rend.
    int r = -1;
    systemCall([&] { r = reinterpret_cast<Fn>(&sceSystemServiceLaunchApp)(TITLE_ID, argv, &param); });
    return r;
#else
    return -1;
#endif
}

Result play(const Job& job, std::string& detail) {
    if (!installed()) return Result::Missing;
    const std::string ext = ROOT + "/extensions/arasaka";
    for (auto& p : {ROOT, ROOT + "/run", ROOT + "/extensions", ext}) makeDir(p);
    const std::string session = ROOT + "/run/session.tsv", settings = ROOT + "/settings.txt";
    const char* manifest = "{\n  \"manifest_version\": 3,\n  \"name\": \"Arasaka\",\n  \"version\": \"1.1\",\n"
                           "  \"permissions\": [\"tabs\"],\n  \"background\": { \"service_worker\": \"background.js\" },\n"
                           "  \"description\": \"Choisit le lecteur demandé dans Arasaka et met la vidéo en plein écran.\",\n"
                           "  \"content_scripts\": [{ \"matches\": [\"https://*/*\"], \"js\": [\"guard.js\"], \"run_at\": \"document_start\" },\n"
                           "    { \"matches\": [\"https://*/*\"], \"js\": [\"player.js\"], \"run_at\": \"document_start\", \"all_frames\": true, \"world\": \"MAIN\" },\n"
                           "    { \"matches\": [\"https://*/*\"], \"js\": [\"content.js\"], \"run_at\": \"document_idle\" }]\n}\n";
    const bool wait = !adsReady(true);
    Job first = job;
    if (wait) first.page = WAIT_PAGE;
    std::string script = scriptText(job), guard = guardText(job, wait), player = playerText(job);
    if (!writeFile(ext + "/manifest.json", manifest) || !writeFile(ext + "/content.js", script.empty() ? "// rien à faire sur cette page\n" : script) ||
        !writeFile(ext + "/background.js", BACKGROUND) ||
        !writeFile(ext + "/player.js", player.empty() ? "// simple page\n" : player) ||
        !writeFile(ext + "/guard.js", guard.empty() ? "// rien à garder\n" : guard) ||
        !writeFile(session, sessionText(readFile(session), first)) || !writeFile(settings, settingsText(readFile(settings)))) {
        detail = "écriture impossible dans " + ROOT;
        return Result::Failed;
    }
    int r = launch();
    if (r >= 0 || r == CLOSE_FIRST) return Result::Launched;
    char b[24]; snprintf(b, sizeof b, "0x%08X", (unsigned)r);
    detail = b;
    return Result::NotOpened;
}

void leave() {
#ifdef __PS4__
    sceSystemServiceLoadExec("exit", nullptr);     // finir main() serait vu comme un plantage
#endif
}

} // namespace web
