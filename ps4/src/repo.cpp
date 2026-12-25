// Accès aux pages avec cache mémoire (port de Repository.kt + DomainResolver.kt).
#include "site.h"
#include "net.h"
#include "store.h"
#include "tmdb.h"
#include "util.h"
#include <map>
#include <mutex>
#include <memory>
#include <thread>
#include <future>
#include <set>
#include <cstdio>
#include <cstdlib>
#include <ctime>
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
static std::unordered_set<uint64_t> ixUrls;           // empreintes des adresses (bien plus léger que les adresses)
static std::mutex waitMx;                             // seulement pour ixWait, toujours très bref
static std::vector<MediaItem> ixWait;                 // titres vus en naviguant, pas encore rangés
static bool ixLoaded = false;
static std::atomic<size_t> ixCount{0};                // lu par l'écran : ne doit jamais attendre
static std::atomic<int64_t> lastInput{-100000};
static std::atomic<bool> ixRunning{false}, ixComplete{false};
struct CatState { std::string next; bool done = false; };
static std::map<std::string, CatState> ixState;       // par URL de catégorie

static std::string dataDir() { return store::dataDir() + "/"; }

/** Chemin d'une adresse : sert de clé, car le domaine du site change souvent. */
static std::string pathKey(const std::string& url) { std::string o = u::origin(url); return url.size() > o.size() ? url.substr(o.size()) : url; }
static uint64_t urlHash(const std::string& url) {
    uint64_t h = 1469598103934665603ull;
    for (unsigned char c : pathKey(url)) h = (h ^ c) * 1099511628211ull;
    return h;
}
static int64_t nowMs() { return std::chrono::duration_cast<std::chrono::milliseconds>(std::chrono::steady_clock::now().time_since_epoch()).count(); }
void touch() { lastInput = nowMs(); }
/** Même page sur le domaine actuel du site. */
static MediaItem onBase(MediaItem m) {
    std::string old = u::origin(m.url);
    if (store::baseUrl.empty() || old == store::baseUrl) return m;
    m.url = store::baseUrl + pathKey(m.url);
    if (u::startsWith(m.poster, old)) m.poster = store::baseUrl + m.poster.substr(old.size());
    return m;
}

static std::string esc(std::string v) { for (auto& c : v) if (c == '\t' || c == '\n' || c == '\r') c = ' '; return v; }

static void ixPush(const MediaItem& m) {
    ix.push_back(m);
    ixFold.push_back(" " + u::fold(m.title + " " + m.subtitle) + " ");
    ixCount = ix.size();
}

static void ixDrainLocked();

static void ixLoadLocked() {
    if (ixLoaded) return;
    ixLoaded = true;
    std::ifstream in(dataDir() + "index.txt");
    std::string line;
    while (std::getline(in, line)) {
        auto f = u::split(line, '\t');
        if (f.size() < 3 || f[0].empty() || !ixUrls.insert(urlHash(f[0])).second) continue;
        MediaItem m{f[0], f[1], f[2], {}, f.size() > 4 ? f[4] : ""};
        if (f.size() > 3 && !f[3].empty()) m.badges = u::split(f[3], ',');
        ixPush(m);
    }
    std::ifstream st(dataDir() + "index_state.txt");
    while (std::getline(st, line)) {
        auto f = u::split(line, '\t');
        if (f.size() >= 3) ixState[f[0]] = {f[1], f[2] == "1"};
    }
    ixDrainLocked();
}

static void ixSaveStateLocked() {
    std::ofstream out(dataDir() + "index_state.txt", std::ios::binary | std::ios::trunc);
    for (auto& kv : ixState) out << esc(kv.first) << '\t' << esc(kv.second.next) << '\t' << (kv.second.done ? 1 : 0) << '\n';
}

/** Ajoute les titres inconnus (et les écrit à la fin du fichier). Retourne le nombre de nouveaux. */
static int ixAddLocked(const std::vector<MediaItem>& items) {
    int added = 0;
    std::ofstream out;
    for (auto& i : items) {
        if (i.url.empty() || i.title.empty() || !ixUrls.insert(urlHash(i.url)).second) continue;
        ixPush(i);
        if (!out.is_open()) out.open(dataDir() + "index.txt", std::ios::binary | std::ios::app);
        out << esc(i.url) << '\t' << esc(i.title) << '\t' << esc(i.poster) << '\t' << esc(u::join(i.badges, ",")) << '\t' << esc(i.subtitle) << '\n';
        added++;
    }
    return added;
}

static void ixDrainLocked() {
    std::vector<MediaItem> wait;
    { std::lock_guard<std::mutex> g(waitMx); wait.swap(ixWait); }
    if (!wait.empty()) ixAddLocked(wait);
}

static int ixAdd(const std::vector<MediaItem>& items) {
    std::lock_guard<std::mutex> g(ixMx);
    ixLoadLocked();
    ixDrainLocked();
    return ixAddLocked(items);
}

/** Titres vus en naviguant : la page n'attend pas la lecture du fichier (plusieurs secondes sur PS4). */
static void ixSeen(const std::vector<MediaItem>& items) {
    { std::lock_guard<std::mutex> g(waitMx); ixWait.insert(ixWait.end(), items.begin(), items.end()); }
    std::unique_lock<std::mutex> g(ixMx, std::try_to_lock);
    if (g.owns_lock() && ixLoaded) ixDrainLocked();   // sinon : rangés à la prochaine recherche ou page lue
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
        for (auto& sct : h.sections) ixSeen(sct.items);
        return h;
    });
}

HomeData animeHome() {
    std::string base = store::animeBaseUrl;
    return cached<HomeData>("home|" + base, [&] {
        auto r = net::fetch(base);
        HomeData h;
        if (anime::isSite(base)) {
            net::Response cat;                      // les genres sont sur la page du catalogue (facultatifs)
            std::string err;
            net::tryFetch(base + "catalogue/", base, "", cat, err);
            h = anime::parseHome(r.body, r.url, cat.body);
        } else h = parser::parseHome(r.body, r.url);
        if (h.sections.empty()) throw net::Error("Aucun animé reconnu sur " + r.url + ".");
        return h;
    });
}

bool isAnime(const std::string& url) {
    std::string a = u::host(store::animeBaseUrl), h = u::host(url);
    return anime::isSite(url) || (!a.empty() && !h.empty() && (h == a || u::endsWith(h, "." + a)));
}

PageData page(const std::string& url) {
    return cached<PageData>("page|" + url, [&] {
        auto r = net::fetch(url, isAnime(url) ? store::animeBaseUrl : store::baseUrl);
        if (anime::isSite(url)) return anime::parseList(r.body, r.url);
        std::vector<std::string> globals;
        try {
            HomeData h = isAnime(url) ? animeHome() : home();
            for (auto& s : h.sections) globals.push_back(s.title);
        } catch (...) {}
        PageData p = parser::parsePage(r.body, r.url, globals);
        if (p.nextPage.empty() && p.items.size() >= 10) p.nextPage = parser::guessNextPage(r.url);
        if (!isAnime(url)) ixSeen(p.items);
        return p;
    });
}

/** Recherche via le formulaire DLE du site (même requête que le bouton « Rechercher » du navigateur). */
static PageData searchOn(const std::string& base, const std::string& query) {
    if (anime::isSite(base)) {
        auto r = net::fetch(anime::searchUrl(base, query), base);
        return anime::parseList(r.body, r.url);
    }
    try { net::fetch(base); } catch (...) {}       // cookies de session, comme une visite normale
    std::string body = "do=search&subaction=search&story=" + u::urlEncode(u::trim(query));
    auto r = net::fetch(base, base, body);
    return parser::parseSearch(r.body, r.url, query);
}

/** Page de catégorie sans exception (fil de fond). Retour vide : fin de la liste, ou failed (réseau). */
static std::string indexPage(const std::string& url, const std::vector<std::string>& globals, int& added, bool& failed) {
    added = 0; failed = false;
    net::Response r;
    std::string err;
    if (!net::tryFetch(url, store::baseUrl, "", r, err)) { failed = !u::contains(err, "HTTP 404") && !u::contains(err, "HTTP 410"); return ""; }
    // globals = titres des sections présentes sur toutes les pages (carrousel…) : sinon on relirait toujours la même liste
    PageData p = parser::parsePage(r.body, r.url, globals);
    if (p.items.empty()) return "";
    added = ixAdd(p.items);
    if (p.nextPage.empty() && p.items.size() >= 10) p.nextPage = parser::guessNextPage(r.url);
    return p.nextPage == url ? "" : p.nextPage;
}

/** Pause, puis attente (1 min au plus) que l'utilisateur ne touche plus à la manette depuis 3 s. */
static void pause(int ms) {
    std::this_thread::sleep_for(std::chrono::milliseconds(ms));
    for (int k = 0; k < 200 && nowMs() - lastInput < 3000; k++) std::this_thread::sleep_for(std::chrono::milliseconds(300));
}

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
    const std::string NEWS = "#nouveautes";
    const int64_t today = (int64_t)time(nullptr);
    bool news, done = true;
    {
        std::lock_guard<std::mutex> g(ixMx);
        ixLoadLocked();
        news = std::llabs(today - atoll(ixState[NEWS].next.c_str())) > 6 * 3600;
        for (auto& c : cats) if (!ixState[c].done) done = false;
        ixComplete = done;
    }
    pause(4000);                         // d'abord les images de l'accueil

    // 1) nouveautés (toutes les 6 h) : premières pages de chaque catégorie, jusqu'à une page sans titre nouveau
    if (news) {
        bool ok = true;
        for (auto& c : cats) {
            std::string url = c;
            for (int k = 0; k < 6 && !url.empty(); k++) {
                int added; bool failed;
                url = indexPage(url, globals, added, failed);
                if (failed) ok = false;
                pause(1500);
                if (added == 0) break;
            }
        }
        if (ok) {
            std::lock_guard<std::mutex> g(ixMx);
            ixState[NEWS] = {std::to_string(today), true};
            ixSaveStateLocked();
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
            int added; bool failed;
            std::string next = indexPage(url, globals, added, failed);
            if (failed) {                     // erreur réseau : on réessaie un peu plus tard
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
            pause(1500);
        }
        std::lock_guard<std::mutex> g(ixMx);
        if (!ixState[c].done) all = false;
    }
    ixComplete = all;
    ixRunning = false;
}

size_t indexSize() { return ixCount; }
bool indexComplete() { return ixComplete; }

static std::vector<MediaItem> searchIndex(const std::string& query) {
    std::vector<std::string> tokens = parser::searchWords(query);
    std::string q = u::trim(u::fold(query));
    std::vector<std::pair<int, size_t>> hits;
    std::lock_guard<std::mutex> g(ixMx);
    ixLoadLocked();
    ixDrainLocked();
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
    for (auto& h : hits) { out.push_back(onBase(ix[h.second])); if (out.size() >= 400) break; }
    return out;
}

static bool hasAll(const std::string& title, const std::vector<std::string>& words) {
    std::string t = u::fold(title);
    for (auto& w : words) if (!u::contains(t, w)) return false;
    return !words.empty();
}

/** Titres pas encore dans l'index : TMDB donne les acteurs du film, le site a une page par acteur. */
static std::vector<MediaItem> viaActors(const std::string& base, const tmdb::Hint& hint, bool found) {
    std::vector<MediaItem> person;
    auto read = [&](const std::string& name) {
        std::string url = base + "xfsearch/acteurs/" + u::replaceAll(u::urlEncode(u::lower(name)), "+", "%20") + "/";
        try { return page(url).items; } catch (std::exception&) { return std::vector<MediaItem>(); }
    };
    if (!hint.person.empty()) person = read(hint.person);
    if (!found) for (auto& a : hint.actors) read(a);         // page() ajoute les titres à l'index
    return person;
}

PageData search(const std::string& query) {
    std::string base = requireBase();
    // l'un après l'autre : les fils créés par std::async ont une pile trop petite pour std::regex sur PS4
    PageData out;
    std::string err;
    std::set<std::string> seen;
    static std::atomic<bool> formBlocked{false};
    bool viaIndex = false;
    auto words = parser::searchWords(query);
    tmdb::Hint hint;
    if (!formBlocked) {
        try { for (auto& i : searchOn(base, query).items) if (seen.insert(i.url).second) out.items.push_back(i); }
        catch (std::exception& e) { err = e.what(); formBlocked = true; fprintf(stderr, "[recherche] %s : %s\n", base.c_str(), err.c_str()); }
    }
    if (formBlocked) {
        // index local (rempli en fond depuis l'accueil), complété par les pages des acteurs
        hint = tmdb::hint(query, words);
        auto local = searchIndex(query);
        auto person = viaActors(base, hint, false);
        if (!hint.actors.empty()) local = searchIndex(query);
        for (auto& i : local) if (seen.insert(i.url).second) out.items.push_back(i);
        for (auto& i : person) if (seen.insert(i.url).second) out.items.push_back(i);
        viaIndex = true;
        err.clear();
    }
    try {
        // ce site répond toujours quelque chose : on garde les titres qui correspondent ; sinon (titre français
        // d'un animé rangé sous son nom japonais) ses premières propositions, si c'est bien un animé
        auto all = searchOn(store::animeBaseUrl, query).items;
        std::vector<MediaItem> good;
        for (auto& i : all) if (hasAll(i.title, words)) good.push_back(i);
        if (hint.anime || (good.empty() && out.items.empty()))
            for (size_t k = 0; k < all.size() && k < 5; k++)
                if (std::none_of(good.begin(), good.end(), [&](const MediaItem& g) { return g.url == all[k].url; })) good.push_back(all[k]);
        for (auto i : good) {
            if (!seen.insert(i.url).second) continue;
            i.badges.insert(i.badges.begin(), "ANIME");
            if (i.badges.size() > 4) i.badges.resize(4);
            out.items.push_back(i);
        }
    } catch (std::exception& e) { if (!err.empty()) throw net::Error(err); }
    out.items = sortResults(out.items);
    out.title = viaIndex ? "index:" + std::to_string(indexSize()) + (ixComplete ? "" : "+") : err;   // non vide : le site principal a refusé la recherche (l'écran propose le navigateur)
    return out;
}

Detail detail(const std::string& url) {
    return cached<Detail>("detail|" + url, [&] {
        if (anime::isSite(url)) return anime::detail(url, store::animeBaseUrl);
        auto r = net::fetch(url, store::baseUrl);
        return parser::parseDetail(r.body, r.url);
    });
}

} // namespace repo
