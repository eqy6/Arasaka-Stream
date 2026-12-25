#include "tmdb.h"
#include "images.h"
#include "json.h"
#include "net.h"
#include "store.h"
#include "util.h"
#include <algorithm>
#include <atomic>
#include <cmath>
#include <fstream>
#include <mutex>
#include <set>
#include <unordered_map>
// Jeton TMDB : fichier fabriqué par les scripts de compilation à partir de local.properties, jamais dans src/.
#if __has_include("tmdb_token.h")
#include "tmdb_token.h"
#endif
#ifndef TMDB_TOKEN
#define TMDB_TOKEN ""
#endif

namespace tmdb {

static std::mutex mx;
static std::map<std::string, InfoPtr> infos;                              // « tv/123 »
static std::map<std::string, std::map<int, EpisodeArt>> seasonsMem;
/** Correspondance titre du site → TMDB, gardée sur la console : « id|1 » (série), « id|0 » (film), « - » (introuvable). */
static std::unordered_map<std::string, std::string> matches;
static bool loaded = false;
static std::mutex fileMx;            // correspondances et leur fichier : l'écran n'attend jamais une écriture

bool enabled() { return TMDB_TOKEN[0] != 0; }
std::string img(const std::string& path, const std::string& size) { return path.empty() ? "" : "https://image.tmdb.org/t/p/" + size + path; }

static std::string file() { return store::dataDir() + "/tmdb.txt"; }

static void loadLocked() {
    if (loaded) return;
    loaded = true;
    std::ifstream in(file());
    std::string line;
    while (std::getline(in, line)) {
        size_t t = line.find('\t');
        if (t != std::string::npos) matches[line.substr(0, t)] = u::trim(line.substr(t + 1));
    }
}

static std::string readMatch(const std::string& key) {
    std::lock_guard<std::mutex> g(fileMx);
    loadLocked();
    auto it = matches.find(key);
    return it == matches.end() ? "" : it->second;
}
static void writeMatch(const std::string& key, const std::string& v) {
    std::lock_guard<std::mutex> g(fileMx);
    loadLocked();
    auto& cur = matches[key];
    if (cur == v) return;
    cur = v;
    std::ofstream out(file(), std::ios::binary | std::ios::app);
    out << key << '\t' << v << '\n';
}

// ------------------------------------------------------------ titres du site → recherche TMDB

std::string cleanTitle(const std::string& raw) {
    static auto season = u::rx(R"([-:]?\s*saison\s*\d+.*$)", true);
    static auto lang = u::rx(R"(\((vf|vostfr|vff|vfq|french|truefrench)\))", true);
    static auto word = u::rx(R"(\b(vostfr|truefrench)\b)", true);
    static auto year = u::rx(R"(\(\s*(19|20)\d{2}\s*\))");
    std::string s = u::replaceAll(raw, "–", "-");
    for (auto* r : {&season, &lang, &word, &year}) s = std::regex_replace(s, *r, "");
    return u::clean(u::trimEnd(u::trim(s), "-: "));
}

static int seasonIn(const std::string& t) {
    static auto r = u::rx(R"(\bsaison[\s-]*(\d+))", true);
    std::smatch m;
    return u::search(t, r, m) ? u::toInt(m[1].str(), 0) : 0;
}
int seasonOf(const std::string& title) { int s = seasonIn(title); return s ? s : 1; }

int episodeNumber(const Episode& e) {
    if (e.number >= 0) return e.number;
    static auto r = u::rx(R"(\d+)");
    std::smatch m;
    return u::search(e.name, r, m) ? u::toInt(m[0].str(), -1) : -1;
}

/** 1 série, 0 film, -1 inconnu (d'après l'adresse du site). */
static int kindOf(const std::string& url) {
    std::string o = u::origin(url), path = u::lower(url.size() > o.size() ? url.substr(o.size()) : "");
    static auto s = u::rx(R"(saison-?\d|^s(e|é)rie)");
    if (u::search(path, s)) return 1;
    return u::startsWith(path, "film") ? 0 : -1;
}

static std::string yearIn(const std::string& title, const std::string& url) {
    static auto a = u::rx(R"(\(\s*((?:19|20)\d{2})\s*\))"), b = u::rx(R"(-((?:19|20)\d{2})\.html)");
    std::smatch m;
    if (u::search(title, a, m) || u::search(url, b, m)) return m[1].str();
    return "";
}

static std::string norm(const std::string& s) { return u::clean(u::fold(u::replaceAll(s, "&", " and "))); }

/** Requête à l'API ; ok = false : pas de réseau (on réessaiera). */
static json::Value get(const std::string& path, bool& ok) {
    json::Value v;
    net::Response r;
    std::string err;
    ok = net::api("https://api.themoviedb.org/3" + path, TMDB_TOKEN, r, err) && json::parse(r.body, v);
#ifndef __PS4__
    if (!ok) fprintf(stderr, "[tmdb] %s : %s\n", path.c_str(), err.c_str());
#endif
    return v;
}

struct Match { int id = 0; bool tv = false; bool twins = false; };

/** Prudent : même titre (ou titre original), sinon l'année ; en cas de doute, rien (on garde le site). */
static Match pick(const json::Value& results, int kind, const std::string& q, const std::string& year) {
    Match best;
    int bestScore = 0, exact = 0;
    std::string nq = norm(q);
    std::vector<std::string> halves;                 // « L'Arme fatale - Lethal Weapon »
    size_t cut = q.find(" - ");
    if (cut != std::string::npos && q.find(" - ", cut + 3) == std::string::npos) halves = {norm(q.substr(0, cut)), norm(q.substr(cut + 3))};
    for (size_t i = 0; i < results.size() && i < 10; i++) {
        const json::Value& o = results.at(i);
        bool tv = kind == 1;
        if (kind < 0) { std::string t = o.str("media_type"); if (t != "tv" && t != "movie") continue; tv = t == "tv"; }
        std::string n[2] = {norm(o.str(tv ? "name" : "title")), norm(o.str(tv ? "original_name" : "original_title"))};
        auto in = [&](const std::string& x) { return !x.empty() && (x == n[0] || x == n[1]); };
        std::string date = o.str(tv ? "first_air_date" : "release_date").substr(0, 4);
        int score = 0;
        if (in(nq) || (halves.size() == 2 && in(halves[0]) && in(halves[1]))) { score = 10; exact++; }
        else if (halves.size() == 2 && (in(halves[0]) || in(halves[1]))) score = 5;
        else for (auto& x : n)
            if (!x.empty() && (u::startsWith(x, nq) || u::startsWith(nq, x)) && std::min(x.size(), nq.size()) * 10 >= std::max(x.size(), nq.size()) * 7) score = 5;
        // titre long coupé par le site (« … Lever de soleil sur la ») : le début suffit
        if (score == 5 && !tv && std::count(nq.begin(), nq.end(), ' ') >= 5)
            for (auto& x : n) if (u::startsWith(x, nq) && nq.size() * 10 >= x.size() * 8) { score = 10; exact++; break; }
        if (!year.empty() && !date.empty() && std::abs(u::toInt(date, 0) - u::toInt(year, 0)) <= 1) score += 4;
        if (score >= (year.empty() ? 10 : 9) && score > bestScore) { bestScore = score; best.id = o.integer("id"); best.tv = tv; }
    }
    best.twins = exact > 1;
    return best;
}

static Match search(const std::string& title, const std::string& year, int kind, bool& ok) {
    std::string q = cleanTitle(title);
    ok = true;
    if (q.empty()) return {};
    const char* where = kind == 1 ? "tv" : kind == 0 ? "movie" : "multi";
    auto ask = [&](const std::string& text) {
        return pick(get(std::string("/search/") + where + "?language=fr-FR&query=" + u::urlEncode(text), ok)["results"], kind, q, year);
    };
    Match m = ask(q);
    size_t cut = q.find(" - ");
    if (ok && !m.id && cut != std::string::npos) m = ask(q.substr(0, cut));
    return m;
}

static InfoPtr info(int id, bool tv) {
    std::string key = std::string(tv ? "tv/" : "movie/") + std::to_string(id);
    { std::lock_guard<std::mutex> g(mx); auto it = infos.find(key); if (it != infos.end()) return it->second; }
    bool ok;
    const char* credits = tv ? "aggregate_credits" : "credits";
    json::Value o = get("/" + key + "?language=fr-FR&append_to_response=" + credits + ",images&include_image_language=fr,en,null", ok);
    if (!ok || !o.has("id")) return nullptr;
    auto r = std::make_shared<Info>();
    r->id = id; r->tv = tv;
    r->title = o.str(tv ? "name" : "title");
    r->overview = o.str("overview");
    r->poster = o.str("poster_path");
    r->backdrop = o.str("backdrop_path");
    r->rating = o.number("vote_average");
    r->year = o.str(tv ? "first_air_date" : "release_date").substr(0, 4);
    for (auto& g : o["genres"].items) r->genres.push_back(g.str("name"));
    const json::Value& logos = o["images"]["logos"];
    for (const char* lang : {"fr", "en", ""}) {
        for (auto& l : logos.items)
            if (l.str("iso_639_1") == lang && u::endsWith(l.str("file_path"), ".png")) { r->logo = l.str("file_path"); break; }
        if (!r->logo.empty()) break;
    }
    for (auto& c : o[credits]["cast"].items) {
        if (r->cast.size() >= 9) break;
        r->cast.push_back({c.str("name"), tv ? c["roles"].at(0).str("character") : c.str("character"), c.str("profile_path")});
    }
    for (auto& s : o["seasons"].items) if (!s.str("poster_path").empty()) r->seasonPosters[s.integer("season_number")] = s.str("poster_path");
    std::lock_guard<std::mutex> g(mx);
    if (infos.size() > 400) infos.clear();
    return infos[key] = r;
}

/** done = réponse définitive (trouvé ou introuvable) ; faux si le réseau a manqué. */
static InfoPtr lookup(const std::string& key, const std::string& title, const std::string& year, int kind, const std::string& page, bool& done) {
    std::string m = readMatch(key);
    done = true;
    if (m.empty()) {
        bool ok;
        Match r = search(title, year, kind, ok);
        // plusieurs titres du même nom (remakes…) : l'année de la fiche du site départage
        if (ok && year.empty() && r.twins && !page.empty()) {
            std::string y;
            try { y = repo::detail(page).year; } catch (std::exception&) {}
            if (!y.empty()) r = search(title, y, kind, ok);
        }
        if (!ok) { done = false; return nullptr; }
        m = r.id ? std::to_string(r.id) + (r.tv ? "|1" : "|0") : "-";
        writeMatch(key, m);
    }
    if (m == "-") return nullptr;
    InfoPtr i = info(u::toInt(u::substringBefore(m, '|'), 0), u::endsWith(m, "|1"));
    if (!i) done = false;
    return i;
}

// ------------------------------------------------------------ cartes

static std::unordered_map<std::string, Art> arts;             // par adresse du site
static std::set<std::string> asked;
static std::map<std::string, int> tries;
static std::atomic<bool> fresh{false};

static Art artOf(const InfoPtr& i, int season) {
    Art a;
    a.done = true;
    if (!i) return a;
    std::string p = i->poster;
    if (season) { auto it = i->seasonPosters.find(season); if (it != i->seasonPosters.end()) p = it->second; }
    a.poster = img(p, "w342");
    a.posterL = img(p, "w500");
    a.wide = img(i->backdrop, "w1280");
    a.info = i;
    return a;
}

static void keep(const std::string& url, const Art& a) {
    std::lock_guard<std::mutex> g(mx);
    if (arts.size() > 3000) arts.clear();
    arts[url] = a;
    fresh = true;
}

Art art(const MediaItem& it) {
    if (!enabled() || it.url.empty()) { Art a; a.done = true; return a; }
    {
        std::lock_guard<std::mutex> g(mx);
        auto k = arts.find(it.url);
        if (k != arts.end()) return k->second;
        if (!asked.insert(it.url).second) return {};
    }
    MediaItem c = it;
    task::art([c] {
        int season = 0;
        for (auto* t : {&c.title, &c.subtitle, &c.url}) if (!season) season = seasonIn(*t);
        int kind = kindOf(c.url);
        if (kind < 0 && (season || u::contains(u::fold(c.subtitle), "episode"))) kind = 1;
        bool done;
        InfoPtr i = lookup("c|" + c.url, c.title, yearIn(c.title, c.url), kind, c.url, done);
        bool giveUp;
        { std::lock_guard<std::mutex> g(mx); giveUp = ++tries[c.url] >= 2; if (!done && !giveUp) asked.erase(c.url); }
        if (done || giveUp) {
            Art a = artOf(i, season);
            // listes sans image et titre inconnu de TMDB : affiche lue sur la fiche du site
            if (a.poster.empty() && c.poster.empty()) try { a.poster = a.posterL = repo::detail(c.url).poster; } catch (std::exception&) {}
            keep(c.url, a);
        }
    });
    return {};
}

bool pump() { return fresh.exchange(false); }

InfoPtr forDetail(const Detail& d) {
    if (!enabled()) return nullptr;
    int kind = kindOf(d.url);
    bool done;
    InfoPtr i = lookup("d|" + d.url, d.title, d.year, kind >= 0 ? kind : d.isSeries() ? 1 : 0, "", done);
    if (!i && done && anime::isSpecial(d)) {
        // « One Piece - Films », « … - Saga 3 » : le nom de l'œuvre seul
        size_t cut = d.title.rfind(" - ");
        if (cut != std::string::npos) i = lookup("w|" + d.url, d.title.substr(0, cut), "", 1, "", done);
    }
    if (done) {
        // la fiche connaît l'année : elle corrige la carte si celle-ci s'était trompée de titre
        if (i) writeMatch("c|" + d.url, std::to_string(i->id) + (i->tv ? "|1" : "|0"));
        int season = seasonIn(d.title);
        keep(d.url, artOf(i, season ? season : seasonIn(d.url)));
    }
    return i;
}

Hint hint(const std::string& query, const std::vector<std::string>& words) {
    Hint h;
    if (!enabled() || words.empty()) return h;
    bool ok;
    json::Value res = get("/search/multi?language=fr-FR&query=" + u::urlEncode(u::trim(query)), ok)["results"];
    int used = 0;
    for (size_t i = 0; i < res.size() && i < 10 && used < 3; i++) {
        const json::Value& o = res.at(i);
        std::string type = o.str("media_type");
        if (type == "person") {
            if (i < 3 && h.person.empty() && norm(o.str("name")) == norm(query)) h.person = o.str("name");
            continue;
        }
        if (type != "movie" && type != "tv") continue;
        bool tv = type == "tv";
        std::string t = " " + norm(o.str(tv ? "name" : "title")) + " " + norm(o.str(tv ? "original_name" : "original_title"));
        bool all = true;
        for (auto& w : words) if (!u::contains(t, w)) all = false;
        if (!all) continue;
        used++;
        if (o.str("original_language") == "ja") { h.anime = true; continue; }
        InfoPtr in = info(o.integer("id"), tv);
        if (in) for (size_t k = 0; k < in->cast.size() && k < 2 && h.actors.size() < 4; k++)
            if (std::find(h.actors.begin(), h.actors.end(), in->cast[k].name) == h.actors.end()) h.actors.push_back(in->cast[k].name);
    }
    return h;
}

std::map<int, EpisodeArt> episodes(const Info& in, int season) {
    std::map<int, EpisodeArt> out;
    if (!in.tv) return out;
    std::string key = std::to_string(in.id) + "/" + std::to_string(season);
    { std::lock_guard<std::mutex> g(mx); auto it = seasonsMem.find(key); if (it != seasonsMem.end()) return it->second; }
    bool ok;
    json::Value o = get("/tv/" + std::to_string(in.id) + "/season/" + std::to_string(season) + "?language=fr-FR", ok);
    static auto plain = u::rx(R"((e|é|É)pisode \d+)", true);
    for (auto& e : o["episodes"].items) {
        std::string n = e.str("name");
        out[e.integer("episode_number")] = {u::full(n, plain) ? "" : n, img(e.str("still_path"), "w300")};
    }
    if (ok) { std::lock_guard<std::mutex> g(mx); seasonsMem[key] = out; }
    return out;
}

// ------------------------------------------------------------ lecteurs par numéro TMDB

/** « /saison/épisode » valables pour ce titre, ou false (saga, OAV… : la numérotation ne suit pas TMDB). */
static bool target(const InfoPtr& i, const Detail& d, const Episode* ep, int& season, int& number) {
    if (!i || anime::isSpecial(d) || i->tv != (ep != nullptr)) return false;
    season = seasonOf(d.title);
    number = ep ? episodeNumber(*ep) : 0;
    return number >= 0;
}

Player fluxora(const InfoPtr& i, const Detail& d, const Episode* ep) {
    Player p;
    int s, n;
    if (!FLUXORA_ON || !target(i, d, ep, s, n)) return p;
    p.name = "1080p · VF"; p.host = "fluxora.sbs";
    p.url = "https://fluxora.sbs/embed/zenix?tmdb=" + std::to_string(i->id) +
            (ep ? "&type=tv&season=" + std::to_string(s) + "&episode=" + std::to_string(n) : std::string("&type=movie")) + "&lang=vf";
    return p;
}

Player vidora(const InfoPtr& i, const Detail& d, const Episode* ep) {
    Player p;
    int s, n;
    if (!target(i, d, ep, s, n)) return p;
    p.name = "4K · VOSTFR"; p.host = "vidora.ac";
    p.url = "https://vidora.ac/" + (ep ? "tv/" + std::to_string(i->id) + "/" + std::to_string(s) + "/" + std::to_string(n) : "movie/" + std::to_string(i->id)) +
            "?autoplay=true&title=false&primaryColor=E50914&iconColor=FFFFFF";
    return p;
}

} // namespace tmdb
