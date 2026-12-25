#include "store.h"
#include "util.h"
#include <fstream>
#include <sstream>
#include <algorithm>
#include <set>
#include <map>
#include <mutex>
#include <sys/stat.h>
#ifdef _WIN32
#include <direct.h>
#endif

namespace store {

std::string baseUrl, domainSource, animeBaseUrl = "https://anime-sama.tv/";
bool autoDomain = true;
int browser = OrbisWeb;         // sans pubs ; s'il manque, l'app le dit et propose le navigateur intégré
bool askOrbis = false;
int64_t lastDomainCheck = 0;
const char* defaultDomainSource() { return "https://ww1.wiflix-adresses.fun/"; }

static std::vector<Profile> profs;
static std::string currentId;
static std::map<std::string, std::vector<ListItem>> lists;       // par profil
static std::map<std::string, std::vector<HistoryItem>> hist;
static std::map<std::string, std::set<std::string>> seen;
static std::map<std::string, std::vector<ListItem>> films;       // films vus, avec titre et affiche
static std::recursive_mutex mx;

static std::string dir() {
#ifdef __PS4__
    return "/data/arasaka";
#else
    return "build/pc/data";
#endif
}
std::string dataDir() { return dir(); }
static std::string file() { return dir() + "/arasaka.txt"; }

static std::string esc(const std::string& s) {
    std::string o = s;
    for (auto& c : o) if (c == '\t' || c == '\n' || c == '\r') c = ' ';
    return o;
}

void load() {
    std::lock_guard<std::recursive_mutex> g(mx);
    domainSource = defaultDomainSource();
    std::ifstream in(file());
    std::string line;
    bool chosen = false, asked = false;
    while (std::getline(in, line)) {
        auto f = u::split(line, '\t');
        if (f.empty()) continue;
        const std::string& k = f[0];
        auto at = [&](size_t i) { return i < f.size() ? f[i] : std::string(); };
        if (k == "S") {
            std::string key = at(1), v = at(2);
            if (key == "base") baseUrl = v;
            else if (key == "source" && !v.empty()) domainSource = v;
            else if (key == "anime" && !v.empty()) animeBaseUrl = u::contains(v, "french-anime.") ? "https://anime-sama.tv/" : v;   // ancien site (vidéos mortes)
            else if (key == "auto") autoDomain = v != "0";
            else if (key == "orbisAsked") asked = v == "1";
            else if (key == "browser") chosen = true, browser = v == "2" ? OrbisWeb : v == "1" ? System : InApp;
            else if (key == "check") lastDomainCheck = atoll(v.c_str());
            else if (key == "current") currentId = v;
        } else if (k == "P") profs.push_back({at(1), at(2), u::toInt(at(3), 0), at(4).empty() ? "VF" : at(4)});
        else if (k == "L") lists[at(1)].push_back({at(2), at(3), at(4), atoll(at(5).c_str())});
        else if (k == "H") hist[at(1)].push_back({at(2), at(3), at(4), at(5) == "1", at(6), at(7), atoll(at(8).c_str())});
        else if (k == "V") seen[at(1)].insert(at(2));
        else if (k == "F") films[at(1)].push_back({at(2), at(3), at(4), atoll(at(5).c_str())});
    }
    askOrbis = chosen && !asked && browser != OrbisWeb;
}

void save() {
    std::lock_guard<std::recursive_mutex> g(mx);
#ifdef _WIN32
    _mkdir(dir().c_str());
#else
    mkdir(dir().c_str(), 0777);
#endif
    std::ostringstream o;
    o << "S\tbase\t" << esc(baseUrl) << "\nS\tsource\t" << esc(domainSource) << "\nS\tanime\t" << esc(animeBaseUrl)
      << "\nS\tauto\t" << (autoDomain ? 1 : 0) << "\nS\tbrowser\t" << browser << "\nS\torbisAsked\t" << (askOrbis ? 0 : 1) << "\nS\tcheck\t" << lastDomainCheck << "\nS\tcurrent\t" << esc(currentId) << "\n";
    for (auto& p : profs) o << "P\t" << esc(p.id) << "\t" << esc(p.name) << "\t" << p.avatar << "\t" << esc(p.lang) << "\n";
    for (auto& kv : lists) for (auto& i : kv.second)
        o << "L\t" << kv.first << "\t" << esc(i.url) << "\t" << esc(i.title) << "\t" << esc(i.poster) << "\t" << i.at << "\n";
    for (auto& kv : hist) for (auto& h : kv.second)
        o << "H\t" << kv.first << "\t" << esc(h.url) << "\t" << esc(h.title) << "\t" << esc(h.poster) << "\t" << (h.series ? 1 : 0) << "\t"
          << esc(h.lang) << "\t" << esc(h.episode) << "\t" << h.at << "\n";
    for (auto& kv : seen) for (auto& s : kv.second) o << "V\t" << kv.first << "\t" << esc(s) << "\n";
    for (auto& kv : films) for (auto& i : kv.second)
        o << "F\t" << kv.first << "\t" << esc(i.url) << "\t" << esc(i.title) << "\t" << esc(i.poster) << "\t" << i.at << "\n";
    std::string tmp = file() + ".tmp";
    { std::ofstream out(tmp, std::ios::binary | std::ios::trunc); out << o.str(); }
    std::remove(file().c_str());
    std::rename(tmp.c_str(), file().c_str());
}

std::vector<Profile>& profiles() { return profs; }

Profile* current() {
    for (auto& p : profs) if (p.id == currentId) return &p;
    return nullptr;
}
void select(const std::string& id) { currentId = id; save(); }

Profile& create(const std::string& name, int avatar, const std::string& lang) {
    std::string n = u::trim(name);
    profs.push_back({u::randomId(), n.empty() ? "Profil" : n, avatar, lang});
    save();
    return profs.back();
}
void update(const Profile& p) { for (auto& x : profs) if (x.id == p.id) x = p; save(); }
void remove(const std::string& id) {
    profs.erase(std::remove_if(profs.begin(), profs.end(), [&](const Profile& p) { return p.id == id; }), profs.end());
    lists.erase(id); hist.erase(id); seen.erase(id); films.erase(id);
    if (currentId == id) currentId.clear();
    save();
}

static std::string pid() { return currentId.empty() ? "none" : currentId; }

std::vector<ListItem> watchList() {
    std::lock_guard<std::recursive_mutex> g(mx);
    auto v = lists[pid()];
    std::sort(v.begin(), v.end(), [](const ListItem& a, const ListItem& b) { return a.at > b.at; });
    return v;
}
bool inList(const std::string& url) {
    std::lock_guard<std::recursive_mutex> g(mx);
    for (auto& i : lists[pid()]) if (i.url == url) return true;
    return false;
}
void toggleList(const std::string& url, const std::string& title, const std::string& poster) {
    std::lock_guard<std::recursive_mutex> g(mx);
    auto& l = lists[pid()];
    auto it = std::find_if(l.begin(), l.end(), [&](const ListItem& i) { return i.url == url; });
    if (it != l.end()) l.erase(it); else l.push_back({url, title, poster, u::nowMs()});
    save();
}
std::string listName() { Profile* p = current(); return p ? "La liste de " + p->name : "Ma liste"; }

std::vector<HistoryItem> history() {
    std::lock_guard<std::recursive_mutex> g(mx);
    auto v = hist[pid()];
    std::sort(v.begin(), v.end(), [](const HistoryItem& a, const HistoryItem& b) { return a.at > b.at; });
    return v;
}
void recordPlay(const HistoryItem& h) {
    std::lock_guard<std::recursive_mutex> g(mx);
    auto& v = hist[pid()];
    v.erase(std::remove_if(v.begin(), v.end(), [&](const HistoryItem& x) { return x.url == h.url; }), v.end());
    HistoryItem c = h; c.at = u::nowMs();
    v.push_back(c);
    if (v.size() > 40) { std::sort(v.begin(), v.end(), [](auto& a, auto& b) { return a.at > b.at; }); v.resize(40); }
    markSeen(h.url, h.lang, h.episode);
}
void removeHistory(const std::string& url) {
    std::lock_guard<std::recursive_mutex> g(mx);
    auto& v = hist[pid()];
    v.erase(std::remove_if(v.begin(), v.end(), [&](const HistoryItem& x) { return x.url == url; }), v.end());
    save();
}

static std::string seenId(const std::string& url, const std::string& lang, const std::string& ep) { return url + "|" + lang + "|" + ep; }

void markSeen(const std::string& url, const std::string& lang, const std::string& episode) {
    std::lock_guard<std::recursive_mutex> g(mx);
    seen[pid()].insert(seenId(url, lang, episode));
    if (episode.empty()) seen[pid()].insert(seenId(url, "", ""));
    save();
}
bool isSeen(const std::string& url, const std::string& lang, const std::string& episode) {
    std::lock_guard<std::recursive_mutex> g(mx);
    auto& s = seen[pid()];
    if (s.count(seenId(url, lang, episode))) return true;
    if (!episode.empty()) for (auto& x : s) if (u::startsWith(x, url + "|") && u::endsWith(x, "|" + episode)) return true;
    return false;
}
void unmarkSeen(const std::string& url) {
    std::lock_guard<std::recursive_mutex> g(mx);
    auto& s = seen[pid()];
    for (auto it = s.begin(); it != s.end();) it = u::startsWith(*it, url + "|") ? s.erase(it) : std::next(it);
    auto& f = films[pid()];
    f.erase(std::remove_if(f.begin(), f.end(), [&](const ListItem& i) { return i.url == url; }), f.end());
    save();
}
bool filmSeen(const std::string& url) {
    std::lock_guard<std::recursive_mutex> g(mx);
    for (auto& x : seen[pid()]) if (u::startsWith(x, url + "|") && u::endsWith(x, "||")) return true;
    return false;
}

void setBase(const std::string& url) {
    std::lock_guard<std::recursive_mutex> g(mx);
    std::string old = baseUrl;
    baseUrl = url;
    if (!old.empty() && !url.empty() && old != url) {
        auto fix = [&](std::string& s) { if (u::startsWith(s, old)) s = url + s.substr(old.size()); };
        for (auto* m : {&lists, &films}) for (auto& kv : *m) for (auto& i : kv.second) { fix(i.url); fix(i.poster); }
        for (auto& kv : hist) for (auto& i : kv.second) { fix(i.url); fix(i.poster); }
        for (auto& kv : seen) { std::set<std::string> s; for (auto k : kv.second) { fix(k); s.insert(k); } kv.second = s; }
    }
    save();
}

void addSeenFilm(const std::string& url, const std::string& title, const std::string& poster) {
    std::lock_guard<std::recursive_mutex> g(mx);
    auto& f = films[pid()];
    f.erase(std::remove_if(f.begin(), f.end(), [&](const ListItem& i) { return i.url == url; }), f.end());
    f.push_back({url, title, poster, u::nowMs()});
    markSeen(url, "", "");
}
std::vector<ListItem> seenFilms() {
    std::lock_guard<std::recursive_mutex> g(mx);
    auto v = films[pid()];
    std::sort(v.begin(), v.end(), [](const ListItem& a, const ListItem& b) { return a.at > b.at; });
    return v;
}

} // namespace store
