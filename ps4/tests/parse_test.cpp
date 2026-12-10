// Test PC : analyse des pages enregistrées (ps4-dev/samples).
#include "../src/site.h"
#include <fstream>
#include <sstream>
#include <cstdio>
#include <chrono>
static std::string rd(const char* p) { std::ifstream f(p, std::ios::binary); std::stringstream s; s << f.rdbuf(); return s.str(); }
// pages enregistrées : ../../ps4-dev/samples (lancer depuis le dossier ps4)
#define S "../../ps4-dev/samples/"
int main() {
    auto t0 = std::chrono::steady_clock::now();
    auto ms = [&] { return (int)std::chrono::duration_cast<std::chrono::milliseconds>(std::chrono::steady_clock::now() - t0).count(); };
    for (auto [f, u] : {std::pair{S "home.html", "https://flemmix.bio/"}, std::pair{S "anime_home.html", "https://french-anime.com/"}}) {
        HomeData h = parser::parseHome(rd(f), u);
        printf("== %s (%d ms) sections=%zu genres=%zu films=%s series=%s animes=%s\n", u, ms(), h.sections.size(), h.genres.size(),
               h.films.url.c_str(), h.series.url.c_str(), h.animes.url.c_str());
        for (auto& s : h.sections) {
            printf("  [%s] %zu items more=%s\n", s.title.c_str(), s.items.size(), s.moreUrl.c_str());
            for (size_t i = 0; i < s.items.size() && i < 2; i++) {
                auto& it = s.items[i]; std::string b; for (auto& x : it.badges) b += x + ",";
                printf("     - %s | %s | %s | %s | %s\n", it.title.c_str(), it.url.c_str(), it.poster.c_str(), b.c_str(), it.subtitle.c_str());
            }
        }
        for (auto& c : h.categories) printf("  categorie: %s %s\n", c.title.c_str(), c.url.c_str());
        for (size_t i = 0; i < h.genres.size() && i < 6; i++) printf("  genre: %s %s\n", h.genres[i].title.c_str(), h.genres[i].url.c_str());
    }
    for (auto [f, u] : {std::pair{S "film.html", "https://flemmix.bio/film-en-streaming/35582-scream-7.html"},
                        std::pair{S "serie.html", "https://flemmix.bio/serie-en-streaming/37483-le-seigneur-des-anneaux-les-anneaux-de-pouvoir-saison-3.html"},
                        std::pair{S "anime.html", "https://french-anime.com/animes-vf/2138-blue-box.html"}}) {
        Detail d = parser::parseDetail(rd(f), u);
        printf("== DETAIL %s (%d ms)\n title=%s\n poster=%s\n year=%s dur=%s\n syn=%.120s\n", u, ms(), d.title.c_str(), d.poster.c_str(),
               d.year.c_str(), d.duration.c_str(), d.synopsis.c_str());
        for (auto& g : d.genres) printf(" genre=%s\n", g.c_str());
        for (auto& kv : d.info) printf(" info %s = %s\n", kv.first.c_str(), kv.second.c_str());
        for (auto& p : d.players) printf(" player %s -> %s\n", p.name.c_str(), p.url.c_str());
        for (auto& l : d.langs) { printf(" lang %s: %zu eps\n", l.lang.c_str(), l.episodes.size());
            for (size_t i = 0; i < l.episodes.size() && i < 3; i++) printf("   %s (%d) players=%zu page=%s\n", l.episodes[i].name.c_str(), l.episodes[i].number, l.episodes[i].players.size(), l.episodes[i].pageUrl.c_str()); }
        for (auto& s : d.seasons) printf(" season %s %s\n", s.title.c_str(), s.url.c_str());
    }
}
