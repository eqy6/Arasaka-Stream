// Remet dans l'ordre les résultats d'une recherche (port de SearchSort.kt) : les titres d'une même saga sont regroupés
// à la place du premier d'entre eux, puis triés par numéro (saison, partie, suite « 2 », « VI »…) et par année.
#include "site.h"
#include "util.h"
#include <algorithm>
#include <map>
#include <numeric>

struct SortKey { std::string group; int num = 0, year = 0; };

static int numOf(const std::string& s) {
    static const std::map<std::string, int> roman = {{"ii", 2}, {"iii", 3}, {"iv", 4}, {"v", 5}, {"vi", 6}, {"vii", 7}, {"viii", 8}, {"ix", 9}, {"x", 10}};
    auto it = roman.find(s);
    return it != roman.end() ? it->second : u::toInt(s, 0);
}

static SortKey keyOf(const MediaItem& m) {
    static auto season = u::rx(R"(\b(?:saison|season) (\d{1,3})\b)");
    static auto keyword = u::rx(R"(\b(?:partie|part|chapitre|chapter|volume|vol|tome|livre|book|film|movie) (\d{1,3}|viii|vii|vi|v|iii|ii|iv|ix|x)\b)");
    static auto year = u::rx(R"(\b(19[3-9]\d|20[0-4]\d)\b)");
    static auto tail = u::rx(R"( (\d{1,2}|viii|vii|vi|v|iii|ii|iv|ix|x)$)");
    std::string full = u::clean(u::fold(m.title)), head = u::replaceAll(u::replaceAll(m.title, "–", "-"), "—", "-");
    // titre de la saga = avant « : » ou « - »
    for (const char* sep : {" - ", " | ", ":"}) { size_t k = head.find(sep); if (k != std::string::npos) head = head.substr(0, k); }
    std::string base = u::clean(u::fold(head));
    SortKey k;
    std::smatch x;
    for (auto it = std::sregex_iterator(full.begin(), full.end(), year); it != std::sregex_iterator(); ++it) k.year = u::toInt((*it)[1].str(), 0);
    base = u::clean(std::regex_replace(base, year, " "));
    std::string sub = u::clean(u::fold(m.subtitle));
    bool series = false, known = false;
    if (u::search(full, season, x) || u::search(sub, season, x)) { k.num = u::toInt(x[1].str(), 0); series = known = true; }
    else if (u::search(full, keyword, x)) { k.num = numOf(x[1].str()); known = true; }
    if (u::search(base, season, x) || u::search(base, keyword, x)) base = u::trim(base.substr(0, x.position(0)));
    if (!known && u::search(base, tail, x)) { k.num = numOf(x[1].str()); base = u::trim(base.substr(0, x.position(0))); }
    k.group = (base.empty() ? full : base) + (series ? "#serie" : "");      // « Scream » film / série : deux groupes
    return k;
}

std::vector<MediaItem> sortResults(const std::vector<MediaItem>& items) {
    std::vector<SortKey> keys;
    std::map<std::string, int> rank;
    for (auto& i : items) { keys.push_back(keyOf(i)); rank.emplace(keys.back().group, (int)rank.size()); }
    std::vector<int> order(items.size());
    std::iota(order.begin(), order.end(), 0);
    std::stable_sort(order.begin(), order.end(), [&](int a, int b) {
        int ra = rank[keys[a].group], rb = rank[keys[b].group];
        if (ra != rb) return ra < rb;
        if (keys[a].num != keys[b].num) return keys[a].num < keys[b].num;
        return keys[a].year < keys[b].year;
    });
    std::vector<MediaItem> out;
    for (int i : order) out.push_back(items[i]);
    return out;
}