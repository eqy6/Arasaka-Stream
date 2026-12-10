// Accès aux pages avec cache mémoire (port de Repository.kt + DomainResolver.kt).
#include "site.h"
#include "net.h"
#include "store.h"
#include "util.h"
#include <map>
#include <mutex>
#include <memory>
#include <thread>
#include <future>
#include <set>
#include <cstdio>
#include <fstream>
#include <atomic>
#include <unordered_set>
#include <thread>
#include <chrono>
#include <algorithm>
#include <functional>

namespace repo {

static std::mutex mx;
static std::map<std::string, std::shared_ptr<void>> cache;

template <class T>
static T cached(const std::string& key, const std::function<T()>& make) {
    {
        std::lock_guard<std::mutex> g(mx);
        auto it = cache.find(key);
        if (it != cache.end()) return *std::static_pointer_cast<T>(it->second);
    }
    T v = make();
    std::lock_guard<std::mutex> g(mx);
    if (cache.size() > 60) cache.clear();
    cache[key] = std::make_shared<T>(v);
    return v;
}

void clearCache() { std::lock_guard<std::mutex> g(mx); cache.clear(); }

std::string decodePayload(const std::string& html) {
    static auto r = u::rx(R"(_SAFE_PAYLOAD\s*=\s*['"]([A-Za-z0-9+/=_-]+)['"])");
    std::smatch m;
    if (!u::search(html, r, m)) throw net::Error("Variable _SAFE_PAYLOAD introuvable sur la page d'adresses.");
    std::string t = u::trim(u::base64Decode(m[1].str()));
    if (!u::startsWith(t, "http://") && !u::startsWith(t, "https://")) throw net::Error("Adresse décodée invalide : " + t);
    return t;
}

std::string resolveDomain(const std::string& source) {
    auto a = net::fetch(source);
    std::string target = decodePayload(a.body);
    auto b = net::fetch(target);
    return u::normalizeBase(u::origin(b.url));
}

// ------------------------------------------------------------------ index local (films et séries)
// La recherche de flemmix refuse les requêtes faites hors d'un navigateur (403) et son sitemap est bloqué.
// L'app parcourt donc les pages des catégories (comme un visiteur, une page toutes les ~1,2 s), une seule fois,
// en reprenant là où elle s'était arrêtée ; ensuite elle ne relit que les premières pages (nouveautés).

static std::mutex ixMx;
static std::vector<MediaItem> ix;
static std::vector<std::string> ixFold;               // titres sans accents ni ponctuation (recherche rapide)
static std::unordered_set<std::string> ixUrls;
static bool ixLoaded = false;
static std::atomic<bool> ixRunning{false}, ixComplete{false};
struct CatState { std::string next; bool done = false; };
static std::map<std::string, CatState> ixState;       // par URL de catégorie

static std::string dataDir() {
#ifdef __PS4__
    return "/data/arasaka/";
#else
    return "build/pc/data/";
#endif
}

static std::string esc(std::string v) { for (auto& c : v) if (c == '\t' || c == '\n' || c == '\r') c = ' '; return v; }

static void ixPush(const MediaItem& m) {
    ix.push_back(m);
    ixFold.push_back(" " + u::fold(m.title + " " + m.subtitle) + " ");
}

static void ixLoadLocked() {
    if (ixLoaded) return;
    ixLoaded = true;
    std::ifstream in(dataDir() + "index.txt");
    std::string line;
    while (std::getline(in, line)) {
        auto f = u::split(line, '\t');
        if (f.size() < 3 || f[0].empty() || !ixUrls.insert(f[0]).second) continue;
        MediaItem m{f[0], f[1], f[2], {}, f.size() > 4 ? f[4] : ""};
        if (f.size() > 3 && !f[3].empty()) m.badges = u::split(f[3], ',');
        ixPush(m);
    }
    std::ifstream st(dataDir() + "index_state.txt");
    while (std::getline(st, line)) {
        auto f = u::split(line, '\t');
        if (f.size() >= 3) ixState[f[0]] = {f[1], f[2] == "1"};
    }
}

static void ixSaveStateLocked() {
    std::ofstream out(dataDir() + "index_state.txt", std::ios::binary | std::ios::trunc);
    for (auto& kv : ixState) out << esc(kv.first) << '\t' << esc(kv.second.next) << '\t' << (kv.second.done ? 1 : 0) << '\n';
}

/** Ajoute les titres inconnus (et les écrit à la fin du fichier). Retourne le nombre de nouveaux. */
static int ixAdd(const std::vector<MediaItem>& items) {
    std::lock_guard<std::mutex> g(ixMx);
    ixLoadLocked();
    int added = 0;
    std::ofstream out;
    for (auto& i : items) {
        if (i.url.empty() || i.title.empty() || !ixUrls.insert(i.url).second) continue;
        ixPush(i);
        if (!out.is_open()) out.open(dataDir() + "index.txt", std::ios::binary | std::ios::app);
        out << esc(i.url) << '\t' << esc(i.title) << '\t' << esc(i.poster) << '\t' << esc(u::join(i.badges, ",")) << '\t' << esc(i.subtitle) << '\n';
        added++;
    }
    return added;
}

static std::string requireBase() {
    if (store::baseUrl.empty()) throw net::Error("Aucune adresse configurée. Ouvre les Paramètres.");
    return store::baseUrl;
}

HomeData home() {
    std::string base = requireBase();
    return cached<HomeData>("home|" + base, [&] {
        auto r = net::fetch(base);
        HomeData h = parser::parseHome(r.body, r.url);
        if (h.sections.empty()) throw net::Error("Aucun contenu reconnu sur " + r.url + ". Vérifie l'adresse dans les Paramètres.");
        for (auto& sct : h.sections) ixAdd(sct.items);
        return h;
    });
}

HomeData animeHome() {
    std::string base = store::animeBaseUrl;
    return cached<HomeData>("home|" + base, [&] {
        auto r = net::fetch(base);
        HomeData h = parser::parseHome(r.body, r.url);
        if (h.sections.empty()) throw net::Error("Aucun animé reconnu sur " + r.url + ".");
        return h;
    });
}

bool isAnime(const std::string& url) {
    std::string a = u::host(store::animeBaseUrl), h = u::host(url);
    return !a.empty() && !h.empty() && (h == a || u::endsWith(h, "." + a));
}

PageData page(const std::string& url) {
    return cached<PageData>("page|" + url, [&] {
        auto r = net::fetch(url, store::baseUrl);
        std::string siteBase = isAnime(url) ? store::animeBaseUrl : store::baseUrl;
        std::vector<std::string> globals;
        try {
            HomeData h = isAnime(url) ? animeHome() : home();
            for (auto& s : h.sections) globals.push_back(s.title);
        } catch (...) {}
        PageData p = parser::parsePage(r.body, r.url, globals);
        if (p.nextPage.empty() && p.items.size() >= 10) p.nextPage = parser::guessNextPage(r.url);
        if (!isAnime(url)) ixAdd(p.items);
        return p;
    });
}

/** Recherche via le formulaire DLE du site (même requête que le bouton « Rechercher » du navigateur). */
static PageData searchOn(const std::string& base, const std::string& query) {
    try { net::fetch(base); } catch (...) {}       // cookies de session, comme une visite normale
    std::string body = "do=search&subaction=search&story=" + u::urlEncode(u::trim(query));
    auto r = net::fetch(base, base, body);
    return parser::parseSearch(r.body, r.url, query);
}

/** Page de catégorie sans exception (fil de fond). gone = la page n'existe pas (fin de la liste). */
static std::string indexPage(const std::string& url, const std::vector<std::string>& globals, int& added, bool& gone) {
    added = 0; gone = false;
    net::Response r;
    std::string err;
    if (!net::tryFetch(url, store::baseUrl, "", r, err)) { gone = u::contains(err, "HTTP 404") || u::contains(err, "HTTP 410"); return ""; }
    // globals = titres des sections présentes sur toutes les pages (carrousel…) : sinon on relirait toujours la même liste
    PageData p = parser::parsePage(r.body, r.url, globals);
    if (p.items.empty()) { gone = true; return ""; }
    added = ixAdd(p.items);
    if (p.nextPage.empty() && p.items.size() >= 10) p.nextPage = parser::guessNextPage(r.url);
    return p.nextPage == url ? "" : p.nextPage;
}

static void pause(int ms) { std::this_thread::sleep_for(std::chrono::milliseconds(ms)); }

void warmIndex() {
    if (ixRunning.exchange(true)) return;
    std::vector<std::string> cats, globals;
    {
        std::lock_guard<std::mutex> g(mx);
        auto it = cache.find("home|" + store::baseUrl);
        if (it != cache.end()) {
            auto h = std::static_pointer_cast<HomeData>(it->second);
            for (auto& c : h->categories) cats.push_back(c.url);
            for (auto& sct : h->sections) globals.push_back(sct.title);
            for (auto* l : {&h->films, &h->series})
                if (!l->url.empty() && std::find(cats.begin(), cats.end(), l->url) == cats.end()) cats.push_back(l->url);
        }
    }
    if (cats.empty()) { ixRunning = false; return; }
    { std::lock_guard<std::mutex> g(ixMx); ixLoadLocked(); }

    // 1) nouveautés : premières pages de chaque catégorie, jusqu'à une page sans titre nouveau
    for (auto& c : cats) {
        std::string url = c;
        for (int k = 0; k < 6 && !url.empty(); k++) {
            int added; bool gone;
            url = indexPage(url, globals, added, gone);
            if (added == 0) break;
            pause(800);
        }
    }
    // 2) tout le reste du catalogue, une page à la fois, en reprenant là où on s'était arrêté
    bool all = true;
    for (auto& c : cats) {
        CatState st;
        { std::lock_guard<std::mutex> g(ixMx); st = ixState[c]; }
        if (st.done) continue;
        std::string url = st.next.empty() ? c : st.next;
        int failures = 0;
        while (!url.empty()) {
            int added; bool gone;
            std::string next = indexPage(url, globals, added, gone);
            if (next.empty() && !gone) {                     // erreur réseau : on réessaie un peu plus tard
                if (++failures >= 3) break;
                pause(5000);
                continue;
            }
            failures = 0;
            {
                std::lock_guard<std::mutex> g(ixMx);
                ixState[c] = {next, next.empty()};
                ixSaveStateLocked();
            }
            url = next;
            pause(1200);
        }
        std::lock_guard<std::mutex> g(ixMx);
        if (!ixState[c].done) all = false;
    }
    ixComplete = all;
    ixRunning = false;
}

size_t indexSize() { std::lock_guard<std::mutex> g(ixMx); ixLoadLocked(); return ix.size(); }
bool indexComplete() { return ixComplete; }

static std::vector<MediaItem> searchIndex(const std::string& query) {
    std::vector<std::string> tokens;
    for (auto& t : u::split(u::fold(query), ' ')) if (!t.empty()) tokens.push_back(t);
    std::string q = u::trim(u::fold(query));
    std::vector<std::pair<int, size_t>> hits;
    std::lock_guard<std::mutex> g(ixMx);
    ixLoadLocked();
    for (size_t i = 0; i < ix.size(); i++) {
        const std::string& t = ixFold[i];
        bool all = !tokens.empty();
        for (auto& tk : tokens) if (!u::contains(t, tk)) { all = false; break; }
        if (!all) continue;
        // ordre : titre qui commence par la recherche, puis mot entier, puis le reste ; les plus récents d'abord
        int score = u::startsWith(t, " " + q) ? 0 : u::contains(t, " " + q + " ") ? 1 : u::contains(t, " " + q) ? 2 : 3;
        hits.push_back({score, i});
    }
    std::stable_sort(hits.begin(), hits.end(), [](auto& a, auto& b) { return a.first < b.first; });
    std::vector<MediaItem> out;
    for (auto& h : hits) { out.push_back(ix[h.second]); if (out.size() >= 400) break; }
    return out;
}

PageData search(const std::string& query) {
    std::string base = requireBase();
    // l'un après l'autre : les fils créés par std::async ont une pile trop petite pour std::regex sur PS4
    PageData out;
    std::string err;
    std::set<std::string> seen;
    static std::atomic<bool> formBlocked{false};
    bool viaIndex = false;
    if (!formBlocked) {
        try { for (auto& i : searchOn(base, query).items) if (seen.insert(i.url).second) out.items.push_back(i); }
        catch (std::exception& e) { err = e.what(); formBlocked = true; fprintf(stderr, "[recherche] %s : %s\n", base.c_str(), err.c_str()); }
    }
    if (formBlocked) {
        // index local (rempli en fond depuis l'accueil)
        for (auto& i : searchIndex(query)) if (seen.insert(i.url).second) out.items.push_back(i);
        viaIndex = true;
        err.clear();
    }
    try {
        for (auto i : searchOn(store::animeBaseUrl, query).items) {
            if (!seen.insert(i.url).second) continue;
            i.badges.insert(i.badges.begin(), "ANIME");
            if (i.badges.size() > 4) i.badges.resize(4);
            out.items.push_back(i);
        }
    } catch (std::exception& e) { if (!err.empty()) throw net::Error(err); }
    out.title = viaIndex ? "index:" + std::to_string(indexSize()) + (ixComplete ? "" : "+") : err;   // non vide : le site principal a refusé la recherche (l'écran propose le navigateur)
    return out;
}

Detail detail(const std::string& url) {
    return cached<Detail>("detail|" + url, [&] {
        auto r = net::fetch(url, store::baseUrl);
        return parser::parseDetail(r.body, r.url);
    });
}

} // namespace repo
